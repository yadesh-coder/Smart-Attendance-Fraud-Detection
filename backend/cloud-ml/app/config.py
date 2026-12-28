import os
from pathlib import Path


def _env_int(name: str, default: int, min_val: int, max_val: int) -> int:
    raw = os.getenv(name, "").strip()
    if not raw:
        return default
    try:
        v = int(raw)
        return max(min_val, min(v, max_val))
    except ValueError:
        return default


def _env_float(name: str, default: float) -> float:
    raw = os.getenv(name, "").strip()
    if not raw:
        return default
    try:
        return float(raw)
    except ValueError:
        return default


class Settings:
    INTERNAL_SERVICE_SECRET: str = os.getenv("INTERNAL_SERVICE_SECRET", "")
    INSIGHTFACE_HOME: str = os.getenv("INSIGHTFACE_HOME", str(Path.home() / ".insightface"))
    IF_MODEL_PATH: str = os.getenv(
        "IF_MODEL_PATH",
        str(Path(__file__).resolve().parent.parent.parent / "ml-service" / "models" / "isolation_forest_model.joblib"),
    )
    MAX_REQUEST_BYTES: int = _env_int("MAX_REQUEST_BYTES", 4 * 1024 * 1024, 65_536, 10 * 1024 * 1024)
    MAX_IMAGE_PIXELS: int = _env_int("MAX_IMAGE_PIXELS", 12_000_000, 100_000, 40_000_000)
    MAX_INPUT_DIM: int = _env_int("MAX_INPUT_DIM", 1280, 320, 2048)
    DET_SIZE: int = _env_int("DET_SIZE", 640, 320, 640)
    MAX_CONCURRENT_INFERENCES: int = _env_int("MAX_CONCURRENT_INFERENCES", 2, 1, 8)
    FACE_MIN_BLUR_VARIANCE: float = _env_float("FACE_MIN_BLUR_VARIANCE", 12.0)
    FACE_MIN_BRIGHTNESS: float = _env_float("FACE_MIN_BRIGHTNESS", 20.0)
    FACE_MAX_BRIGHTNESS: float = _env_float("FACE_MAX_BRIGHTNESS", 248.0)
    FACE_MIN_BBOX_PX: int = _env_int("FACE_MIN_BBOX_PX", 36, 20, 200)
    PRELOAD_MODELS: bool = os.getenv("PRELOAD_MODELS", "true").strip().lower() != "false"


settings = Settings()
