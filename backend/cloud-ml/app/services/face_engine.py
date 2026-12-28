import hashlib
import logging
import os
import threading
import time
from pathlib import Path
from typing import Optional

import numpy as np

from app.config import settings

logger = logging.getLogger("cloud_ml.face")

EXPECTED_EMBEDDING_DIM = 512
MODEL_PACK = "buffalo_sc"
MODEL_VERSION = "buffalo_sc (w600k_mbf)"

# Magic bytes allowlist (JPEG, PNG, WEBP, BMP)
_MAGIC_JPEG = b"\xff\xd8\xff"
_MAGIC_PNG = b"\x89PNG\r\n\x1a\n"
_MAGIC_RIFF = b"RIFF"
_MAGIC_BMP = b"BM"


def _is_supported_image_bytes(data: bytes) -> bool:
    if len(data) < 64:
        return False
    if data.startswith(_MAGIC_JPEG) or data.startswith(_MAGIC_PNG) or data.startswith(_MAGIC_BMP):
        return True
    if len(data) >= 12 and data.startswith(_MAGIC_RIFF) and data[8:12] == b"WEBP":
        return True
    return False


class FaceEngine:
    """
    Stateless CPU-only InsightFace (SCRFD det_500m + ArcFace w600k_mbf) wrapper.
    - Loads models ONCE per process from local INSIGHTFACE_HOME (no runtime download).
    - Never logs raw image bytes or biometric embeddings.
    - Does NOT provide liveness or presentation-attack detection.
    """

    _lock = threading.Lock()
    _app = None
    _loaded = False
    _load_error: Optional[str] = None

    @classmethod
    def required_model_paths(cls) -> tuple[Path, Path]:
        base = Path(settings.INSIGHTFACE_HOME) / "models" / MODEL_PACK
        return base / "det_500m.onnx", base / "w600k_mbf.onnx"

    @classmethod
    def load_models(cls) -> bool:
        with cls._lock:
            if cls._loaded and cls._app is not None:
                return True
            det_path, rec_path = cls.required_model_paths()
            if not det_path.is_file() or not rec_path.is_file():
                cls._loaded = False
                cls._app = None
                cls._load_error = "Required buffalo_sc ONNX model files missing from INSIGHTFACE_HOME."
                logger.warning("Face models missing (det_exists=%s, rec_exists=%s)", det_path.is_file(), rec_path.is_file())
                return False
            try:
                os.environ.setdefault("OMP_NUM_THREADS", "1")
                os.environ.setdefault("OPENBLAS_NUM_THREADS", "1")
                os.environ.setdefault("MKL_NUM_THREADS", "1")
                import onnxruntime as ort  # noqa: F401
                from insightface.app import FaceAnalysis

                app = FaceAnalysis(
                    name=MODEL_PACK,
                    root=settings.INSIGHTFACE_HOME,
                    providers=["CPUExecutionProvider"],
                    allowed_modules=["detection", "recognition"],
                )
                det = settings.DET_SIZE
                app.prepare(ctx_id=-1, det_size=(det, det))
                cls._app = app
                cls._loaded = True
                cls._load_error = None
                logger.info("FaceEngine loaded SCRFD+ArcFace (det_size=%dx%d, CPUExecutionProvider)", det, det)
                return True
            except Exception as ex:
                cls._app = None
                cls._loaded = False
                cls._load_error = f"Model load failed ({type(ex).__name__})."
                logger.error("FaceEngine initialization failed (%s)", type(ex).__name__)
                return False

    @classmethod
    def is_ready(cls) -> bool:
        return bool(cls._loaded and cls._app is not None)

    @classmethod
    def get_load_error(cls) -> Optional[str]:
        return cls._load_error

    @classmethod
    def validate_and_normalize_embedding(cls, raw_emb) -> Optional[list[float]]:
        if raw_emb is None:
            return None
        try:
            arr = np.asarray(raw_emb, dtype=np.float32)
        except Exception:
            return None
        if arr.ndim != 1 or arr.shape[0] != EXPECTED_EMBEDDING_DIM:
            return None
        if not np.all(np.isfinite(arr)):
            return None
        norm = float(np.linalg.norm(arr))
        if not np.isfinite(norm) or norm <= 1e-6:
            return None
        normalized = arr / norm
        return [float(x) for x in normalized.tolist()]

    @classmethod
    def compute_cosine_similarity(cls, v1: list[float], v2: list[float]) -> float:
        if not v1 or not v2 or len(v1) != EXPECTED_EMBEDDING_DIM or len(v2) != EXPECTED_EMBEDDING_DIM:
            return 0.0
        a = np.asarray(v1, dtype=np.float32)
        b = np.asarray(v2, dtype=np.float32)
        if not (np.all(np.isfinite(a)) and np.all(np.isfinite(b))):
            return 0.0
        na = float(np.linalg.norm(a))
        nb = float(np.linalg.norm(b))
        if na <= 1e-6 or nb <= 1e-6:
            return 0.0
        sim = float(np.dot(a, b) / (na * nb))
        return sim if np.isfinite(sim) else 0.0

    @classmethod
    def extract_embedding(cls, image_bytes: bytes) -> dict:
        if not cls.is_ready():
            return {
                "verified": False,
                "status": "MODEL_UNAVAILABLE",
                "facesDetected": 0,
                "message": "Face recognition models are not loaded.",
            }

        if not _is_supported_image_bytes(image_bytes):
            return {
                "verified": False,
                "status": "FACE_INVALID",
                "facesDetected": 0,
                "message": "Unsupported or invalid image format.",
            }

        frame_id = "FRM_" + hashlib.sha256(image_bytes).hexdigest()[:12]
        frame_ts = int(time.time() * 1000)
        byte_len = len(image_bytes)

        import cv2

        img = None
        gray = None
        try:
            nparr = np.frombuffer(image_bytes, np.uint8)
            img = cv2.imdecode(nparr, cv2.IMREAD_COLOR)
            if img is None or img.size == 0 or img.shape[0] < 32 or img.shape[1] < 32:
                return {
                    "verified": False,
                    "status": "FACE_INVALID",
                    "facesDetected": 0,
                    "frameId": frame_id,
                    "frameTimestamp": frame_ts,
                    "imageByteLength": byte_len,
                    "message": "Image could not be decoded or is too small.",
                }

            h, w = img.shape[:2]
            if h * w > settings.MAX_IMAGE_PIXELS:
                return {
                    "verified": False,
                    "status": "FACE_INVALID",
                    "facesDetected": 0,
                    "frameId": frame_id,
                    "frameTimestamp": frame_ts,
                    "imageByteLength": byte_len,
                    "message": "Image pixel dimensions exceed allowed limit.",
                }

            # Downscale oversized frames to bound RAM and latency without altering aspect ratio
            max_dim = settings.MAX_INPUT_DIM
            if max(h, w) > max_dim:
                scale = max_dim / float(max(h, w))
                img = cv2.resize(img, (int(w * scale), int(h * scale)), interpolation=cv2.INTER_AREA)
                h, w = img.shape[:2]

            dims = f"{w}x{h}"

            # Basic non-destructive image quality checks (lighting & severe blur)
            gray = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
            mean_brightness = float(gray.mean())
            if mean_brightness < settings.FACE_MIN_BRIGHTNESS or mean_brightness > settings.FACE_MAX_BRIGHTNESS:
                return {
                    "verified": False,
                    "status": "FACE_POOR_QUALITY",
                    "facesDetected": 0,
                    "frameId": frame_id,
                    "frameTimestamp": frame_ts,
                    "imageDimensions": dims,
                    "imageByteLength": byte_len,
                    "message": "Image lighting is too dark or overexposed. Please retake the photo.",
                }

            blur_var = float(cv2.Laplacian(gray, cv2.CV_64F).var())
            if blur_var < settings.FACE_MIN_BLUR_VARIANCE:
                return {
                    "verified": False,
                    "status": "FACE_POOR_QUALITY",
                    "facesDetected": 0,
                    "frameId": frame_id,
                    "frameTimestamp": frame_ts,
                    "imageDimensions": dims,
                    "imageByteLength": byte_len,
                    "message": "Image is too blurry. Hold the camera steady and retake.",
                }

            faces = cls._app.get(img)
            if faces is None or len(faces) == 0:
                return {
                    "verified": False,
                    "status": "FACE_NOT_DETECTED",
                    "facesDetected": 0,
                    "frameId": frame_id,
                    "frameTimestamp": frame_ts,
                    "imageDimensions": dims,
                    "imageByteLength": byte_len,
                    "message": "No human face detected in frame.",
                }
            if len(faces) > 1:
                return {
                    "verified": False,
                    "status": "MULTIPLE_FACES_DETECTED",
                    "facesDetected": len(faces),
                    "frameId": frame_id,
                    "frameTimestamp": frame_ts,
                    "imageDimensions": dims,
                    "imageByteLength": byte_len,
                    "message": "Multiple human faces detected in frame.",
                }

            face = faces[0]
            bbox = getattr(face, "bbox", None)
            if bbox is not None and len(bbox) >= 4:
                fw = float(bbox[2] - bbox[0])
                fh = float(bbox[3] - bbox[1])
                if fw < settings.FACE_MIN_BBOX_PX or fh < settings.FACE_MIN_BBOX_PX:
                    return {
                        "verified": False,
                        "status": "FACE_POOR_QUALITY",
                        "facesDetected": 1,
                        "frameId": frame_id,
                        "frameTimestamp": frame_ts,
                        "imageDimensions": dims,
                        "imageByteLength": byte_len,
                        "message": "Detected face is too small. Move closer to the camera.",
                    }

            norm_emb = cls.validate_and_normalize_embedding(getattr(face, "embedding", None))
            if norm_emb is None:
                return {
                    "verified": False,
                    "status": "FACE_INVALID",
                    "facesDetected": 1,
                    "frameId": frame_id,
                    "frameTimestamp": frame_ts,
                    "imageDimensions": dims,
                    "imageByteLength": byte_len,
                    "message": "Generated face embedding failed validity checks.",
                }

            logger.info("Embedding extracted: frameId=%s dims=%s bytes=%d", frame_id, dims, byte_len)
            return {
                "verified": True,
                "status": "OK",
                "model": "ArcFace",
                "modelVersion": MODEL_VERSION,
                "embeddingDimension": EXPECTED_EMBEDDING_DIM,
                "facesDetected": 1,
                "livenessSupported": False,
                "embedding": norm_emb,
                "frameId": frame_id,
                "frameTimestamp": frame_ts,
                "imageDimensions": dims,
                "imageByteLength": byte_len,
            }
        except Exception as ex:
            logger.error("Face inference error (%s)", type(ex).__name__)
            return {
                "verified": False,
                "status": "FACE_INVALID",
                "facesDetected": 0,
                "frameId": frame_id,
                "frameTimestamp": frame_ts,
                "imageByteLength": byte_len,
                "message": "Face image processing failed.",
            }
        finally:
            del img, gray
