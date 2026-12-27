from unittest.mock import MagicMock
from fastapi.testclient import TestClient

from app.database import DatabaseUnavailableError
from app.main import app
from app.routes import predict as predict_mod
from app.security import get_current_user

COMPLETE_FEATURES = {
    "qr_valid": 1,
    "face_valid": 1,
    "device_valid": 1,
    "location_valid": 1,
    "device_known": 1,
    "device_change_indicator": 0,
    "attendance_hour": 10,
    "attendance_day_of_week": 2,
    "fraud_rule_count": 0,
    "deterministic_risk_level": "LOW",
}


def test_complete_features_from_faculty_skips_db_lookup(monkeypatch):
    app.dependency_overrides[get_current_user] = lambda: {"sub": "2", "userId": "2", "role": "FACULTY"}
    get_spy = MagicMock(side_effect=AssertionError("DB lookup must be skipped when complete features are supplied"))
    gen_spy = MagicMock(side_effect=AssertionError("Feature generation must be skipped"))
    monkeypatch.setattr(predict_mod.FeatureService, "get_features_by_attempt", get_spy)
    monkeypatch.setattr(predict_mod.FeatureService, "generate_features_for_attempt", gen_spy)
    try:
        client = TestClient(app)
        res = client.post("/api/ml/predict", json={"attemptId": "ATT_FAST_1", "features": COMPLETE_FEATURES})
        assert res.status_code == 200
        body = res.json()
        assert body["modelStatus"] == "LOADED"
        assert body["anomalyLabel"] in ("NORMAL", "ANOMALOUS")
        assert isinstance(body["anomalyScore"], (int, float))
        assert get_spy.call_count == 0
        assert gen_spy.call_count == 0
    finally:
        app.dependency_overrides.clear()


def test_missing_or_incomplete_features_still_use_db_lookup(monkeypatch):
    app.dependency_overrides[get_current_user] = lambda: {"sub": "1", "userId": "1", "role": "ADMIN"}
    db_row = {**COMPLETE_FEATURES, "student_user_id": 10}
    get_spy = MagicMock(return_value=db_row)
    monkeypatch.setattr(predict_mod.FeatureService, "get_features_by_attempt", get_spy)
    try:
        client = TestClient(app)
        # Missing features
        r1 = client.post("/api/ml/predict", json={"attemptId": "ATT_DB_1"})
        assert r1.status_code == 200
        assert get_spy.call_count == 1

        # Incomplete features (missing deterministic_risk_level & attendance_hour) -> DB lookup
        r2 = client.post("/api/ml/predict", json={"attemptId": "ATT_DB_2", "features": {"qr_valid": 1}})
        assert r2.status_code == 200
        assert get_spy.call_count == 2

        # Invalid risk level is explicitly rejected with 400 (never silently scored)
        bad_features = {**COMPLETE_FEATURES, "deterministic_risk_level": "UNKNOWN"}
        r3 = client.post("/api/ml/predict", json={"attemptId": "ATT_DB_3", "features": bad_features})
        assert r3.status_code == 400
    finally:
        app.dependency_overrides.clear()


def test_unauthorized_role_and_missing_auth_rejected():
    client = TestClient(app)
    r_no_auth = client.post("/api/ml/predict", json={"attemptId": "ATT_UNAUTH", "features": COMPLETE_FEATURES})
    assert r_no_auth.status_code in (401, 403)

    app.dependency_overrides[get_current_user] = lambda: {"sub": "99", "userId": "99", "role": "GUEST"}
    try:
        r_bad_role = client.post("/api/ml/predict", json={"attemptId": "ATT_BAD_ROLE", "features": COMPLETE_FEATURES})
        assert r_bad_role.status_code == 403
    finally:
        app.dependency_overrides.clear()


def test_student_ownership_still_enforced_even_with_complete_features(monkeypatch):
    app.dependency_overrides[get_current_user] = lambda: {"sub": "3", "userId": "3", "role": "STUDENT"}
    monkeypatch.setattr(predict_mod.FeatureService, "get_features_by_attempt", MagicMock(return_value=None))
    monkeypatch.setattr(predict_mod, "fetch_one", MagicMock(return_value={"student_user_id": 99}))
    try:
        client = TestClient(app)
        r_other = client.post("/api/ml/predict", json={"attemptId": "ATT_OTHER_STU", "features": COMPLETE_FEATURES})
        assert r_other.status_code == 403

        r_no_att = client.post("/api/ml/predict", json={"features": COMPLETE_FEATURES})
        assert r_no_att.status_code == 403

        monkeypatch.setattr(predict_mod, "fetch_one", MagicMock(return_value={"student_user_id": 3}))
        r_own = client.post("/api/ml/predict", json={"attemptId": "ATT_OWN_STU", "features": COMPLETE_FEATURES})
        assert r_own.status_code == 200
    finally:
        app.dependency_overrides.clear()


def test_db_unavailable_returns_503_when_lookup_required(monkeypatch):
    app.dependency_overrides[get_current_user] = lambda: {"sub": "3", "userId": "3", "role": "STUDENT"}
    monkeypatch.setattr(
        predict_mod.FeatureService,
        "get_features_by_attempt",
        MagicMock(side_effect=DatabaseUnavailableError("TiDB unavailable")),
    )
    try:
        client = TestClient(app)
        res = client.post("/api/ml/predict", json={"attemptId": "ATT_DB_ERR", "features": COMPLETE_FEATURES})
        assert res.status_code == 503
    finally:
        app.dependency_overrides.clear()


def test_nonexistent_attempt_with_missing_features_returns_404(monkeypatch):
    app.dependency_overrides[get_current_user] = lambda: {"sub": "2", "userId": "2", "role": "FACULTY"}
    monkeypatch.setattr(predict_mod.FeatureService, "get_features_by_attempt", MagicMock(return_value=None))
    monkeypatch.setattr(
        predict_mod.FeatureService,
        "generate_features_for_attempt",
        MagicMock(side_effect=ValueError("Verification attempt not found: ATT_MISSING")),
    )
    try:
        client = TestClient(app)
        res = client.post("/api/ml/predict", json={"attemptId": "ATT_MISSING"})
        assert res.status_code == 404
        assert "not found" in res.json()["detail"].lower()
    finally:
        app.dependency_overrides.clear()


def test_empty_request_and_invalid_feature_values_return_400():
    app.dependency_overrides[get_current_user] = lambda: {"sub": "2", "userId": "2", "role": "FACULTY"}
    try:
        client = TestClient(app)
        assert client.post("/api/ml/predict", json={}).status_code == 400
        assert client.post("/api/ml/predict", json={"features": {"qr_valid": 99}}).status_code == 400
        assert client.post("/api/ml/predict", json={"features": {"attendance_hour": 30}}).status_code == 400
        assert client.post("/api/ml/predict", json={"features": {"fraud_rule_count": -1}}).status_code == 400
        assert client.post("/api/ml/predict", json={"features": {"deterministic_risk_level": "BAD"}}).status_code == 400
    finally:
        app.dependency_overrides.clear()


def test_unexpected_error_returns_sanitized_500(monkeypatch):
    app.dependency_overrides[get_current_user] = lambda: {"sub": "2", "userId": "2", "role": "FACULTY"}
    monkeypatch.setattr(
        predict_mod.AnomalyService,
        "predict",
        MagicMock(side_effect=RuntimeError("SECRET_SQL_TRACE_DO_NOT_LEAK")),
    )
    try:
        client = TestClient(app)
        res = client.post("/api/ml/predict", json={"features": COMPLETE_FEATURES})
        assert res.status_code == 500
        assert "SECRET_SQL_TRACE_DO_NOT_LEAK" not in res.text
        assert res.json()["detail"] == "An unexpected ML prediction error occurred."
    finally:
        app.dependency_overrides.clear()
