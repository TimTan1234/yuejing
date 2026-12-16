# Qidian & JJWXC discovery catalog sync service

This directory contains the server-side catalog sync service (`sync_catalog.py` + `catalog_service/`), deployment configurations (`Dockerfile`, `deploy/`), legacy static-JSON refresher (`refresh_catalog.py`), and the optional cover lookup bridge (`cover_lookup.py`).

Only public or authorized ranking and work metadata are processed; chapter text is never fetched.

## Architecture (Phase 1 + Phase 2)

One lightweight Docker image runs two independent one-shot Cron jobs with separate SQLite databases, lock files, logs, and static output directories:

| Platform | Compose service | Public path | Schedule (Beijing) | Required boards |
| --- | --- | --- | --- | --- |
| Qidian (`qidian`) | `catalog-sync` | `/qidian/catalog.json` | Every 6h (`15 */6 * * *`) | All 6 boards (`hotsales`, `yuepiao`, `pubnewbook`, `female-hotsales`, `female-yuepiao`, `female-newsign`) |
| JJWXC (`jjwxc`) | `jjwxc-sync` | `/jjwxc/catalog.json` | Every 12h staggered (`30 3,15 * * *`) | 2 monthly boards (`romance-month`, `danmei-month`); 4 modern gold boards optional |

- **Qidian adapters** (`catalog_service/adapters.py`):
  - `--source auto` (default): for male `yuepiao` and `hotsales`, tries official `QidianMobileAdapter` (`m.qidian.com/rank/...`, verifying `pageType`, `gender=male`, `pageNum=1`, `catId=-1` 全站, and current Beijing `yearmonth` for `yuepiao`), falling back to `ShuhuangRadarAdapter` on fetch/parse/validation failure, and finally retaining the previous valid board. `pubnewbook`, `female-hotsales`, and `female-yuepiao` use `ShuhuangRadarAdapter`; `female-newsign` retains its historical baseline (`2026-10-13`).
  - Explicit `--source shuhuang` or `--source ranktracker` remain supported.
- **JJWXC adapter & detail enricher** (`catalog_service/jjwxc.py`):
  - Fetches at most 4 distinct ranking pages per run (GB18030 decoded), sharing `orderstr=12&t=0` and `orderstr=16&t=0` across `现代言情` and `现代都市纯爱` sections.
  - Deduplicates `novelid` across all boards and enriches book details serially via `app.jjwxc.net/androidapi/novelbasicinfo` (`>= 1s` interval; ongoing cached 24h, finished cached 7d; stops remaining detail requests on HTTP 403/429; single-book failures gracefully fall back to cached detail or board fields).
- **Persistence** (`catalog_service/db.py`): SQLite (WAL mode) initialized directly with the final Phase 2 schema (Phase 2 deploys with fresh per-platform SQLite databases; no legacy DB migration layer is maintained). Supports per-board history, consecutive `A -> A` deduplication, same-day `A -> B -> A` restoration, quarantine-based rollback, and `board_sync_state.last_success_at` tracking for latest valid observation times.
- **Platform-isolated CLI defaults** (`catalog_service/cli.py`): when running `sync_catalog.py` outside Docker, default DB/output/lock paths are isolated by `--platform` (`qidian`: `/data/db/catalog.db` & `/data/public/catalog.json`; `jjwxc`: `/data/jjwxc/db/catalog.db` & `/data/jjwxc/public/catalog.json`). `jjwxc` ignores `QIDIAN_*` environment variables and supports `JJWXC_DB_PATH` / `JJWXC_OUTPUT_PATH` / `JJWXC_LOCK_PATH` / `JJWXC_SOURCE_BASE` (or shared `CATALOG_*` overrides inside separate containers). Explicit `--db` / `--output` / `--lock-file` flags always take precedence.

## CLI exit codes (`sync_catalog.py`)

Use `--json` for machine-readable output (`platform`, `overallStatus`, `publishStatus`, `exitCode`, `boards`).

| Exit code | Meaning |
| --- | --- |
| `0` | Success (`all_succeeded`, `unchanged`, or `partial_failure` where at least one configured upstream succeeded and snapshot is intact/published). |
| `1` | Publish failure, incomplete catalog (missing required boards), or rollback failure. |
| `2` | Invalid CLI arguments or configuration. |
| `3` | `all_sources_failed`: every configured upstream failed; existing `catalog.json` is retained untouched. |
| `4` | `lock_conflict`: another `run` or `rollback` currently holds this platform's exclusive lock file. |

## Rollout order & upgrade from Phase 1

If you already deployed Phase 1 Qidian with `QIDIAN_SOURCE=shuhuang` in `.env`, follow this order:

1. **Back up existing files & DB**:
   ```bash
   cp -a /srv/qidian/db/catalog.db /srv/qidian/db/catalog.db.bak
   cp -a /srv/qidian/public/catalog.json /srv/qidian/public/catalog.json.bak
   ```
2. **Prepare JJWXC directories** (UID/GID `10001` matches container user `qidian`):
   ```bash
   sudo mkdir -p /srv/jjwxc/db /srv/jjwxc/public /srv/jjwxc/logs
   sudo chown -R 10001:10001 /srv/jjwxc/db /srv/jjwxc/public
   ```
3. **Update `.env`** in `tools/qidian/deploy/`:
   - Add `JJWXC_DATA_DIR=/srv/jjwxc`.
   - Change `QIDIAN_SOURCE=shuhuang` to `QIDIAN_SOURCE=auto` (to enable official Qidian mobile page priority for `yuepiao` & `hotsales`).
4. **Build image & verify in a temporary directory first** before touching live data:
   ```bash
   cd tools/qidian/deploy
   docker compose build catalog-sync
   ```
5. **Run Qidian sync** (`auto`), check `status`, and confirm old APK can still read `/qidian/catalog.json`:
   ```bash
   docker compose run --rm catalog-sync
   docker compose run --rm catalog-sync status
   ```
6. **Run JJWXC sync** (cold start enriches up to ~120 unique books at >= 1s/req, taking ~2–3 minutes; subsequent runs hit SQLite detail cache and finish in seconds):
   ```bash
   docker compose run --rm jjwxc-sync
   docker compose run --rm jjwxc-sync status --platform jjwxc
   ```
7. **Expose `/jjwxc/catalog.json`** via Caddy or your reverse proxy (exposing ONLY `/qidian/catalog.json` and `/jjwxc/catalog.json`, never DB/locks/logs/`.prev`), install the updated Cron entries, then build Android with `JJWXC_CATALOG_URL`.

## Single-platform rollback, fallback, and disabling JJWXC

- **Roll back Qidian only**:
  ```bash
  docker compose run --rm catalog-sync rollback --platform qidian --reason "bad qidian update"
  ```
- **Roll back JJWXC only** (does not touch Qidian):
  ```bash
  docker compose run --rm jjwxc-sync rollback --platform jjwxc --reason "bad jjwxc update"
  ```
  Rollback quarantines the bad snapshots in SQLite and records `rollback_pending` in one atomic transaction before replacing `catalog.json`. If interrupted mid-write, the next `run` or `rollback` completes the file replacement automatically.
  > **Note on Android anti-regression**: Android keeps its date/timestamp regression protection active. Devices that have not yet cached the bad version receive the rolled-back snapshot immediately; devices that already cached a newer bad version retain it until the server publishes a genuinely newer valid snapshot.
- **Switch Qidian back to Shuhuang-only**: set `QIDIAN_SOURCE=shuhuang` in `.env` (no image rebuild required).
- **Disable JJWXC without affecting Qidian**: comment out the `jjwxc-sync` Cron line and omit `JJWXC_CATALOG_URL` in Android builds.

## Android build & GitHub Actions configuration

Local build with both platforms:

```bash
cd android
./gradlew assembleDebug \
  -PcatalogUrl=https://books.example.com/qidian/catalog.json \
  -PjjwxcCatalogUrl=https://books.example.com/jjwxc/catalog.json
```

GitHub Actions (`.github/workflows/android-debug.yml`):
- Repository Variables (`Settings -> Secrets and variables -> Actions -> Variables`):
  - `CATALOG_URL`: `https://<your-domain>/qidian/catalog.json`
  - `JJWXC_CATALOG_URL`: `https://<your-domain>/jjwxc/catalog.json` (optional; omitting it hides the JJWXC switcher in the app)
- Leaving both empty builds the offline Qidian-only APK.

## Local verification commands

```bash
# Python offline tests
python3 -m unittest discover -s tools/qidian/tests -v

# Android unit tests + Debug APK
(cd android && ./gradlew :core:data:testDebugUnitTest :feature:library:testDebugUnitTest :app:assembleDebug)

# Docker Compose syntax check
(cd tools/qidian/deploy && docker compose --profile caddy config --quiet)
```

## Legacy script (`refresh_catalog.py`) & cover bridge (`cover_lookup.py`)

`tools/qidian/refresh_catalog.py` and `tools/qidian/cover_lookup.py` remain unchanged for backward compatibility.

## Optional DaoSearch chapter metadata

The two sync jobs accept `DAOSEARCH_KEY` at runtime. Without it the original v1 feed stays unchanged. See the [integration plan and rollout checks](../../docs/28-daosearch-integration.md) before enabling it. Keep credentials outside the checkout.

The optional private `insights` profile adds search, book profiles, review aggregates and similar works. It also requires a separate `YUEJING_DISCOVERY_TOKEN`. See section 7 of the [deployment guide](../../docs/28-daosearch-integration.md) for the reverse proxy and Android session setup.
