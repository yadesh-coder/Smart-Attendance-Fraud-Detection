from datetime import datetime, timedelta, timezone
from zoneinfo import ZoneInfo
import pytest

from app.config import settings
from app.services.feature_service import FeatureService, encode_device_signals, normalize_to_utc

IST = ZoneInfo("Asia/Kolkata")


def test_encode_device_signals_all_statuses():
    assert encode_device_signals("DEVICE_VALID") == (1, 0)
    assert encode_device_signals("DEVICE_RECOGNIZED") == (1, 0)
    assert encode_device_signals("DEVICE_MISMATCH") == (0, 1)
    assert encode_device_signals("NEW_DEVICE") == (0, 1)
    assert encode_device_signals("NOT_ENROLLED") == (0, 1)
    assert encode_device_signals("SERVICE_UNAVAILABLE") == (None, None)
    assert encode_device_signals("NOT_AVAILABLE") == (None, None)
    assert encode_device_signals(None) == (None, None)


def test_normalize_to_utc_handles_ist_midnight_boundary(monkeypatch):
    monkeypatch.setattr(settings, "DB_TIMEZONE", "UTC")
    # 2026-12-26 20:00:00 UTC == 2026-12-27 01:30:00 IST (Sunday, isoweekday=7)
    utc_dt = normalize_to_utc(datetime(2026, 12, 26, 20, 0, 0))
    ist_dt = utc_dt.astimezone(IST)
    assert ist_dt.year == 2026 and ist_dt.month == 12 and ist_dt.day == 27
    assert ist_dt.hour == 1 and ist_dt.minute == 30
    assert ist_dt.isoweekday() == 7


def test_fresh_ist_naive_timestamp_does_not_fail_as_future(monkeypatch, mocker):
    monkeypatch.setattr(settings, "DB_TIMEZONE", "Asia/Kolkata")
    now_ist_naive = datetime.now(IST).replace(tzinfo=None)
    attempt = {
        "attempt_id": "ATT_TZ_IST",
        "session_id": "SESS_TZ",
        "student_user_id": 35,
        "qr_status": "QR_VALID",
        "face_status": "FACE_MATCH",
        "device_status": "DEVICE_VALID",
        "location_status": "LOCATION_VALID",
        "created_at": now_ist_naive,
    }
    mocker.patch("app.services.feature_service.fetch_one", side_effect=lambda db, q, p=None: (
        attempt if "attendance_verification_attempts" in q else
        {"subject_id": "SUB1"} if "FROM attendance_sessions" in q and "SELECT *" in q else
        {"marked_at": (datetime.now(timezone.utc) - timedelta(minutes=15))} if "SELECT marked_at" in q else
        {"created_at": (now_ist_naive - timedelta(minutes=30))} if "SELECT created_at" in q else
        {"count": 1} if "COUNT(*)" in q else None
    ))
    mocker.patch("app.services.feature_service.fetch_all", return_value=[{"count": 0}])
    mocker.patch("app.services.feature_service.execute_insert_or_update", return_value=None)
    mocker.patch("app.services.feature_service.AnomalyService.predict", return_value={"anomaly_score": 0.1, "anomaly_label": "NORMAL"})

    feat = FeatureService.generate_features_for_attempt("ATT_TZ_IST")
    assert feat["device_known"] == 1
    assert feat["device_change_indicator"] == 0
    assert feat["device_valid"] == 1
    assert feat["time_since_previous_attendance"] >= 0
    assert feat["time_since_previous_session"] >= 0


def test_genuine_future_timestamp_still_rejected(monkeypatch, mocker):
    monkeypatch.setattr(settings, "DB_TIMEZONE", "UTC")
    future_utc_naive = (datetime.now(timezone.utc) + timedelta(hours=1)).replace(tzinfo=None)
    mocker.patch("app.services.feature_service.fetch_one", return_value={
        "attempt_id": "ATT_FUTURE",
        "session_id": "SESS_F",
        "student_user_id": 35,
        "created_at": future_utc_naive,
    })
    with pytest.raises(ValueError, match="future"):
        FeatureService.generate_features_for_attempt("ATT_FUTURE")
