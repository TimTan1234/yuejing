from __future__ import annotations

import json
import logging
import re
import sqlite3
import threading
import time
import unicodedata
from collections import OrderedDict
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Callable
from urllib.parse import parse_qs, quote, urlparse

import httpx
from bs4 import BeautifulSoup

logger = logging.getLogger("qidian.cover_lookup")

QIDIAN_MOBILE_USER_AGENT = (
    "Mozilla/5.0 (Linux; Android 14; Pixel 7) "
    "AppleWebKit/537.36 (KHTML, like Gecko) "
    "Chrome/131.0.0.0 Mobile Safari/537.36"
)
QIDIAN_BOOK_ID_RE = re.compile(r"^[0-9]{5,12}$")
MAX_TITLE_LEN = 80
MAX_AUTHOR_LEN = 60
MAX_RESULTS = 10
CACHE_MAX_ENTRIES = 500
CACHE_HIT_TTL_SECONDS = 24 * 3600
CACHE_MISS_TTL_SECONDS = 3600
MIN_UPSTREAM_INTERVAL_SECONDS = 1.0


def normalize_title(raw: str) -> str:
    text = unicodedata.normalize("NFKC", raw).strip()
    if text.startswith("《") and text.endswith("》") and len(text) > 2:
        text = text[1:-1]
    return "".join(ch for ch in text if not ch.isspace())


def normalize_author(raw: str) -> str:
    text = unicodedata.normalize("NFKC", raw).strip()
    if text.startswith("作者:"):
        text = text[3:].strip()
    if text.startswith("作者："):
        text = text[3:].strip()
    if text.endswith("著"):
        text = text[:-1].strip()
    if text in {"未知", "佚名", "未知作者"}:
        return ""
    return text


def _strip_html(raw: str) -> str:
    if "<" not in raw:
        return raw.strip()
    return BeautifulSoup(raw, "html.parser").get_text("", strip=True)


def parse_qidian_mobile_search_html(html: str) -> list[dict[str, str]]:
    """Parse m.qidian.com/soushu/<kw>.html vite-plugin-ssr_pageContext records."""
    soup = BeautifulSoup(html, "html.parser")
    script = soup.find("script", id="vite-plugin-ssr_pageContext")
    if script is None or not script.string:
        return []
    try:
        payload = json.loads(script.string)
    except json.JSONDecodeError:
        return []
    page_data = (
        payload.get("pageContext", {})
        .get("pageProps", {})
        .get("pageData", {})
    )
    book_info = page_data.get("bookInfo")
    if not isinstance(book_info, dict):
        return []
    records = book_info.get("records")
    if not isinstance(records, list):
        return []

    seen: set[str] = set()
    books: list[dict[str, str]] = []
    for item in records:
        if not isinstance(item, dict):
            continue
        raw_id = item.get("bid") or item.get("bookId")
        book_id = str(raw_id).strip() if raw_id is not None else ""
        if not QIDIAN_BOOK_ID_RE.match(book_id) or book_id in seen:
            continue
        raw_title = item.get("bName") or item.get("bookName") or ""
        raw_author = item.get("bAuth") or item.get("authorName") or ""
        title = _strip_html(str(raw_title))
        author = _strip_html(str(raw_author))
        if not title:
            continue
        seen.add(book_id)
        books.append({"id": book_id, "title": title, "author": author})
        if len(books) >= MAX_RESULTS:
            break
    return books


def _filter_exact(books: list[dict[str, str]], title: str, author: str) -> list[dict[str, str]]:
    norm_title = normalize_title(title)
    norm_author = normalize_author(author)
    if not norm_title:
        return []
    out: list[dict[str, str]] = []
    for b in books:
        if not QIDIAN_BOOK_ID_RE.match(b.get("id", "")):
            continue
        if normalize_title(b.get("title", "")) != norm_title:
            continue
        if norm_author and normalize_author(b.get("author", "")) != norm_author:
            continue
        out.append(b)
    return out


class QidianCoverLookupService:
    """Lightweight Qidian bookId lookup: local SQLite -> in-memory TTL cache -> m.qidian.com/soushu."""

    def __init__(
        self,
        db_path: Path | None = None,
        timeout: float = 8.0,
        fetch_html: Callable[[str], str] | None = None,
        clock: Callable[[], float] = time.monotonic,
    ) -> None:
        self.db_path = db_path
        self.timeout = timeout
        self._fetch_html = fetch_html or self._default_fetch_html
        self._clock = clock
        self._cache_lock = threading.Lock()
        self._cache: OrderedDict[tuple[str, str], tuple[float, list[dict[str, str]]]] = OrderedDict()
        self._rate_lock = threading.Lock()
        self._last_upstream_at: float = 0.0

    def lookup(self, title: str, author: str = "") -> list[dict[str, str]]:
        norm_title = normalize_title(title)
        norm_author = normalize_author(author)
        if not norm_title:
            return []

        # 1. Local SQLite lookup (zero upstream traffic for books already seen on charts)
        db_hits = self._lookup_sqlite(norm_title, norm_author)
        if db_hits:
            return db_hits

        # 2. In-memory TTL cache
        cache_key = (norm_title, norm_author)
        now = self._clock()
        with self._cache_lock:
            cached = self._cache.get(cache_key)
            if cached is not None:
                expires_at, books = cached
                if now < expires_at:
                    self._cache.move_to_end(cache_key)
                    return list(books)
                self._cache.pop(cache_key, None)

        # 3. Polite rate-limited upstream query to m.qidian.com/soushu/<title>.html
        html = self._fetch_with_rate_limit(title.strip())
        parsed = parse_qidian_mobile_search_html(html)
        matches = _filter_exact(parsed, title, author)

        ttl = CACHE_HIT_TTL_SECONDS if matches else CACHE_MISS_TTL_SECONDS
        with self._cache_lock:
            self._cache[cache_key] = (self._clock() + ttl, list(matches))
            self._cache.move_to_end(cache_key)
            while len(self._cache) > CACHE_MAX_ENTRIES:
                self._cache.popitem(last=False)

        return matches

    def _lookup_sqlite(self, norm_title: str, norm_author: str) -> list[dict[str, str]]:
        if self.db_path is None or not self.db_path.exists():
            return []
        try:
            conn = sqlite3.connect(f"file:{self.db_path}?mode=ro", uri=True, timeout=2.0)
            try:
                rows = conn.execute(
                    "SELECT book_id, title, author FROM books WHERE title = ?",
                    (norm_title,),
                ).fetchall()
            finally:
                conn.close()
        except sqlite3.Error as exc:
            logger.debug("sqlite_lookup_skipped error=%s", exc)
            return []

        candidates = [
            {"id": str(r[0]), "title": str(r[1] or ""), "author": str(r[2] or "")}
            for r in rows
        ]
        return _filter_exact(candidates, norm_title, norm_author)

    def _fetch_with_rate_limit(self, title: str) -> str:
        with self._rate_lock:
            now = self._clock()
            wait = MIN_UPSTREAM_INTERVAL_SECONDS - (now - self._last_upstream_at)
            if wait > 0:
                time.sleep(wait)
            self._last_upstream_at = self._clock()
        return self._fetch_html(title)

    def _default_fetch_html(self, title: str) -> str:
        url = f"https://m.qidian.com/soushu/{quote(title, safe='')}.html"
        headers = {
            "User-Agent": QIDIAN_MOBILE_USER_AGENT,
            "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept-Language": "zh-CN,zh;q=0.9",
        }
        with httpx.Client(timeout=self.timeout, follow_redirects=True) as client:
            resp = client.get(url, headers=headers)
            resp.raise_for_status()
            return resp.text


def create_cover_lookup_server(
    host: str,
    port: int,
    service: QidianCoverLookupService,
) -> ThreadingHTTPServer:
    class Handler(BaseHTTPRequestHandler):
        def do_GET(self) -> None:  # noqa: N802
            parsed = urlparse(self.path)
            if parsed.path in {"/health", "/healthz"}:
                self._send_json(200, {"status": "ok"}, cache_seconds=0)
                return
            if parsed.path not in {"/qidian/cover-lookup", "/cover-lookup"}:
                self._send_json(404, {"error": "not_found"}, cache_seconds=0)
                return

            params = parse_qs(parsed.query)
            title = (params.get("title") or [""])[0].strip()
            author = (params.get("author") or [""])[0].strip()
            if not title or len(title) > MAX_TITLE_LEN or len(author) > MAX_AUTHOR_LEN:
                self._send_json(400, {"books": []}, cache_seconds=0)
                return

            try:
                books = service.lookup(title=title, author=author)
            except Exception as exc:
                logger.warning("cover_lookup_upstream_failed title=%s error=%s", title, exc)
                self._send_json(502, {"books": []}, cache_seconds=0)
                return

            self._send_json(200, {"books": books}, cache_seconds=3600 if books else 300)

        def log_message(self, format: str, *args: object) -> None:
            logger.info("http %s - %s", self.address_string(), format % args)

        def _send_json(self, code: int, body: dict, cache_seconds: int) -> None:
            raw = json.dumps(body, ensure_ascii=False).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            self.send_header("X-Content-Type-Options", "nosniff")
            if cache_seconds > 0:
                self.send_header("Cache-Control", f"public, max-age={cache_seconds}")
            else:
                self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(raw)

    return ThreadingHTTPServer((host, port), Handler)
