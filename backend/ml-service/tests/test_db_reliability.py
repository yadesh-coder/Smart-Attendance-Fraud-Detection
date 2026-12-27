import pytest
from unittest.mock import MagicMock
from fastapi.testclient import TestClient
from mysql.connector import errors as mysql_errors

from app import config, database
from app.main import app
from app.services.anomaly_service import AnomalyService


@pytest.fixture(autouse=True)
def reset_pool_state(monkeypatch):
    database.close_pools()
    monkeypatch.setattr(config.settings, "MYSQL_POOL_SIZE", 2)
    monkeypatch.setattr(config.settings, "MYSQL_POOL_ACQUIRE_RETRIES", 2)
    monkeypatch.setattr(config.settings, "MYSQL_POOL_BACKOFF_BASE_MS", 10)
    monkeypatch.setattr(config.settings, "MYSQL_WARMUP_CONNECTIONS", 1)
    monkeypatch.setattr(config.settings, "MYSQL_WARMUP_RETRY_ATTEMPTS", 2)
    monkeypatch.setattr(config.settings, "MYSQL_READINESS_CACHE_SECONDS", 0.0)
    yield
    database.close_pools()


def test_pool_exhaustion_retries_bounded_and_never_bypasses_pool(monkeypatch):
    fake_pool = MagicMock()
    fake_pool.get_connection.side_effect = mysql_errors.PoolError("pool exhausted")
    monkeypatch.setattr(database, "_get_pool", lambda db: fake_pool)

    connect_spy = MagicMock(side_effect=AssertionError("Must never bypass bounded pool"))
    monkeypatch.setattr(database.mysql.connector, "connect", connect_spy)

    with pytest.raises(database.DatabasePoolExhaustedError):
        database.get_connection("attendance_ml_db")

    assert fake_pool.get_connection.call_count == 3  # 1 initial + 2 retries
    assert connect_spy.call_count == 0


def test_stale_connection_disconnect_invalidates_pool_and_retries(monkeypatch):
    stale_conn = MagicMock()
    stale_conn.is_connected.return_value = True
    stale_conn.database = "attendance_ml_db"
    stale_cursor = MagicMock()
    stale_cursor.execute.side_effect = mysql_errors.OperationalError(errno=2006, msg="MySQL server has gone away")
    stale_conn.cursor.return_value = stale_cursor

    fresh_conn = MagicMock()
    fresh_conn.is_connected.return_value = True
    fresh_conn.database = "attendance_ml_db"
    fresh_cursor = MagicMock()
    fresh_cursor.fetchone.return_value = {"ok": 1}
    fresh_conn.cursor.return_value = fresh_cursor

    get_conn = MagicMock(side_effect=[stale_conn, fresh_conn])
    monkeypatch.setattr(database, "get_connection", get_conn)
    inv_spy = MagicMock()
    monkeypatch.setattr(database, "_invalidate_pool", inv_spy)

    row = database.fetch_one("attendance_ml_db", "SELECT 1 AS ok")
    assert row == {"ok": 1}
    assert get_conn.call_count == 2
    assert inv_spy.call_count == 1


def test_warmup_pool_recovers_after_transient_outage(monkeypatch):
    ok_conn = MagicMock()
    cur = MagicMock()
    cur.fetchone.return_value = (1,)
    ok_conn.cursor.return_value = cur

    calls = {"n": 0}

    def fake_get_conn(db):
        calls["n"] += 1
        if calls["n"] == 1:
            raise database.DatabaseUnavailableError("TiDB temporarily unreachable")
        return ok_conn

    monkeypatch.setattr(database, "get_connection", fake_get_conn)
    warmed = database.warmup_pool("attendance_ml_db", max_attempts=2)
    assert warmed is True
    assert calls["n"] == 2
    state = database.check_database_readiness(force=False)
    assert state["ready"] is True
    assert state["warmed_connections"] == 1


def test_health_and_ready_endpoints_reflect_db_availability(monkeypatch):
    monkeypatch.setattr(AnomalyService, "is_loaded", classmethod(lambda cls: True))
    monkeypatch.setattr(
        database,
        "check_database_readiness",
        lambda force=False: {"ready": False, "status": "UNAVAILABLE", "pool_size": 2, "warmed_connections": 0},
    )
    import app.routes.health as health_mod
    monkeypatch.setattr(health_mod, "check_database_readiness", database.check_database_readiness)

    client = TestClient(app)
    h_down = client.get("/api/ml/health")
    assert h_down.status_code == 200
    assert h_down.json()["status"] == "DEGRADED"
    assert h_down.json()["database_status"] == "UNAVAILABLE"

    r_down = client.get("/api/ml/ready")
    assert r_down.status_code == 503
    assert r_down.json()["status"] == "NOT_READY"

    monkeypatch.setattr(
        health_mod,
        "check_database_readiness",
        lambda force=False: {"ready": True, "status": "READY", "pool_size": 2, "warmed_connections": 1},
    )
    h_up = client.get("/api/ml/health")
    assert h_up.status_code == 200
    assert h_up.json()["status"] == "UP"

    r_up = client.get("/api/ml/ready")
    assert r_up.status_code == 200
    assert r_up.json()["status"] == "READY"


def test_predict_and_features_return_503_on_database_unavailable(monkeypatch):
    from app.security import get_current_user
    import app.routes.features as feat_mod
    import app.routes.predict as pred_mod

    app.dependency_overrides[get_current_user] = lambda: {"sub": "2", "role": "FACULTY"}
    try:
        monkeypatch.setattr(feat_mod, "fetch_one", MagicMock(side_effect=database.DatabaseUnavailableError("db down")))
        monkeypatch.setattr(
            pred_mod.FeatureService,
            "get_features_by_attempt",
            MagicMock(side_effect=database.DatabaseUnavailableError("db down")),
        )
        client = TestClient(app)
        rf = client.post("/api/ml/features/generate", json={"attemptId": "ATT_DB_DOWN"})
        assert rf.status_code == 503
        rp = client.post("/api/ml/predict", json={"attemptId": "ATT_DB_DOWN", "features": {"qr_valid": 1}})
        assert rp.status_code == 503
    finally:
        app.dependency_overrides.clear()
