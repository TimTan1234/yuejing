"""Strict per-board and full-snapshot validation."""

from __future__ import annotations

import datetime as dt
import json
import re
from typing import Any

from .models import (
    BEIJING_TZ,
    BOARD_SLUGS,
    BOARD_SPECS_BY_SLUG,
    BOOKS_PER_BOARD,
    MAX_SNAPSHOT_BYTES,
    QIDIAN_BOOK_URL_PREFIX,
    YUEWEN_COVER_PREFIX,
    BoardCandidate,
    StoredBoardSnapshot,
    parse_iso_date,
)

BOOK_ID_RE = re.compile(r"^[0-9]+$")


class ValidationError(ValueError):
    """Raised when a board candidate or snapshot fails integrity checks."""


def parse_source_timestamp_utc(
    value: str,
    *,
    field_name: str,
    slug: str,
    strict: bool = True,
) -> dt.datetime | None:
    """Parse an ISO-8601 timestamp and normalize to UTC.

    - Empty string returns None.
    - Naive timestamps (e.g. legacy baseline '2026-10-13T10:40:30') are interpreted as Beijing time.
    - Timezone-aware timestamps are converted to UTC so cross-timezone comparisons are exact.
    - Invalid strings raise ValidationError when strict=True, else return None.
    """
    if not value:
        return None
    if not isinstance(value, str):
        if strict:
            raise ValidationError(f"invalid {field_name} for {slug}: {value!r}")
        return None
    try:
        parsed = dt.datetime.fromisoformat(value)
    except ValueError as exc:
        if strict:
            raise ValidationError(f"invalid {field_name} for {slug}: {value!r}") from exc
        return None
    if parsed.tzinfo is None:
        parsed = parsed.replace(tzinfo=BEIJING_TZ)
    return parsed.astimezone(dt.timezone.utc)


def format_utc_sort_key(value: str, *, slug: str = "") -> str:
    """Convert an ISO timestamp (aware or naive Beijing) into a fixed-width UTC sort key.

    Returns 'YYYY-MM-DDTHH:MM:SSZ' for valid timestamps, or '' when empty/invalid.
    """
    parsed = parse_source_timestamp_utc(value, field_name="source_updated_at", slug=slug, strict=False)
    if parsed is None:
        return ""
    return parsed.replace(microsecond=0).strftime("%Y-%m-%dT%H:%M:%SZ")


def validate_board_candidate(
    candidate: BoardCandidate,
    *,
    today_beijing: dt.date,
    max_age_days: int | None,
    previous_snapshot: StoredBoardSnapshot | None = None,
    check_freshness: bool = True,
) -> None:
    """Validate structure, Qidian IDs, cover whitelist, freshness, and non-regression."""
    spec = BOARD_SPECS_BY_SLUG.get(candidate.slug)
    if spec is None:
        raise ValidationError(f"unknown board slug: {candidate.slug}")
    if candidate.channel != spec.channel:
        raise ValidationError(
            f"channel mismatch for {candidate.slug}: expected {spec.channel}, got {candidate.channel}"
        )
    if not candidate.name or not candidate.name.strip():
        raise ValidationError(f"empty board name for {candidate.slug}")
    if not candidate.metric or not candidate.metric.strip():
        raise ValidationError(f"empty board metric for {candidate.slug}")

    try:
        board_date = parse_iso_date(candidate.board_date)
    except ValueError as exc:
        raise ValidationError(f"invalid board date for {candidate.slug}: {candidate.board_date!r}") from exc

    if board_date > today_beijing:
        raise ValidationError(
            f"future board date for {candidate.slug}: {board_date} > {today_beijing}"
        )

    if check_freshness and max_age_days is not None:
        cutoff = today_beijing - dt.timedelta(days=max_age_days)
        if board_date < cutoff:
            raise ValidationError(
                f"stale board date for {candidate.slug}: {board_date} < {cutoff}"
            )

    # Parse candidate timestamp strictly for new candidates; tolerate legacy baseline quirks only when check_freshness=False
    cand_ts_utc = parse_source_timestamp_utc(
        candidate.source_updated_at,
        field_name="source_updated_at",
        slug=candidate.slug,
        strict=check_freshness,
    )

    if previous_snapshot is not None:
        prev_date = parse_iso_date(previous_snapshot.board_date)
        if board_date < prev_date:
            raise ValidationError(
                f"board date regressed for {candidate.slug}: {board_date} < {prev_date}"
            )
        if board_date == prev_date:
            prev_ts_utc = parse_source_timestamp_utc(
                previous_snapshot.source_updated_at,
                field_name="previous source_updated_at",
                slug=candidate.slug,
                strict=False,
            )
            if prev_ts_utc is not None:
                if cand_ts_utc is None:
                    if not previous_snapshot.is_historical_baseline:
                        raise ValidationError(
                            f"missing source_updated_at for same-day update on {candidate.slug} "
                            f"(previous: {previous_snapshot.source_updated_at})"
                        )
                elif cand_ts_utc < prev_ts_utc:
                    raise ValidationError(
                        f"source_updated_at regressed for {candidate.slug}: "
                        f"{candidate.source_updated_at} < {previous_snapshot.source_updated_at}"
                    )

    if len(candidate.books) != BOOKS_PER_BOARD:
        raise ValidationError(
            f"board {candidate.slug} must have exactly {BOOKS_PER_BOARD} books, got {len(candidate.books)}"
        )

    seen_ids: set[str] = set()
    for expected_rank, book in enumerate(candidate.books, start=1):
        if type(book.rank) is not int or book.rank != expected_rank:
            raise ValidationError(
                f"invalid rank in {candidate.slug}: expected {expected_rank}, got {book.rank!r}"
            )
        if not isinstance(book.book_id, str) or not BOOK_ID_RE.fullmatch(book.book_id):
            raise ValidationError(
                f"invalid Qidian book id in {candidate.slug} rank {expected_rank}: {book.book_id!r}"
            )
        if book.book_id in seen_ids:
            raise ValidationError(
                f"duplicate book id in {candidate.slug}: {book.book_id}"
            )
        seen_ids.add(book.book_id)

        if not isinstance(book.title, str) or not book.title.strip():
            raise ValidationError(
                f"empty title in {candidate.slug} rank {expected_rank}"
            )

        expected_url = f"{QIDIAN_BOOK_URL_PREFIX}{book.book_id}/"
        if book.url != expected_url:
            raise ValidationError(
                f"invalid official URL in {candidate.slug} rank {expected_rank}: {book.url!r}"
            )

        if book.cover and not book.cover.startswith(YUEWEN_COVER_PREFIX):
            raise ValidationError(
                f"cover URL not in Yuewen HTTPS whitelist in {candidate.slug}: {book.cover!r}"
            )


def validate_serialized_snapshot(
    snapshot: dict[str, Any],
    serialized_bytes: bytes,
    existing_snapshot: dict[str, Any] | None = None,
    *,
    allow_regression: bool = False,
) -> None:
    """Validate final catalog.json before atomic replacement."""
    if len(serialized_bytes) > MAX_SNAPSHOT_BYTES:
        raise ValidationError(
            f"snapshot size {len(serialized_bytes)} exceeds {MAX_SNAPSHOT_BYTES} bytes"
        )
    if snapshot.get("version") != 1:
        raise ValidationError(f"unsupported snapshot version: {snapshot.get('version')!r}")

    boards = snapshot.get("boards")
    if not isinstance(boards, list) or len(boards) != len(BOARD_SLUGS):
        raise ValidationError("snapshot must contain all 6 fixed boards")

    actual_slugs = tuple(b.get("slug") for b in boards)
    if actual_slugs != BOARD_SLUGS:
        raise ValidationError(f"unexpected board order or slugs: {actual_slugs}")

    for board in boards:
        parse_iso_date(board["date"])
        books = board.get("books")
        if not isinstance(books, list) or len(books) != BOOKS_PER_BOARD:
            raise ValidationError(f"board {board.get('slug')} does not have {BOOKS_PER_BOARD} books")

    if existing_snapshot is not None and not allow_regression:
        old_boards = existing_snapshot.get("boards")
        if isinstance(old_boards, list):
            old_dates: dict[str, dt.date] = {}
            for ob in old_boards:
                slug = ob.get("slug")
                date_str = ob.get("date")
                if isinstance(slug, str) and isinstance(date_str, str):
                    try:
                        old_dates[slug] = parse_iso_date(date_str)
                    except ValueError:
                        continue
            for board in boards:
                slug = board["slug"]
                new_date = parse_iso_date(board["date"])
                old_date = old_dates.get(slug)
                if old_date is not None and new_date < old_date:
                    raise ValidationError(
                        f"snapshot board date regressed for {slug}: {new_date} < {old_date}"
                    )


def snapshot_payload_hash(snapshot: dict[str, Any]) -> str:
    """Hash stable content of a catalog.json (ignoring updatedAt) to detect no-op publishes."""
    import hashlib

    stable = {
        "version": snapshot.get("version"),
        "boards": snapshot.get("boards"),
    }
    raw = json.dumps(stable, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")
    return hashlib.sha256(raw).hexdigest()
