import logging
import math
from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel
from typing import Optional, Dict, Any

from app.database import DatabaseUnavailableError, fetch_one
from app.security import get_current_user, verify_student_access
from app.services.anomaly_service import AnomalyService
from app.services.feature_service import FeatureService

logger = logging.getLogger("ml-service.predict")
router = APIRouter(prefix="/api/ml", tags=["ML Prediction"])

_STUDENT_ROLES = {"STUDENT", "ROLE_STUDENT"}
_TRUSTED_NON_STUDENT_ROLES = {
    "ADMIN", "ROLE_ADMIN",
    "FACULTY", "ROLE_FACULTY",
    "INTERNAL_SERVICE", "ROLE_INTERNAL_SERVICE",
}
_BINARY_FEATURE_KEYS = (
    "qr_valid",
    "face_valid",
    "device_valid",
    "location_valid",
    "device_known",
    "device_change_indicator",
)
_VALID_RISK_LEVELS = {"LOW", "MEDIUM", "HIGH", "CRITICAL"}
_COMPLETE_FEATURE_KEYS = set(_BINARY_FEATURE_KEYS) | {
    "attendance_hour",
    "attendance_day_of_week",
    "fraud_rule_count",
    "deterministic_risk_level",
}


class PredictRequest(BaseModel):
    attemptId: Optional[str] = None
    features: Optional[Dict[str, Any]] = None


def _is_finite_number(val: Any) -> bool:
    if isinstance(val, bool) or not isinstance(val, (int, float)):
        return False
    return math.isfinite(float(val))


def _is_valid_binary(val: Any) -> bool:
    if isinstance(val, bool):
        return True
    if isinstance(val, (int, float)) and math.isfinite(float(val)):
        return val in (0, 1, 0.0, 1.0)
    return False


def _validate_supplied_features(features: Optional[Dict[str, Any]]) -> None:
    """Reject malformed or out-of-range supplied feature values instead of silently scoring them."""
    if features is None:
        return
    if not isinstance(features, dict):
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Invalid features payload: expected an object."
        )
    for key in _BINARY_FEATURE_KEYS:
        if key in features and features[key] is not None and not _is_valid_binary(features[key]):
            raise HTTPException(
                status_code=status.HTTP_400_BAD_REQUEST,
                detail=f"Invalid value for feature '{key}': expected 0, 1, or boolean."
            )
    if "attendance_hour" in features and features["attendance_hour"] is not None:
        hour = features["attendance_hour"]
        if not _is_finite_number(hour) or not (0 <= hour <= 23):
            raise HTTPException(
                status_code=status.HTTP_400_BAD_REQUEST,
                detail="Invalid value for feature 'attendance_hour': expected 0..23."
            )
    if "attendance_day_of_week" in features and features["attendance_day_of_week"] is not None:
        dow = features["attendance_day_of_week"]
        if not _is_finite_number(dow) or not (0 <= dow <= 7):
            raise HTTPException(
                status_code=status.HTTP_400_BAD_REQUEST,
                detail="Invalid value for feature 'attendance_day_of_week': expected 0..7."
            )
    if "fraud_rule_count" in features and features["fraud_rule_count"] is not None:
        cnt = features["fraud_rule_count"]
        if not _is_finite_number(cnt) or cnt < 0:
            raise HTTPException(
                status_code=status.HTTP_400_BAD_REQUEST,
                detail="Invalid value for feature 'fraud_rule_count': expected non-negative number."
            )
    if "deterministic_risk_level" in features and features["deterministic_risk_level"] is not None:
        risk = features["deterministic_risk_level"]
        if not isinstance(risk, str) or risk.strip().upper() not in _VALID_RISK_LEVELS:
            raise HTTPException(
                status_code=status.HTTP_400_BAD_REQUEST,
                detail="Invalid value for feature 'deterministic_risk_level': expected LOW, MEDIUM, HIGH, or CRITICAL."
            )


def _has_complete_valid_features(features: Optional[Dict[str, Any]]) -> bool:
    if not isinstance(features, dict):
        return False
    if not _COMPLETE_FEATURE_KEYS.issubset(features.keys()):
        return False
    return all(features.get(key) is not None for key in _COMPLETE_FEATURE_KEYS)


@router.post("/predict", status_code=status.HTTP_200_OK)
def predict_anomaly(
    body: PredictRequest,
    current_user: dict = Depends(get_current_user)
):
    try:
        role = str(current_user.get("role") or "").strip().upper()
        if role not in _STUDENT_ROLES and role not in _TRUSTED_NON_STUDENT_ROLES:
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Access denied: Authorized role required for ML prediction."
            )

        attempt_id = body.attemptId.strip() if isinstance(body.attemptId, str) else None
        if not attempt_id and body.features is None:
            raise HTTPException(
                status_code=status.HTTP_400_BAD_REQUEST,
                detail="Either attemptId or features must be provided."
            )

        _validate_supplied_features(body.features)

        is_student = role in _STUDENT_ROLES
        complete_supplied = _has_complete_valid_features(body.features)
        feat_dict: Dict[str, Any] = {}

        if not is_student and complete_supplied:
            # Authorized non-STUDENT caller supplied a complete, validated feature map;
            # skip unnecessary TiDB roundtrip and score directly with IsolationForest.
            feat_dict = dict(body.features)
        elif attempt_id:
            existing = FeatureService.get_features_by_attempt(attempt_id)
            if existing:
                feat_dict = existing
            elif not body.features:
                generated = FeatureService.generate_features_for_attempt(attempt_id)
                if not generated:
                    raise HTTPException(
                        status_code=status.HTTP_404_NOT_FOUND,
                        detail=f"Verification attempt not found: {attempt_id}"
                    )
                feat_dict = generated
            elif is_student:
                attempt = fetch_one(
                    "attendance_db",
                    "SELECT student_user_id FROM attendance_verification_attempts WHERE attempt_id = %s",
                    (attempt_id,)
                )
                if not attempt:
                    raise HTTPException(
                        status_code=status.HTTP_404_NOT_FOUND,
                        detail=f"Verification attempt not found: {attempt_id}"
                    )
                verify_student_access(current_user, attempt["student_user_id"])
            if feat_dict.get("student_user_id") is not None:
                verify_student_access(current_user, feat_dict["student_user_id"])
            if not is_student and body.features:
                feat_dict.update(body.features)
        elif is_student:
            raise HTTPException(
                status_code=status.HTTP_403_FORBIDDEN,
                detail="Access denied: Students must reference their own attemptId."
            )
        elif body.features:
            feat_dict = dict(body.features)

        result = AnomalyService.predict(feat_dict)
        return {
            "attemptId": attempt_id,
            "anomalyScore": result.get("anomaly_score"),
            "anomalyLabel": result.get("anomaly_label"),
            "modelStatus": result.get("model_status"),
            "featuresEvaluated": feat_dict
        }
    except DatabaseUnavailableError:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="ML database is temporarily unavailable."
        )
    except ValueError as ve:
        msg = str(ve)
        if "not found" in msg.lower():
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Verification attempt not found."
            )
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Invalid prediction request or feature input."
        )
    except HTTPException as he:
        raise he
    except Exception:
        logger.exception("Unexpected error during ML prediction")
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail="An unexpected ML prediction error occurred."
        )
