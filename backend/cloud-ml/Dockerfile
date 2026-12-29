# Lightweight CPU-only stateless ML inference container for cloud-api.
# Model binaries MUST be mounted or copied at build time from an authorized source
# (never fetched unexpectedly at runtime; verify InsightFace commercial licensing first).
FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    OMP_NUM_THREADS=1 \
    OPENBLAS_NUM_THREADS=1 \
    MKL_NUM_THREADS=1 \
    NUMEXPR_NUM_THREADS=1 \
    INSIGHTFACE_HOME=/models/insightface \
    IF_MODEL_PATH=/models/isolation_forest_model.joblib \
    PORT=8090

# Minimal native shared libs required by opencv-python-headless & onnxruntime
RUN apt-get update && apt-get install -y --no-install-recommends \
        libglib2.0-0 libgomp1 \
    && rm -rf /var/lib/apt/lists/*

RUN groupadd --system --gid 10001 mlgroup \
    && useradd --system --uid 10001 --gid mlgroup --no-create-home mluser

WORKDIR /app

# Install requirements, then ensure ONLY headless OpenCV remains (insightface declares
# GUI opencv-python in metadata, which overwrites opencv-python-headless and fails with
# libxcb.so.1 on python:3.11-slim).
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt \
    && OCV_VER="$(python -c 'import importlib.metadata as m; print(m.version("opencv-python-headless"))')" \
    && pip uninstall -y opencv-python opencv-python-headless \
    && pip install --no-cache-dir --no-deps "opencv-python-headless==${OCV_VER}"

COPY app/ ./app/

RUN mkdir -p /models/insightface/models/buffalo_sc && chown -R mluser:mlgroup /app /models

USER mluser

EXPOSE 8090

HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
    CMD python -c "import urllib.request, os; urllib.request.urlopen('http://127.0.0.1:' + os.getenv('PORT','8090') + '/api/ml/health', timeout=3)"

# Single Uvicorn worker to prevent duplicate model loading in RAM.
# app.serve binds dual-stack AF_INET6 (::, IPV6_V6ONLY=0) by default so both IPv4
# (127.0.0.1 healthcheck) and Railway WireGuard private IPv6 work in one listener.
CMD ["python", "-m", "app.serve"]
