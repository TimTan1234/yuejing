FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    TZ=Asia/Shanghai

WORKDIR /app

COPY requirements.txt ./
RUN apt-get update \
    && apt-get install -y --no-install-recommends tzdata \
    && rm -rf /var/lib/apt/lists/* \
    && pip install --no-cache-dir -r requirements.txt \
    && groupadd --system --gid 10001 qidian \
    && useradd --system --uid 10001 --gid qidian --no-create-home qidian

COPY catalog_service ./catalog_service
COPY sync_catalog.py ./sync_catalog.py
RUN chmod -R a+rX /app/catalog_service && chmod 0755 /app/sync_catalog.py

USER qidian

ENTRYPOINT ["python3", "/app/sync_catalog.py"]
CMD ["run"]
