"""SQLite persistence for books metadata, ranking history, quarantine/rollback, and publish logs."""

from __future__ import annotations

import json
from pathlib import Path
import sqlite3
from typing import Any

from .models import (
    BOARD_SLUGS,
    BoardCandidate,
    BookEntry,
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
    metadata_updated_utc TEXT NOT NULL DEFAULT ''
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
    content_hash TEXT NOT NULL,
    is_historical_baseline INTEGER NOT NULL DEFAULT 0,
    status TEXT NOT NULL DEFAULT 'active',
    quarantined_at TEXT NOT NULL DEFAULT '',
    quarantine_reason TEXT NOT NULL DEFAULT '',
    UNIQUE(board_slug, board_date, source_updated_at, content_hash)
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

EXPECTED_LOOKUP_INDEX_COLS = [
    "board_slug",
    "status",
    "board_date",
    "source_updated_at_utc",
    "id",
]


class CatalogDatabase:
    """Transactional SQLite store for Qidian discovery rankings and history."""

    def __init__(self, db_path: Path) -> None:
        self.db_path = db_path
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        self.conn = sqlite3.connect(str(self.db_path), timeout=10.0)
        self.conn.row_factory = sqlite3.Row
        self.conn.executescript(SCHEMA_SQL)
        self._migrate_schema()

    def _migrate_schema(self) -> None:
        """Idempotently add missing columns, backfill UTC keys, and update lookup index."""
        with self.conn:
            # 1. Ensure all migrated columns exist before creating dependent indexes.
            self._ensure_column("books", "metadata_board_date", "TEXT NOT NULL DEFAULT ''")
            self._ensure_column("books", "metadata_updated_utc", "TEXT NOT NULL DEFAULT ''")
            self._ensure_column("board_snapshots", "source_updated_at_utc", "TEXT NOT NULL DEFAULT ''")
            self._ensure_column("board_snapshots", "status", "TEXT NOT NULL DEFAULT 'active'")
            self._ensure_column("board_snapshots", "quarantined_at", "TEXT NOT NULL DEFAULT ''")
            self._ensure_column("board_snapshots", "quarantine_reason", "TEXT NOT NULL DEFAULT ''")
            self._ensure_column("publish_runs", "board_snapshot_ids_json", "TEXT NOT NULL DEFAULT '{}'")

            # 2. Backfill UTC sort key for existing snapshots that have source_updated_at.
            rows_to_backfill = self.conn.execute(
                """
                SELECT id, board_slug, source_updated_at
                FROM board_snapshots
                WHERE source_updated_at != '' AND source_updated_at_utc = ''
                """
            ).fetchall()
            for r in rows_to_backfill:
                utc_key = format_utc_sort_key(str(r["source_updated_at"]), slug=str(r["board_slug"]))
                if utc_key:
                    self.conn.execute(
                        "UPDATE board_snapshots SET source_updated_at_utc = ? WHERE id = ?",
                        (utc_key, int(r["id"])),
                    )

            # 3. Rebuild idx_board_snapshots_lookup if missing or using an outdated column list.
            existing_cols = [
                row["name"]
                for row in self.conn.execute("PRAGMA index_info(idx_board_snapshots_lookup)").fetchall()
            ]
            if existing_cols != EXPECTED_LOOKUP_INDEX_COLS:
                self.conn.execute("DROP INDEX IF EXISTS idx_board_snapshots_lookup")
                self.conn.execute(
                    """
                    CREATE INDEX idx_board_snapshots_lookup
                        ON board_snapshots (board_slug, status, board_date DESC, source_updated_at_utc DESC, id DESC)
                    """
                )

    def _ensure_column(self, table: str, column: str, ddl_type: str) -> None:
        cols = {
            row["name"]
            for row in self.conn.execute(f"PRAGMA table_info({table})").fetchall()
        }
        if column not in cols:
            self.conn.execute(f"ALTER TABLE {table} ADD COLUMN {column} {ddl_type}")

    def close(self) -> None:
        self.conn.close()

    def __enter__(self) -> "CatalogDatabase":
        return self

    def __exit__(self, *args: object) -> None:
        self.close()

    def get_snapshot_by_id(self, snapshot_id: int) -> StoredBoardSnapshot | None:
        row = self.conn.execute(
            "SELECT * FROM board_snapshots WHERE id = ?",
            (snapshot_id,),
        ).fetchone()
        if row is None:
            return None
        return self._hydrate_snapshot(row)

    def get_latest_snapshot(self, board_slug: str) -> StoredBoardSnapshot | None:
        """Return the latest ACTIVE (non-quarantined) snapshot ordered by date and UTC time."""
        row = self.conn.execute(
            """
            SELECT *
            FROM board_snapshots
            WHERE board_slug = ? AND status = 'active'
            ORDER BY board_date DESC, source_updated_at_utc DESC, id DESC
            LIMIT 1
            """,
            (board_slug,),
        ).fetchone()
        if row is None:
            return None
        return self._hydrate_snapshot(row)

    def get_all_latest_snapshots(self) -> dict[str, StoredBoardSnapshot]:
        result: dict[str, StoredBoardSnapshot] = {}
        for slug in BOARD_SLUGS:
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
        source_updated_utc = format_utc_sort_key(candidate.source_updated_at, slug=candidate.slug)
        with self.conn:
            existing = self.conn.execute(
                """
                SELECT *
                FROM board_snapshots
                WHERE board_slug = ?
                  AND board_date = ?
                  AND (source_updated_at = ? OR (source_updated_at_utc != '' AND source_updated_at_utc = ?))
                  AND content_hash = ?
                LIMIT 1
                """,
                (
                    candidate.slug,
                    candidate.board_date,
                    candidate.source_updated_at,
                    source_updated_utc,
                    content_hash,
                ),
            ).fetchone()

            if existing is not None:
                if existing["status"] == "quarantined":
                    active = self.get_latest_snapshot(candidate.slug)
                    self._upsert_sync_state(
                        board_slug=candidate.slug,
                        attempt_at=attempt_at,
                        success_at=None,
                        status="skipped_quarantined",
                        error=f"candidate matches quarantined snapshot #{existing['id']} ({existing['quarantine_reason']})",
                        latest_snapshot_id=active.snapshot_id if active else None,
                    )
                    return "quarantined", active

                snapshot_id = int(existing["id"])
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
                    latest_snapshot_id=snapshot_id,
                )
                return "unchanged", self._hydrate_snapshot(existing)

            cursor = self.conn.execute(
                """
                INSERT INTO board_snapshots (
                    board_slug, board_name, channel, metric,
                    board_date, date_meaning, source_name, source_url,
                    source_updated_at, source_updated_at_utc, fetched_at, content_hash,
                    is_historical_baseline, status
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'active')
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
                    content_hash,
                    1 if candidate.is_historical_baseline else 0,
                ),
            )
            snapshot_id = int(cursor.lastrowid)

            # Metadata freshness condition: newer board_date, or same board_date with newer/equal UTC timestamp.
            is_newer_meta = (
                "(excluded.metadata_board_date > books.metadata_board_date "
                "OR (excluded.metadata_board_date = books.metadata_board_date "
                "AND excluded.metadata_updated_utc >= books.metadata_updated_utc))"
            )
            for book in candidate.books:
                metrics_json = json.dumps(book.metrics, ensure_ascii=False, sort_keys=True)
                self.conn.execute(
                    f"""
                    INSERT INTO books (
                        book_id, title, author, category, status, intro, cover, url,
                        word_count, metrics_json, first_seen_at, last_seen_at,
                        metadata_board_date, metadata_updated_utc
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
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
                        source_updated_utc,
                    ),
                )
                self.conn.execute(
                    """
                    INSERT INTO board_rankings (
                        snapshot_id, rank, book_id, title, author, category, status,
                        intro, cover, url, metric_text, word_count, metrics_json
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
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

    def get_recent_effective_publish_runs(self, limit: int = 10) -> list[dict[str, Any]]:
        """Return recent published/rolled_back runs that carry full board_snapshot_ids."""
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
            if isinstance(ids, dict) and all(slug in ids for slug in BOARD_SLUGS):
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
        if not isinstance(ids, dict) or not all(slug in ids for slug in BOARD_SLUGS):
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
                self._upsert_sync_state(
                    board_slug=slug,
                    attempt_at=rolled_back_at,
                    success_at=None,
                    status="rolled_back",
                    error="",
                    latest_snapshot_id=restored_id,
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
        for slug in BOARD_SLUGS:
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
                    "source_name": snap.source_name if snap else None,
                    "source_updated_at": snap.source_updated_at if snap else None,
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
        books = tuple(
            BookEntry(
                rank=int(r["rank"]),
                book_id=str(r["book_id"]),
                title=str(r["title"]),
                author=str(r["author"]),
                category=str(r["category"]),
                status=str(r["status"]),
                intro=str(r["intro"]),
                cover=str(r["cover"]),
                url=str(r["url"]),
                metric_text=str(r["metric_text"]),
                word_count=str(r["word_count"]),
                metrics=json.loads(r["metrics_json"]) if r["metrics_json"] else {},
            )
            for r in ranking_rows
        )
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
