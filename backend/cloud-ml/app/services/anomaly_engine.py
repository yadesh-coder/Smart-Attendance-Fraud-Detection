import logging
import os
import threading
import numpy as np

from app.config import settings

logger = logging.getLogger("cloud_ml.anomaly")

RISK_LEVEL_MAP = {"LOW": 0, "MEDIUM": 1, "HIGH": 2, "CRITICAL": 3}

FEATURE_COLUMNS = [
    "qr_valid",
    "face_valid",
    "device_valid",
    "location_valid",
    "device_known",
    "device_change_indicator",
    "attendance_hour",
    "attendance_day_of_week",
    "fraud_rule_count",
    "deterministic_risk_level_encoded",
]


class AnomalyEngine:
    """Stateless IsolationForest inference preserving original 10-feature contract."""

    _lock = threading.Lock()
    _model = None
    _loaded = False

    @classmethod
    def load_model(cls) -> bool:
        with cls._lock:
            if cls._loaded and cls._model is not None:
                return True
            path = settings.IF_MODEL_PATH
            if not path or not os.path.isfile(path):
                cls._model = None
                cls._loaded = False
                logger.warning("IsolationForest model file not found at configured path.")
                return False
            try:
                import joblib

                artifact = joblib.load(path)
                model = artifact.get("model") if isinstance(artifact, dict) else artifact
                if model is None or not hasattr(model, "decision_function"):
                    cls._model = None
                    cls._loaded = False
                    return False
                cls._model = model
                cls._loaded = True
                logger.info("AnomalyEngine loaded IsolationForest model.")
                return True
            except Exception as ex:
                cls._model = None
                cls._loaded = False
                logger.error("Failed to load IsolationForest model (%s)", type(ex).__name__)
                return False

    @classmethod
    def is_ready(cls) -> bool:
        return bool(cls._loaded and cls._model is not None)

    @classmethod
    def extract_feature_vector(cls, feat_dict: dict) -> list[float]:
        def val_or_neg1(v):
            if v is None:
                return -1.0
            try:
                f = float(v)
                return f if np.isfinite(f) else -1.0
            except (ValueError, TypeError):
                return -1.0

        att_hour = val_or_neg1(feat_dict.get("attendance_hour"))
        if att_hour < 0:
            att_hour = 12.0
        att_dow = val_or_neg1(feat_dict.get("attendance_day_of_week"))
        if att_dow < 0:
            att_dow = 1.0
        rule_cnt = max(0.0, val_or_neg1(feat_dict.get("fraud_rule_count")))
        risk_str = str(feat_dict.get("deterministic_risk_level", "LOW")).upper()
        risk_enc = float(RISK_LEVEL_MAP.get(risk_str, 0))

        return [
            val_or_neg1(feat_dict.get("qr_valid")),
            val_or_neg1(feat_dict.get("face_valid")),
            val_or_neg1(feat_dict.get("device_valid")),
            val_or_neg1(feat_dict.get("location_valid")),
            val_or_neg1(feat_dict.get("device_known")),
            val_or_neg1(feat_dict.get("device_change_indicator")),
            att_hour,
            att_dow,
            rule_cnt,
            risk_enc,
        ]

    @classmethod
    def predict(cls, feat_dict: dict) -> dict:
        if not cls.is_ready():
            return {"anomalyScore": None, "anomalyLabel": None, "modelStatus": "NOT_FOUND"}
        vec = cls.extract_feature_vector(feat_dict)
        X = np.asarray([vec], dtype=np.float64)
        try:
            raw_score = float(cls._model.decision_function(X)[0])
            pred_label = int(cls._model.predict(X)[0])
            if not np.isfinite(raw_score):
                return {"anomalyScore": None, "anomalyLabel": None, "modelStatus": "ERROR"}
            label = "ANOMALOUS" if (pred_label == -1 or raw_score < 0) else "NORMAL"
            return {"anomalyScore": round(raw_score, 4), "anomalyLabel": label, "modelStatus": "LOADED"}
        except Exception as ex:
            logger.error("Anomaly inference failed (%s)", type(ex).__name__)
            return {"anomalyScore": None, "anomalyLabel": None, "modelStatus": "ERROR"}
