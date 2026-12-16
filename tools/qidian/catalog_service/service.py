"""Main orchestration service: bootstrap, multi-adapter per-board sync, detail enrichment, rollback, and publish."""

from __future__ import annotations

from contextlib import contextmanager
from dataclasses import replace
import datetime as dt
import fcntl
import json
import logging
from pathlib import Path
from typing import Any, Callable, Iterator

import httpx

from .adapters import (
    USER_AGENT,
    SourceFetchError,
    SourceRegistry,
)
from .db import CatalogDatabase
from .models import (
    EXIT_ALL_SOURCES_FAILED,
    EXIT_OK,
    EXIT_PUBLISH_OR_INCOMPLETE,
    QIDIAN_PLATFORM,
    BoardCandidate,
    BoardSyncResult,
    BookEntry,
    PlatformConfig,
    RollbackReport,
    SyncRunReport,
    now_beijing,
)
from .publisher import (
    build_catalog_snapshot,
    publish_snapshot_atomic,
)
from .validator import ValidationError, validate_board_candidate

logger = logging.getLogger("qidian.catalog_service")


class LockConflictError(RuntimeError):
    """Raised when another sync or rollback holds the exclusive lock file."""


@contextmanager
def file_lock(lock_path: Path) -> Iterator[None]:
    """Non-blocking exclusive flock to prevent overlapping run/rollback operations."""
    lock_path.parent.mkdir(parents=True, exist_ok=True)
    with open(lock_path, "a+", encoding="utf-8") as lock_file:
        try:
            fcntl.flock(lock_file.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError as exc:
            raise LockConflictError(
                f"another catalog operation is already running (lock: {lock_path})"
            ) from exc
        try:
            yield
        finally:
            fcntl.flock(lock_file.fileno(), fcntl.LOCK_UN)


def parse_snapshot_file_to_candidates(
    snapshot_path: Path,
    *,
    imported_at: str,
    is_historical_baseline: bool,
    default_source_name: str,
    platform_config: PlatformConfig = QIDIAN_PLATFORM,
) -> dict[str, BoardCandidate]:
    """Parse an existing v1 catalog.json (published or bundled) into per-board candidates.

    Does NOT copy top-level updatedAt into sourceUpdatedAt when a board lacks an upstream timestamp,
    and preserves board-level fetchedAt so restoring an old file never makes an old board look newer.
    """
    data = json.loads(snapshot_path.read_text(encoding="utf-8"))
    if not isinstance(data, dict) or data.get("version") != 1:
        raise ValidationError(f"invalid v1 catalog file: {snapshot_path}")
    file_platform = str(data.get("platform") or "qidian")
    if file_platform != platform_config.platform:
        raise ValidationError(
            f"catalog platform mismatch in {snapshot_path}: expected {platform_config.platform}, got {file_platform}"
        )

    top_source = str(data.get("source") or default_source_name)
    raw_boards = data.get("boards")
    if not isinstance(raw_boards, list):
        raise ValidationError(f"missing boards array in {snapshot_path}")

    result: dict[str, BoardCandidate] = {}
    for raw_board in raw_boards:
        if not isinstance(raw_board, dict):
            continue
        slug = str(raw_board.get("slug") or "")
        spec = platform_config.boards_by_slug.get(slug)
        if spec is None:
            continue
        raw_books = raw_board.get("books")
        if not isinstance(raw_books, list):
            continue

        books: list[BookEntry] = []
        for item in raw_books:
            if not isinstance(item, dict):
                continue
            book_id = str(item.get("id") or "")
            url = str(item.get("url") or (platform_config.format_book_url(book_id) if book_id else ""))
            raw_tags = item.get("tags")
            tags = (
                tuple(str(t) for t in raw_tags if isinstance(t, str) and t.strip())
                if isinstance(raw_tags, list)
                else ()
            )
            books.append(
                BookEntry(
                    rank=item.get("rank"),
                    book_id=book_id,
                    title=str(item.get("title") or ""),
                    author=str(item.get("author") or ""),
                    category=str(item.get("category") or ""),
                    status=str(item.get("status") or ""),
                    intro=str(item.get("intro") or ""),
                    cover=str(item.get("cover") or ""),
                    url=url,
                    metric_text=str(item.get("metricText") or ""),
                    word_count=str(item.get("wordCountText") or ""),
                    word_count_num=item.get("wordCount") if type(item.get("wordCount")) is int else None,
                    favorite_count=item.get("favoriteCount") if type(item.get("favoriteCount")) is int else None,
                    nutrition_count=item.get("nutritionCount") if type(item.get("nutritionCount")) is int else None,
                    tags=tags,
                    protagonist=str(item.get("protagonist") or ""),
                    viewpoint=str(item.get("viewpoint") or ""),
                    style=str(item.get("style") or ""),
                    last_chapter_updated_at=str(item.get("lastChapterUpdatedAt") or ""),
                )
            )

        board_source = str(raw_board.get("source") or top_source)
        board_source_url = str(raw_board.get("sourceUrl") or top_source)
        # Never fabricate sourceUpdatedAt from top-level updatedAt!
        board_updated_at = str(raw_board.get("sourceUpdatedAt") or "")
        board_fetched_at = str(raw_board.get("fetchedAt") or imported_at)
        date_meaning = str(
            raw_board.get("dateMeaning")
            or ("baseline_historical" if is_historical_baseline else "board_period")
        )
        is_hist = bool(raw_board.get("isHistorical", is_historical_baseline))

        result[slug] = BoardCandidate(
            slug=slug,
            name=str(raw_board.get("name") or spec.name),
            channel=str(raw_board.get("channel") or spec.channel),
            metric=str(raw_board.get("metric") or spec.metric),
            board_date=str(raw_board.get("date") or ""),
            date_meaning=date_meaning,
            source_name=board_source,
            source_url=board_source_url,
            source_updated_at=board_updated_at,
            fetched_at=board_fetched_at,
            books=tuple(books),
            is_historical_baseline=is_hist,
        )
    return result


class CatalogSyncService:
    """Executes bootstrap -> fetch -> validate -> enrich -> store -> publish and rollback cycles."""

    def __init__(
        self,
        *,
        db_path: Path,
        output_path: Path,
        registry: SourceRegistry,
        platform_config: PlatformConfig = QIDIAN_PLATFORM,
        detail_enricher: Any | None = None,
        snapshot_enricher: Callable[[dict, Path, int], dict] | None = None,
        baseline_path: Path | None = None,
        lock_path: Path | None = None,
        max_age_days: int = 2,
        timeout_seconds: float = 20.0,
        force_publish: bool = False,
        http_client: httpx.Client | None = None,
        now_fn: Callable[[], dt.datetime] = now_beijing,
    ) -> None:
        self.db_path = db_path
        self.output_path = output_path
        self.registry = registry
        self.platform_config = platform_config
        self.detail_enricher = detail_enricher
        self.snapshot_enricher = snapshot_enricher
        self.baseline_path = baseline_path
        self.lock_path = lock_path or db_path.with_suffix(".lock")
        self.max_age_days = max_age_days
        self.timeout_seconds = timeout_seconds
        self.force_publish = force_publish
        self._external_client = http_client
        self.now_fn = now_fn

    def run_once(self) -> SyncRunReport:
        with file_lock(self.lock_path):
            return self._run_locked()

    def rollback(self, *, reason: str = "manual rollback") -> RollbackReport:
        """Roll back to the previous published version, quarantining bad snapshots in SQLite."""
        with file_lock(self.lock_path):
            return self._rollback_locked(reason=reason)

    def _complete_pending_rollback(
        self,
        db: CatalogDatabase,
        *,
        completed_at: str,
    ) -> dict[str, str] | None:
        """Finish any unfinished rollback_pending before proceeding."""
        pending = db.get_pending_rollback_run()
        if pending is None:
            return None
        target_ids = pending["board_snapshot_ids"]
        restored_map = {slug: db.get_snapshot_by_id(sid) for slug, sid in target_ids.items()}
        if any(v is None for v in restored_map.values()):
            raise RuntimeError(
                "pending rollback references missing snapshots in database; manual recovery required"
            )
        typed_restored = {slug: snap for slug, snap in restored_map.items() if snap is not None}
        snapshot = build_catalog_snapshot(
            typed_restored,
            published_at=completed_at,
            platform_config=self.platform_config,
        )
        _, payload_hash = publish_snapshot_atomic(
            self.output_path,
            snapshot,
            force=True,
            allow_regression=True,
            write_backup=False,
            platform_config=self.platform_config,
        )
        db.complete_rollback_run(
            pending["id"],
            snapshot_hash=payload_hash,
            completed_at=completed_at,
        )
        logger.info(
            "rollback_pending_recovered platform=%s run_id=%s output=%s hash=%s",
            self.platform_config.platform,
            pending["id"],
            self.output_path,
            payload_hash[:12],
        )
        return {slug: snap.board_date for slug, snap in typed_restored.items()}

    def _rollback_locked(self, *, reason: str) -> RollbackReport:
        rolled_back_at = self.now_fn().isoformat()

        if not self.db_path.exists():
            raise RuntimeError(
                f"database not found at {self.db_path}; manual recovery required "
                "(restore catalog.json.prev if available)"
            )

        with CatalogDatabase(self.db_path, platform_config=self.platform_config) as db:
            recovered_dates = self._complete_pending_rollback(db, completed_at=rolled_back_at)
            if recovered_dates is not None:
                return RollbackReport(
                    rolled_back_at=rolled_back_at,
                    output_path=str(self.output_path),
                    quarantined_snapshot_ids=(),
                    restored_board_dates=recovered_dates,
                )

            runs = db.get_recent_effective_publish_runs(limit=10)
            if not runs:
                raise RuntimeError(
                    "missing publish history in database; manual recovery required "
                    "(restore catalog.json.prev if available)"
                )

            current_ids = runs[0]["board_snapshot_ids"]
            target_run = None
            for candidate_run in runs[1:]:
                cand_ids = candidate_run["board_snapshot_ids"]
                if cand_ids == current_ids:
                    continue
                snaps = [db.get_snapshot_by_id(sid) for sid in cand_ids.values()]
                if all(s is not None and s.status == "active" for s in snaps):
                    target_run = candidate_run
                    break

            if target_run is None:
                raise RuntimeError("no previous active publish version available to roll back to")

            target_ids = target_run["board_snapshot_ids"]
            to_quarantine = [
                cur_id
                for slug, cur_id in current_ids.items()
                if target_ids.get(slug) != cur_id
            ]

            pending_run_id = db.begin_rollback_transaction(
                snapshot_ids_to_quarantine=to_quarantine,
                restored_snapshot_ids=target_ids,
                rolled_back_at=rolled_back_at,
                output_path=str(self.output_path),
                reason=reason,
                restored_from_run_id=target_run["id"],
            )

            restored_map = {slug: db.get_snapshot_by_id(sid) for slug, sid in target_ids.items()}
            if any(v is None for v in restored_map.values()):
                raise RuntimeError("restored snapshot missing from database")

            typed_restored = {slug: snap for slug, snap in restored_map.items() if snap is not None}
            snapshot = build_catalog_snapshot(
                typed_restored,
                published_at=rolled_back_at,
                platform_config=self.platform_config,
            )
            _, payload_hash = publish_snapshot_atomic(
                self.output_path,
                snapshot,
                force=True,
                allow_regression=True,
                write_backup=False,
                platform_config=self.platform_config,
            )

            db.complete_rollback_run(
                pending_run_id,
                snapshot_hash=payload_hash,
                completed_at=self.now_fn().isoformat(),
            )
            logger.info(
                "rollback_completed platform=%s output=%s quarantined=%s restored_run=%s",
                self.platform_config.platform,
                self.output_path,
                to_quarantine,
                target_run["id"],
            )
            return RollbackReport(
                rolled_back_at=rolled_back_at,
                output_path=str(self.output_path),
                quarantined_snapshot_ids=tuple(to_quarantine),
                restored_board_dates={slug: snap.board_date for slug, snap in typed_restored.items()},
            )

    def _run_locked(self) -> SyncRunReport:
        started_dt = self.now_fn()
        started_at = started_dt.isoformat()
        today_beijing = started_dt.date()

        with CatalogDatabase(self.db_path, platform_config=self.platform_config) as db:
            # Step 0: Complete any interrupted rollback before syncing/publishing.
            self._complete_pending_rollback(db, completed_at=started_at)

            # Step 1: Bootstrap any missing boards from existing published file first, then optional baseline.
            self._bootstrap_missing_boards(db, today_beijing=today_beijing, imported_at=started_at)

            # Step 2: Fetch & validate each board independently (with per-board adapter priority fallback).
            board_results_by_slug: dict[str, BoardSyncResult] = {}
            validated_candidates: list[BoardCandidate] = []
            attempt_times: dict[str, str] = {}

            client_cm = (
                self._external_client
                if self._external_client is not None
                else httpx.Client(
                    timeout=self.timeout_seconds,
                    follow_redirects=True,
                    headers={"User-Agent": USER_AGENT},
                )
            )
            should_close = self._external_client is None
            try:
                for spec in self.platform_config.boards:
                    attempt_at = self.now_fn().isoformat()
                    attempt_times[spec.slug] = attempt_at
                    candidate, immediate_result = self._fetch_and_validate_single_board(
                        db=db,
                        spec_slug=spec.slug,
                        client=client_cm,
                        today_beijing=today_beijing,
                        attempt_at=attempt_at,
                    )
                    if candidate is not None:
                        validated_candidates.append(candidate)
                    else:
                        assert immediate_result is not None
                        board_results_by_slug[spec.slug] = immediate_result

                # Step 2.5: Enrich validated candidates (e.g. JJWXC per-book detail API) BEFORE saving.
                if self.detail_enricher is not None and validated_candidates:
                    validated_candidates = self.detail_enricher.enrich_candidates(
                        validated_candidates,
                        db=db,
                        client=client_cm,
                    )
            finally:
                if should_close:
                    client_cm.close()

            # Step 2.6: Persist validated (and enriched) candidates per board.
            for candidate in validated_candidates:
                res = self._persist_candidate(
                    db=db,
                    candidate=candidate,
                    attempt_at=attempt_times[candidate.slug],
                )
                board_results_by_slug[candidate.slug] = res

            board_results = [board_results_by_slug[spec.slug] for spec in self.platform_config.boards]

            configured_results = [r for r in board_results if r.status != "retained_no_source"]
            failed_count = sum(1 for r in configured_results if r.status == "failed")
            all_sources_failed = len(configured_results) > 0 and failed_count == len(configured_results)
            partial_failure = 0 < failed_count < len(configured_results)

            # Step 3: Merge latest active snapshots from SQLite and publish atomically.
            latest_map = db.get_all_latest_snapshots()
            missing_required = [
                slug for slug in self.platform_config.required_slugs if slug not in latest_map
            ]
            finished_at = self.now_fn().isoformat()

            if missing_required:
                err_msg = (
                    f"incomplete {self.platform_config.platform} catalog; "
                    f"missing required boards: {', '.join(missing_required)}"
                )
                logger.error("publish_skipped_incomplete: %s", err_msg)
                db.record_publish_run(
                    published_at=finished_at,
                    snapshot_hash="",
                    output_path=str(self.output_path),
                    status="skipped_incomplete",
                    summary={
                        "platform": self.platform_config.platform,
                        "missing": missing_required,
                        "boards": {r.slug: r.status for r in board_results},
                    },
                )
                return SyncRunReport(
                    started_at=started_at,
                    finished_at=finished_at,
                    overall_status="skipped_incomplete",
                    publish_status="skipped_incomplete",
                    exit_code=EXIT_PUBLISH_OR_INCOMPLETE,
                    output_path=str(self.output_path),
                    board_results=tuple(board_results),
                    platform=self.platform_config.platform,
                    error=err_msg,
                )

            try:
                snapshot = build_catalog_snapshot(
                    latest_map,
                    published_at=finished_at,
                    platform_config=self.platform_config,
                )
                if self.snapshot_enricher:
                    try:
                        snapshot = self.snapshot_enricher(snapshot, self.output_path, int(started_dt.timestamp()))
                    except Exception as exc:
                        # Never log provider request headers or block the base catalogue.
                        logger.warning("Snapshot enrichment skipped: %s", type(exc).__name__)
                pub_status, payload_hash = publish_snapshot_atomic(
                    self.output_path,
                    snapshot,
                    force=self.force_publish,
                    platform_config=self.platform_config,
                )
                logger.info(
                    "publish_%s: platform=%s output=%s hash=%s",
                    pub_status,
                    self.platform_config.platform,
                    self.output_path,
                    payload_hash[:12],
                )
                snapshot_ids = {slug: snap.snapshot_id for slug, snap in latest_map.items()}
                db.record_publish_run(
                    published_at=finished_at,
                    snapshot_hash=payload_hash,
                    output_path=str(self.output_path),
                    status=pub_status,
                    summary={
                        "platform": self.platform_config.platform,
                        "boards": {
                            r.slug: {"status": r.status, "date": r.board_date}
                            for r in board_results
                        },
                    },
                    board_snapshot_ids=snapshot_ids if pub_status == "published" else {},
                )

                if all_sources_failed:
                    overall_status = "all_sources_failed"
                    exit_code = EXIT_ALL_SOURCES_FAILED
                elif partial_failure:
                    overall_status = "partial_failure"
                    exit_code = EXIT_OK
                elif pub_status == "unchanged":
                    overall_status = "unchanged"
                    exit_code = EXIT_OK
                else:
                    overall_status = "all_succeeded"
                    exit_code = EXIT_OK

                return SyncRunReport(
                    started_at=started_at,
                    finished_at=finished_at,
                    overall_status=overall_status,
                    publish_status=pub_status,
                    exit_code=exit_code,
                    output_path=str(self.output_path),
                    board_results=tuple(board_results),
                    platform=self.platform_config.platform,
                    error="all configured upstream sources failed; retained existing snapshot" if all_sources_failed else "",
                )
            except (OSError, ValidationError, ValueError) as exc:
                logger.error("publish_failed: %s", exc)
                db.record_publish_run(
                    published_at=finished_at,
                    snapshot_hash="",
                    output_path=str(self.output_path),
                    status="failed",
                    summary={"platform": self.platform_config.platform, "error": str(exc)},
                )
                return SyncRunReport(
                    started_at=started_at,
                    finished_at=finished_at,
                    overall_status="publish_failed",
                    publish_status="failed",
                    exit_code=EXIT_PUBLISH_OR_INCOMPLETE,
                    output_path=str(self.output_path),
                    board_results=tuple(board_results),
                    platform=self.platform_config.platform,
                    error=str(exc),
                )

    def _bootstrap_missing_boards(
        self,
        db: CatalogDatabase,
        *,
        today_beijing: dt.date,
        imported_at: str,
    ) -> None:
        existing_in_db = db.get_all_latest_snapshots()
        if len(existing_in_db) == len(self.platform_config.slugs):
            return

        bootstrap_sources: list[tuple[Path, bool, str]] = []
        if self.output_path.exists():
            bootstrap_sources.append((self.output_path, False, "published-recovery"))
        if self.baseline_path is not None and self.baseline_path.exists():
            bootstrap_sources.append((self.baseline_path, True, "bundled-baseline"))

        for path, is_historical, default_source in bootstrap_sources:
            try:
                candidates = parse_snapshot_file_to_candidates(
                    path,
                    imported_at=imported_at,
                    is_historical_baseline=is_historical,
                    default_source_name=default_source,
                    platform_config=self.platform_config,
                )
            except (OSError, ValidationError, ValueError) as exc:
                logger.warning("bootstrap_source_unreadable path=%s error=%s", path, exc)
                continue

            for slug in self.platform_config.slugs:
                if db.get_latest_snapshot(slug) is not None:
                    continue
                cand = candidates.get(slug)
                if cand is None:
                    continue
                try:
                    validate_board_candidate(
                        cand,
                        today_beijing=today_beijing,
                        max_age_days=None,
                        previous_snapshot=None,
                        check_freshness=False,
                        platform_config=self.platform_config,
                    )
                    db.save_board_candidate(
                        cand,
                        attempt_at=imported_at,
                        status_on_new="baseline_imported",
                    )
                    logger.info(
                        "baseline_imported platform=%s slug=%s date=%s source=%s",
                        self.platform_config.platform,
                        slug,
                        cand.board_date,
                        cand.source_name,
                    )
                except (ValidationError, ValueError) as exc:
                    logger.warning("baseline_invalid slug=%s path=%s error=%s", slug, path, exc)

    def _supplement_missing_book_fields(
        self,
        db: CatalogDatabase,
        candidate: BoardCandidate,
    ) -> BoardCandidate:
        """Supplement blank status/cover from cached books by exact book_id (never changing rankings)."""
        updated_books: list[BookEntry] = []
        changed = False
        for book in candidate.books:
            if book.status and book.cover:
                updated_books.append(book)
                continue
            cached = db.get_book_record(book.book_id)
            if cached is None:
                updated_books.append(book)
                continue
            new_status = book.status or str(cached.get("status") or "")
            cached_cover = str(cached.get("cover") or "")
            new_cover = book.cover or (
                cached_cover if self.platform_config.is_allowed_cover_url(cached_cover) else ""
            )
            if new_status != book.status or new_cover != book.cover:
                changed = True
                updated_books.append(replace(book, status=new_status, cover=new_cover))
            else:
                updated_books.append(book)
        return replace(candidate, books=tuple(updated_books)) if changed else candidate

    def _fetch_and_validate_single_board(
        self,
        *,
        db: CatalogDatabase,
        spec_slug: str,
        client: httpx.Client,
        today_beijing: dt.date,
        attempt_at: str,
    ) -> tuple[BoardCandidate | None, BoardSyncResult | None]:
        spec = self.platform_config.boards_by_slug[spec_slug]
        previous = db.get_latest_snapshot(spec_slug)
        previous_observed_at = db.get_latest_observed_at(spec_slug, previous)
        adapters = self.registry.adapters_for(spec)

        if not adapters:
            db.record_board_status(
                board_slug=spec_slug,
                attempt_at=attempt_at,
                status="retained_no_source",
                error="no upstream adapter configured for this board",
                latest_snapshot_id=previous.snapshot_id if previous else None,
            )
            logger.info(
                "board_retained_no_source platform=%s slug=%s date=%s",
                self.platform_config.platform,
                spec_slug,
                previous.board_date if previous else None,
            )
            return None, BoardSyncResult(
                slug=spec_slug,
                status="retained_no_source",
                board_date=previous.board_date if previous else None,
                source_name=previous.source_name if previous else None,
                message="no upstream source configured; retained existing board",
            )

        errors: list[str] = []
        for adapter in adapters:
            try:
                candidate = adapter.fetch_board(spec, client)
                if self.platform_config.platform == "qidian":
                    candidate = self._supplement_missing_book_fields(db, candidate)
                validate_board_candidate(
                    candidate,
                    today_beijing=today_beijing,
                    max_age_days=self.max_age_days,
                    previous_snapshot=previous,
                    previous_observed_at=previous_observed_at,
                    check_freshness=True,
                    platform_config=self.platform_config,
                )
                if errors:
                    logger.info(
                        "board_fallback_succeeded platform=%s slug=%s winner=%s prior_rejections=%s",
                        self.platform_config.platform,
                        spec_slug,
                        adapter.name,
                        "; ".join(errors),
                    )
                return candidate, None
            except (SourceFetchError, ValidationError) as exc:
                reason = f"{adapter.name}: {exc}"
                errors.append(reason)
                logger.warning(
                    "board_source_rejected platform=%s slug=%s source=%s reason=%s",
                    self.platform_config.platform,
                    spec_slug,
                    adapter.name,
                    exc,
                )

        combined_err = "; ".join(errors)
        db.record_board_status(
            board_slug=spec_slug,
            attempt_at=attempt_at,
            status="failed",
            error=combined_err,
            latest_snapshot_id=previous.snapshot_id if previous else None,
        )
        logger.warning(
            "board_failed_retained_old platform=%s slug=%s retained_date=%s reason=%s",
            self.platform_config.platform,
            spec_slug,
            previous.board_date if previous else None,
            combined_err,
        )
        return None, BoardSyncResult(
            slug=spec_slug,
            status="failed",
            board_date=previous.board_date if previous else None,
            source_name=previous.source_name if previous else None,
            message=combined_err,
        )

    def _persist_candidate(
        self,
        *,
        db: CatalogDatabase,
        candidate: BoardCandidate,
        attempt_at: str,
    ) -> BoardSyncResult:
        save_outcome, stored = db.save_board_candidate(
            candidate,
            attempt_at=attempt_at,
            status_on_new="updated",
        )
        if save_outcome == "quarantined":
            logger.warning(
                "board_skipped_quarantined platform=%s slug=%s retained_date=%s source=%s",
                self.platform_config.platform,
                candidate.slug,
                stored.board_date if stored else None,
                candidate.source_name,
            )
            return BoardSyncResult(
                slug=candidate.slug,
                status="skipped_quarantined",
                board_date=stored.board_date if stored else None,
                source_name=stored.source_name if stored else None,
                message="upstream returned a previously quarantined version; retained rolled-back board",
            )
        status = "updated" if save_outcome == "inserted" else "unchanged"
        logger.info(
            "board_%s platform=%s slug=%s date=%s source=%s updated_at=%s",
            status,
            self.platform_config.platform,
            candidate.slug,
            stored.board_date if stored else None,
            stored.source_name if stored else None,
            stored.source_updated_at if stored else "",
        )
        return BoardSyncResult(
            slug=candidate.slug,
            status=status,
            board_date=stored.board_date if stored else None,
            source_name=stored.source_name if stored else None,
        )
