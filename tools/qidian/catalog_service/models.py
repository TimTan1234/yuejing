"""Core domain models and per-platform board specifications (Qidian & JJWXC)."""

from __future__ import annotations

from dataclasses import dataclass, field
import datetime as dt
import hashlib
import json
from typing import Any
from urllib.parse import urlsplit
from zoneinfo import ZoneInfo

BEIJING_TZ = ZoneInfo("Asia/Shanghai")
MAX_SNAPSHOT_BYTES = 2_000_000
MAX_RESPONSE_BYTES = 5_000_000
BOOKS_PER_BOARD = 20
YUEWEN_COVER_PREFIX = "https://bookcover.yuewen.com/"
QIDIAN_BOOK_URL_PREFIX = "https://www.qidian.com/book/"
JJWXC_BOOK_URL_PREFIX = "https://www.jjwxc.net/onebook.php?novelid="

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
    expected_books: int = BOOKS_PER_BOARD
    required: bool = True
    # Qidian upstream mappings
    qidian_mobile_type: str | None = None
    shuhuang_rank_type: str | None = None
    shuhuang_expected_title: str | None = None
    # JJWXC upstream mappings
    jjwxc_orderstr: int | None = None
    jjwxc_t: int | None = None
    jjwxc_section_title: str | None = None


@dataclass(frozen=True)
class PlatformConfig:
    platform: str
    boards: tuple[BoardSpec, ...]
    book_url_template: str
    allowed_cover_hosts: frozenset[str]
    allow_default_qidian_baseline: bool = False

    @property
    def slugs(self) -> tuple[str, ...]:
        return tuple(b.slug for b in self.boards)

    @property
    def required_slugs(self) -> tuple[str, ...]:
        return tuple(b.slug for b in self.boards if b.required)

    @property
    def boards_by_slug(self) -> dict[str, BoardSpec]:
        return {b.slug: b for b in self.boards}

    def format_book_url(self, book_id: str) -> str:
        return self.book_url_template.format(id=book_id)

    def is_allowed_cover_url(self, url: str) -> bool:
        if not url:
            return True
        parsed = urlsplit(url)
        return parsed.scheme == "https" and (parsed.hostname or "").lower() in self.allowed_cover_hosts


QIDIAN_BOARD_SPECS: tuple[BoardSpec, ...] = (
    BoardSpec(
        slug="hotsales",
        name="畅销榜",
        channel="male",
        metric="畅销指数",
        qidian_mobile_type="hotsales",
        shuhuang_rank_type="hotsales",
        shuhuang_expected_title="畅销榜",
    ),
    BoardSpec(
        slug="yuepiao",
        name="月票榜",
        channel="male",
        metric="月票",
        qidian_mobile_type="yuepiao",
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

JJWXC_BOARD_SPECS: tuple[BoardSpec, ...] = (
    BoardSpec(
        slug="romance-month",
        name="言情月榜",
        channel="romance",
        metric="作品积分",
        expected_books=20,
        required=True,
        jjwxc_orderstr=5,
        jjwxc_t=0,
    ),
    BoardSpec(
        slug="romance-gold-modern",
        name="现代言情 · 收入金榜",
        channel="romance",
        metric="七日销量",
        expected_books=20,
        required=False,
        jjwxc_orderstr=12,
        jjwxc_t=0,
        jjwxc_section_title="现代言情",
    ),
    BoardSpec(
        slug="romance-finished-modern",
        name="现代言情 · 完结金榜",
        channel="romance",
        metric="完结收益",
        expected_books=20,
        required=False,
        jjwxc_orderstr=16,
        jjwxc_t=0,
        jjwxc_section_title="现代言情",
    ),
    BoardSpec(
        slug="danmei-month",
        name="纯爱月榜",
        channel="danmei",
        metric="作品积分",
        expected_books=20,
        required=True,
        jjwxc_orderstr=5,
        jjwxc_t=1,
    ),
    BoardSpec(
        slug="danmei-gold-urban",
        name="现代都市纯爱 · 收入金榜",
        channel="danmei",
        metric="七日销量",
        expected_books=20,
        required=False,
        jjwxc_orderstr=12,
        jjwxc_t=0,
        jjwxc_section_title="现代都市纯爱",
    ),
    BoardSpec(
        slug="danmei-finished-urban",
        name="现代都市纯爱 · 完结金榜",
        channel="danmei",
        metric="完结收益",
        expected_books=20,
        required=False,
        jjwxc_orderstr=16,
        jjwxc_t=0,
        jjwxc_section_title="现代都市纯爱",
    ),
)

QIDIAN_PLATFORM = PlatformConfig(
    platform="qidian",
    boards=QIDIAN_BOARD_SPECS,
    book_url_template="https://www.qidian.com/book/{id}/",
    allowed_cover_hosts=frozenset({"bookcover.yuewen.com"}),
    allow_default_qidian_baseline=True,
)

JJWXC_PLATFORM = PlatformConfig(
    platform="jjwxc",
    boards=JJWXC_BOARD_SPECS,
    book_url_template="https://www.jjwxc.net/onebook.php?novelid={id}",
    allowed_cover_hosts=frozenset(
        {f"i{n}-static.jjwxc.net" for n in range(10)} | {"s9-static.jjwxc.net"}
    ),
    allow_default_qidian_baseline=False,
)

PLATFORMS_BY_NAME: dict[str, PlatformConfig] = {
    "qidian": QIDIAN_PLATFORM,
    "jjwxc": JJWXC_PLATFORM,
}

# Backward-compatible Qidian aliases
BOARD_SPECS: tuple[BoardSpec, ...] = QIDIAN_BOARD_SPECS
BOARD_SPECS_BY_SLUG: dict[str, BoardSpec] = QIDIAN_PLATFORM.boards_by_slug
BOARD_SLUGS: tuple[str, ...] = QIDIAN_PLATFORM.slugs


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
    word_count: str = ""  # Display text (e.g. "113.5万字"), kept for backward compat
    metrics: dict[str, str] = field(default_factory=dict)
    # Optional Phase 2 detail metadata (omitted from JSON & hash when absent)
    word_count_num: int | None = None
    favorite_count: int | None = None
    nutrition_count: int | None = None
    tags: tuple[str, ...] = ()
    protagonist: str = ""
    viewpoint: str = ""
    style: str = ""
    last_chapter_updated_at: str = ""

    def detail_dict(self) -> dict[str, Any]:
        """Return non-empty optional detail fields for storage and JSON serialization."""
        out: dict[str, Any] = {}
        if self.word_count_num is not None:
            out["wordCount"] = self.word_count_num
        if self.word_count:
            out["wordCountText"] = self.word_count
        if self.favorite_count is not None:
            out["favoriteCount"] = self.favorite_count
        if self.nutrition_count is not None:
            out["nutritionCount"] = self.nutrition_count
        if self.tags:
            out["tags"] = list(self.tags)
        if self.protagonist:
            out["protagonist"] = self.protagonist
        if self.viewpoint:
            out["viewpoint"] = self.viewpoint
        if self.style:
            out["style"] = self.style
        if self.last_chapter_updated_at:
            out["lastChapterUpdatedAt"] = self.last_chapter_updated_at
        return out

    def to_catalog_dict(self) -> dict[str, Any]:
        base: dict[str, Any] = {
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
        base.update(self.detail_dict())
        return base

    def to_hash_dict(self) -> dict[str, Any]:
        """Canonical dict for content_hash; omits absent optional fields."""
        base: dict[str, Any] = {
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
        details = self.detail_dict()
        if details:
            base.update(details)
        return base

    def to_legacy_v1_hash_dict(self) -> dict[str, Any]:
        """Phase 1 10-field hash payload (without optional detail fields) for legacy compatibility."""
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
    board_date: str  # YYYY-MM-DD (true upstream data date or Beijing fetch date)
    date_meaning: str  # "source_updated_date" | "board_period" | "baseline_historical" | "fetched_date"
    source_name: str
    source_url: str
    source_updated_at: str  # ISO timestamp or ""
    fetched_at: str  # ISO timestamp in Beijing time
    books: tuple[BookEntry, ...]
    is_historical_baseline: bool = False

    def content_hash(self) -> str:
        payload = [b.to_hash_dict() for b in self.books]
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

    def legacy_v1_content_hash(self) -> str:
        """Phase 1 content hash (base 10 fields only) used to match pre-Phase-2 quarantine records."""
        payload = [b.to_legacy_v1_hash_dict() for b in self.books]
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
    platform: str = "qidian"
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
