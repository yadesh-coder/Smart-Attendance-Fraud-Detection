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


def test_poor_lighting_and_blur_return_face_poor_quality():
    import cv2

    class _DummyApp:
        def get(self, _img):
            raise AssertionError("Detector should not be called on rejected quality frame")

    def _post_img(arr):
        ok, buf = cv2.imencode(".jpg", arr)
        assert ok
        b64 = base64.b64encode(buf.tobytes()).decode("ascii")
        return client.post("/api/ml/face/embedding", headers=AUTH, json={"image": b64})

    with patch.object(FaceEngine, "_loaded", True), patch.object(FaceEngine, "_app", _DummyApp()):
        dark = np.full((300, 300, 3), 5, dtype=np.uint8)
        assert _post_img(dark).json()["status"] == "FACE_POOR_QUALITY"

        over = np.full((300, 300, 3), 253, dtype=np.uint8)
        assert _post_img(over).json()["status"] == "FACE_POOR_QUALITY"

        # Uniform grey frame -> Laplacian variance ~0 (severe blur)
        blur = np.full((300, 300, 3), 128, dtype=np.uint8)
        assert _post_img(blur).json()["status"] == "FACE_POOR_QUALITY"


def test_real_models_same_vs_different_person_and_angle_consistency():
    import cv2
    from pathlib import Path

    synth = Path(__file__).resolve().parents[3]
    # Uses optional local env override only if explicitly provided; skips cleanly in CI without model weights
    env_synth = os.getenv("TEST_SYNTH_FACE_DIR", "")
    if not env_synth or not Path(env_synth).is_dir() or not FaceEngine.load_models():
        pytest.skip("Optional real buffalo_sc evaluation fixtures/models not configured")

    def _embed(img_arr):
        canvas = np.full((280, 280, 3), 135, dtype=np.uint8)
        h, w = img_arr.shape[:2]
        y0, x0 = (280 - h) // 2, (280 - w) // 2
        canvas[y0:y0 + h, x0:x0 + w] = img_arr
        ok, buf = cv2.imencode(".jpg", canvas, [int(cv2.IMWRITE_JPEG_QUALITY), 95])
        assert ok
        res = FaceEngine.extract_embedding(buf.tobytes())
        return res

    dirs = sorted(p for p in Path(env_synth).iterdir() if p.is_dir())
    if len(dirs) < 2:
        pytest.skip("Need >=2 identities in TEST_SYNTH_FACE_DIR")
    a0 = _embed(cv2.imread(str(sorted(dirs[0].glob("*.png"))[0])))
    a_rot_img = cv2.imread(str(sorted(dirs[0].glob("*.png"))[0]))
    m = cv2.getRotationMatrix2D((a_rot_img.shape[1] / 2, a_rot_img.shape[0] / 2), 12, 1.0)
    a_rot = _embed(cv2.warpAffine(a_rot_img, m, (a_rot_img.shape[1], a_rot_img.shape[0]), borderValue=(135, 135, 135)))
    b0 = _embed(cv2.imread(str(sorted(dirs[1].glob("*.png"))[0])))
    assert a0["status"] == "OK" and a_rot["status"] == "OK" and b0["status"] == "OK"

    # Same person identical & mild angle >> different person
    sim_same = FaceEngine.compute_cosine_similarity(a0["embedding"], a0["embedding"])
    sim_angle = FaceEngine.compute_cosine_similarity(a0["embedding"], a_rot["embedding"])
    sim_diff = FaceEngine.compute_cosine_similarity(a0["embedding"], b0["embedding"])
    assert sim_same > 0.999
    assert sim_angle > sim_diff + 0.30
    assert sim_diff < 0.35
