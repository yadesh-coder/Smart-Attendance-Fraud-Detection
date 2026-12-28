# cloud-ml (Stateless FastAPI Face & Anomaly Inference)

Lightweight, database-free inference service for `backend/cloud-api/`.

## Models Required (NOT committed to Git)
- `INSIGHTFACE_HOME/models/buffalo_sc/det_500m.onnx` (`2.41 MB`)
- `INSIGHTFACE_HOME/models/buffalo_sc/w600k_mbf.onnx` (`12.99 MB`)
- `IF_MODEL_PATH` (`isolation_forest_model.joblib`, `1.40 MB`)

> **Licensing Notice:** InsightFace's Python code is MIT-licensed, but its pretrained `buffalo_sc` model weights (`det_500m.onnx`, `w600k_mbf.onnx`) are restricted to **non-commercial research purposes only**. Obtain a commercial license from InsightFace before any commercial deployment.

## Endpoints
- `GET /api/ml/health` — unauthenticated liveness/status probe
- `GET /api/ml/ready` — returns `200 READY` only when SCRFD, ArcFace, and IsolationForest are actually loaded (`503` otherwise)
- `POST /api/ml/face/embedding` — requires `X-Service-Secret`; extracts L2-normalized 512D ArcFace embedding (no raw image/embedding logging)
- `POST /api/ml/predict` — requires `X-Service-Secret`; stateless 10-feature IsolationForest anomaly score

## Limitations
- **No liveness / anti-spoofing model is included.** ArcFace verifies identity similarity only and does not detect printed photos, screens, or replay attacks.
- Single Uvicorn worker with `OMP_NUM_THREADS=1` prevents duplicate model loads in RAM.
