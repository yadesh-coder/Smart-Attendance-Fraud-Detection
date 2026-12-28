import asyncio
import base64
import binascii
import logging
from contextlib import asynccontextmanager
from typing import Optional

from fastapi import Depends, FastAPI, HTTPException, Request, status
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from app.config import settings
from app.security import verify_internal_secret
from app.services.anomaly_engine import AnomalyEngine
from app.services.face_engine import FaceEngine

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s - %(message)s")
logger = logging.getLogger("cloud_ml.api")

_inference_semaphore = asyncio.Semaphore(settings.MAX_CONCURRENT_INFERENCES)


@asynccontextmanager
async def lifespan(_app: FastAPI):
    if settings.PRELOAD_MODELS:
        AnomalyEngine.load_model()
        FaceEngine.load_models()
    yield


app = FastAPI(title="Smart Attendance Cloud ML", version="1.0.0", docs_url=None, redoc_url=None, openapi_url=None, lifespan=lifespan)


@app.middleware("http")
async def security_and_size_middleware(request: Request, call_next):
    req_id = request.headers.get("X-Request-Id", "")
    content_length = request.headers.get("content-length")
    if content_length:
        try:
            if int(content_length) > settings.MAX_REQUEST_BYTES:
                return JSONResponse(
                    status_code=status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
                    content={"status": "PAYLOAD_TOO_LARGE", "message": "Request body exceeds configured limit."},
                )
        except ValueError:
            return JSONResponse(
                status_code=status.HTTP_400_BAD_REQUEST,
                content={"status": "INVALID_CONTENT_LENGTH", "message": "Invalid Content-Length header."},
            )
    response = await call_next(request)
    response.headers["X-Content-Type-Options"] = "nosniff"
    response.headers["X-Frame-Options"] = "DENY"
    response.headers["Cache-Control"] = "no-store"
    if req_id:
        response.headers["X-Request-Id"] = req_id[:64]
    return response


@app.exception_handler(Exception)
async def safe_exception_handler(_request: Request, exc: Exception):
    logger.error("Unhandled inference error (%s)", type(exc).__name__)
    return JSONResponse(
        status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
        content={"status": "INTERNAL_ERROR", "message": "Internal inference error."},
    )


class FaceEmbeddingRequest(BaseModel):
    image: Optional[str] = Field(default=None, max_length=6_000_000)
    frameBase64: Optional[str] = Field(default=None, max_length=6_000_000)


class PredictRequest(BaseModel):
    features: dict


@app.get("/api/ml/health")
def health():
    face_ready = FaceEngine.is_ready()
    if_ready = AnomalyEngine.is_ready()
    return {
        "service": "cloud-ml",
        "status": "UP" if (face_ready and if_ready) else "DEGRADED",
        "faceModelsLoaded": face_ready,
        "anomalyModelLoaded": if_ready,
        "livenessSupported": False,
    }


@app.get("/api/ml/ready")
def ready():
    face_ready = FaceEngine.is_ready()
    if_ready = AnomalyEngine.is_ready()
    is_ready = bool(face_ready and if_ready)
    payload = {
        "service": "cloud-ml",
        "status": "READY" if is_ready else "NOT_READY",
        "faceModelsLoaded": face_ready,
        "anomalyModelLoaded": if_ready,
        "livenessSupported": False,
    }
    return JSONResponse(status_code=200 if is_ready else 503, content=payload)


@app.post("/api/ml/face/embedding", dependencies=[Depends(verify_internal_secret)])
async def extract_face_embedding(body: FaceEmbeddingRequest):
    raw_b64 = body.image or body.frameBase64
    if not raw_b64 or not raw_b64.strip():
        return {"verified": False, "status": "FACE_INVALID", "facesDetected": 0, "message": "No image data provided."}

    clean_b64 = raw_b64.split(",", 1)[1] if "," in raw_b64 else raw_b64
    clean_b64 = "".join(clean_b64.split())
    try:
        image_bytes = base64.b64decode(clean_b64, validate=True)
    except (binascii.Error, ValueError):
        return {"verified": False, "status": "FACE_INVALID", "facesDetected": 0, "message": "Invalid Base64 image encoding."}

    if len(image_bytes) > settings.MAX_REQUEST_BYTES:
        raise HTTPException(status_code=status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, detail="Decoded image exceeds size limit.")

    if not FaceEngine.is_ready():
        return JSONResponse(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            content={"verified": False, "status": "MODEL_UNAVAILABLE", "facesDetected": 0, "message": "Face recognition models are not loaded."},
        )

    async with _inference_semaphore:
        result = await asyncio.to_thread(FaceEngine.extract_embedding, image_bytes)
    return result


@app.post("/api/ml/predict", dependencies=[Depends(verify_internal_secret)])
async def predict_anomaly(body: PredictRequest):
    if not AnomalyEngine.is_ready():
        return JSONResponse(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            content={"anomalyScore": None, "anomalyLabel": None, "modelStatus": "NOT_FOUND"},
        )
    async with _inference_semaphore:
        return await asyncio.to_thread(AnomalyEngine.predict, body.features)
