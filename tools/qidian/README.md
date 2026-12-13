# Qidian ranking snapshot & catalog sync service

This directory contains the Phase 1A server-side catalog sync service (`sync_catalog.py` + `catalog_service/`), deployment configurations (`Dockerfile`, `deploy/`), legacy static-JSON refresher (`refresh_catalog.py`), and the optional cover lookup bridge (`cover_lookup.py`).

Only public or authorized ranking and work metadata are processed; chapter text is never fetched.

## Architecture (Phase 1A)

- **Entry point**: `tools/qidian/sync_catalog.py` (`run`, `status`, `rollback`)
- **Adapters** (`catalog_service/adapters.py`):
  - `ShuhuangRadarAdapter`: parses public Shuhuang Radar Qidian ranking HTML pages (`hotsales`, `yuepiao`, `pubnewbook`, `female-hotsales`, `female-yuepiao`), verifying Qidian platform tab, board title, `全部` category filter, page 1, and extracting Qidian work IDs strictly from `data-save-book="qidian:<id>"`.
  - `RankTrackerJsonAdapter`: compatible with `QiDianRankTracker` JSON feeds with explicit JSON/type validation.
  - `female-newsign` currently has no verified upstream adapter and retains its baseline entries and true historical date (`2026-10-13`) without blocking the other five boards.
- **Persistence** (`catalog_service/db.py`): SQLite (WAL mode) storing `books`, `board_snapshots`, `board_rankings`, `board_sync_state`, and `publish_runs`. Each board is written in its own transaction, deduplicated by `(board_slug, board_date, source_updated_at, content_hash)`, ordered by fixed-width UTC timestamp (`source_updated_at_utc`) for accurate cross-timezone sorting, refreshes `books.last_seen_at` on repeated identical fetches without duplicating history, and supports quarantine-based rollback (`status = 'quarantined'`) without deleting history. Existing databases are upgraded automatically on startup (base tables -> idempotent `ALTER TABLE` + UTC backfill -> index rebuild); no manual migration is required.
- **Validation & Publishing** (`catalog_service/validator.py`, `catalog_service/publisher.py`): per-board strict checks (contiguous ranks 1..20, unique numeric Qidian IDs, official URL, Yuewen HTTPS cover whitelist, Beijing calendar freshness `<= 2` days for new candidates, cross-timezone same-day timestamp non-regression) and atomic `catalog.json` replacement (`<= 2,000,000` bytes) with atomic `.prev` backup.

The bundled `android/app/src/main/assets/qidian/catalog.json` is mounted read-only as a first-run baseline and is never modified by default service runs.

## CLI exit codes (`sync_catalog.py`)

Use `--json` for machine-readable output (`overallStatus`, `publishStatus`, `exitCode`, `boards`).

| Exit code | Meaning |
| --- | --- |
| `0` | Success (`all_succeeded`, `unchanged`, or `partial_failure` where at least one configured upstream succeeded and snapshot is intact/published). |
| `1` | Publish failure, incomplete catalog (missing required board without baseline), or rollback failure. |
| `2` | Invalid CLI arguments or configuration. |
| `3` | `all_sources_failed`: every configured upstream failed (unconfigured boards such as `female-newsign` are excluded); existing `catalog.json` is retained untouched. |
| `4` | `lock_conflict`: another `run` or `rollback` currently holds the exclusive lock file (`QIDIAN_LOCK_PATH`). |

## Local run & verification

```bash
# Install dependencies (Python 3.12+)
pip install -r tools/qidian/requirements.txt

# Run one sync cycle into a local directory
python3 tools/qidian/sync_catalog.py run \
  --db ./local-data/db/catalog.db \
  --output ./local-data/public/catalog.json \
  --baseline android/app/src/main/assets/qidian/catalog.json

# Inspect per-board status, active/quarantined version counts, and errors
python3 tools/qidian/sync_catalog.py status --db ./local-data/db/catalog.db

# Run offline unit & integration tests
python3 -m unittest discover -s tools/qidian/tests -v
```

## Docker Compose + Cron + Caddy deployment

Keep the SQLite database, lock file, and logs outside the public directory served by Caddy:

```bash
# 1. Prepare host directories (UID/GID 10001 matches container user `qidian`)
sudo mkdir -p /srv/qidian/db /srv/qidian/public /srv/qidian/logs /srv/qidian/baseline
sudo chown -R 10001:10001 /srv/qidian/db /srv/qidian/public

# 2. Ensure the read-only baseline is readable by UID 10001 (0644)
sudo cp android/app/src/main/assets/qidian/catalog.json /srv/qidian/baseline/catalog.json
sudo chmod 0644 /srv/qidian/baseline/catalog.json

# 3. Configure environment variables (replace placeholder domain)
cd tools/qidian/deploy
cp .env.example .env
# Edit .env and set:
#   QIDIAN_DOMAIN=books.example.com
#   QIDIAN_BASELINE_HOST_PATH=/srv/qidian/baseline/catalog.json

# 4. Build image and run initial sync (bootstraps DB from read-only baseline)
docker compose build catalog-sync
docker compose run --rm catalog-sync

# 5. Check per-board status
docker compose run --rm catalog-sync status

# 6. Start Caddy HTTPS static server (optional if you already run Caddy on the host)
docker compose --profile caddy up -d caddy

# 7. Install 6-hour Cron schedule (Beijing time)
# Edit path in qidian-catalog.cron.example first, then install:
sudo cp qidian-catalog.cron.example /etc/cron.d/qidian-catalog
sudo chmod 0644 /etc/cron.d/qidian-catalog
```

## Rollback & recovery

```bash
cd tools/qidian/deploy
docker compose run --rm catalog-sync rollback --reason "bad upstream ranking"
```

How rollback works:
1. `rollback` acquires the **same exclusive lock file** (`QIDIAN_LOCK_PATH`) as `run`, preventing concurrent sync/rollback races.
2. In one atomic SQLite transaction, snapshots introduced by the bad publish run are marked `status = 'quarantined'` (history is preserved for auditing, never deleted), `board_sync_state` is pointed back to the previous valid snapshots, and a `publish_runs` record is inserted with `status = 'rollback_pending'`.
3. `catalog.json` is atomically rebuilt from the restored snapshots in SQLite, after which `rollback_pending` is cleared to `rolled_back`. If the process crashes before `catalog.json` is replaced, the next `run` or `rollback` detects `rollback_pending`, finishes publishing the restored `catalog.json` first, and clears the pending state. (If an older database lacks `publish_runs` history, `rollback` reports that manual recovery is required, e.g., restoring `catalog.json.prev`.)
4. Future `run` cycles skip any upstream payload matching a quarantined snapshot (`skipped_quarantined`) until a genuinely newer valid version appears.
5. **Android client behavior**: Android keeps its normal date/version regression guard intact. Clients that have not yet cached the bad version immediately receive the rolled-back snapshot; clients that already cached a bad snapshot with a newer date or `sourceUpdatedAt` retain their cache until the server publishes a genuinely newer valid snapshot (never weakening client anti-regression protection).

## Android build & GitHub Actions configuration

Local build with hosted snapshot URL:

```bash
cd android
./gradlew assembleDebug -PcatalogUrl=https://books.example.com/qidian/catalog.json
```

GitHub Actions (`.github/workflows/android-debug.yml`):
- Set Repository Variable `CATALOG_URL` (Settings -> Secrets and variables -> Actions -> Variables) to `https://<your-domain>/qidian/catalog.json`.
- When `CATALOG_URL` is unset, the workflow builds the offline default APK using the bundled snapshot.

When configured:
- Opening Discovery immediately shows local cache (or bundled snapshot) and asynchronously checks for updates when the cache is at least **6 hours** old.
- Pull-to-refresh bypasses the 6-hour interval, coalesces concurrent requests, and immediately updates the screen on success.
- Android rejects future-dated snapshots (Beijing calendar), invalid board counts/ranks/channels, and date or same-day `sourceUpdatedAt` regressions. Corrupted or future-dated disk caches are automatically discarded so they cannot lock out future updates.
- Boards older than 2 Beijing calendar days are explicitly labeled as historical data (`历史数据`).

## Legacy script (`refresh_catalog.py`)

`tools/qidian/refresh_catalog.py` is preserved for direct `QiDianRankTracker`-compatible JSON refreshes:

```bash
python3 tools/qidian/refresh_catalog.py --source-base https://your-feed.example/ --max-age-days 2 --output /var/www/catalog.json
```

## Automatic bookshelf covers (`cover_lookup.py`)

For wider cover coverage on imported books, run the optional local lookup bridge and route `/qidian/cover-lookup` behind your HTTPS proxy:

```sh
python3 tools/qidian/cover_lookup.py /srv/qidian/public/catalog.json /var/lib/yuejing/qidian-books.json
```

Build Android with `-PcoverLookupUrl=https://your-host.example/qidian/cover-lookup` to enable it.
