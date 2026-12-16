"""CLI entry point for the Qidian & JJWXC discovery catalog sync service."""

from __future__ import annotations

import argparse
import json
import logging
import os
from pathlib import Path
import sys
from typing import Any
from urllib.parse import urlsplit

from .adapters import (
    QidianMobileAdapter,
    RankTrackerJsonAdapter,
    ShuhuangRadarAdapter,
    SourceRegistry,
)
from . import daosearch
from .db import CatalogDatabase
from .jjwxc import JjwxcDetailEnricher, JjwxcRankingAdapter, JjwxcRateLimiter
from .models import (
    EXIT_LOCK_CONFLICT,
    EXIT_OK,
    EXIT_PUBLISH_OR_INCOMPLETE,
    EXIT_USAGE_ERROR,
    PLATFORMS_BY_NAME,
    PlatformConfig,
)
from .service import CatalogSyncService, LockConflictError

BUNDLED_ASSET_RELPATH = Path("android/app/src/main/assets/qidian/catalog.json")


def discover_default_baseline(
    module_file: Path | None = None,
    *,
    platform: str = "qidian",
) -> Path | None:
    """Safely locate a default baseline catalog.json without assuming fixed parent depth.

    JJWXC never uses Qidian's bundled baseline.
    """
    if platform != "qidian":
        return None
    env_val = os.environ.get("QIDIAN_BASELINE_PATH", "").strip()
    if env_val:
        return Path(env_val)
    anchor = (module_file or Path(__file__)).resolve()
    for parent in anchor.parents:
        candidate = parent / BUNDLED_ASSET_RELPATH
        if candidate.is_file():
            return candidate
    return None


def _default_platform() -> str:
    val = os.environ.get("CATALOG_PLATFORM", "qidian").strip().lower()
    return val if val in PLATFORMS_BY_NAME else "qidian"


def resolve_platform_paths(
    platform: str,
    *,
    db_arg: Path | None = None,
    output_arg: Path | None = None,
    lock_arg: Path | None = None,
) -> tuple[Path, Path, Path]:
    """Resolve db, output, and lock paths isolated by platform.

    JJWXC never inherits QIDIAN_* environment variables.
    """
    if platform == "jjwxc":
        db_path = db_arg or Path(
            os.environ.get("CATALOG_DB_PATH")
            or os.environ.get("JJWXC_DB_PATH")
            or "/data/jjwxc/db/catalog.db"
        )
        output_path = output_arg or Path(
            os.environ.get("CATALOG_OUTPUT_PATH")
            or os.environ.get("JJWXC_OUTPUT_PATH")
            or "/data/jjwxc/public/catalog.json"
        )
        lock_env = (
            os.environ.get("CATALOG_LOCK_PATH")
            or os.environ.get("JJWXC_LOCK_PATH")
            or ""
        ).strip()
        lock_path = lock_arg or (Path(lock_env) if lock_env else db_path.with_suffix(".lock"))
        return db_path, output_path, lock_path

    # Qidian (preserves existing Phase 1 defaults & QIDIAN_* env vars)
    db_path = db_arg or Path(
        os.environ.get("CATALOG_DB_PATH")
        or os.environ.get("QIDIAN_DB_PATH")
        or "/data/db/catalog.db"
    )
    output_path = output_arg or Path(
        os.environ.get("CATALOG_OUTPUT_PATH")
        or os.environ.get("QIDIAN_OUTPUT_PATH")
        or "/data/public/catalog.json"
    )
    lock_env = (
        os.environ.get("CATALOG_LOCK_PATH")
        or os.environ.get("QIDIAN_LOCK_PATH")
        or ""
    ).strip()
    lock_path = lock_arg or (Path(lock_env) if lock_env else db_path.with_suffix(".lock"))
    return db_path, output_path, lock_path


def _resolve_source_base(platform: str, source_base_arg: str | None) -> str | None:
    if source_base_arg:
        return source_base_arg
    if platform == "jjwxc":
        return os.environ.get("JJWXC_SOURCE_BASE") or None
    return os.environ.get("QIDIAN_SOURCE_BASE") or None


def _configure_logging(verbose: bool) -> None:
    level = logging.DEBUG if verbose else logging.INFO
    logging.basicConfig(
        level=level,
        format="%(asctime)s %(levelname)s [%(name)s] %(message)s",
        datefmt="%Y-%m-%dT%H:%M:%S%z",
    )


def _validate_https_url(url: str, flag_name: str) -> str:
    parsed = urlsplit(url)
    if parsed.scheme != "https" or not parsed.hostname or parsed.username or parsed.password:
        raise ValueError(f"{flag_name} must be a plain HTTPS URL without credentials")
    return url.rstrip("/")


def _build_sources(
    platform_config: PlatformConfig,
    source: str | None,
    source_base: str | None,
) -> tuple[SourceRegistry, Any | None]:
    if platform_config.platform == "jjwxc":
        resolved_source = source or "jjwxc"
        if resolved_source not in ("jjwxc", "auto"):
            raise ValueError(f"unsupported source {resolved_source!r} for platform jjwxc")
        base = _validate_https_url(source_base or "https://www.jjwxc.net", "--source-base")
        shared_limiter = JjwxcRateLimiter(min_interval_seconds=1.0)
        return (
            SourceRegistry([JjwxcRankingAdapter(base_url=base, rate_limiter=shared_limiter)]),
            JjwxcDetailEnricher(rate_limiter=shared_limiter),
        )

    # Qidian platform
    resolved_source = source or os.environ.get("QIDIAN_SOURCE", "auto")
    if resolved_source == "auto":
        shuhuang_base = _validate_https_url(source_base or "https://shuhuang.lzys.cc", "--source-base")
        return SourceRegistry([QidianMobileAdapter(), ShuhuangRadarAdapter(base_url=shuhuang_base)]), None
    if resolved_source == "shuhuang":
        base = _validate_https_url(source_base or "https://shuhuang.lzys.cc", "--source-base")
        return SourceRegistry([ShuhuangRadarAdapter(base_url=base)]), None
    if resolved_source == "ranktracker":
        base = _validate_https_url(
            source_base or "https://siweimidu.github.io/QiDianRankTracker",
            "--source-base",
        )
        return SourceRegistry([RankTrackerJsonAdapter(base_url=base)]), None
    raise ValueError(f"unsupported source {resolved_source!r} for platform qidian")


def _cmd_run(args: argparse.Namespace) -> int:
    if not 0 <= args.max_age_days <= 365:
        print("--max-age-days must be between 0 and 365", file=sys.stderr)
        return EXIT_USAGE_ERROR

    platform_config = PLATFORMS_BY_NAME[args.platform]
    resolved_source_base = _resolve_source_base(args.platform, args.source_base)
    try:
        registry, detail_enricher = _build_sources(platform_config, args.source, resolved_source_base)
    except ValueError as exc:
        print(str(exc), file=sys.stderr)
        return EXIT_USAGE_ERROR

    db_path, output_path, lock_path = resolve_platform_paths(
        args.platform,
        db_arg=args.db,
        output_arg=args.output,
        lock_arg=args.lock_file,
    )
    if args.baseline is not None:
        baseline_path = args.baseline if str(args.baseline) != "" else None
    else:
        baseline_path = discover_default_baseline(platform=platform_config.platform)

    service = CatalogSyncService(
        db_path=db_path,
        output_path=output_path,
        registry=registry,
        platform_config=platform_config,
        detail_enricher=detail_enricher,
        snapshot_enricher=daosearch.enrich,
        baseline_path=baseline_path,
        lock_path=lock_path,
        max_age_days=args.max_age_days,
        timeout_seconds=args.timeout,
        force_publish=args.force_publish,
    )
    try:
        report = service.run_once()
    except LockConflictError as exc:
        if args.json:
            print(
                json.dumps(
                    {
                        "platform": platform_config.platform,
                        "overallStatus": "lock_conflict",
                        "exitCode": EXIT_LOCK_CONFLICT,
                        "error": str(exc),
                    },
                    ensure_ascii=False,
                    indent=2,
                )
            )
        else:
            print(f"Sync skipped (lock conflict): {exc}", file=sys.stderr)
        return EXIT_LOCK_CONFLICT

    if args.json:
        print(
            json.dumps(
                {
                    "platform": report.platform,
                    "startedAt": report.started_at,
                    "finishedAt": report.finished_at,
                    "overallStatus": report.overall_status,
                    "publishStatus": report.publish_status,
                    "exitCode": report.exit_code,
                    "outputPath": report.output_path,
                    "error": report.error,
                    "boards": [
                        {
                            "slug": r.slug,
                            "status": r.status,
                            "date": r.board_date,
                            "source": r.source_name,
                            "message": r.message,
                        }
                        for r in report.board_results
                    ],
                },
                ensure_ascii=False,
                indent=2,
            )
        )
    else:
        print(
            f"[{report.platform}] Run status: {report.overall_status} "
            f"(publish={report.publish_status}) -> {report.output_path}"
        )
        for r in report.board_results:
            extra = f" ({r.message})" if r.message else ""
            print(
                f"  - {r.slug:24s} status={r.status:19s} date={r.board_date or '-':10s} "
                f"source={r.source_name or '-'}{extra}"
            )
        if report.error:
            print(f"Error: {report.error}", file=sys.stderr)

    return report.exit_code


def _cmd_status(args: argparse.Namespace) -> int:
    db_path, _, _ = resolve_platform_paths(args.platform, db_arg=args.db)
    if not db_path.exists():
        print(f"Database not found: {db_path}", file=sys.stderr)
        return EXIT_PUBLISH_OR_INCOMPLETE
    platform_config = PLATFORMS_BY_NAME[args.platform]
    with CatalogDatabase(db_path, platform_config=platform_config) as db:
        rows = db.get_status_summary()
    if args.json:
        print(json.dumps(rows, ensure_ascii=False, indent=2))
        return EXIT_OK
    print(
        f"{'BOARD':24s} {'DATE':10s} {'ACTIVE':6s} {'QUAR':4s} {'STATUS':19s} {'SOURCE':16s} {'LAST_ERROR'}"
    )
    for r in rows:
        print(
            f"{r['slug']:24s} {(r['board_date'] or '-'):10s} {r['versions']:<6d} "
            f"{r['quarantined_versions']:<4d} {r['last_status']:19s} "
            f"{(r['source_name'] or '-'):16s} {r['last_error']}"
        )
    return EXIT_OK


def _cmd_rollback(args: argparse.Namespace) -> int:
    platform_config = PLATFORMS_BY_NAME[args.platform]
    db_path, output_path, lock_path = resolve_platform_paths(
        args.platform,
        db_arg=args.db,
        output_arg=args.output,
        lock_arg=args.lock_file,
    )
    service = CatalogSyncService(
        db_path=db_path,
        output_path=output_path,
        registry=SourceRegistry([]),
        platform_config=platform_config,
        lock_path=lock_path,
    )
    try:
        report = service.rollback(reason=args.reason)
    except LockConflictError as exc:
        if args.json:
            print(
                json.dumps(
                    {
                        "platform": platform_config.platform,
                        "status": "lock_conflict",
                        "exitCode": EXIT_LOCK_CONFLICT,
                        "error": str(exc),
                    },
                    ensure_ascii=False,
                    indent=2,
                )
            )
        else:
            print(f"Rollback skipped (lock conflict): {exc}", file=sys.stderr)
        return EXIT_LOCK_CONFLICT
    except (FileNotFoundError, RuntimeError, ValueError, OSError) as exc:
        if args.json:
            print(
                json.dumps(
                    {
                        "platform": platform_config.platform,
                        "status": "failed",
                        "exitCode": EXIT_PUBLISH_OR_INCOMPLETE,
                        "error": str(exc),
                    },
                    ensure_ascii=False,
                    indent=2,
                )
            )
        else:
            print(f"Rollback failed: {exc}", file=sys.stderr)
        return EXIT_PUBLISH_OR_INCOMPLETE

    if args.json:
        print(
            json.dumps(
                {
                    "platform": platform_config.platform,
                    "status": "rolled_back",
                    "exitCode": EXIT_OK,
                    "rolledBackAt": report.rolled_back_at,
                    "outputPath": report.output_path,
                    "quarantinedSnapshotIds": list(report.quarantined_snapshot_ids),
                    "restoredBoardDates": report.restored_board_dates,
                },
                ensure_ascii=False,
                indent=2,
            )
        )
    else:
        print(
            f"[{platform_config.platform}] Rolled back {report.output_path} "
            f"(quarantined snapshots: {list(report.quarantined_snapshot_ids)})"
        )
    return EXIT_OK


def build_parser() -> argparse.ArgumentParser:
    default_platform = _default_platform()

    parser = argparse.ArgumentParser(
        prog="sync_catalog.py",
        description="Qidian & JJWXC discovery ranking sync & snapshot publisher.",
    )
    parser.add_argument("-v", "--verbose", action="store_true", help="Enable debug logging")
    sub = parser.add_subparsers(dest="command")

    run_p = sub.add_parser("run", help="Run one sync and publish cycle")
    run_p.add_argument(
        "--platform",
        choices=("qidian", "jjwxc"),
        default=default_platform,
        help="Target platform (default: qidian or CATALOG_PLATFORM)",
    )
    run_p.add_argument("--db", type=Path, default=None, help="SQLite database path (defaults per platform)")
    run_p.add_argument("--output", type=Path, default=None, help="Published catalog.json path (defaults per platform)")
    run_p.add_argument(
        "--baseline",
        type=Path,
        default=None,
        help="Read-only bundled catalog.json used only to bootstrap missing boards (Qidian only by default)",
    )
    run_p.add_argument("--lock-file", type=Path, default=None, help="Exclusive lock file path (defaults per platform)")
    run_p.add_argument(
        "--source",
        choices=("auto", "shuhuang", "ranktracker", "jjwxc"),
        default=None,
        help="Upstream adapter (default: auto for qidian, jjwxc for jjwxc)",
    )
    run_p.add_argument("--source-base", default=None, help="Override HTTPS source base URL")
    run_p.add_argument(
        "--max-age-days",
        type=int,
        default=int(os.environ.get("QIDIAN_MAX_AGE_DAYS", "2")),
        help="Reject new dated boards older than N Beijing calendar days (default: 2)",
    )
    run_p.add_argument("--timeout", type=float, default=20.0, help="HTTP timeout in seconds")
    run_p.add_argument("--force-publish", action="store_true", help="Rewrite catalog.json even if board content is unchanged")
    run_p.add_argument("--json", action="store_true", help="Print machine-readable JSON summary")

    status_p = sub.add_parser("status", help="Show per-board sync status from SQLite")
    status_p.add_argument("--platform", choices=("qidian", "jjwxc"), default=default_platform)
    status_p.add_argument("--db", type=Path, default=None, help="SQLite database path (defaults per platform)")
    status_p.add_argument("--json", action="store_true", help="Print machine-readable JSON")

    rb_p = sub.add_parser("rollback", help="Roll back to previous published version and quarantine bad snapshots")
    rb_p.add_argument("--platform", choices=("qidian", "jjwxc"), default=default_platform)
    rb_p.add_argument("--db", type=Path, default=None, help="SQLite database path (defaults per platform)")
    rb_p.add_argument("--output", type=Path, default=None, help="Published catalog.json path (defaults per platform)")
    rb_p.add_argument("--lock-file", type=Path, default=None, help="Exclusive lock file path (defaults per platform)")
    rb_p.add_argument("--reason", default="manual rollback", help="Reason recorded on quarantined snapshots")
    rb_p.add_argument("--json", action="store_true", help="Print machine-readable JSON")

    cl_p = sub.add_parser("cover-lookup", help="Run lightweight Qidian cover lookup HTTP service")
    cl_p.add_argument("--host", default=os.environ.get("COVER_LOOKUP_HOST", "0.0.0.0"))
    cl_p.add_argument("--port", type=int, default=int(os.environ.get("COVER_LOOKUP_PORT", "18082")))
    cl_p.add_argument("--db", type=Path, default=None, help="Read-only Qidian SQLite DB path for fast local hits")
    cl_p.add_argument("--timeout", type=float, default=8.0, help="Upstream HTTP timeout in seconds")

    return parser


def _cmd_cover_lookup(args: argparse.Namespace) -> int:
    from .cover_lookup import QidianCoverLookupService, create_cover_lookup_server

    db_path = args.db
    if db_path is None:
        env_db = os.environ.get("QIDIAN_DB_PATH")
        if env_db:
            db_path = Path(env_db)
    service = QidianCoverLookupService(db_path=db_path, timeout=args.timeout)
    server = create_cover_lookup_server(args.host, args.port, service)
    logging.getLogger("qidian.cover_lookup").info(
        "cover_lookup_listening host=%s port=%d db=%s",
        args.host,
        args.port,
        db_path,
    )
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
    return EXIT_OK


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    _configure_logging(args.verbose)

    if args.command is None or args.command == "run":
        if args.command is None:
            args = parser.parse_args(["run", *(argv or [])])
        return _cmd_run(args)
    if args.command == "status":
        return _cmd_status(args)
    if args.command == "rollback":
        return _cmd_rollback(args)
    if args.command == "cover-lookup":
        return _cmd_cover_lookup(args)
    parser.print_help()
    return EXIT_USAGE_ERROR
