"""CLI entry point for the Qidian discovery catalog service."""

from __future__ import annotations

import argparse
import json
import logging
import os
from pathlib import Path
import sys
from urllib.parse import urlsplit

from .adapters import RankTrackerJsonAdapter, ShuhuangRadarAdapter, SourceRegistry
from .db import CatalogDatabase
from .models import (
    EXIT_LOCK_CONFLICT,
    EXIT_OK,
    EXIT_PUBLISH_OR_INCOMPLETE,
    EXIT_USAGE_ERROR,
)
from .service import CatalogSyncService, LockConflictError

BUNDLED_ASSET_RELPATH = Path("android/app/src/main/assets/qidian/catalog.json")


def discover_default_baseline(module_file: Path | None = None) -> Path | None:
    """Safely locate a default baseline catalog.json without assuming fixed parent depth.

    Priority:
      1. QIDIAN_BASELINE_PATH environment variable (if set and non-empty).
      2. Walk ancestor directories safely looking for the repository's bundled asset.
      3. Return None if neither exists (e.g. inside a Docker container without env override).
    """
    env_val = os.environ.get("QIDIAN_BASELINE_PATH", "").strip()
    if env_val:
        return Path(env_val)
    anchor = (module_file or Path(__file__)).resolve()
    for parent in anchor.parents:
        candidate = parent / BUNDLED_ASSET_RELPATH
        if candidate.is_file():
            return candidate
    return None


def _default_db_path() -> Path:
    return Path(os.environ.get("QIDIAN_DB_PATH", "/data/db/catalog.db"))


def _default_output_path() -> Path:
    return Path(os.environ.get("QIDIAN_OUTPUT_PATH", "/data/public/catalog.json"))


def _default_lock_path() -> Path | None:
    raw = os.environ.get("QIDIAN_LOCK_PATH", "").strip()
    return Path(raw) if raw else None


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


def _build_registry(source: str, source_base: str | None) -> SourceRegistry:
    if source == "shuhuang":
        base = _validate_https_url(source_base or "https://shuhuang.lzys.cc", "--source-base")
        return SourceRegistry([ShuhuangRadarAdapter(base_url=base)])
    if source == "ranktracker":
        base = _validate_https_url(
            source_base or "https://siweimidu.github.io/QiDianRankTracker",
            "--source-base",
        )
        return SourceRegistry([RankTrackerJsonAdapter(base_url=base)])
    raise ValueError(f"unsupported source: {source}")


def _cmd_run(args: argparse.Namespace) -> int:
    if not 0 <= args.max_age_days <= 365:
        print("--max-age-days must be between 0 and 365", file=sys.stderr)
        return EXIT_USAGE_ERROR

    try:
        registry = _build_registry(args.source, args.source_base)
    except ValueError as exc:
        print(str(exc), file=sys.stderr)
        return EXIT_USAGE_ERROR

    lock_path = args.lock_file or _default_lock_path() or args.db.with_suffix(".lock")
    baseline_path = args.baseline if args.baseline and str(args.baseline) != "" else None

    service = CatalogSyncService(
        db_path=args.db,
        output_path=args.output,
        registry=registry,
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
            f"Run status: {report.overall_status} (publish={report.publish_status}) -> {report.output_path}"
        )
        for r in report.board_results:
            extra = f" ({r.message})" if r.message else ""
            print(
                f"  - {r.slug:16s} status={r.status:19s} date={r.board_date or '-':10s} "
                f"source={r.source_name or '-'}{extra}"
            )
        if report.error:
            print(f"Error: {report.error}", file=sys.stderr)

    return report.exit_code


def _cmd_status(args: argparse.Namespace) -> int:
    if not args.db.exists():
        print(f"Database not found: {args.db}", file=sys.stderr)
        return EXIT_PUBLISH_OR_INCOMPLETE
    with CatalogDatabase(args.db) as db:
        rows = db.get_status_summary()
    if args.json:
        print(json.dumps(rows, ensure_ascii=False, indent=2))
        return EXIT_OK
    print(
        f"{'BOARD':16s} {'DATE':10s} {'ACTIVE':6s} {'QUAR':4s} {'STATUS':19s} {'SOURCE':16s} {'LAST_ERROR'}"
    )
    for r in rows:
        print(
            f"{r['slug']:16s} {(r['board_date'] or '-'):10s} {r['versions']:<6d} "
            f"{r['quarantined_versions']:<4d} {r['last_status']:19s} "
            f"{(r['source_name'] or '-'):16s} {r['last_error']}"
        )
    return EXIT_OK


def _cmd_rollback(args: argparse.Namespace) -> int:
    lock_path = args.lock_file or _default_lock_path() or args.db.with_suffix(".lock")
    service = CatalogSyncService(
        db_path=args.db,
        output_path=args.output,
        registry=SourceRegistry([]),
        lock_path=lock_path,
    )
    try:
        report = service.rollback(reason=args.reason)
    except LockConflictError as exc:
        if args.json:
            print(
                json.dumps(
                    {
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
                    "status": "rolled_back",
                    "exitCode": EXIT_OK,
                    "rolledBackAt": report.rolled_back_at,
                    "outputPath": report.output_path,
                    "quarantinedSnapshotIds": list(report.quarantined_snapshot_ids),
                    "restoredBoardDates": report.restored_board_dates,
                    "usedFileBackupFallback": report.used_file_backup_fallback,
                },
                ensure_ascii=False,
                indent=2,
            )
        )
    else:
        print(
            f"Rolled back {report.output_path} "
            f"(quarantined snapshots: {list(report.quarantined_snapshot_ids)})"
        )
    return EXIT_OK


def build_parser() -> argparse.ArgumentParser:
    default_db = _default_db_path()
    default_output = _default_output_path()
    default_lock = _default_lock_path()
    default_baseline = discover_default_baseline()

    parser = argparse.ArgumentParser(
        prog="sync_catalog.py",
        description="Qidian discovery ranking sync & snapshot publisher (Phase 1A).",
    )
    parser.add_argument("-v", "--verbose", action="store_true", help="Enable debug logging")
    sub = parser.add_subparsers(dest="command")

    run_p = sub.add_parser("run", help="Run one sync and publish cycle")
    run_p.add_argument("--db", type=Path, default=default_db, help="SQLite database path")
    run_p.add_argument("--output", type=Path, default=default_output, help="Published catalog.json path")
    run_p.add_argument(
        "--baseline",
        type=Path,
        default=default_baseline,
        help="Read-only bundled catalog.json used only to bootstrap missing boards",
    )
    run_p.add_argument("--lock-file", type=Path, default=default_lock, help="Exclusive lock file path")
    run_p.add_argument(
        "--source",
        choices=("shuhuang", "ranktracker"),
        default=os.environ.get("QIDIAN_SOURCE", "shuhuang"),
        help="Upstream adapter (default: shuhuang)",
    )
    run_p.add_argument("--source-base", default=os.environ.get("QIDIAN_SOURCE_BASE"), help="Override HTTPS source base URL")
    run_p.add_argument(
        "--max-age-days",
        type=int,
        default=int(os.environ.get("QIDIAN_MAX_AGE_DAYS", "2")),
        help="Reject new boards older than N Beijing calendar days (default: 2)",
    )
    run_p.add_argument("--timeout", type=float, default=20.0, help="HTTP timeout in seconds")
    run_p.add_argument("--force-publish", action="store_true", help="Rewrite catalog.json even if board content is unchanged")
    run_p.add_argument("--json", action="store_true", help="Print machine-readable JSON summary")

    status_p = sub.add_parser("status", help="Show per-board sync status from SQLite")
    status_p.add_argument("--db", type=Path, default=default_db, help="SQLite database path")
    status_p.add_argument("--json", action="store_true", help="Print machine-readable JSON")

    rb_p = sub.add_parser("rollback", help="Roll back to previous published version and quarantine bad snapshots")
    rb_p.add_argument("--db", type=Path, default=default_db, help="SQLite database path")
    rb_p.add_argument("--output", type=Path, default=default_output, help="Published catalog.json path")
    rb_p.add_argument("--lock-file", type=Path, default=default_lock, help="Exclusive lock file path")
    rb_p.add_argument("--reason", default="manual rollback", help="Reason recorded on quarantined snapshots")
    rb_p.add_argument("--json", action="store_true", help="Print machine-readable JSON")

    return parser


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
    parser.print_help()
    return EXIT_USAGE_ERROR
