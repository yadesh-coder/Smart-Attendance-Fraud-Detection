import time
import jwt
from fastapi.testclient import TestClient

from app.main import app
from app.config import settings

client = TestClient(app)


def _token(role: str, user_id: int = 35):
    return jwt.encode(
        {"sub": "test@college.edu", "role": role, "userId": user_id, "exp": int(time.time()) + 300},
        settings.JWT_SECRET,
        algorithm="HS256",
    )


def test_missing_jwt_secret_fails_closed(monkeypatch):
    monkeypatch.setattr(settings, "JWT_SECRET", "")
    r = client.post("/api/ml/predict", json={"attemptId": "ATT_1"}, headers={"Authorization": "Bearer fake"})
    assert r.status_code == 503


def test_student_blocked_from_direct_face_verify():
    r = client.post(
        "/api/ml/face/verify",
        json={"storedEmbedding": [0.1] * 512, "image": "data:image/jpeg;base64,AAAA"},
        headers={"Authorization": f"Bearer {_token('STUDENT')}"},
    )
    assert r.status_code == 403


def test_student_cannot_override_db_features_in_predict(mocker):
    db_features = {
        "attempt_id": "ATT_SEC_1",
        "student_user_id": 35,
        "face_similarity_score": 0.25,
        "location_distance_meters": 500.0,
        "device_known": 0,
        "attendance_hour": 9,
        "attendance_day_of_week": 5,
        "student_session_count": 2,
        "verification_duration_seconds": 10.0,
        "device_change_indicator": 1,
        "location_deviation_from_baseline": 400.0,
        "fraud_rule_count": 2,
        "deterministic_risk_level": "CRITICAL",
    }
    mocker.patch("app.routes.predict.FeatureService.get_features_by_attempt", return_value=dict(db_features))
    captured = {}

    def fake_predict(feat):
        captured.update(feat)
        return {"anomaly_score": -0.5, "anomaly_label": "ANOMALOUS", "model_status": "READY"}

    mocker.patch("app.routes.predict.AnomalyService.predict", side_effect=fake_predict)

    r = client.post(
        "/api/ml/predict",
        json={
            "attemptId": "ATT_SEC_1",
            "features": {"face_similarity_score": 0.99, "device_known": 1, "fraud_rule_count": 0},
        },
        headers={"Authorization": f"Bearer {_token('STUDENT', user_id=35)}"},
    )
    assert r.status_code == 200
    assert captured["face_similarity_score"] == 0.25
    assert captured["device_known"] == 0
    assert captured["fraud_rule_count"] == 2
