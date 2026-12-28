# ============================================================
# MySlate ai-service — Flask K-3 diagnostic & guardrail engine
# Single-stage: all dependencies are pure Python (no native ML
# libraries), so a slim base keeps the image small and boot fast.
# ============================================================
FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1

# Non-root user, matching backend/Dockerfile practice
RUN groupadd --system appgroup && useradd --system --gid appgroup --no-create-home appuser

WORKDIR /app

# Dependency layer first so it is cached until requirements.txt changes
COPY requirements.txt .
RUN pip install -r requirements.txt

COPY . .
# Compile now, so a waking container does not have to
RUN python -m compileall -q . && chown -R appuser:appgroup /app

USER appuser

# Render injects PORT; 8000 is the local default the backend expects
ENV PORT="8000"
EXPOSE 8000

# gunicorn.conf.py binds to $PORT and refuses to start without AI_SERVICE_SECRET
CMD ["gunicorn", "--config", "gunicorn.conf.py", "app:app"]
