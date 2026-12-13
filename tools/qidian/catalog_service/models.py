"""Core domain models and fixed v1 board specifications."""

from __future__ import annotations

from dataclasses import dataclass, field
import datetime as dt
import hashlib
import json
from typing import Any
from zoneinfo import ZoneInfo

BEIJING_TZ = ZoneInfo("Asia/Shanghai")
MAX_SNAPSHOT_BYTES = 2_000_000
MAX_RESPONSE_BYTES = 5_000_000
BOOKS_PER_BOARD = 20
YUEWEN_COVER_PREFIX = "https://bookcover.yuewen.com/"
QIDIAN_BOOK_URL_PREFIX = "https://www.qidian.com/book/"

EXIT_OK = 0
EXIT_PUBLISH_OR_INCOMPLETE = 1
EXIT_USAGE_ERROR = 2
EXIT_ALL_SOURCES_FAILED = 3
EXIT_LOCK_CONFLICT = 4


@dataclass(frozen=True)
class BoardSpec:
    slug: str
    name: str
    channel: str
    metric: str
    shuhuang_rank_type: str | None = None
    shuhuang_expected_title: str | None = None


BOARD_SPECS: tuple[BoardSpec, ...] = (
    BoardSpec(
        slug="hotsales",
        name="畅销榜",
        channel="male",
        metric="畅销指数",
        shuhuang_rank_type="hotsales",
        shuhuang_expected_title="畅销榜",
    ),
    BoardSpec(
        slug="yuepiao",
        name="月票榜",
        channel="male",
        metric="月票",
        shuhuang_rank_type="yuepiao",
        shuhuang_expected_title="月票榜",
    ),
    BoardSpec(
        slug="pubnewbook",
        name="公众作者新书榜",
        channel="male",
        metric="新书指数",
        shuhuang_rank_type="pubnewbook",
        shuhuang_expected_title="公众作者新书榜",
    ),
    BoardSpec(
        slug="female-hotsales",
        name="女频畅销榜",
        channel="female",
        metric="畅销指数",
        shuhuang_rank_type="mm_hotsales",
        shuhuang_expected_title="女频畅销榜",
    ),
    BoardSpec(
        slug="female-yuepiao",
        name="女频月票榜",
        channel="female",
        metric="月票",
        shuhuang_rank_type="mm_yuepiao",
        shuhuang_expected_title="女频月票榜",
    ),
    BoardSpec(
        slug="female-newsign",
        name="女生签约新书榜",
        channel="female",
        metric="新书指数",
        shuhuang_rank_type=None,
        shuhuang_expected_title=None,
    ),
)

BOARD_SPECS_BY_SLUG: dict[str, BoardSpec] = {spec.slug: spec for spec in BOARD_SPECS}
BOARD_SLUGS: tuple[str, ...] = tuple(spec.slug for spec in BOARD_SPECS)


@dataclass(frozen=True)
class BookEntry:
    rank: int
    book_id: str
    title: str
    author: str = ""
    category: str = ""
    status: str = ""
    intro: str = ""
    cover: str = ""
    url: str = ""
    metric_text: str = ""
    word_count: str = ""
    metrics: dict[str, str] = field(default_factory=dict)

    def to_catalog_dict(self) -> dict[str, Any]:
        return {
            "rank": self.rank,
            "id": self.book_id,
            "title": self.title,
            "author": self.author,
            "category": self.category,
            "status": self.status,
            "intro": self.intro,
            "cover": self.cover,
            "url": self.url,
            "metricText": self.metric_text,
        }


@dataclass(frozen=True)
class BoardCandidate:
    slug: str
    name: str
    channel: str
    metric: str
    board_date: str  # YYYY-MM-DD (true upstream data date)
    date_meaning: str  # "source_updated_date" | "board_period" | "baseline_historical"
    source_name: str
    source_url: str
    source_updated_at: str  # ISO timestamp or ""
    fetched_at: str  # ISO timestamp in Beijing time
    books: tuple[BookEntry, ...]
    is_historical_baseline: bool = False

    def content_hash(self) -> str:
        payload = [
            {
                "rank": b.rank,
                "id": b.book_id,
                "title": b.title,
                "author": b.author,
                "category": b.category,
                "status": b.status,
                "intro": b.intro,
                "cover": b.cover,
                "url": b.url,
                "metricText": b.metric_text,
            }
            for b in self.books
        ]
        raw = json.dumps(
            {
                "slug": self.slug,
                "board_date": self.board_date,
                "books": payload,
            },
            ensure_ascii=False,
            sort_keys=True,
            separators=(",", ":"),
        ).encode("utf-8")
        return hashlib.sha256(raw).hexdigest()


@dataclass(frozen=True)
class StoredBoardSnapshot:
    snapshot_id: int
    slug: str
    name: str
    channel: str
    metric: str
    board_date: str
    date_meaning: str
    source_name: str
    source_url: str
    source_updated_at: str
    fetched_at: str
    content_hash: str
    is_historical_baseline: bool
    books: tuple[BookEntry, ...]
    status: str = "active"


@dataclass(frozen=True)
class BoardSyncResult:
    slug: str
    status: str  # updated | unchanged | retained_no_source | skipped_quarantined | failed | baseline_imported
    board_date: str | None
    source_name: str | None
    message: str = ""


@dataclass(frozen=True)
class SyncRunReport:
    started_at: str
    finished_at: str
    overall_status: str  # all_succeeded | unchanged | partial_failure | all_sources_failed | publish_failed | skipped_incomplete
    publish_status: str  # published | unchanged | skipped_incomplete | failed
    exit_code: int
    output_path: str
    board_results: tuple[BoardSyncResult, ...]
    error: str = ""


@dataclass(frozen=True)
class RollbackReport:
    rolled_back_at: str
    output_path: str
    quarantined_snapshot_ids: tuple[int, ...]
    restored_board_dates: dict[str, str]
    used_file_backup_fallback: bool = False


def now_beijing() -> dt.datetime:
    return dt.datetime.now(BEIJING_TZ).replace(microsecond=0)


def parse_iso_date(value: str) -> dt.date:
    if not isinstance(value, str) or len(value) != 10:
        raise ValueError(f"invalid ISO date: {value!r}")
    return dt.date.fromisoformat(value)
