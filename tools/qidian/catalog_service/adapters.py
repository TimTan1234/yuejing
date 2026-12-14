"""Extensible upstream source adapters for Qidian ranking boards."""

from __future__ import annotations

from abc import ABC, abstractmethod
import datetime as dt
import json
import re
import time
from typing import Any, Callable, Iterable

from bs4 import BeautifulSoup
import httpx

from .models import (
    BEIJING_TZ,
    BOOKS_PER_BOARD,
    MAX_RESPONSE_BYTES,
    QIDIAN_BOOK_URL_PREFIX,
    YUEWEN_COVER_PREFIX,
    BoardCandidate,
    BoardSpec,
    BookEntry,
    now_beijing,
)

USER_AGENT = "YueJingCatalog/1.0"
MOBILE_USER_AGENT = (
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
)
DATA_SAVE_BOOK_RE = re.compile(r"^qidian:([0-9]+)$")
UPDATED_AT_RE = re.compile(r"数据更新于\s*(\d{4}-\d{2}-\d{2})\s+(\d{2}:\d{2})(?::(\d{2}))?")
WORD_COUNT_RE = re.compile(r"^\d+(?:\.\d+)?万?字$")
STATUS_VALUES = frozenset({"连载", "连载中", "完本", "完结", "已完结", "断更", "暂停"})


class SourceFetchError(RuntimeError):
    """Raised when fetching or parsing an upstream board fails."""


class BoardSourceAdapter(ABC):
    """Abstract interface for a ranking data source adapter."""

    name: str

    @abstractmethod
    def supports(self, spec: BoardSpec) -> bool:
        """Return True if this adapter can fetch the given board."""

    @abstractmethod
    def fetch_board(self, spec: BoardSpec, client: httpx.Client) -> BoardCandidate:
        """Fetch and map a single board into a BoardCandidate."""


def _http_get_bytes_bounded(
    client: httpx.Client,
    url: str,
    *,
    headers: dict[str, str] | None = None,
    max_retries: int = 2,
    backoff_seconds: float = 1.0,
    sleep_fn: Callable[[float], None] = time.sleep,
    before_request_fn: Callable[[], None] | None = None,
) -> tuple[bytes, str | None]:
    """Perform a bounded-size GET returning raw bytes and response encoding."""
    last_exc: Exception | None = None
    for attempt in range(max_retries + 1):
        try:
            if before_request_fn is not None:
                before_request_fn()
            with client.stream("GET", url, headers=headers) as response:
                status = response.status_code
                if status in (202, 401, 403, 404, 410, 429):
                    raise SourceFetchError(f"HTTP {status} from {url}")
                if status >= 500:
                    raise httpx.HTTPStatusError(
                        f"HTTP {status}", request=response.request, response=response
                    )
                if status != 200:
                    raise SourceFetchError(f"unexpected HTTP {status} from {url}")

                chunks: list[bytes] = []
                total = 0
                for chunk in response.iter_bytes():
                    total += len(chunk)
                    if total > MAX_RESPONSE_BYTES:
                        raise SourceFetchError(f"response exceeds {MAX_RESPONSE_BYTES} bytes: {url}")
                    chunks.append(chunk)
                return b"".join(chunks), response.encoding
        except SourceFetchError:
            raise
        except (httpx.TimeoutException, httpx.TransportError, httpx.HTTPStatusError) as exc:
            last_exc = exc
            if attempt < max_retries:
                sleep_fn(backoff_seconds * (2**attempt))
                continue
            raise SourceFetchError(f"request failed for {url}: {exc}") from exc
        except httpx.HTTPError as exc:
            raise SourceFetchError(f"HTTP client error for {url}: {exc}") from exc
    raise SourceFetchError(f"request failed for {url}: {last_exc}")


def _http_get_bounded(
    client: httpx.Client,
    url: str,
    *,
    headers: dict[str, str] | None = None,
    max_retries: int = 2,
    backoff_seconds: float = 1.0,
    sleep_fn: Callable[[float], None] = time.sleep,
) -> str:
    """Perform a bounded-size GET decoded as UTF-8 / declared response encoding."""
    raw, encoding = _http_get_bytes_bounded(
        client,
        url,
        headers=headers,
        max_retries=max_retries,
        backoff_seconds=backoff_seconds,
        sleep_fn=sleep_fn,
    )
    return raw.decode(encoding or "utf-8", errors="replace")


def _require_str(value: Any, *, field: str, slug: str, allow_empty: bool = True) -> str:
    if value is None and allow_empty:
        return ""
    if not isinstance(value, str):
        raise SourceFetchError(f"invalid {field} type in {slug}: expected str, got {type(value).__name__}")
    if not allow_empty and not value.strip():
        raise SourceFetchError(f"empty {field} in {slug}")
    return value


class QidianMobileAdapter(BoardSourceAdapter):
    """Adapter for official Qidian mobile ranking pages (m.qidian.com/rank/yuepiao & hotsales)."""

    name = "qidian-mobile"

    def __init__(
        self,
        base_url: str = "https://m.qidian.com",
        *,
        max_retries: int = 2,
        backoff_seconds: float = 1.0,
        sleep_fn: Callable[[float], None] = time.sleep,
        now_fn: Callable[[], dt.datetime] = now_beijing,
    ) -> None:
        self.base_url = base_url.rstrip("/")
        self.max_retries = max_retries
        self.backoff_seconds = backoff_seconds
        self.sleep_fn = sleep_fn
        self.now_fn = now_fn

    def supports(self, spec: BoardSpec) -> bool:
        return spec.qidian_mobile_type in ("yuepiao", "hotsales")

    def board_url(self, spec: BoardSpec) -> str:
        if not self.supports(spec):
            raise SourceFetchError(f"board {spec.slug} is not supported by {self.name}")
        return f"{self.base_url}/rank/{spec.qidian_mobile_type}/"

    def fetch_board(self, spec: BoardSpec, client: httpx.Client) -> BoardCandidate:
        url = self.board_url(spec)
        html = _http_get_bounded(
            client,
            url,
            headers={"User-Agent": MOBILE_USER_AGENT},
            max_retries=self.max_retries,
            backoff_seconds=self.backoff_seconds,
            sleep_fn=self.sleep_fn,
        )
        now_dt = self.now_fn()
        return self.parse_html(spec, html, source_url=url, now_dt=now_dt)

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
        script = soup.select_one("script#vite-plugin-ssr_pageContext")
        if script is None or not script.string or not script.string.strip():
            raise SourceFetchError(
                f"missing script#vite-plugin-ssr_pageContext in {self.name} for {spec.slug}"
            )

        try:
            payload = json.loads(script.string)
        except json.JSONDecodeError as exc:
            raise SourceFetchError(f"invalid SSR JSON in {self.name} for {spec.slug}: {exc}") from exc

        if not isinstance(payload, dict):
            raise SourceFetchError(f"SSR payload is not an object in {self.name} for {spec.slug}")
        page_ctx = payload.get("pageContext")
        if not isinstance(page_ctx, dict):
            raise SourceFetchError(f"missing pageContext in {self.name} for {spec.slug}")

        route_params = page_ctx.get("routeParams")
        if not isinstance(route_params, dict):
            raise SourceFetchError(f"missing routeParams in {self.name} for {spec.slug}")
        if route_params.get("pageType") != spec.qidian_mobile_type:
            raise SourceFetchError(
                f"pageType mismatch in {self.name} for {spec.slug}: "
                f"expected {spec.qidian_mobile_type!r}, got {route_params.get('pageType')!r}"
            )
        if route_params.get("gender") != "male":
            raise SourceFetchError(
                f"routeParams gender mismatch in {self.name} for {spec.slug}: "
                f"{route_params.get('gender')!r}"
            )

        page_props = page_ctx.get("pageProps")
        page_data = page_props.get("pageData") if isinstance(page_props, dict) else None
        if not isinstance(page_data, dict):
            raise SourceFetchError(f"missing pageProps.pageData in {self.name} for {spec.slug}")

        if page_data.get("gender") != "male":
            raise SourceFetchError(
                f"pageData gender mismatch in {self.name} for {spec.slug}: {page_data.get('gender')!r}"
            )
        if page_data.get("pageNum") != 1:
            raise SourceFetchError(
                f"pageNum is not 1 in {self.name} for {spec.slug}: {page_data.get('pageNum')!r}"
            )

        filters = page_data.get("filters")
        if not isinstance(filters, list):
            raise SourceFetchError(f"missing filters list in {self.name} for {spec.slug}")

        self._verify_filters(spec, filters, now_dt=now_dt)

        records = page_data.get("records")
        if not isinstance(records, list) or len(records) < spec.expected_books:
            raise SourceFetchError(
                f"insufficient records in {self.name} for {spec.slug}: "
                f"got {len(records) if isinstance(records, list) else type(records).__name__}"
            )

        books: list[BookEntry] = []
        for idx, rec in enumerate(records[: spec.expected_books], start=1):
            if not isinstance(rec, dict):
                raise SourceFetchError(f"record #{idx} is not an object in {self.name} for {spec.slug}")
            raw_bid = rec.get("bid")
            bid = str(raw_bid).strip() if isinstance(raw_bid, (str, int)) and type(raw_bid) is not bool else ""
            if not bid:
                raise SourceFetchError(f"missing bid at record #{idx} in {self.name} for {spec.slug}")

            rank_val = rec.get("rankNum")
            if type(rank_val) is not int:
                raise SourceFetchError(
                    f"invalid rankNum at record #{idx} in {self.name} for {spec.slug}: {rank_val!r}"
                )

            title = _require_str(rec.get("bName"), field="bName", slug=spec.slug, allow_empty=False).strip()
            author = _require_str(rec.get("bAuth"), field="bAuth", slug=spec.slug).strip()
            sub_cat = _require_str(rec.get("subCat"), field="subCat", slug=spec.slug).strip()
            cat = _require_str(rec.get("cat"), field="cat", slug=spec.slug).strip()
            category = sub_cat or cat
            intro = _require_str(rec.get("desc"), field="desc", slug=spec.slug).strip()
            word_count_text = _require_str(rec.get("cnt"), field="cnt", slug=spec.slug).strip()
            metric_text = _require_str(rec.get("rankCnt"), field="rankCnt", slug=spec.slug).strip()

            books.append(
                BookEntry(
                    rank=rank_val,
                    book_id=bid,
                    title=title,
                    author=author,
                    category=category,
                    status="",
                    intro=intro,
                    cover=f"{YUEWEN_COVER_PREFIX}qdbimg/349573/{bid}/150",
                    url=f"{QIDIAN_BOOK_URL_PREFIX}{bid}/",
                    metric_text=metric_text,
                    word_count=word_count_text,
                )
            )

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

    def _verify_filters(self, spec: BoardSpec, filters: list[Any], *, now_dt: dt.datetime) -> None:
        selected_by_key: dict[str, dict[str, Any]] = {}
        for f in filters:
            if not isinstance(f, dict):
                continue
            key = f.get("key")
            items = f.get("items")
            sel_idx = f.get("selectedIndex")
            if (
                isinstance(key, str)
                and isinstance(items, list)
                and type(sel_idx) is int
                and 0 <= sel_idx < len(items)
                and isinstance(items[sel_idx], dict)
            ):
                selected_by_key[key] = items[sel_idx]

        cat_sel = selected_by_key.get("catId")
        if cat_sel is None or (cat_sel.get("value") != -1 and cat_sel.get("text") != "全站"):
            raise SourceFetchError(
                f"catId filter is not 全站 (-1) in {self.name} for {spec.slug}: {cat_sel!r}"
            )

        if spec.qidian_mobile_type == "yuepiao":
            expected_ym = now_dt.astimezone(BEIJING_TZ).strftime("%Y%m")
            ym_sel = selected_by_key.get("yearmonth")
            ym_val = str(ym_sel.get("value") or "").strip() if ym_sel else ""
            if ym_val != expected_ym:
                raise SourceFetchError(
                    f"yearmonth mismatch in {self.name} for {spec.slug}: "
                    f"expected {expected_ym!r}, got {ym_val!r}"
                )


class ShuhuangRadarAdapter(BoardSourceAdapter):
    """Adapter for public Shuhuang Radar Qidian ranking HTML pages."""

    name = "shuhuang-radar"

    def __init__(
        self,
        base_url: str = "https://shuhuang.lzys.cc",
        *,
        max_retries: int = 2,
        backoff_seconds: float = 1.0,
        sleep_fn: Callable[[float], None] = time.sleep,
        now_fn: Callable[[], dt.datetime] = now_beijing,
    ) -> None:
        self.base_url = base_url.rstrip("/")
        self.max_retries = max_retries
        self.backoff_seconds = backoff_seconds
        self.sleep_fn = sleep_fn
        self.now_fn = now_fn

    def supports(self, spec: BoardSpec) -> bool:
        return spec.shuhuang_rank_type is not None

    def board_url(self, spec: BoardSpec) -> str:
        if not spec.shuhuang_rank_type:
            raise SourceFetchError(f"board {spec.slug} is not supported by {self.name}")
        return f"{self.base_url}/qidian/rankings/?channel=overall&rank_type={spec.shuhuang_rank_type}"

    def fetch_board(self, spec: BoardSpec, client: httpx.Client) -> BoardCandidate:
        url = self.board_url(spec)
        html = _http_get_bounded(
            client,
            url,
            max_retries=self.max_retries,
            backoff_seconds=self.backoff_seconds,
            sleep_fn=self.sleep_fn,
        )
        return self.parse_html(spec, html, source_url=url, fetched_at=self.now_fn().isoformat())

    def parse_html(
        self,
        spec: BoardSpec,
        html: str,
        *,
        source_url: str,
        fetched_at: str,
    ) -> BoardCandidate:
        if not isinstance(html, str) or not html.strip():
            raise SourceFetchError(f"empty HTML response for {spec.slug}")
        soup = BeautifulSoup(html, "html.parser")

        platform_selected = soup.select_one("nav.platform-tabs a.selected, nav.platform-tabs a[aria-current]")
        if platform_selected is not None:
            href_attr = platform_selected.get("href")
            href = href_attr.strip() if isinstance(href_attr, str) else ""
            text = platform_selected.get_text(strip=True)
            if "起点" not in text and not href.startswith("/qidian/"):
                raise SourceFetchError(f"unexpected platform tab for {spec.slug}: {text!r}")

        h1 = soup.select_one("h1")
        h1_text = h1.get_text(strip=True) if h1 else ""
        expected_title = spec.shuhuang_expected_title or spec.name
        if h1_text != expected_title:
            raise SourceFetchError(
                f"board heading mismatch for {spec.slug}: expected {expected_title!r}, got {h1_text!r}"
            )

        active_filters = [
            el.get_text(" ", strip=True)
            for el in soup.select(".ranking-filter-row .selected, .ranking-filter-row .active, .ranking-filter-row [aria-current]")
        ]
        if expected_title not in active_filters:
            raise SourceFetchError(
                f"active board filter mismatch for {spec.slug}: expected {expected_title!r} in {active_filters!r}"
            )
        if "全部" not in active_filters:
            raise SourceFetchError(
                f"category filter is not '全部' for {spec.slug}: {active_filters!r}"
            )

        meta = soup.select_one(".ranking-results-meta")
        meta_text = meta.get_text(" ", strip=True) if meta else ""
        if "第 1 页" not in meta_text:
            raise SourceFetchError(f"page indicator is not '第 1 页' for {spec.slug}: {meta_text!r}")

        ts_match = UPDATED_AT_RE.search(meta_text)
        if not ts_match:
            raise SourceFetchError(f"missing source update timestamp for {spec.slug}: {meta_text!r}")

        date_str, hm_str, sec_str = ts_match.group(1), ts_match.group(2), ts_match.group(3) or "00"
        try:
            source_dt = dt.datetime.fromisoformat(f"{date_str}T{hm_str}:{sec_str}").replace(tzinfo=BEIJING_TZ)
        except ValueError as exc:
            raise SourceFetchError(f"unparseable source timestamp for {spec.slug}: {ts_match.group(0)!r}") from exc

        rows = soup.select("article.book-row")
        if not rows:
            raise SourceFetchError(f"no book rows found for {spec.slug}")

        books: list[BookEntry] = []
        for row in rows[: spec.expected_books]:
            save_btn = row.select_one("[data-save-book]")
            raw_save_attr = save_btn.get("data-save-book") if save_btn else None
            raw_save = raw_save_attr.strip() if isinstance(raw_save_attr, str) else ""
            id_match = DATA_SAVE_BOOK_RE.fullmatch(raw_save)
            if not id_match:
                raise SourceFetchError(
                    f"missing or invalid Qidian data-save-book in {spec.slug}: {raw_save!r}"
                )
            book_id = id_match.group(1)

            rank_el = row.select_one(".row-rank")
            raw_rank_attr = rank_el.get("data-rank") if rank_el else None
            raw_rank = (
                raw_rank_attr
                if isinstance(raw_rank_attr, str) and raw_rank_attr.strip()
                else (rank_el.get_text(strip=True) if rank_el else "")
            )
            try:
                rank = int(raw_rank.strip())
            except ValueError as exc:
                raise SourceFetchError(f"invalid rank {raw_rank!r} in {spec.slug}") from exc

            title_el = row.select_one(".row-title")
            title = title_el.get_text(strip=True) if title_el else ""

            author = ""
            category = ""
            status = ""
            word_count = ""
            meta_el = row.select_one(".book-meta")
            if meta_el is not None:
                author_el = meta_el.select_one("a")
                if author_el is not None:
                    author = author_el.get_text(strip=True)
                for span in meta_el.find_all("span", recursive=False):
                    text = span.get_text(strip=True)
                    if not text or text == "·":
                        continue
                    if WORD_COUNT_RE.fullmatch(text):
                        word_count = text
                    elif text in STATUS_VALUES:
                        status = text
                    elif not category:
                        category = text

            intro_el = row.select_one(".row-summary")
            intro = intro_el.get_text(" ", strip=True) if intro_el else ""

            cover = ""
            cover_img = row.select_one(".book-cover img[src]")
            if cover_img is not None:
                src_attr = cover_img.get("src")
                src = src_attr.strip() if isinstance(src_attr, str) else ""
                if src.startswith(YUEWEN_COVER_PREFIX):
                    cover = src

            metrics: dict[str, str] = {}
            metrics_el = row.select_one("dl.row-metrics")
            if metrics_el is not None:
                for div in metrics_el.find_all("div", recursive=False):
                    dt_el = div.find("dt")
                    dd_el = div.find("dd")
                    if dt_el and dd_el:
                        key = dt_el.get_text(strip=True)
                        val = dd_el.get_text(strip=True)
                        if key and val:
                            metrics[key] = val

            metric_text = ""
            if spec.slug in ("yuepiao", "female-yuepiao") and "月票" in metrics:
                metric_text = metrics["月票"]

            books.append(
                BookEntry(
                    rank=rank,
                    book_id=book_id,
                    title=title,
                    author=author,
                    category=category,
                    status=status,
                    intro=intro,
                    cover=cover,
                    url=f"{QIDIAN_BOOK_URL_PREFIX}{book_id}/",
                    metric_text=metric_text,
                    word_count=word_count,
                    metrics=metrics,
                )
            )

        return BoardCandidate(
            slug=spec.slug,
            name=spec.name,
            channel=spec.channel,
            metric=spec.metric,
            board_date=date_str,
            date_meaning="source_updated_date",
            source_name=self.name,
            source_url=source_url,
            source_updated_at=source_dt.isoformat(),
            fetched_at=fetched_at,
            books=tuple(books),
            is_historical_baseline=False,
        )


class RankTrackerJsonAdapter(BoardSourceAdapter):
    """Adapter for QiDianRankTracker-compatible static JSON feeds."""

    name = "ranktracker-json"

    def __init__(
        self,
        base_url: str,
        *,
        supported_slugs: Iterable[str] | None = None,
        max_retries: int = 2,
        backoff_seconds: float = 1.0,
        sleep_fn: Callable[[float], None] = time.sleep,
        now_fn: Callable[[], dt.datetime] = now_beijing,
    ) -> None:
        self.base_url = base_url.rstrip("/")
        self._supported_slugs = set(supported_slugs) if supported_slugs is not None else None
        self.max_retries = max_retries
        self.backoff_seconds = backoff_seconds
        self.sleep_fn = sleep_fn
        self.now_fn = now_fn
        self._cached_index: dict[str, Any] | None = None

    def supports(self, spec: BoardSpec) -> bool:
        return self._supported_slugs is None or spec.slug in self._supported_slugs

    def _parse_json_object(self, text: str, *, context: str) -> dict[str, Any]:
        try:
            data = json.loads(text)
        except json.JSONDecodeError as exc:
            raise SourceFetchError(f"invalid JSON in {context}: {exc}") from exc
        if not isinstance(data, dict):
            raise SourceFetchError(
                f"expected JSON object in {context}, got {type(data).__name__}"
            )
        return data

    def _get_index(self, client: httpx.Client) -> dict[str, Any]:
        if self._cached_index is None:
            url = f"{self.base_url}/api/boards.json"
            text = _http_get_bounded(
                client,
                url,
                max_retries=self.max_retries,
                backoff_seconds=self.backoff_seconds,
                sleep_fn=self.sleep_fn,
            )
            data = self._parse_json_object(text, context=url)
            if not isinstance(data.get("boards"), list):
                raise SourceFetchError(f"invalid or missing 'boards' array in {url}")
            self._cached_index = data
        return self._cached_index

    def fetch_board(self, spec: BoardSpec, client: httpx.Client) -> BoardCandidate:
        index = self._get_index(client)
        updated_at = _require_str(index.get("updated_at"), field="updated_at", slug=spec.slug)
        entries = index.get("boards")
        if not isinstance(entries, list):
            raise SourceFetchError("invalid board index")
        matches = [e for e in entries if isinstance(e, dict) and e.get("slug") == spec.slug]
        if len(matches) != 1:
            raise SourceFetchError(f"missing or duplicate board in index: {spec.slug}")
        entry = matches[0]
        if entry.get("channel") != spec.channel:
            raise SourceFetchError(f"channel mismatch in index for {spec.slug}")
        index_date = _require_str(entry.get("date"), field="index date", slug=spec.slug, allow_empty=False)

        url = f"{self.base_url}/api/{spec.slug}/latest/all.json"
        raw_text = _http_get_bounded(
            client,
            url,
            max_retries=self.max_retries,
            backoff_seconds=self.backoff_seconds,
            sleep_fn=self.sleep_fn,
        )
        raw = self._parse_json_object(raw_text, context=url)
        board_meta = raw.get("board")
        if not isinstance(board_meta, dict):
            raise SourceFetchError(f"missing or invalid 'board' object in {spec.slug}")
        if board_meta.get("slug") != spec.slug or board_meta.get("channel") != spec.channel:
            raise SourceFetchError(f"board mismatch in payload for {spec.slug}")

        payload_date = _require_str(raw.get("date"), field="date", slug=spec.slug, allow_empty=False)
        if payload_date != index_date:
            raise SourceFetchError(f"date mismatch between index and board payload for {spec.slug}")

        raw_categories = raw.get("categories")
        if not isinstance(raw_categories, list):
            raise SourceFetchError(f"missing or invalid 'categories' array in {spec.slug}")
        categories = [c for c in raw_categories if isinstance(c, dict) and c.get("name") == "全部"]
        if len(categories) != 1:
            raise SourceFetchError(f"missing '全部' category for {spec.slug}")

        raw_books = categories[0].get("books")
        if not isinstance(raw_books, list):
            raise SourceFetchError(f"missing or invalid 'books' array in {spec.slug}")

        books: list[BookEntry] = []
        for idx, b in enumerate(raw_books[: spec.expected_books], start=1):
            if not isinstance(b, dict):
                raise SourceFetchError(
                    f"invalid book entry at index {idx} in {spec.slug}: expected object"
                )
            rank_val = b.get("rank")
            if type(rank_val) is not int:
                raise SourceFetchError(
                    f"invalid rank type at index {idx} in {spec.slug}: {rank_val!r}"
                )
            bid = _require_str(b.get("bid"), field="bid", slug=spec.slug, allow_empty=False)
            title = _require_str(b.get("title"), field="title", slug=spec.slug, allow_empty=False)
            books.append(
                BookEntry(
                    rank=rank_val,
                    book_id=bid,
                    title=title,
                    author=_require_str(b.get("author"), field="author", slug=spec.slug),
                    category=_require_str(b.get("category"), field="category", slug=spec.slug),
                    status=_require_str(b.get("status"), field="status", slug=spec.slug),
                    intro=_require_str(b.get("intro"), field="intro", slug=spec.slug),
                    cover=_require_str(b.get("cover"), field="cover", slug=spec.slug),
                    url=_require_str(b.get("bookUrl"), field="bookUrl", slug=spec.slug),
                    metric_text=_require_str(b.get("metricText"), field="metricText", slug=spec.slug),
                )
            )

        board_name = _require_str(entry.get("name"), field="board name", slug=spec.slug) or spec.name
        board_metric = _require_str(entry.get("metric"), field="board metric", slug=spec.slug) or spec.metric

        return BoardCandidate(
            slug=spec.slug,
            name=board_name,
            channel=spec.channel,
            metric=board_metric,
            board_date=payload_date,
            date_meaning="board_period",
            source_name=self.name,
            source_url=url,
            source_updated_at=updated_at,
            fetched_at=self.now_fn().isoformat(),
            books=tuple(books),
            is_historical_baseline=False,
        )


class SourceRegistry:
    """Maps each board slug to an ordered priority list of upstream adapters."""

    def __init__(self, adapters: Iterable[BoardSourceAdapter]) -> None:
        self._adapters = list(adapters)

    def adapters_for(self, spec: BoardSpec) -> list[BoardSourceAdapter]:
        return [adapter for adapter in self._adapters if adapter.supports(spec)]

    def adapter_for(self, spec: BoardSpec) -> BoardSourceAdapter | None:
        matched = self.adapters_for(spec)
        return matched[0] if matched else None
