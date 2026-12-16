"""Private YueJing discovery actions. Never expose upstream responses or review text."""
from collections import Counter, OrderedDict, deque
from hmac import compare_digest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
import re
from threading import Lock
import time

import httpx

SOURCES = dict(qidian="起点", fanqie="番茄", jjwxc="晋江", faloo="飞卢", qimao="七猫",
               zongheng="纵横", seventeenk="17K", sfacg="SF轻小说", ciweimao="刺猬猫",
               changpei="长佩", shuqi="书旗")
TOPICS = {"人物": "人物|人设|角色|主角|配角", "情节": "剧情|情节|反转|伏笔",
          "节奏": "节奏|拖沓|注水|水文", "设定": "设定|世界观|脑洞",
          "文笔": "文笔|描写|文风", "更新": "更新|断更|催更", "结局": "结局|烂尾|收尾"}
POSITIVE = re.compile("(?<!不)(?:好看|喜欢|精彩|推荐|优秀|流畅|惊艳|过瘾|好评|值得一读)")
NEGATIVE = re.compile("不好看|不喜欢|不推荐|难看|失望|拖沓|无聊|劝退|烂尾|弃书|太水|差评")


def zh(value):
    return str(value.get("zh") or "").strip() if isinstance(value, dict) else ""


def reputation(comments):
    """Count explicit phrases, not inferred sentiment or platform ratings."""
    seen, topics, signals = set(), Counter(), Counter()
    for row in comments[:20]:
        body = zh(row.get("content")) or zh(row.get("title"))
        body = re.sub(r"\s+", "", body)
        if not body or body in seen or not re.search("[一-鿿]", body):
            continue
        seen.add(body)
        topics.update(name for name, pattern in TOPICS.items() if re.search(pattern, body))
        pos, neg = bool(POSITIVE.search(body)), bool(NEGATIVE.search(body))
        signals["mixed" if pos and neg else "positive" if pos else "negative" if neg else "other"] += 1
    return {"sample": len(seen), "topics": dict(topics.most_common(5)), **signals}


def card(book):
    source = book.get("source")
    raw = str(book.get("source_book_id", ""))
    url = book.get("url") or ""
    if (source not in SOURCES or not re.fullmatch("[0-9]{1,24}", raw)
            or not re.fullmatch(rf"https://daosearch\.io/{source}/book/{raw}(?:/[a-zA-Z0-9_-]{{1,240}})?/?", url)
            or book.get("mature") or not zh(book.get("title"))):
        return None
    return dict(source=source, platform=SOURCES[source], id=raw, url=url,
                title=zh(book["title"])[:160], author=zh(book.get("author"))[:80])


def cards(rows, exclude=None):
    unique = {}
    for row in rows:
        item = card(row)
        if item:
            key = (item["source"], item["id"])
            if key != exclude:
                unique.setdefault(key, item)
    return list(unique.values())


def profile(book):
    item = card(book)
    if not item or (book.get("availability") or {}).get("state") != "available":
        return {}
    metrics = {m["key"]: m.get("value") for m in book.get("metrics") or []}
    score = metrics.get("score")
    if type(score) not in (int, float) or not 0 < score <= 10 or (item["source"] == "fanqie" and score == 5.8):
        score = None
    count = book.get("source_rating_count") or metrics.get("ratings")
    return dict(item, genre=zh(book.get("genre")), tags=list(dict.fromkeys(
        zh(t) for t in book.get("tags") or [] if zh(t)))[:10],
        score=score, ratings=count if type(count) is int and count > 0 else None,
        intro=(book.get("synopsis_zh") or "")[:600], chapter=(book.get("latest_chapter") or "")[:160],
        words=book.get("word_count"), chapters=book.get("chapter_count"),
        status={"completed": "完结", "ongoing": "连载"}.get(book.get("status"), ""))


class Limited(Exception):
    pass


def cache_seconds(action, result):
    if not (result.get("book") or result.get("books") or (result.get("reviews") or {}).get("sample")):
        return 600
    # The book endpoint also includes the current chapter.
    return 1800 if action in ("book", "search") else 86400


class Discovery:
    def __init__(self, client, clock=time.monotonic):
        self.client, self.clock = client, clock
        self.lock = Lock()
        self.cache = OrderedDict()
        self.calls = deque()
        self.pause_until = 0

    def fetch(self, path, **params):
        now = self.clock()
        while self.calls and self.calls[0] <= now - 60:
            self.calls.popleft()
        if len(self.calls) >= 20 or now < self.pause_until:
            raise Limited()
        self.calls.append(now)
        response = self.client.get(path, params=params)
        remaining = response.headers.get("RateLimit-Remaining", "")
        if remaining.isdigit() and int(remaining) <= 725:
            self.pause_until = now + 3600
        if response.status_code == 429:
            retry = response.headers.get("Retry-After", "")
            self.pause_until = now + (int(retry) if retry.isdigit() else 60)
            raise Limited()
        response.raise_for_status()
        return response.json()["data"]

    def run(self, action, args):
        if action == "search":
            mode = args.get("mode", "q")
            term = args.get("query")
            if mode not in ("q", "author") or not isinstance(term, str) or not 1 <= len(term.strip()) <= 100:
                raise ValueError()
            key = (action, mode, term.strip())
        else:
            source, raw = args.get("source"), args.get("id")
            if (action not in ("book", "reviews", "similar") or not isinstance(source, str)
                    or source not in SOURCES or not isinstance(raw, str) or not re.fullmatch("[0-9]{1,24}", raw)):
                raise ValueError()
            key = (action, source, raw)
        if not self.lock.acquire(timeout=2):
            raise Limited()
        try:
            now = self.clock()
            if key in self.cache and now < self.cache[key][0]:
                return self.cache[key][1]
            result = self.compute(*key)
            self.cache[key] = (now + cache_seconds(action, result), result)
            self.cache.move_to_end(key)
            if len(self.cache) > 256:
                self.cache.popitem(last=False)
            return result
        finally:
            self.lock.release()

    def compute(self, action, source, raw):
        if action == "search":
            return {"books": cards(self.fetch("search", **{source: raw}, limit=10))}
        def edition(suffix=""):
            result = self.fetch(f"books/{source}/{raw}{suffix}")
            if (result.get("source"), str(result.get("source_book_id"))) != (source, raw):
                raise RuntimeError("edition mismatch")
            return result
        if action == "book":
            return {"book": profile(edition()) or None}
        if action == "reviews":
            return {"reviews": reputation(edition("/comments")["comments"])}
        matches = []
        if source not in ("jjwxc", "ciweimao", "changpei", "shuqi"):
            matches = cards(edition("/similar")["books"], (source, raw))
        if matches:
            return {"books": matches[:8], "reason": "平台相似推荐"}
        return {"books": cards(edition("/novels-like")["books"], (source, raw))[:8], "reason": "读者共同收藏"}


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, status, data=None):
        payload = json.dumps(data or {}, ensure_ascii=False, allow_nan=False).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def do_POST(self):
        self.connection.settimeout(10)
        if not compare_digest(self.headers.get("Authorization", "").encode(), self.server.auth):
            return self.reply(401)
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 1 <= size <= 1024:
                return self.reply(400)
            data = json.loads(self.rfile.read(size))
            if not isinstance(data, dict) or not self.path.startswith("/discovery/v1/"):
                return self.reply(400)
            result = self.server.api.run(self.path.removeprefix("/discovery/v1/"), data)
        except Limited:
            return self.reply(429)
        except (ValueError, TypeError):
            return self.reply(400)
        except (httpx.HTTPError, RuntimeError, KeyError, AttributeError):
            return self.reply(502)
        self.reply(200, result)


if __name__ == "__main__":
    key = os.environ.get("DAOSEARCH_KEY", "").strip()
    token = os.environ.get("YUEJING_DISCOVERY_TOKEN", "").strip()
    if not key or len(token) < 24 or token == key or token.startswith("ds_") or not token.isascii():
        raise SystemExit("Configure DAOSEARCH_KEY and a separate long YUEJING_DISCOVERY_TOKEN")
    with httpx.Client(base_url="https://daosearch.io/api/v1/", timeout=6, follow_redirects=False,
                      headers={"Authorization": "Bearer " + key, "User-Agent": "YueJingCatalog/1.0"}) as client:
        server = ThreadingHTTPServer(("0.0.0.0", 18083), Handler)
        server.auth = ("Bearer " + token).encode()
        server.api = Discovery(client)
        server.serve_forever()
