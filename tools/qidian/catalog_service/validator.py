"""Strict per-board and full-snapshot validation (multi-platform aware)."""

from __future__ import annotations

import datetime as dt
import hashlib
import json
import re
from typing import Any

from .models import (
    BEIJING_TZ,
    MAX_SNAPSHOT_BYTES,
    QIDIAN_PLATFORM,
    BoardCandidate,
    PlatformConfig,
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
    """Parse an ISO-8601 timestamp and normalize to UTC."""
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
    """Convert an ISO timestamp (aware or naive Beijing) into a fixed-width UTC sort key."""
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
    previous_observed_at: str | None = None,
    check_freshness: bool = True,
    platform_config: PlatformConfig = QIDIAN_PLATFORM,
) -> None:
    """Validate structure, platform book IDs, cover host whitelist, freshness, and non-regression."""
    spec = platform_config.boards_by_slug.get(candidate.slug)
    if spec is None:
        raise ValidationError(f"unknown board slug for {platform_config.platform}: {candidate.slug}")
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

    if check_freshness and max_age_days is not None and candidate.date_meaning != "fetched_date":
        cutoff = today_beijing - dt.timedelta(days=max_age_days)
        if board_date < cutoff:
            raise ValidationError(
                f"stale board date for {candidate.slug}: {board_date} < {cutoff}"
            )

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
                    # Do not let a timestamp-less (e.g. fetched_date) candidate overwrite a same-day
                    # snapshot that already has a real upstream sourceUpdatedAt.
                    if not previous_snapshot.is_historical_baseline:
                        raise ValidationError(
                            f"cannot overwrite same-day timestamped board {candidate.slug} "
                            f"with candidate missing source_updated_at "
                            f"(previous: {previous_snapshot.source_updated_at})"
                        )
                elif cand_ts_utc < prev_ts_utc:
                    raise ValidationError(
                        f"source_updated_at regressed for {candidate.slug}: "
                        f"{candidate.source_updated_at} < {previous_snapshot.source_updated_at}"
                    )
            else:
                # Previous snapshot has no source_updated_at (e.g. qidian-mobile fetched_date).
                # Use the latest valid observation time (including unchanged refreshes) so an older
                # backup source cannot overwrite a more recently confirmed official observation.
                effective_prev_observed = previous_observed_at or previous_snapshot.fetched_at
                prev_fetch_utc = parse_source_timestamp_utc(
                    effective_prev_observed,
                    field_name="previous observed_at",
                    slug=candidate.slug,
                    strict=False,
                )
                if cand_ts_utc is not None:
                    if not previous_snapshot.is_historical_baseline:
                        if prev_fetch_utc is None or cand_ts_utc < prev_fetch_utc:
                            raise ValidationError(
                                f"backup source_updated_at ({candidate.source_updated_at}) is older than "
                                f"latest valid observation ({effective_prev_observed}) for {candidate.slug}"
                            )
                else:
                    cand_fetch_utc = parse_source_timestamp_utc(
                        candidate.fetched_at, field_name="fetched_at", slug=candidate.slug, strict=False
                    )
                    if cand_fetch_utc is not None and prev_fetch_utc is not None and cand_fetch_utc < prev_fetch_utc:
                        raise ValidationError(
                            f"fetched_at regressed for {candidate.slug}: "
                            f"{candidate.fetched_at} < {effective_prev_observed}"
                        )
                    if (
                        not previous_snapshot.is_historical_baseline
                        and previous_snapshot.source_name != candidate.source_name
                    ):
                        raise ValidationError(
                            f"same-day source switch without source_updated_at for {candidate.slug}: "
                            f"{previous_snapshot.source_name} -> {candidate.source_name}"
                        )

    if len(candidate.books) != spec.expected_books:
        raise ValidationError(
            f"board {candidate.slug} must have exactly {spec.expected_books} books, got {len(candidate.books)}"
        )

    seen_ids: set[str] = set()
    for expected_rank, book in enumerate(candidate.books, start=1):
        if type(book.rank) is not int or book.rank != expected_rank:
            raise ValidationError(
                f"invalid rank in {candidate.slug}: expected {expected_rank}, got {book.rank!r}"
            )
        if not isinstance(book.book_id, str) or not BOOK_ID_RE.fullmatch(book.book_id):
            raise ValidationError(
                f"invalid book id in {candidate.slug} rank {expected_rank}: {book.book_id!r}"
            )
        if book.book_id in seen_ids:
            raise ValidationError(f"duplicate book id in {candidate.slug}: {book.book_id}")
        seen_ids.add(book.book_id)

        if not isinstance(book.title, str) or not book.title.strip():
            raise ValidationError(f"empty title in {candidate.slug} rank {expected_rank}")

        expected_url = platform_config.format_book_url(book.book_id)
        if book.url != expected_url:
            raise ValidationError(
                f"invalid official URL in {candidate.slug} rank {expected_rank}: {book.url!r}"
            )

        if book.cover and not platform_config.is_allowed_cover_url(book.cover):
            raise ValidationError(
                f"cover URL not in allowed HTTPS host whitelist for {platform_config.platform} "
                f"in {candidate.slug}: {book.cover!r}"
            )

        for int_name, int_val in (
            ("wordCount", book.word_count_num),
            ("favoriteCount", book.favorite_count),
            ("nutritionCount", book.nutrition_count),
        ):
            if int_val is not None and (type(int_val) is not int or int_val < 0):
                raise ValidationError(
                    f"invalid {int_name} in {candidate.slug} rank {expected_rank}: {int_val!r}"
                )


def validate_serialized_snapshot(
    snapshot: dict[str, Any],
    serialized_bytes: bytes,
    existing_snapshot: dict[str, Any] | None = None,
    *,
    allow_regression: bool = False,
    platform_config: PlatformConfig = QIDIAN_PLATFORM,
) -> None:
    """Validate final catalog.json before atomic replacement."""
    if len(serialized_bytes) > MAX_SNAPSHOT_BYTES:
        raise ValidationError(
            f"snapshot size {len(serialized_bytes)} exceeds {MAX_SNAPSHOT_BYTES} bytes"
        )
    if snapshot.get("version") != 1:
        raise ValidationError(f"unsupported snapshot version: {snapshot.get('version')!r}")

    snap_platform = snapshot.get("platform") or "qidian"
    if snap_platform != platform_config.platform:
        raise ValidationError(
            f"snapshot platform mismatch: expected {platform_config.platform}, got {snap_platform!r}"
        )

    boards = snapshot.get("boards")
    if not isinstance(boards, list) or not boards:
        raise ValidationError("snapshot must contain a non-empty boards array")

    actual_slugs = [b.get("slug") for b in boards]
    if len(set(actual_slugs)) != len(actual_slugs):
        raise ValidationError(f"duplicate board slugs in snapshot: {actual_slugs}")

    allowed_order = {slug: idx for idx, slug in enumerate(platform_config.slugs)}
    for slug in actual_slugs:
        if slug not in allowed_order:
            raise ValidationError(f"unexpected board slug for {platform_config.platform}: {slug!r}")

    missing_required = [slug for slug in platform_config.required_slugs if slug not in actual_slugs]
    if missing_required:
        raise ValidationError(
            f"snapshot missing required boards for {platform_config.platform}: {', '.join(missing_required)}"
        )

    indices = [allowed_order[slug] for slug in actual_slugs]
    if indices != sorted(indices):
        raise ValidationError(f"boards out of canonical order: {actual_slugs}")

    for board in boards:
        slug = board["slug"]
        spec = platform_config.boards_by_slug[slug]
        parse_iso_date(board["date"])
        books = board.get("books")
        if not isinstance(books, list) or len(books) != spec.expected_books:
            raise ValidationError(f"board {slug} does not have {spec.expected_books} books")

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
    stable = {
        "version": snapshot.get("version"),
        "platform": snapshot.get("platform") or "qidian",
        "boards": snapshot.get("boards"),
    }
    raw = json.dumps(stable, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")
    return hashlib.sha256(raw).hexdigest()
