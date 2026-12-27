FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    HOME=/home/appuser

RUN apt-get update && apt-get install -y --no-install-recommends \
    build-essential \
    libgl1 \
    libglib2.0-0 \
    libgomp1 \
    && rm -rf /var/lib/apt/lists/*

RUN groupadd --gid 1001 appuser \
    && useradd --uid 1001 --gid 1001 --create-home --home-dir /home/appuser appuser

WORKDIR /app

COPY requirements.txt ./
RUN pip install --upgrade pip && pip install -r requirements.txt

RUN mkdir -p /home/appuser/.insightface \
    && chown -R appuser:appuser /home/appuser /app

USER appuser

# Pre-download and verify InsightFace buffalo_sc ONNX models at build time
RUN python -c "from insightface.app import FaceAnalysis; \
    app = FaceAnalysis(name='buffalo_sc', root='/home/appuser/.insightface', providers=['CPUExecutionProvider']); \
    app.prepare(ctx_id=0, det_size=(640, 640)); \
    print('InsightFace buffalo_sc prepared cleanly')" \
    && rm -f /home/appuser/.insightface/models/buffalo_sc.zip \
    && test -s /home/appuser/.insightface/models/buffalo_sc/det_500m.onnx \
    && test -s /home/appuser/.insightface/models/buffalo_sc/w600k_mbf.onnx \
    && chmod -R a+rX /home/appuser/.insightface

COPY --chown=appuser:appuser app ./app
COPY --chown=appuser:appuser models ./models
COPY --chown=appuser:appuser train_model.py ./

EXPOSE 8090

CMD ["sh", "-c", "uvicorn app.main:app --host 0.0.0.0 --port ${PORT:-8090}"]
