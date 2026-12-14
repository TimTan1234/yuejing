"""SQLite persistence for books metadata, ranking history, quarantine/rollback, and publish logs."""

from __future__ import annotations

import json
from pathlib import Path
import sqlite3
from typing import Any

from .models import (
    QIDIAN_PLATFORM,
    BoardCandidate,
    BookEntry,
    PlatformConfig,
    StoredBoardSnapshot,
)
from .validator import format_utc_sort_key

# Base tables only; indexes that depend on migrated columns are created AFTER _migrate_schema().
SCHEMA_SQL = """
PRAGMA journal_mode = WAL;
PRAGMA foreign_keys = ON;
PRAGMA busy_timeout = 5000;

CREATE TABLE IF NOT EXISTS books (
    book_id TEXT PRIMARY KEY,
    title TEXT NOT NULL,
    author TEXT NOT NULL DEFAULT '',
    category TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL DEFAULT '',
    intro TEXT NOT NULL DEFAULT '',
    cover TEXT NOT NULL DEFAULT '',
    url TEXT NOT NULL,
    word_count TEXT NOT NULL DEFAULT '',
    metrics_json TEXT NOT NULL DEFAULT '{}',
    first_seen_at TEXT NOT NULL,
    last_seen_at TEXT NOT NULL,
    metadata_board_date TEXT NOT NULL DEFAULT '',
    metadata_updated_utc TEXT NOT NULL DEFAULT '',
    detail_json TEXT NOT NULL DEFAULT '{}',
    detail_fetched_at TEXT NOT NULL DEFAULT ''
);

CREATE TABLE IF NOT EXISTS board_snapshots (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    board_slug TEXT NOT NULL,
    board_name TEXT NOT NULL,
    channel TEXT NOT NULL,
    metric TEXT NOT NULL,
    board_date TEXT NOT NULL,
    date_meaning TEXT NOT NULL,
    source_name TEXT NOT NULL,
    source_url TEXT NOT NULL,
    source_updated_at TEXT NOT NULL DEFAULT '',
    source_updated_at_utc TEXT NOT NULL DEFAULT '',
    fetched_at TEXT NOT NULL,
    fetched_at_utc TEXT NOT NULL DEFAULT '',
    content_hash TEXT NOT NULL,
    is_historical_baseline INTEGER NOT NULL DEFAULT 0,
    status TEXT NOT NULL DEFAULT 'active',
    quarantined_at TEXT NOT NULL DEFAULT '',
    quarantine_reason TEXT NOT NULL DEFAULT ''
);

CREATE INDEX IF NOT EXISTS idx_board_snapshots_lookup
    ON board_snapshots (
        board_slug, status, board_date DESC,
        source_updated_at_utc DESC, fetched_at_utc DESC, id DESC
    );

CREATE TABLE IF NOT EXISTS board_rankings (
    snapshot_id INTEGER NOT NULL REFERENCES board_snapshots(id) ON DELETE CASCADE,
    rank INTEGER NOT NULL,
    book_id TEXT NOT NULL REFERENCES books(book_id),
    title TEXT NOT NULL,
    author TEXT NOT NULL DEFAULT '',
    category TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL DEFAULT '',
    intro TEXT NOT NULL DEFAULT '',
    cover TEXT NOT NULL DEFAULT '',
    url TEXT NOT NULL,
    metric_text TEXT NOT NULL DEFAULT '',
    word_count TEXT NOT NULL DEFAULT '',
    metrics_json TEXT NOT NULL DEFAULT '{}',
    detail_json TEXT NOT NULL DEFAULT '{}',
    PRIMARY KEY (snapshot_id, rank)
);

CREATE INDEX IF NOT EXISTS idx_board_rankings_book
    ON board_rankings (book_id, snapshot_id);

CREATE TABLE IF NOT EXISTS board_sync_state (
    board_slug TEXT PRIMARY KEY,
    last_attempt_at TEXT NOT NULL,
    last_success_at TEXT,
    last_status TEXT NOT NULL,
    last_error TEXT NOT NULL DEFAULT '',
    latest_snapshot_id INTEGER REFERENCES board_snapshots(id)
);

CREATE TABLE IF NOT EXISTS publish_runs (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    published_at TEXT NOT NULL,
    snapshot_hash TEXT NOT NULL,
    output_path TEXT NOT NULL,
    status TEXT NOT NULL,
    summary_json TEXT NOT NULL,
    board_snapshot_ids_json TEXT NOT NULL DEFAULT '{}'
);
"""


def _book_from_row(row: sqlite3.Row) -> BookEntry:
    raw_detail = row["detail_json"] if "detail_json" in row.keys() and row["detail_json"] else "{}"
    try:
        detail = json.loads(raw_detail)
        if not isinstance(detail, dict):
            detail = {}
    except ValueError:
        detail = {}
    raw_tags = detail.get("tags")
    tags = tuple(str(t) for t in raw_tags if isinstance(t, str) and t.strip()) if isinstance(raw_tags, list) else ()
    word_count_text = str(row["word_count"] or detail.get("wordCountText") or "")
    return BookEntry(
        rank=int(row["rank"]),
        book_id=str(row["book_id"]),
        title=str(row["title"]),
        author=str(row["author"]),
        category=str(row["category"]),
        status=str(row["status"]),
        intro=str(row["intro"]),
        cover=str(row["cover"]),
        url=str(row["url"]),
        metric_text=str(row["metric_text"]),
        word_count=word_count_text,
        metrics=json.loads(row["metrics_json"]) if row["metrics_json"] else {},
        word_count_num=detail.get("wordCount") if type(detail.get("wordCount")) is int else None,
        favorite_count=detail.get("favoriteCount") if type(detail.get("favoriteCount")) is int else None,
        nutrition_count=detail.get("nutritionCount") if type(detail.get("nutritionCount")) is int else None,
        tags=tags,
        protagonist=str(detail.get("protagonist") or ""),
        viewpoint=str(detail.get("viewpoint") or ""),
        style=str(detail.get("style") or ""),
        last_chapter_updated_at=str(detail.get("lastChapterUpdatedAt") or ""),
    )


class CatalogDatabase:
    """Transactional SQLite store for discovery rankings, book details, and history."""

    def __init__(
        self,
        db_path: Path,
        *,
        platform_config: PlatformConfig = QIDIAN_PLATFORM,
    ) -> None:
        self.db_path = db_path
        self.platform_config = platform_config
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        self.conn = sqlite3.connect(str(self.db_path), timeout=10.0)
        self.conn.row_factory = sqlite3.Row
        self.conn.executescript(SCHEMA_SQL)

    def close(self) -> None:
        self.conn.close()

    def __enter__(self) -> "CatalogDatabase":
        return self

    def __exit__(self, *args: object) -> None:
        self.close()

    def get_book_record(self, book_id: str) -> dict[str, Any] | None:
        """Read cached book metadata and detail payload for a single work ID."""
        row = self.conn.execute("SELECT * FROM books WHERE book_id = ?", (book_id,)).fetchone()
        if row is None:
            return None
        try:
            detail = json.loads(row["detail_json"]) if row["detail_json"] else {}
            if not isinstance(detail, dict):
                detail = {}
        except ValueError:
            detail = {}
        return {
            "book_id": str(row["book_id"]),
            "title": str(row["title"]),
            "author": str(row["author"]),
            "category": str(row["category"]),
            "status": str(row["status"]),
            "intro": str(row["intro"]),
            "cover": str(row["cover"]),
            "url": str(row["url"]),
            "word_count": str(row["word_count"]),
            "detail": detail,
            "detail_fetched_at": str(row["detail_fetched_at"] or ""),
        }

    def save_book_detail(
        self,
        *,
        book_id: str,
        title: str,
        author: str,
        category: str,
        status: str,
        intro: str,
        cover: str,
        url: str,
        word_count: str,
        detail: dict[str, Any],
        fetched_at: str,
    ) -> None:
        """Persist a successfully fetched per-book detail record (e.g. JJWXC novelbasicinfo)."""
        detail_json = json.dumps(detail, ensure_ascii=False, sort_keys=True)
        with self.conn:
            self.conn.execute(
                """
                INSERT INTO books (
                    book_id, title, author, category, status, intro, cover, url,
                    word_count, metrics_json, first_seen_at, last_seen_at,
                    metadata_board_date, metadata_updated_utc, detail_json, detail_fetched_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, '{}', ?, ?, '', '', ?, ?)
                ON CONFLICT(book_id) DO UPDATE SET
                    title = CASE WHEN excluded.title != '' THEN excluded.title ELSE books.title END,
                    author = CASE WHEN excluded.author != '' THEN excluded.author ELSE books.author END,
                    category = CASE WHEN excluded.category != '' THEN excluded.category ELSE books.category END,
                    status = CASE WHEN excluded.status != '' THEN excluded.status ELSE books.status END,
                    intro = CASE WHEN excluded.intro != '' THEN excluded.intro ELSE books.intro END,
                    cover = CASE WHEN excluded.cover != '' THEN excluded.cover ELSE books.cover END,
                    url = CASE WHEN excluded.url != '' THEN excluded.url ELSE books.url END,
                    word_count = CASE WHEN excluded.word_count != '' THEN excluded.word_count ELSE books.word_count END,
                    detail_json = excluded.detail_json,
                    detail_fetched_at = excluded.detail_fetched_at,
                    last_seen_at = CASE
                        WHEN excluded.last_seen_at > books.last_seen_at THEN excluded.last_seen_at
                        ELSE books.last_seen_at
                    END
                """,
                (
                    book_id,
                    title,
                    author,
                    category,
                    status,
                    intro,
                    cover,
                    url,
                    word_count,
                    fetched_at,
                    fetched_at,
                    detail_json,
                    fetched_at,
                ),
            )

    def get_snapshot_by_id(self, snapshot_id: int) -> StoredBoardSnapshot | None:
        row = self.conn.execute(
            "SELECT * FROM board_snapshots WHERE id = ?",
            (snapshot_id,),
        ).fetchone()
        if row is None:
            return None
        return self._hydrate_snapshot(row)

    def get_latest_snapshot(self, board_slug: str) -> StoredBoardSnapshot | None:
        """Return the latest ACTIVE (non-quarantined) snapshot ordered by date, UTC source time, and UTC fetch time."""
        row = self.conn.execute(
            """
            SELECT *
            FROM board_snapshots
            WHERE board_slug = ? AND status = 'active'
            ORDER BY board_date DESC, source_updated_at_utc DESC, fetched_at_utc DESC, id DESC
            LIMIT 1
            """,
            (board_slug,),
        ).fetchone()
        if row is None:
            return None
        return self._hydrate_snapshot(row)

    def get_latest_observed_at(self, board_slug: str, snapshot: StoredBoardSnapshot | None) -> str | None:
        """Return the latest valid observation timestamp for the current active snapshot.

        Reuses board_sync_state.last_success_at (which updates on both 'updated' and 'unchanged',
        and never updates on 'failed'), falling back to snapshot.fetched_at.
        """
        if snapshot is None:
            return None
        row = self.conn.execute(
            """
            SELECT last_success_at, latest_snapshot_id
            FROM board_sync_state
            WHERE board_slug = ?
            """,
            (board_slug,),
        ).fetchone()
        if (
            row is not None
            and row["latest_snapshot_id"] == snapshot.snapshot_id
            and row["last_success_at"]
        ):
            state_ts = str(row["last_success_at"])
            state_utc = format_utc_sort_key(state_ts, slug=board_slug)
            snap_utc = format_utc_sort_key(snapshot.fetched_at, slug=board_slug)
            if state_utc and (not snap_utc or state_utc >= snap_utc):
                return state_ts
        return snapshot.fetched_at

    def get_all_latest_snapshots(self) -> dict[str, StoredBoardSnapshot]:
        result: dict[str, StoredBoardSnapshot] = {}
        for slug in self.platform_config.slugs:
            snap = self.get_latest_snapshot(slug)
            if snap is not None:
                result[slug] = snap
        return result

    def save_board_candidate(
        self,
        candidate: BoardCandidate,
        *,
        attempt_at: str,
        status_on_new: str = "updated",
    ) -> tuple[str, StoredBoardSnapshot | None]:
        """Atomically save a validated board candidate.

        Returns (outcome, stored_snapshot) where outcome is:
          - 'inserted': new active snapshot inserted
          - 'unchanged': identical active snapshot already exists (updates books.last_seen_at)
          - 'quarantined': matches a quarantined snapshot; not re-activated
        """
        content_hash = candidate.content_hash()
        legacy_hash = candidate.legacy_v1_content_hash()
        source_updated_utc = format_utc_sort_key(candidate.source_updated_at, slug=candidate.slug)
        fetched_utc = format_utc_sort_key(candidate.fetched_at, slug=candidate.slug)
        with self.conn:
            # 1. Check quarantine first (matching both current and Phase 1 legacy content hashes).
            quarantined = self.conn.execute(
                """
                SELECT id, quarantine_reason
                FROM board_snapshots
                WHERE board_slug = ?
                  AND board_date = ?
                  AND status = 'quarantined'
                  AND (source_updated_at = ? OR (source_updated_at_utc != '' AND source_updated_at_utc = ?))
                  AND content_hash IN (?, ?)
                ORDER BY id DESC
                LIMIT 1
                """,
                (
                    candidate.slug,
                    candidate.board_date,
                    candidate.source_updated_at,
                    source_updated_utc,
                    content_hash,
                    legacy_hash,
                ),
            ).fetchone()
            if quarantined is not None:
                active = self.get_latest_snapshot(candidate.slug)
                self._upsert_sync_state(
                    board_slug=candidate.slug,
                    attempt_at=attempt_at,
                    success_at=None,
                    status="skipped_quarantined",
                    error=f"candidate matches quarantined snapshot #{quarantined['id']} ({quarantined['quarantine_reason']})",
                    latest_snapshot_id=active.snapshot_id if active else None,
                )
                return "quarantined", active

            # 2. Check consecutive duplicate ONLY against the current latest active snapshot.
            # This deduplicates A -> A while allowing A -> B -> A to record and publish the latest A!
            latest = self.get_latest_snapshot(candidate.slug)
            if latest is not None and latest.board_date == candidate.board_date:
                latest_src_utc = format_utc_sort_key(latest.source_updated_at, slug=latest.slug)
                same_source_time = (
                    latest.source_updated_at == candidate.source_updated_at
                    or (bool(source_updated_utc) and latest_src_utc == source_updated_utc)
                )
                # Also treat Phase 1 legacy hash match as unchanged when no non-wordCountText detail changed.
                has_phase2_details = any(
                    (
                        b.word_count_num is not None
                        or b.favorite_count is not None
                        or b.nutrition_count is not None
                        or bool(b.tags)
                        or bool(b.protagonist)
                        or bool(b.viewpoint)
                        or bool(b.style)
                        or bool(b.last_chapter_updated_at)
                    )
                    for b in candidate.books
                )
                same_content = latest.content_hash == content_hash or (
                    not has_phase2_details and latest.content_hash == legacy_hash
                )
                if same_source_time and same_content:
                    for book in candidate.books:
                        self.conn.execute(
                            """
                            UPDATE books
                            SET last_seen_at = CASE
                                WHEN ? > last_seen_at THEN ?
                                ELSE last_seen_at
                            END
                            WHERE book_id = ?
                            """,
                            (candidate.fetched_at, candidate.fetched_at, book.book_id),
                        )
                    self._upsert_sync_state(
                        board_slug=candidate.slug,
                        attempt_at=attempt_at,
                        success_at=attempt_at,
                        status="unchanged",
                        error="",
                        latest_snapshot_id=latest.snapshot_id,
                    )
                    return "unchanged", latest

            cursor = self.conn.execute(
                """
                INSERT INTO board_snapshots (
                    board_slug, board_name, channel, metric,
                    board_date, date_meaning, source_name, source_url,
                    source_updated_at, source_updated_at_utc, fetched_at, fetched_at_utc,
                    content_hash, is_historical_baseline, status
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'active')
                """,
                (
                    candidate.slug,
                    candidate.name,
                    candidate.channel,
                    candidate.metric,
                    candidate.board_date,
                    candidate.date_meaning,
                    candidate.source_name,
                    candidate.source_url,
                    candidate.source_updated_at,
                    source_updated_utc,
                    candidate.fetched_at,
                    fetched_utc,
                    content_hash,
                    1 if candidate.is_historical_baseline else 0,
                ),
            )
            snapshot_id = int(cursor.lastrowid)

            meta_utc_key = source_updated_utc or fetched_utc
            is_newer_meta = (
                "(excluded.metadata_board_date > books.metadata_board_date "
                "OR (excluded.metadata_board_date = books.metadata_board_date "
                "AND excluded.metadata_updated_utc >= books.metadata_updated_utc))"
            )
            for book in candidate.books:
                metrics_json = json.dumps(book.metrics, ensure_ascii=False, sort_keys=True)
                detail_json = json.dumps(book.detail_dict(), ensure_ascii=False, sort_keys=True)
                self.conn.execute(
                    f"""
                    INSERT INTO books (
                        book_id, title, author, category, status, intro, cover, url,
                        word_count, metrics_json, first_seen_at, last_seen_at,
                        metadata_board_date, metadata_updated_utc, detail_json
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT(book_id) DO UPDATE SET
                        title = CASE
                            WHEN {is_newer_meta} THEN excluded.title
                            ELSE books.title
                        END,
                        author = CASE
                            WHEN {is_newer_meta} AND excluded.author != '' THEN excluded.author
                            ELSE books.author
                        END,
                        category = CASE
                            WHEN {is_newer_meta} AND excluded.category != '' THEN excluded.category
                            ELSE books.category
                        END,
                        status = CASE
                            WHEN {is_newer_meta} AND excluded.status != '' THEN excluded.status
                            ELSE books.status
                        END,
                        intro = CASE
                            WHEN {is_newer_meta} AND excluded.intro != '' THEN excluded.intro
                            ELSE books.intro
                        END,
                        cover = CASE
                            WHEN {is_newer_meta} AND excluded.cover != '' THEN excluded.cover
                            ELSE books.cover
                        END,
                        url = excluded.url,
                        word_count = CASE
                            WHEN {is_newer_meta} AND excluded.word_count != '' THEN excluded.word_count
                            ELSE books.word_count
                        END,
                        metrics_json = CASE
                            WHEN {is_newer_meta} AND excluded.metrics_json != '{{}}' THEN excluded.metrics_json
                            ELSE books.metrics_json
                        END,
                        detail_json = CASE
                            WHEN {is_newer_meta} AND excluded.detail_json != '{{}}' THEN excluded.detail_json
                            ELSE books.detail_json
                        END,
                        metadata_board_date = CASE
                            WHEN {is_newer_meta} THEN excluded.metadata_board_date
                            ELSE books.metadata_board_date
                        END,
                        metadata_updated_utc = CASE
                            WHEN {is_newer_meta} THEN excluded.metadata_updated_utc
                            ELSE books.metadata_updated_utc
                        END,
                        last_seen_at = CASE
                            WHEN excluded.last_seen_at > books.last_seen_at THEN excluded.last_seen_at
                            ELSE books.last_seen_at
                        END
                    """,
                    (
                        book.book_id,
                        book.title,
                        book.author,
                        book.category,
                        book.status,
                        book.intro,
                        book.cover,
                        book.url,
                        book.word_count,
                        metrics_json,
                        candidate.fetched_at,
                        candidate.fetched_at,
                        candidate.board_date,
                        meta_utc_key,
                        detail_json,
                    ),
                )
                self.conn.execute(
                    """
                    INSERT INTO board_rankings (
                        snapshot_id, rank, book_id, title, author, category, status,
                        intro, cover, url, metric_text, word_count, metrics_json, detail_json
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        snapshot_id,
                        book.rank,
                        book.book_id,
                        book.title,
                        book.author,
                        book.category,
                        book.status,
                        book.intro,
                        book.cover,
                        book.url,
                        book.metric_text,
                        book.word_count,
                        metrics_json,
                        detail_json,
                    ),
                )

            self._upsert_sync_state(
                board_slug=candidate.slug,
                attempt_at=attempt_at,
                success_at=attempt_at,
                status=status_on_new,
                error="",
                latest_snapshot_id=snapshot_id,
            )

            row = self.conn.execute(
                "SELECT * FROM board_snapshots WHERE id = ?", (snapshot_id,)
            ).fetchone()
            return "inserted", self._hydrate_snapshot(row)

    def record_board_status(
        self,
        *,
        board_slug: str,
        attempt_at: str,
        status: str,
        error: str = "",
        latest_snapshot_id: int | None = None,
    ) -> None:
        with self.conn:
            existing = self.conn.execute(
                "SELECT last_success_at, latest_snapshot_id FROM board_sync_state WHERE board_slug = ?",
                (board_slug,),
            ).fetchone()
            prev_success = existing["last_success_at"] if existing else None
            prev_snap_id = existing["latest_snapshot_id"] if existing else None
            self._upsert_sync_state(
                board_slug=board_slug,
                attempt_at=attempt_at,
                success_at=prev_success,
                status=status,
                error=error,
                latest_snapshot_id=latest_snapshot_id if latest_snapshot_id is not None else prev_snap_id,
            )

    def record_publish_run(
        self,
        *,
        published_at: str,
        snapshot_hash: str,
        output_path: str,
        status: str,
        summary: dict[str, Any],
        board_snapshot_ids: dict[str, int] | None = None,
    ) -> int:
        with self.conn:
            cur = self.conn.execute(
                """
                INSERT INTO publish_runs (
                    published_at, snapshot_hash, output_path, status, summary_json, board_snapshot_ids_json
                )
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                (
                    published_at,
                    snapshot_hash,
                    output_path,
                    status,
                    json.dumps(summary, ensure_ascii=False, sort_keys=True),
                    json.dumps(board_snapshot_ids or {}, ensure_ascii=False, sort_keys=True),
                ),
            )
            return int(cur.lastrowid)

    def _is_valid_snapshot_id_map(self, ids: Any) -> bool:
        if not isinstance(ids, dict) or not ids:
            return False
        allowed = set(self.platform_config.slugs)
        required = set(self.platform_config.required_slugs)
        keys = set(ids.keys())
        return keys.issubset(allowed) and required.issubset(keys)

    def get_recent_effective_publish_runs(self, limit: int = 10) -> list[dict[str, Any]]:
        """Return recent published/rolled_back runs carrying valid board_snapshot_ids for this platform."""
        rows = self.conn.execute(
            """
            SELECT *
            FROM publish_runs
            WHERE status IN ('published', 'rolled_back')
              AND board_snapshot_ids_json != '{}'
            ORDER BY id DESC
            LIMIT ?
            """,
            (limit,),
        ).fetchall()
        result: list[dict[str, Any]] = []
        for r in rows:
            try:
                ids = json.loads(r["board_snapshot_ids_json"])
            except ValueError:
                continue
            if self._is_valid_snapshot_id_map(ids):
                result.append(
                    {
                        "id": int(r["id"]),
                        "published_at": str(r["published_at"]),
                        "snapshot_hash": str(r["snapshot_hash"]),
                        "status": str(r["status"]),
                        "board_snapshot_ids": {k: int(v) for k, v in ids.items()},
                    }
                )
        return result

    def get_pending_rollback_run(self) -> dict[str, Any] | None:
        """Return the latest unfinished rollback ('rollback_pending'), if any."""
        row = self.conn.execute(
            """
            SELECT *
            FROM publish_runs
            WHERE status = 'rollback_pending'
            ORDER BY id DESC
            LIMIT 1
            """
        ).fetchone()
        if row is None:
            return None
        try:
            ids = json.loads(row["board_snapshot_ids_json"])
        except ValueError:
            return None
        if not self._is_valid_snapshot_id_map(ids):
            return None
        return {
            "id": int(row["id"]),
            "published_at": str(row["published_at"]),
            "output_path": str(row["output_path"]),
            "board_snapshot_ids": {k: int(v) for k, v in ids.items()},
        }

    def begin_rollback_transaction(
        self,
        *,
        snapshot_ids_to_quarantine: list[int],
        restored_snapshot_ids: dict[str, int],
        rolled_back_at: str,
        output_path: str,
        reason: str,
        restored_from_run_id: int,
    ) -> int:
        """Atomically quarantine bad snapshots AND record rollback_pending in one transaction."""
        with self.conn:
            for snap_id in snapshot_ids_to_quarantine:
                self.conn.execute(
                    """
                    UPDATE board_snapshots
                    SET status = 'quarantined',
                        quarantined_at = ?,
                        quarantine_reason = ?
                    WHERE id = ?
                    """,
                    (rolled_back_at, reason, snap_id),
                )
            for slug, restored_id in restored_snapshot_ids.items():
                restored_row = self.conn.execute(
                    "SELECT fetched_at FROM board_snapshots WHERE id = ?",
                    (restored_id,),
                ).fetchone()
                restored_fetched_at = str(restored_row["fetched_at"]) if restored_row else None
                self.conn.execute(
                    """
                    INSERT INTO board_sync_state (
                        board_slug, last_attempt_at, last_success_at, last_status, last_error, latest_snapshot_id
                    ) VALUES (?, ?, ?, 'rolled_back', '', ?)
                    ON CONFLICT(board_slug) DO UPDATE SET
                        last_attempt_at = excluded.last_attempt_at,
                        last_success_at = excluded.last_success_at,
                        last_status = 'rolled_back',
                        last_error = '',
                        latest_snapshot_id = excluded.latest_snapshot_id
                    """,
                    (slug, rolled_back_at, restored_fetched_at, restored_id),
                )
            cur = self.conn.execute(
                """
                INSERT INTO publish_runs (
                    published_at, snapshot_hash, output_path, status, summary_json, board_snapshot_ids_json
                ) VALUES (?, '', ?, 'rollback_pending', ?, ?)
                """,
                (
                    rolled_back_at,
                    output_path,
                    json.dumps(
                        {
                            "reason": reason,
                            "quarantinedSnapshotIds": snapshot_ids_to_quarantine,
                            "restoredFromPublishRunId": restored_from_run_id,
                        },
                        ensure_ascii=False,
                        sort_keys=True,
                    ),
                    json.dumps(restored_snapshot_ids, ensure_ascii=False, sort_keys=True),
                ),
            )
            return int(cur.lastrowid)

    def complete_rollback_run(self, run_id: int, *, snapshot_hash: str, completed_at: str) -> None:
        """Mark a pending rollback as completed once catalog.json is atomically published."""
        with self.conn:
            self.conn.execute(
                """
                UPDATE publish_runs
                SET status = 'rolled_back',
                    snapshot_hash = ?,
                    published_at = ?
                WHERE id = ?
                """,
                (snapshot_hash, completed_at, run_id),
            )

    def get_daily_history(self, board_slug: str, limit: int = 30) -> list[StoredBoardSnapshot]:
        """Return the last active snapshot for each distinct board_date (newest first)."""
        rows = self.conn.execute(
            """
            SELECT s.*
            FROM board_snapshots s
            INNER JOIN (
                SELECT board_date, MAX(id) AS max_id
                FROM board_snapshots
                WHERE board_slug = ? AND status = 'active'
                GROUP BY board_date
            ) latest ON s.id = latest.max_id
            ORDER BY s.board_date DESC
            LIMIT ?
            """,
            (board_slug, limit),
        ).fetchall()
        return [self._hydrate_snapshot(r) for r in rows]

    def get_status_summary(self) -> list[dict[str, Any]]:
        summary: list[dict[str, Any]] = []
        for slug in self.platform_config.slugs:
            snap = self.get_latest_snapshot(slug)
            state = self.conn.execute(
                "SELECT * FROM board_sync_state WHERE board_slug = ?", (slug,)
            ).fetchone()
            count_row = self.conn.execute(
                """
                SELECT
                    SUM(CASE WHEN status = 'active' THEN 1 ELSE 0 END) AS active_cnt,
                    SUM(CASE WHEN status = 'quarantined' THEN 1 ELSE 0 END) AS quarantined_cnt
                FROM board_snapshots
                WHERE board_slug = ?
                """,
                (slug,),
            ).fetchone()
            summary.append(
                {
                    "slug": slug,
                    "board_date": snap.board_date if snap else None,
                    "date_meaning": snap.date_meaning if snap else None,
                    "source_name": snap.source_name if snap else None,
                    "source_updated_at": snap.source_updated_at if snap else None,
                    "fetched_at": snap.fetched_at if snap else None,
                    "is_historical_baseline": snap.is_historical_baseline if snap else None,
                    "versions": int(count_row["active_cnt"] or 0) if count_row else 0,
                    "quarantined_versions": int(count_row["quarantined_cnt"] or 0) if count_row else 0,
                    "last_status": state["last_status"] if state else "never_run",
                    "last_attempt_at": state["last_attempt_at"] if state else None,
                    "last_success_at": state["last_success_at"] if state else None,
                    "last_error": state["last_error"] if state else "",
                }
            )
        return summary

    def _upsert_sync_state(
        self,
        *,
        board_slug: str,
        attempt_at: str,
        success_at: str | None,
        status: str,
        error: str,
        latest_snapshot_id: int | None,
    ) -> None:
        self.conn.execute(
            """
            INSERT INTO board_sync_state (
                board_slug, last_attempt_at, last_success_at, last_status, last_error, latest_snapshot_id
            ) VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT(board_slug) DO UPDATE SET
                last_attempt_at = excluded.last_attempt_at,
                last_success_at = COALESCE(excluded.last_success_at, board_sync_state.last_success_at),
                last_status = excluded.last_status,
                last_error = excluded.last_error,
                latest_snapshot_id = COALESCE(excluded.latest_snapshot_id, board_sync_state.latest_snapshot_id)
            """,
            (board_slug, attempt_at, success_at, status, error, latest_snapshot_id),
        )

    def _hydrate_snapshot(self, row: sqlite3.Row) -> StoredBoardSnapshot:
        ranking_rows = self.conn.execute(
            """
            SELECT *
            FROM board_rankings
            WHERE snapshot_id = ?
            ORDER BY rank ASC
            """,
            (row["id"],),
        ).fetchall()
        books = tuple(_book_from_row(r) for r in ranking_rows)
        return StoredBoardSnapshot(
            snapshot_id=int(row["id"]),
            slug=str(row["board_slug"]),
            name=str(row["board_name"]),
            channel=str(row["channel"]),
            metric=str(row["metric"]),
            board_date=str(row["board_date"]),
            date_meaning=str(row["date_meaning"]),
            source_name=str(row["source_name"]),
            source_url=str(row["source_url"]),
            source_updated_at=str(row["source_updated_at"]),
            fetched_at=str(row["fetched_at"]),
            content_hash=str(row["content_hash"]),
            is_historical_baseline=bool(row["is_historical_baseline"]),
            books=books,
            status=str(row["status"]) if "status" in row.keys() else "active",
        )
