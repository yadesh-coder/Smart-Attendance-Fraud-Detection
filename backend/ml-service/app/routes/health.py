from fastapi import APIRouter
from fastapi.responses import JSONResponse
from app.database import check_database_readiness
from app.services.anomaly_service import AnomalyService

router = APIRouter(prefix="/api/ml", tags=["Health"])


@router.get("/health")
def get_health():
    model_loaded = AnomalyService.is_loaded()
    db_state = check_database_readiness(force=False)
    overall = "UP" if (model_loaded and db_state["ready"]) else "DEGRADED"
    return {
        "service": "ML-SERVICE",
        "status": overall,
        "model_status": "LOADED" if model_loaded else "NOT_FOUND",
        "model_type": "IsolationForest",
        "database_status": db_state["status"],
        "pool_size": db_state["pool_size"],
        "warmed_connections": db_state["warmed_connections"],
    }


@router.get("/ready")
def get_readiness():
    model_loaded = AnomalyService.is_loaded()
    db_state = check_database_readiness(force=True)
    ready = bool(model_loaded and db_state["ready"])
    payload = {
        "service": "ML-SERVICE",
        "status": "READY" if ready else "NOT_READY",
        "model_status": "LOADED" if model_loaded else "NOT_FOUND",
        "database_status": db_state["status"],
        "pool_size": db_state["pool_size"],
    }
    return JSONResponse(status_code=200 if ready else 503, content=payload)
