import base64
import os
from unittest.mock import patch

import numpy as np
import pytest
from fastapi.testclient import TestClient

# Configure test secret BEFORE importing app
TEST_SECRET = "unit-test-internal-service-secret-min-32-bytes-ok!"
os.environ["INTERNAL_SERVICE_SECRET"] = TEST_SECRET
os.environ["PRELOAD_MODELS"] = "false"

from app.config import settings  # noqa: E402
from app.main import app  # noqa: E402
from app.services.anomaly_engine import AnomalyEngine  # noqa: E402
from app.services.face_engine import FaceEngine  # noqa: E402

client = TestClient(app)
AUTH = {"X-Service-Secret": TEST_SECRET}


def _fake_jpeg(size: int = 128) -> str:
    return base64.b64encode(b"\xff\xd8\xff\xe0" + b"\x01" * size).decode("ascii")


def test_health_and_readiness_unloaded():
    h = client.get("/api/ml/health")
    assert h.status_code == 200
    assert h.json()["status"] == "DEGRADED"
    assert h.json()["livenessSupported"] is False

    r = client.get("/api/ml/ready")
    assert r.status_code == 503
    assert r.json()["status"] == "NOT_READY"


def test_internal_auth_enforced():
    assert client.post("/api/ml/face/embedding", json={"image": _fake_jpeg()}).status_code == 401
    assert client.post("/api/ml/face/embedding", headers={"X-Service-Secret": "wrong"}, json={"image": _fake_jpeg()}).status_code == 401
    assert client.post("/api/ml/predict", json={"features": {}}).status_code == 401

    old = settings.INTERNAL_SERVICE_SECRET
    settings.INTERNAL_SERVICE_SECRET = "short"
    try:
        assert client.post("/api/ml/predict", headers=AUTH, json={"features": {}}).status_code == 503
    finally:
        settings.INTERNAL_SERVICE_SECRET = old


def test_invalid_base64_and_oversized_payload():
    r_bad = client.post("/api/ml/face/embedding", headers=AUTH, json={"image": "%%%not-base64%%%"})
    assert r_bad.status_code == 200
    assert r_bad.json()["status"] == "FACE_INVALID"

    big_headers = {**AUTH, "Content-Length": str(settings.MAX_REQUEST_BYTES + 100)}
    r_big = client.post("/api/ml/face/embedding", headers=big_headers, content=b"{}")
    assert r_big.status_code == 413


def test_model_unavailable_returns_503():
    with patch.object(FaceEngine, "is_ready", return_value=False):
        r = client.post("/api/ml/face/embedding", headers=AUTH, json={"image": _fake_jpeg()})
        assert r.status_code == 503
        assert r.json()["status"] == "MODEL_UNAVAILABLE"

    with patch.object(AnomalyEngine, "is_ready", return_value=False):
        r2 = client.post("/api/ml/predict", headers=AUTH, json={"features": {"qr_valid": 1}})
        assert r2.status_code == 503


def test_embedding_normalization_and_nan_rejection():
    vec = np.ones(512, dtype=np.float32) * 2.0
    normed = FaceEngine.validate_and_normalize_embedding(vec)
    assert normed is not None and len(normed) == 512
    assert abs(np.linalg.norm(normed) - 1.0) < 1e-5

    assert FaceEngine.validate_and_normalize_embedding(np.zeros(512)) is None
    assert FaceEngine.validate_and_normalize_embedding(np.ones(256)) is None
    bad = np.ones(512, dtype=np.float32)
    bad[0] = np.nan
    assert FaceEngine.validate_and_normalize_embedding(bad) is None
    bad[0] = np.inf
    assert FaceEngine.validate_and_normalize_embedding(bad) is None

    # Cosine similarity sanity
    assert abs(FaceEngine.compute_cosine_similarity(normed, normed) - 1.0) < 1e-5
    assert FaceEngine.compute_cosine_similarity(normed, [-x for x in normed]) < -0.99


def test_extract_embedding_mocked_zero_multiple_and_valid_face():
    import cv2

    # Build a crisp synthetic BGR frame (well-lit, high Laplacian variance)
    img = np.full((300, 300, 3), 140, dtype=np.uint8)
    for x in range(0, 300, 10):
        cv2.line(img, (x, 0), (x, 300), (60, 60, 60), 2)
    _, buf = cv2.imencode(".jpg", img)
    b64 = base64.b64encode(buf.tobytes()).decode("ascii")

    class _FakeFace:
        def __init__(self, emb, bbox):
            self.embedding = emb
            self.bbox = bbox

    class _FakeApp:
        def __init__(self, faces):
            self._faces = faces

        def get(self, _img):
            return self._faces

    # Zero faces
    with patch.object(FaceEngine, "_loaded", True), patch.object(FaceEngine, "_app", _FakeApp([])):
        r0 = client.post("/api/ml/face/embedding", headers=AUTH, json={"image": b64})
        assert r0.status_code == 200 and r0.json()["status"] == "FACE_NOT_DETECTED"

    # Multiple faces
    e1 = np.ones(512, dtype=np.float32)
    with patch.object(FaceEngine, "_loaded", True), patch.object(FaceEngine, "_app", _FakeApp([_FakeFace(e1, [10, 10, 100, 100]), _FakeFace(e1, [120, 10, 220, 100])])):
        rm = client.post("/api/ml/face/embedding", headers=AUTH, json={"image": b64})
        assert rm.status_code == 200 and rm.json()["status"] == "MULTIPLE_FACES_DETECTED" and rm.json()["facesDetected"] == 2

    # Single valid face
    with patch.object(FaceEngine, "_loaded", True), patch.object(FaceEngine, "_app", _FakeApp([_FakeFace(e1, [50, 50, 200, 200])])):
        rv = client.post("/api/ml/face/embedding", headers=AUTH, json={"image": b64})
        assert rv.status_code == 200
        body = rv.json()
        assert body["verified"] is True
        assert body["status"] == "OK"
        assert body["embeddingDimension"] == 512
        assert len(body["embedding"]) == 512
        assert abs(np.linalg.norm(body["embedding"]) - 1.0) < 1e-5
        assert body["livenessSupported"] is False


def test_real_isolation_forest_stateless_predict_and_readiness():
    if not os.path.isfile(settings.IF_MODEL_PATH):
        pytest.skip("IsolationForest model not available at configured path")
    assert AnomalyEngine.load_model() is True
    r = client.post("/api/ml/predict", headers=AUTH, json={
        "features": {
            "qr_valid": 1, "face_valid": 1, "device_valid": 1, "location_valid": 1,
            "device_known": 1, "device_change_indicator": 0, "attendance_hour": 10,
            "attendance_day_of_week": 2, "fraud_rule_count": 0, "deterministic_risk_level": "LOW"
        }
    })
    assert r.status_code == 200
    body = r.json()
    assert body["modelStatus"] == "LOADED"
    assert body["anomalyLabel"] in ("NORMAL", "ANOMALOUS")
    assert isinstance(body["anomalyScore"], (int, float))
