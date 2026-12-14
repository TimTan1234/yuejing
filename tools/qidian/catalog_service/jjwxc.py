"""JJWXC (晋江文学城) ranking page adapter and per-book detail enricher."""

from __future__ import annotations

from dataclasses import replace
import datetime as dt
import html as html_lib
import json
import logging
import re
import time
from typing import Any, Callable

from bs4 import BeautifulSoup
import httpx

from .adapters import (
    BoardSourceAdapter,
    SourceFetchError,
    _http_get_bytes_bounded,
)
from .db import CatalogDatabase
from .models import (
    BEIJING_TZ,
    JJWXC_BOOK_URL_PREFIX,
    JJWXC_PLATFORM,
    BoardCandidate,
    BoardSpec,
    BookEntry,
    PlatformConfig,
    now_beijing,
)
from .validator import parse_source_timestamp_utc

logger = logging.getLogger("qidian.catalog_service.jjwxc")

NOVEL_ID_RE = re.compile(r"novelid=(\d+)", re.IGNORECASE)
BR_TAG_RE = re.compile(r"<\s*br\s*/?\s*>", re.IGNORECASE)
HTML_TAG_RE = re.compile(r"<[^>]+>")
MULTI_NEWLINE_RE = re.compile(r"\n{3,}")
FINISHED_STATUSES = frozenset({"完结", "已完结", "完本"})

ONGOING_DETAIL_TTL = dt.timedelta(hours=24)
FINISHED_DETAIL_TTL = dt.timedelta(days=7)

EXPECTED_PAGE_HEADINGS: dict[int, str] = {
    5: "月榜",
    12: "收入金榜",
    16: "完结金榜",
}

EXPECTED_CHANNEL_KEYWORDS: dict[str, str] = {
    "romance": "言情",
    "danmei": "纯爱",
}


def _parse_non_negative_int(value: Any) -> int | None:
    if value is None or isinstance(value, bool):
        return None
    if isinstance(value, int):
        return value if value >= 0 else None
    if isinstance(value, str):
        cleaned = value.replace(",", "").strip()
        if cleaned.isdigit():
            return int(cleaned)
    return None


def format_word_count_text(word_count_num: int | None) -> str:
    if word_count_num is None or word_count_num <= 0:
        return ""
    if word_count_num >= 10_000:
        return f"{word_count_num / 10_000:.1f}万字"
    return f"{word_count_num}字"


def clean_jjwxc_intro(raw: str) -> str:
    """Convert JJWXC HTML-escaped intro into readable plain text with normal newlines."""
    if not raw or not isinstance(raw, str):
        return ""
    # JJWXC often double-escapes entities (e.g. &lt;br/&gt;); unescape twice safely.
    text = html_lib.unescape(html_lib.unescape(raw))
    text = text.replace("\r\n", "\n").replace("\r", "\n")
    text = BR_TAG_RE.sub("\n", text)
    text = HTML_TAG_RE.sub("", text)
    lines = [line.strip() for line in text.split("\n")]
    joined = "\n".join(lines).strip()
    return MULTI_NEWLINE_RE.sub("\n\n", joined)


def _extract_novel_id(href: Any) -> str | None:
    if not isinstance(href, str):
        return None
    match = NOVEL_ID_RE.search(href)
    return match.group(1) if match else None


class JjwxcRateLimiter:
    """Simple serial request spacer enforcing >= min_interval_seconds between requests."""

    def __init__(
        self,
        min_interval_seconds: float = 1.0,
        *,
        sleep_fn: Callable[[float], None] = time.sleep,
        monotonic_fn: Callable[[], float] = time.monotonic,
    ) -> None:
        self.min_interval_seconds = min_interval_seconds
        self.sleep_fn = sleep_fn
        self.monotonic_fn = monotonic_fn
        self._last_request_at: float | None = None

    def wait(self) -> None:
        if self._last_request_at is not None and self.min_interval_seconds > 0:
            elapsed = self.monotonic_fn() - self._last_request_at
            remaining = self.min_interval_seconds - elapsed
            if remaining > 0:
                self.sleep_fn(remaining)
        self._last_request_at = self.monotonic_fn()


class JjwxcRankingAdapter(BoardSourceAdapter):
    """Adapter for JJWXC public ranking pages (topten.php), sharing responses across sections."""

    name = "jjwxc-topten"

    def __init__(
        self,
        base_url: str = "https://www.jjwxc.net",
        *,
        min_interval_seconds: float = 1.0,
        max_retries: int = 2,
        backoff_seconds: float = 1.0,
        sleep_fn: Callable[[float], None] = time.sleep,
        monotonic_fn: Callable[[], float] = time.monotonic,
        now_fn: Callable[[], dt.datetime] = now_beijing,
        rate_limiter: JjwxcRateLimiter | None = None,
    ) -> None:
        self.base_url = base_url.rstrip("/")
        self.max_retries = max_retries
        self.backoff_seconds = backoff_seconds
        self.sleep_fn = sleep_fn
        self.now_fn = now_fn
        self._limiter = rate_limiter or JjwxcRateLimiter(
            min_interval_seconds=min_interval_seconds,
            sleep_fn=sleep_fn,
            monotonic_fn=monotonic_fn,
        )
        self._page_cache: dict[tuple[int, int], tuple[str, str]] = {}
        self._failed_pages: dict[tuple[int, int], str] = {}
        self._rate_limited: bool = False
        self.pages_fetched: int = 0

    def supports(self, spec: BoardSpec) -> bool:
        return spec.jjwxc_orderstr is not None and spec.jjwxc_t is not None

    def page_url(self, spec: BoardSpec) -> str:
        if not self.supports(spec):
            raise SourceFetchError(f"board {spec.slug} is not supported by {self.name}")
        return f"{self.base_url}/topten.php?orderstr={spec.jjwxc_orderstr}&t={spec.jjwxc_t}"

    def _get_page_html(self, spec: BoardSpec, client: httpx.Client) -> tuple[str, str]:
        assert spec.jjwxc_orderstr is not None and spec.jjwxc_t is not None
        key = (spec.jjwxc_orderstr, spec.jjwxc_t)
        if key in self._page_cache:
            return self._page_cache[key]
        if key in self._failed_pages:
            raise SourceFetchError(self._failed_pages[key])
        url = self.page_url(spec)
        if self._rate_limited:
            msg = f"jjwxc ranking interface rate-limited earlier in this run; skipping {url}"
            self._failed_pages[key] = msg
            raise SourceFetchError(msg)
        try:
            raw_bytes, _ = _http_get_bytes_bounded(
                client,
                url,
                max_retries=self.max_retries,
                backoff_seconds=self.backoff_seconds,
                sleep_fn=self.sleep_fn,
                before_request_fn=self._limiter.wait,
            )
        except SourceFetchError as exc:
            msg = str(exc)
            self._failed_pages[key] = msg
            if "HTTP 403" in msg or "HTTP 429" in msg:
                self._rate_limited = True
                logger.warning(
                    "jjwxc_ranking_rate_limited url=%s reason=%s; stopping remaining ranking requests",
                    url,
                    msg,
                )
            raise
        html = raw_bytes.decode("gb18030", errors="replace")
        self.pages_fetched += 1
        self._page_cache[key] = (url, html)
        return url, html

    def fetch_board(self, spec: BoardSpec, client: httpx.Client) -> BoardCandidate:
        url, html = self._get_page_html(spec, client)
        return self.parse_html(spec, html, source_url=url, now_dt=self.now_fn())

    def parse_html(
        self,
        spec: BoardSpec,
        html: str,
        *,
        source_url: str,
        now_dt: dt.datetime,
    ) -> BoardCandidate:
        if not isinstance(html, str) or not html.strip():
            raise SourceFetchError(f"empty HTML response from {self.name} for {spec.slug}")
        soup = BeautifulSoup(html, "html.parser")

        expected_heading = EXPECTED_PAGE_HEADINGS.get(spec.jjwxc_orderstr or -1)
        if expected_heading:
            heading_texts = [
                el.get_text(" ", strip=True)
                for el in soup.select(".active, .on, .current, .selected, h1, h2, h3, strong")
            ]
            if not any(expected_heading in txt for txt in heading_texts):
                raise SourceFetchError(
                    f"missing expected heading {expected_heading!r} in {self.name} for {spec.slug}"
                )

        if spec.jjwxc_orderstr == 5:
            books = self._parse_monthly_table(spec, soup)
        elif spec.jjwxc_orderstr in (12, 16):
            books = self._parse_gold_section(spec, soup)
        else:
            raise SourceFetchError(f"unsupported jjwxc orderstr {spec.jjwxc_orderstr!r} for {spec.slug}")

        fetched_at = now_dt.isoformat()
        board_date = now_dt.astimezone(BEIJING_TZ).date().isoformat()
        return BoardCandidate(
            slug=spec.slug,
            name=spec.name,
            channel=spec.channel,
            metric=spec.metric,
            board_date=board_date,
            date_meaning="fetched_date",
            source_name=self.name,
            source_url=source_url,
            source_updated_at="",
            fetched_at=fetched_at,
            books=tuple(books),
            is_historical_baseline=False,
        )

    def _parse_monthly_table(self, spec: BoardSpec, soup: BeautifulSoup) -> list[BookEntry]:
        expected_channel_kw = EXPECTED_CHANNEL_KEYWORDS.get(spec.channel)
        books: list[BookEntry] = []
        seen_ids: set[str] = set()

        for tr in soup.select("table tr"):
            tds = tr.find_all("td")
            if len(tds) < 7:
                continue
            raw_rank = tds[0].get_text(strip=True)
            if not raw_rank.isdigit():
                continue
            rank = int(raw_rank)
            if rank < 1 or rank > spec.expected_books:
                continue

            author = tds[1].get_text(strip=True)
            book_link = None
            for a in tds[2].find_all("a"):
                if _extract_novel_id(a.get("href")):
                    book_link = a
                    break
            if book_link is None:
                raise SourceFetchError(f"missing novelid link at rank {rank} in {spec.slug}")

            novel_id = _extract_novel_id(book_link.get("href"))
            if not novel_id:
                raise SourceFetchError(f"invalid novelid at rank {rank} in {spec.slug}")
            if novel_id in seen_ids:
                raise SourceFetchError(f"duplicate novelid {novel_id} in {spec.slug}")
            seen_ids.add(novel_id)

            title = book_link.get_text(strip=True)
            raw_type = tds[3].get_text(strip=True)
            type_parts = [p.strip() for p in raw_type.split("-") if p.strip()]
            if expected_channel_kw:
                if len(type_parts) < 2 or expected_channel_kw not in type_parts[1]:
                    raise SourceFetchError(
                        f"channel mismatch in {spec.slug} rank {rank}: "
                        f"expected {expected_channel_kw!r} in {raw_type!r}"
                    )

            category = raw_type
            status = tds[4].get_text(strip=True)
            word_count_num = _parse_non_negative_int(tds[5].get_text(strip=True))
            word_count_text = format_word_count_text(word_count_num)
            metric_text = tds[6].get_text(strip=True)
            # Column 7 (发表时间) is intentionally NOT used as board date.

            books.append(
                BookEntry(
                    rank=rank,
                    book_id=novel_id,
                    title=title,
                    author=author,
                    category=category,
                    status=status,
                    intro="",
                    cover="",
                    url=f"{JJWXC_BOOK_URL_PREFIX}{novel_id}",
                    metric_text=metric_text,
                    word_count=word_count_text,
                    word_count_num=word_count_num,
                )
            )
            if len(books) >= spec.expected_books:
                break

        if len(books) != spec.expected_books:
            raise SourceFetchError(
                f"monthly board {spec.slug} expected {spec.expected_books} books, parsed {len(books)}"
            )
        return books

    def _parse_gold_section(self, spec: BoardSpec, soup: BeautifulSoup) -> list[BookEntry]:
        target_title = spec.jjwxc_section_title
        if not target_title:
            raise SourceFetchError(f"missing jjwxc_section_title for {spec.slug}")

        matched_h5s = [h for h in soup.find_all("h5") if h.get_text(" ", strip=True) == target_title]
        if len(matched_h5s) != 1:
            raise SourceFetchError(
                f"expected exactly 1 h5 section {target_title!r} for {spec.slug}, found {len(matched_h5s)}"
            )
        h5 = matched_h5s[0]

        ul = h5.find_next_sibling("ul", class_="list_01")
        if ul is None and h5.parent is not None:
            ul = h5.parent.find("ul", class_="list_01")
        if ul is None:
            raise SourceFetchError(f"missing ul.list_01 for section {target_title!r} in {spec.slug}")

        books: list[BookEntry] = []
        seen_ids: set[str] = set()
        for li in ul.find_all("li", recursive=False):
            text_all = li.get_text(" ", strip=True)
            links = li.find_all("a")
            # Clearly distinguish non-book trailing/decorative nodes from malformed book slots.
            if not text_all and not links:
                continue
            if "上榜天数" in text_all:
                continue

            book_link = None
            author_link = None
            for a in links:
                href = a.get("href") or ""
                if book_link is None and _extract_novel_id(href):
                    book_link = a
                elif author_link is None and "oneauthor.php" in href.lower():
                    author_link = a

            rank = len(books) + 1
            if book_link is None:
                raise SourceFetchError(
                    f"malformed book slot at rank {rank} in gold section {target_title!r} ({spec.slug}): "
                    f"missing novelid link ({text_all!r})"
                )

            novel_id = _extract_novel_id(book_link.get("href"))
            if not novel_id:
                raise SourceFetchError(
                    f"invalid novelid at rank {rank} in gold section {target_title!r} ({spec.slug})"
                )
            if novel_id in seen_ids:
                raise SourceFetchError(f"duplicate novelid {novel_id} in {spec.slug}")
            seen_ids.add(novel_id)

            title = book_link.get_text(strip=True)
            if not title:
                raise SourceFetchError(
                    f"empty title at rank {rank} (novelid={novel_id}) in gold section {target_title!r} ({spec.slug})"
                )
            author = author_link.get_text(strip=True) if author_link is not None else ""
            books.append(
                BookEntry(
                    rank=rank,
                    book_id=novel_id,
                    title=title,
                    author=author,
                    category=target_title,
                    status="完结" if spec.jjwxc_orderstr == 16 else "",
                    intro="",
                    cover="",
                    url=f"{JJWXC_BOOK_URL_PREFIX}{novel_id}",
                    metric_text="",
                )
            )
            if len(books) >= spec.expected_books:
                break

        if len(books) != spec.expected_books:
            raise SourceFetchError(
                f"gold section {target_title!r} ({spec.slug}) expected {spec.expected_books} books, "
                f"parsed {len(books)}"
            )
        return books


class JjwxcDetailEnricher:
    """Fetches and caches per-book JJWXC details serially with rate limiting and graceful fallback."""

    def __init__(
        self,
        base_url: str = "https://app.jjwxc.net",
        *,
        platform_config: PlatformConfig = JJWXC_PLATFORM,
        min_interval_seconds: float = 1.0,
        sleep_fn: Callable[[float], None] = time.sleep,
        monotonic_fn: Callable[[], float] = time.monotonic,
        now_fn: Callable[[], dt.datetime] = now_beijing,
        rate_limiter: JjwxcRateLimiter | None = None,
    ) -> None:
        self.base_url = base_url.rstrip("/")
        self.platform_config = platform_config
        self._limiter = rate_limiter or JjwxcRateLimiter(
            min_interval_seconds=min_interval_seconds,
            sleep_fn=sleep_fn,
            monotonic_fn=monotonic_fn,
        )
        self.now_fn = now_fn

    def _is_cache_fresh(self, cached: dict[str, Any], *, now_utc: dt.datetime) -> bool:
        fetched_at = cached.get("detail_fetched_at") or ""
        if not fetched_at:
            return False
        ts = parse_source_timestamp_utc(fetched_at, field_name="detail_fetched_at", slug="jjwxc", strict=False)
        if ts is None:
            return False
        status = str(cached.get("status") or "")
        ttl = FINISHED_DETAIL_TTL if status in FINISHED_STATUSES else ONGOING_DETAIL_TTL
        return (now_utc - ts) < ttl

    def _fetch_detail_json(self, novel_id: str, client: httpx.Client) -> dict[str, Any]:
        url = f"{self.base_url}/androidapi/novelbasicinfo?novelId={novel_id}"
        raw_bytes, _ = _http_get_bytes_bounded(
            client,
            url,
            max_retries=1,
            backoff_seconds=1.0,
            sleep_fn=self._limiter.sleep_fn,
            before_request_fn=self._limiter.wait,
        )
        try:
            data = json.loads(raw_bytes.decode("utf-8", errors="replace"))
        except json.JSONDecodeError as exc:
            raise SourceFetchError(f"invalid detail JSON for jjwxc:{novel_id}: {exc}") from exc
        if not isinstance(data, dict):
            raise SourceFetchError(f"detail JSON is not an object for jjwxc:{novel_id}")
        if str(data.get("novelId") or "").strip() != novel_id:
            raise SourceFetchError(
                f"novelId mismatch in detail response: expected {novel_id!r}, got {data.get('novelId')!r}"
            )
        return data

    def _parse_detail_payload(self, novel_id: str, data: dict[str, Any]) -> dict[str, Any]:
        raw_cover = str(data.get("novelCover") or "").strip()
        cover = raw_cover if self.platform_config.is_allowed_cover_url(raw_cover) else ""

        intro = clean_jjwxc_intro(str(data.get("novelIntro") or ""))
        if not intro:
            intro = clean_jjwxc_intro(str(data.get("novelIntroShort") or ""))

        raw_tags = str(data.get("novelTags") or "").strip()
        tags = tuple(
            t.strip()
            for t in re.split(r"[,，\s]+", raw_tags)
            if t.strip()
        )

        word_count_num = _parse_non_negative_int(data.get("novelSize"))
        word_count_text = format_word_count_text(word_count_num)

        step = str(data.get("novelStep") or "").strip()
        status = "完结" if step == "2" else ("连载" if step == "1" else "")

        favorite_count = _parse_non_negative_int(data.get("novelbefavoritedcount"))
        nutrition_count = _parse_non_negative_int(data.get("nutrition_novel"))
        renew_date = str(data.get("renewDate") or "").strip()
        protagonist = str(data.get("protagonist") or "").strip()
        viewpoint = str(data.get("mainview") or "").strip()
        raw_style = str(data.get("novelStyle") or "").strip()
        style = "" if raw_style in ("", "未知") else raw_style
        novel_class = str(data.get("novelClass") or "").strip()

        detail_fields: dict[str, Any] = {}
        if word_count_num is not None:
            detail_fields["wordCount"] = word_count_num
        if word_count_text:
            detail_fields["wordCountText"] = word_count_text
        if favorite_count is not None:
            detail_fields["favoriteCount"] = favorite_count
        if nutrition_count is not None:
            detail_fields["nutritionCount"] = nutrition_count
        if tags:
            detail_fields["tags"] = list(tags)
        if protagonist:
            detail_fields["protagonist"] = protagonist
        if viewpoint:
            detail_fields["viewpoint"] = viewpoint
        if style:
            detail_fields["style"] = style
        if renew_date:
            detail_fields["lastChapterUpdatedAt"] = renew_date

        return {
            "title": str(data.get("novelName") or "").strip(),
            "author": str(data.get("authorName") or "").strip(),
            "category": novel_class,
            "status": status,
            "intro": intro,
            "cover": cover,
            "word_count": word_count_text,
            "detail": detail_fields,
        }

    def _merge_book(self, book: BookEntry, record: dict[str, Any] | None) -> BookEntry:
        if not record:
            return book
        detail = record.get("detail") if isinstance(record.get("detail"), dict) else {}
        word_count_num = (
            detail.get("wordCount")
            if type(detail.get("wordCount")) is int
            else book.word_count_num
        )
        word_count_text = (
            str(record.get("word_count") or detail.get("wordCountText") or "")
            or book.word_count
            or format_word_count_text(word_count_num)
        )
        raw_tags = detail.get("tags")
        tags = (
            tuple(str(t) for t in raw_tags if isinstance(t, str) and t.strip())
            if isinstance(raw_tags, list) and raw_tags
            else book.tags
        )
        raw_cover = str(record.get("cover") or "").strip()
        cover = raw_cover if raw_cover and self.platform_config.is_allowed_cover_url(raw_cover) else book.cover

        return replace(
            book,
            author=book.author or str(record.get("author") or ""),
            category=book.category or str(record.get("category") or ""),
            status=str(record.get("status") or "") or book.status,
            intro=str(record.get("intro") or "") or book.intro,
            cover=cover,
            word_count=word_count_text,
            word_count_num=word_count_num,
            favorite_count=(
                detail.get("favoriteCount")
                if type(detail.get("favoriteCount")) is int
                else book.favorite_count
            ),
            nutrition_count=(
                detail.get("nutritionCount")
                if type(detail.get("nutritionCount")) is int
                else book.nutrition_count
            ),
            tags=tags,
            protagonist=str(detail.get("protagonist") or "") or book.protagonist,
            viewpoint=str(detail.get("viewpoint") or "") or book.viewpoint,
            style=str(detail.get("style") or "") or book.style,
            last_chapter_updated_at=str(detail.get("lastChapterUpdatedAt") or "") or book.last_chapter_updated_at,
        )

    def enrich_candidates(
        self,
        candidates: list[BoardCandidate],
        *,
        db: CatalogDatabase,
        client: httpx.Client,
    ) -> list[BoardCandidate]:
        """Deduplicate novelIds across all boards, enrich from cache or API, and return updated candidates."""
        if not candidates:
            return candidates

        unique_books: dict[str, BookEntry] = {}
        for cand in candidates:
            for book in cand.books:
                unique_books.setdefault(book.book_id, book)

        now_dt = self.now_fn()
        now_utc = now_dt.astimezone(dt.timezone.utc)
        now_iso = now_dt.isoformat()

        resolved_records: dict[str, dict[str, Any] | None] = {}
        cache_hits = 0
        fetched = 0
        failed = 0
        rate_limited = False

        for book_id, book in unique_books.items():
            cached = db.get_book_record(book_id)
            if cached is not None and self._is_cache_fresh(cached, now_utc=now_utc):
                resolved_records[book_id] = cached
                cache_hits += 1
                continue

            if rate_limited:
                resolved_records[book_id] = cached
                continue

            try:
                raw_json = self._fetch_detail_json(book_id, client)
                parsed = self._parse_detail_payload(book_id, raw_json)
                db.save_book_detail(
                    book_id=book_id,
                    title=parsed["title"] or book.title,
                    author=parsed["author"] or book.author,
                    category=parsed["category"] or book.category,
                    status=parsed["status"] or book.status,
                    intro=parsed["intro"],
                    cover=parsed["cover"],
                    url=self.platform_config.format_book_url(book_id),
                    word_count=parsed["word_count"],
                    detail=parsed["detail"],
                    fetched_at=now_iso,
                )
                resolved_records[book_id] = parsed
                fetched += 1
            except SourceFetchError as exc:
                failed += 1
                msg = str(exc)
                if "HTTP 403" in msg or "HTTP 429" in msg:
                    rate_limited = True
                    logger.warning(
                        "jjwxc_detail_rate_limited book_id=%s reason=%s; stopping remaining detail requests",
                        book_id,
                        msg,
                    )
                else:
                    logger.warning("jjwxc_detail_failed book_id=%s reason=%s", book_id, msg)
                # Fall back to cached detail if available; otherwise board fields only.
                resolved_records[book_id] = cached

        logger.info(
            "jjwxc_detail_summary unique_books=%d cache_hits=%d fetched=%d failed=%d rate_limited=%s",
            len(unique_books),
            cache_hits,
            fetched,
            failed,
            rate_limited,
        )

        enriched: list[BoardCandidate] = []
        for cand in candidates:
            new_books = tuple(
                self._merge_book(book, resolved_records.get(book.book_id))
                for book in cand.books
            )
            enriched.append(replace(cand, books=new_books))
        return enriched
