"""Build and atomically publish v1-compatible catalog.json snapshots."""

from __future__ import annotations

import json
import os
from pathlib import Path
import tempfile
from typing import Any

from .models import BOARD_SLUGS, StoredBoardSnapshot
from .validator import (
    ValidationError,
    snapshot_payload_hash,
    validate_serialized_snapshot,
)


def build_catalog_snapshot(
    snapshots_by_slug: dict[str, StoredBoardSnapshot],
    *,
    published_at: str,
) -> dict[str, Any]:
    """Assemble a v1 catalog.json dict from the latest active snapshot of each board."""
    missing = [slug for slug in BOARD_SLUGS if slug not in snapshots_by_slug]
    if missing:
        raise ValidationError(f"cannot build snapshot; missing boards: {', '.join(missing)}")

    boards_payload: list[dict[str, Any]] = []
    source_names: set[str] = set()
    for slug in BOARD_SLUGS:
        snap = snapshots_by_slug[slug]
        source_names.add(snap.source_name)
        board_dict: dict[str, Any] = {
            "slug": snap.slug,
            "name": snap.name,
            "channel": snap.channel,
            "metric": snap.metric,
            "date": snap.board_date,
            "books": [book.to_catalog_dict() for book in snap.books],
            # Optional metadata safely ignored by older Android clients
            "source": snap.source_name,
            "sourceUrl": snap.source_url,
            "dateMeaning": snap.date_meaning,
        }
        if snap.source_updated_at:
            board_dict["sourceUpdatedAt"] = snap.source_updated_at
        if snap.is_historical_baseline:
            board_dict["isHistorical"] = True
        boards_payload.append(board_dict)

    top_source = next(iter(source_names)) if len(source_names) == 1 else "mixed"
    return {
        "version": 1,
        "updatedAt": published_at,
        "source": top_source,
        "boards": boards_payload,
    }


def load_existing_snapshot(path: Path) -> dict[str, Any] | None:
    if not path.exists():
        return None
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else None
    except (OSError, ValueError):
        return None


def _write_bytes_atomic(target_path: Path, data: bytes, *, prefix: str) -> None:
    """Write bytes atomically via temp file + fsync + chmod + os.replace."""
    target_path.parent.mkdir(parents=True, exist_ok=True)
    tmp_path: str | None = None
    try:
        with tempfile.NamedTemporaryFile(
            mode="wb",
            dir=target_path.parent,
            prefix=prefix,
            suffix=".tmp",
            delete=False,
        ) as f:
            tmp_path = f.name
            f.write(data)
            f.flush()
            os.fsync(f.fileno())
        os.chmod(tmp_path, 0o644)
        os.replace(tmp_path, target_path)
        tmp_path = None
    finally:
        if tmp_path and os.path.exists(tmp_path):
            try:
                os.unlink(tmp_path)
            except OSError:
                pass


def publish_snapshot_atomic(
    output_path: Path,
    snapshot: dict[str, Any],
    *,
    force: bool = False,
    allow_regression: bool = False,
    write_backup: bool = True,
) -> tuple[str, str]:
    """Atomically write catalog.json if changed.

    Returns (status, payload_hash) where status is 'published' or 'unchanged'.
    """
    existing = load_existing_snapshot(output_path)
    new_hash = snapshot_payload_hash(snapshot)

    if not force and existing is not None:
        try:
            existing_hash = snapshot_payload_hash(existing)
            if existing_hash == new_hash:
                return "unchanged", new_hash
        except (KeyError, TypeError, ValueError):
            existing = None

    serialized = (json.dumps(snapshot, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    validate_serialized_snapshot(
        snapshot,
        serialized,
        existing_snapshot=existing,
        allow_regression=allow_regression,
    )

    if write_backup and output_path.exists():
        backup_path = output_path.with_name(output_path.name + ".prev")
        try:
            existing_bytes = output_path.read_bytes()
            _write_bytes_atomic(backup_path, existing_bytes, prefix=".catalog-prev-")
        except OSError:
            pass

    _write_bytes_atomic(output_path, serialized, prefix=".catalog-")
    return "published", new_hash


def rollback_snapshot_from_file_backup(output_path: Path) -> Path:
    """Fallback rollback: restore catalog.json.prev atomically when DB has no prior publish run."""
    backup_path = output_path.with_name(output_path.name + ".prev")
    if not backup_path.exists():
        raise FileNotFoundError(f"backup snapshot not found: {backup_path}")
    raw = backup_path.read_bytes()
    parsed = json.loads(raw.decode("utf-8"))
    validate_serialized_snapshot(parsed, raw, existing_snapshot=None, allow_regression=True)
    _write_bytes_atomic(output_path, raw, prefix=".catalog-rollback-")
    return output_path
