"""Main orchestration service: bootstrap, per-board sync, rollback, and atomic publish."""

from __future__ import annotations

from contextlib import contextmanager
import datetime as dt
import fcntl
import json
import logging
from pathlib import Path
from typing import Callable, Iterator

import httpx

from .adapters import (
    USER_AGENT,
    SourceFetchError,
    SourceRegistry,
)
from .db import CatalogDatabase
from .models import (
    BOARD_SLUGS,
    BOARD_SPECS,
    BOARD_SPECS_BY_SLUG,
    EXIT_ALL_SOURCES_FAILED,
    EXIT_OK,
    EXIT_PUBLISH_OR_INCOMPLETE,
    QIDIAN_BOOK_URL_PREFIX,
    BoardCandidate,
    BoardSyncResult,
    BookEntry,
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
) -> dict[str, BoardCandidate]:
    """Parse an existing v1 catalog.json (published or bundled) into per-board candidates."""
    data = json.loads(snapshot_path.read_text(encoding="utf-8"))
    if not isinstance(data, dict) or data.get("version") != 1:
        raise ValidationError(f"invalid v1 catalog file: {snapshot_path}")
    top_source = str(data.get("source") or default_source_name)
    top_updated = str(data.get("updatedAt") or "")
    raw_boards = data.get("boards")
    if not isinstance(raw_boards, list):
        raise ValidationError(f"missing boards array in {snapshot_path}")

    result: dict[str, BoardCandidate] = {}
    for raw_board in raw_boards:
        if not isinstance(raw_board, dict):
            continue
        slug = str(raw_board.get("slug") or "")
        spec = BOARD_SPECS_BY_SLUG.get(slug)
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
            url = str(item.get("url") or (f"{QIDIAN_BOOK_URL_PREFIX}{book_id}/" if book_id else ""))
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
                )
            )

        board_source = str(raw_board.get("source") or top_source)
        board_source_url = str(raw_board.get("sourceUrl") or top_source)
        board_updated_at = str(raw_board.get("sourceUpdatedAt") or top_updated)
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
            fetched_at=imported_at,
            books=tuple(books),
            is_historical_baseline=is_hist,
        )
    return result


class CatalogSyncService:
    """Executes bootstrap -> fetch -> validate -> store -> publish and rollback cycles."""

    def __init__(
        self,
        *,
        db_path: Path,
        output_path: Path,
        registry: SourceRegistry,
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
        """Roll back to the previous published version, quarantining the bad snapshots in SQLite."""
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
        snapshot = build_catalog_snapshot(typed_restored, published_at=completed_at)
        _, payload_hash = publish_snapshot_atomic(
            self.output_path,
            snapshot,
            force=True,
            allow_regression=True,
            write_backup=False,
        )
        db.complete_rollback_run(
            pending["id"],
            snapshot_hash=payload_hash,
            completed_at=completed_at,
        )
        logger.info(
            "rollback_pending_recovered run_id=%s output=%s hash=%s",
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

        with CatalogDatabase(self.db_path) as db:
            # 1. If a previous rollback crashed before finishing file write, complete it first.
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
                cur_id for slug, cur_id in current_ids.items() if cur_id != target_ids[slug]
            ]

            # 2. Quarantine bad snapshots AND record rollback_pending in one atomic DB transaction.
            pending_run_id = db.begin_rollback_transaction(
                snapshot_ids_to_quarantine=to_quarantine,
                restored_snapshot_ids=target_ids,
                rolled_back_at=rolled_back_at,
                output_path=str(self.output_path),
                reason=reason,
                restored_from_run_id=target_run["id"],
            )

            restored_map = {
                slug: db.get_snapshot_by_id(sid)
                for slug, sid in target_ids.items()
            }
            if any(v is None for v in restored_map.values()):
                raise RuntimeError("restored snapshot missing from database")

            typed_restored = {slug: snap for slug, snap in restored_map.items() if snap is not None}
            snapshot = build_catalog_snapshot(typed_restored, published_at=rolled_back_at)
            _, payload_hash = publish_snapshot_atomic(
                self.output_path,
                snapshot,
                force=True,
                allow_regression=True,
                write_backup=False,
            )

            # 3. Clear rollback_pending once catalog.json is safely replaced on disk.
            db.complete_rollback_run(
                pending_run_id,
                snapshot_hash=payload_hash,
                completed_at=self.now_fn().isoformat(),
            )
            logger.info(
                "rollback_completed output=%s quarantined=%s restored_run=%s",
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

        with CatalogDatabase(self.db_path) as db:
            # Step 0: Complete any interrupted rollback before syncing/publishing.
            self._complete_pending_rollback(db, completed_at=started_at)

            # Step 1: Bootstrap any missing boards from existing published file first, then bundled baseline.
            self._bootstrap_missing_boards(db, today_beijing=today_beijing, imported_at=started_at)

            # Step 2: Fetch and validate each board independently
            board_results: list[BoardSyncResult] = []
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
                for spec in BOARD_SPECS:
                    res = self._sync_single_board(
                        db=db,
                        spec_slug=spec.slug,
                        client=client_cm,
                        today_beijing=today_beijing,
                    )
                    board_results.append(res)
            finally:
                if should_close:
                    client_cm.close()

            # Compute configured-source failure stats (female-newsign without adapter does NOT count as failure)
            configured_results = [r for r in board_results if r.status != "retained_no_source"]
            failed_count = sum(1 for r in configured_results if r.status == "failed")
            all_sources_failed = len(configured_results) > 0 and failed_count == len(configured_results)
            partial_failure = 0 < failed_count < len(configured_results)

            # Step 3: Merge latest active snapshots from SQLite and publish atomically
            latest_map = db.get_all_latest_snapshots()
            missing = [slug for slug in BOARD_SLUGS if slug not in latest_map]
            finished_at = self.now_fn().isoformat()

            if missing:
                err_msg = f"incomplete catalog; missing boards without baseline: {', '.join(missing)}"
                logger.error("publish_skipped_incomplete: %s", err_msg)
                db.record_publish_run(
                    published_at=finished_at,
                    snapshot_hash="",
                    output_path=str(self.output_path),
                    status="skipped_incomplete",
                    summary={
                        "missing": missing,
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
                    error=err_msg,
                )

            try:
                snapshot = build_catalog_snapshot(latest_map, published_at=finished_at)
                pub_status, payload_hash = publish_snapshot_atomic(
                    self.output_path,
                    snapshot,
                    force=self.force_publish,
                )
                logger.info(
                    "publish_%s: output=%s hash=%s",
                    pub_status,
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
                        "boards": {
                            r.slug: {"status": r.status, "date": r.board_date}
                            for r in board_results
                        }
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
                    error="all configured upstream sources failed; retained existing snapshot" if all_sources_failed else "",
                )
            except (OSError, ValidationError, ValueError) as exc:
                logger.error("publish_failed: %s", exc)
                db.record_publish_run(
                    published_at=finished_at,
                    snapshot_hash="",
                    output_path=str(self.output_path),
                    status="failed",
                    summary={"error": str(exc)},
                )
                return SyncRunReport(
                    started_at=started_at,
                    finished_at=finished_at,
                    overall_status="publish_failed",
                    publish_status="failed",
                    exit_code=EXIT_PUBLISH_OR_INCOMPLETE,
                    output_path=str(self.output_path),
                    board_results=tuple(board_results),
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
        if len(existing_in_db) == len(BOARD_SLUGS):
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
                )
            except (OSError, ValidationError, ValueError) as exc:
                logger.warning("bootstrap_source_unreadable path=%s error=%s", path, exc)
                continue

            for slug in BOARD_SLUGS:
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
                    )
                    db.save_board_candidate(
                        cand,
                        attempt_at=imported_at,
                        status_on_new="baseline_imported",
                    )
                    logger.info(
                        "baseline_imported slug=%s date=%s source=%s",
                        slug,
                        cand.board_date,
                        cand.source_name,
                    )
                except (ValidationError, ValueError) as exc:
                    logger.warning("baseline_invalid slug=%s path=%s error=%s", slug, path, exc)

    def _sync_single_board(
        self,
        *,
        db: CatalogDatabase,
        spec_slug: str,
        client: httpx.Client,
        today_beijing: dt.date,
    ) -> BoardSyncResult:
        spec = BOARD_SPECS_BY_SLUG[spec_slug]
        attempt_at = self.now_fn().isoformat()
        previous = db.get_latest_snapshot(spec_slug)
        adapter = self.registry.adapter_for(spec)

        if adapter is None:
            db.record_board_status(
                board_slug=spec_slug,
                attempt_at=attempt_at,
                status="retained_no_source",
                error="no upstream adapter configured for this board",
                latest_snapshot_id=previous.snapshot_id if previous else None,
            )
            logger.info(
                "board_retained_no_source slug=%s date=%s",
                spec_slug,
                previous.board_date if previous else None,
            )
            return BoardSyncResult(
                slug=spec_slug,
                status="retained_no_source",
                board_date=previous.board_date if previous else None,
                source_name=previous.source_name if previous else None,
                message="no upstream source configured; retained existing board",
            )

        try:
            candidate = adapter.fetch_board(spec, client)
            validate_board_candidate(
                candidate,
                today_beijing=today_beijing,
                max_age_days=self.max_age_days,
                previous_snapshot=previous,
                check_freshness=True,
            )
            save_outcome, stored = db.save_board_candidate(
                candidate,
                attempt_at=attempt_at,
                status_on_new="updated",
            )
            if save_outcome == "quarantined":
                logger.warning(
                    "board_skipped_quarantined slug=%s retained_date=%s source=%s",
                    spec_slug,
                    stored.board_date if stored else None,
                    adapter.name,
                )
                return BoardSyncResult(
                    slug=spec_slug,
                    status="skipped_quarantined",
                    board_date=stored.board_date if stored else None,
                    source_name=stored.source_name if stored else None,
                    message="upstream returned a previously quarantined version; retained rolled-back board",
                )
            status = "updated" if save_outcome == "inserted" else "unchanged"
            logger.info(
                "board_%s slug=%s date=%s source=%s updated_at=%s",
                status,
                spec_slug,
                stored.board_date if stored else None,
                stored.source_name if stored else None,
                stored.source_updated_at if stored else "",
            )
            return BoardSyncResult(
                slug=spec_slug,
                status=status,
                board_date=stored.board_date if stored else None,
                source_name=stored.source_name if stored else None,
            )
        except (SourceFetchError, ValidationError) as exc:
            err_msg = str(exc)
            db.record_board_status(
                board_slug=spec_slug,
                attempt_at=attempt_at,
                status="failed",
                error=err_msg,
                latest_snapshot_id=previous.snapshot_id if previous else None,
            )
            logger.warning(
                "board_failed_retained_old slug=%s source=%s retained_date=%s reason=%s",
                spec_slug,
                adapter.name,
                previous.board_date if previous else None,
                err_msg,
            )
            return BoardSyncResult(
                slug=spec_slug,
                status="failed",
                board_date=previous.board_date if previous else None,
                source_name=previous.source_name if previous else None,
                message=err_msg,
            )
