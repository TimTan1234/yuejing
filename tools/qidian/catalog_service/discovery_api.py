"""Private YueJing discovery actions. Never expose upstream responses or review text."""
from collections import Counter, OrderedDict, deque
from hmac import compare_digest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
import re
from threading import Condition
from contextlib import contextmanager
import time
import unicodedata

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


def amount(value):
    """848768 -> 84.9万, the way Chinese readers count."""
    for unit, name in ((100_000_000, "亿"), (10_000, "万")):
        if value >= unit:
            return f"{value / unit:.1f}".removesuffix(".0") + name
    return str(value)


def cover(book):
    """Some sources' covers stay on the platform's own image host, so only https is required."""
    url = book.get("cover_url") or ""
    return url if re.match(r"https://[a-z0-9.-]+/", url) else ""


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
                unique.setdefault(key, dict(item, cover=cover(row)))
    return list(unique.values())


def profile(book):
    item = card(book)
    if not item or (book.get("availability") or {}).get("state") != "available":
        return {}
    metrics = {m["key"]: m.get("value") for m in book.get("metrics") or [] if not m.get("few_raters")}
    score = metrics.get("score")
    if type(score) not in (int, float) or not 0 < score <= 10 or (item["source"] == "fanqie" and score == 5.8):
        score = None
    count = book.get("source_rating_count") or metrics.get("ratings")
    names = [(n.get("name") or "").strip()[:160] for n in book.get("other_names") or []
             if n.get("kind") in ("former", "source_alias")]
    pace = book.get("pace") or {}
    editions = [card(dict(e, title=book["title"], author=book.get("author"))) for e in book.get("also_on") or []]
    return dict(item, cover=cover(book), updatedAt=book.get("updated_at"),
        aliases=[n for n in dict.fromkeys(names) if n and n != item["title"]][:5],
        editions=[e for e in editions if e],
        pace="近期未更新" if pace.get("paused") else
        f'每周约 {pace["chapters_per_week"]:g} 章' if pace.get("chapters_per_week") else "",
        boards=[f'{" · ".join(filter(None, (b.get("channel_zh"), b["board_zh"])))} 第{b["position"]}名'
                for b in book.get("rankings") or [] if b.get("board_zh")][:6],
        listCount=book.get("booklist_count"),
        genre=zh(book.get("genre")), tags=list(dict.fromkeys(
        zh(t) for t in book.get("tags") or [] if zh(t)))[:10],
        score=score, ratings=count if type(count) is int and count > 0 else None,
        intro=(book.get("synopsis_zh") or "")[:600], chapter=(book.get("latest_chapter") or "")[:160],
        words=book.get("word_count"), chapters=book.get("chapter_count"),
        status={"completed": "完结", "ongoing": "连载"}.get(book.get("status"), ""))


class OptionsExpired(ValueError):
    pass


class Limited(Exception):
    pass


def cache_seconds(action, result):
    if not (result.get("book") or result.get("books") or (result.get("reviews") or {}).get("sample")):
        return 600
    # The book endpoint also includes the current chapter.
    return 1800 if action in ("book", "search") else 86400


MINIMUMS = {"min_recs", "min_fans", "min_reads", "min_score", "min_favs", "min_flowers",
            "min_ratings", "min_pop", "min_likes"}
COMMON = {"status": ["ongoing", "completed"], "updated": ["1m", "3m", "6m", "1y", "2y", "4y"],
          "tagMatch": ["all", "any"]}
FACETS = {"audience", "pov", "access"}
# Upstream records no Chinese name for some figures it sorts by.
SORT_NAMES = {"reads_all": "总阅读"}


def capabilities(data):
    result = {}
    for row in data:
        if row["source"] not in SOURCES:
            continue
        cat = row["catalogue"]
        metrics = [dict(m, zh=m.get("zh") or SORT_NAMES.get(m.get("sort"))) for m in row["metrics"]]
        result[row["source"]] = dict(
            sorts=cat["sorts"], defaultSort=cat["default_sort"], lengths=cat["length_steps"],
            choices={**COMMON, **{f["param"]: f["values"] for f in cat["facets"] if f["param"] in FACETS}},
            minimums={m["min_param"]: m["min_steps"] for m in metrics
                      if m.get("min_param") in MINIMUMS and m.get("min_steps")},
            labels={m["key"]: m["zh"] for m in metrics if m.get("zh")},
            sortLabels={m["sort"]: m["zh"] for m in metrics if m.get("sort") and m.get("zh")})
    return result


def catalog_params(args, options, max_page=50):
    page = args.get("page", 1)
    sort = args.get("sort", options["defaultSort"])
    filters = args.get("filters", {})
    if (args.keys() - {"source", "page", "sort", "filters"} or not isinstance(filters, dict)
            or type(page) is not int or not 1 <= page <= max_page or sort not in options["sorts"]):
        raise ValueError()
    params = dict(page=page, sort=sort, view="full")
    genres = options["genres"]
    choices = dict(options["choices"], genre=list(genres),
                   subgenre=genres.get(filters.get("genre"), []))
    for name, value in filters.items():
        if name in choices and value in choices[name]:
            params["tag_match" if name == "tagMatch" else name] = value
        elif name in ("minWords", "maxWords") and type(value) is int and 0 < value <= 2147483647:
            params["min_words" if name == "minWords" else "max_words"] = value
        elif name == "hideDropped" and type(value) is bool:
            if value:
                params["dropped"] = "hide"
        elif name in ("tags", "excludeTags") and isinstance(value, list) and len(value) <= 10:
            if any(tag not in options["tags"] for tag in value) or len(set(value)) != len(value):
                raise ValueError()
            if value:
                params["tag" if name == "tags" else "tag_not"] = sorted(value)
        elif name == "minimum" and isinstance(value, dict) and value.keys() == {"param", "value"}:
            key, number = value["param"], value["value"]
            if type(number) not in (int, float) or number not in options["minimums"].get(key, []):
                raise ValueError()
            params[key] = str(number).removesuffix(".0")
        else:
            raise ValueError()
    if (params.get("min_words", 0) > params.get("max_words", 2147483647)
            or set(params.get("tag", [])) & set(params.get("tag_not", []))):
        raise ValueError()
    return params


def catalog_page(payload, source, options):
    rows = []
    for book in payload["data"]:
        item = card(book)
        if not item or item["source"] != source:
            continue
        metric = next((f'{options["labels"][m["key"]]} {amount(m["value"])}' for m in book.get("metrics") or []
                       if m["key"] in options["labels"] and not m.get("few_raters")
                       and type(m.get("value")) in (int, float)), "")
        rows.append(dict(item, genre=zh(book.get("genre")), words=book.get("word_count"),
                         updatedAt=book.get("updated_at"), metric=metric,
                         cover=cover(book),
                         status={"ongoing": "连载", "completed": "完结"}.get(book.get("status"), "")))
    page = payload["page"]
    return dict(books=rows, last=page["last"], total=page["total"], capped=page["total_capped"])


def safe_code(value):
    return isinstance(value, str) and re.fullmatch("[a-zA-Z0-9_-]{1,100}", value)


def directory(payload):
    return dict(platforms=SOURCES, boards=[
        dict(code=b["board"], title=b.get("zh") or b["label"], depth=b["depth"],
             default=b["default_channel"], channels={c["channel"]: c.get("zh") or c["label"]
                                                   for c in b["channels"]})
        for b in payload["data"] if safe_code(b["board"]) and b["channels"]])


def collection_page(payload, source, code, board):
    data = payload["data"]
    if data["source"] != source or data["board" if board else "list_id"] != code:
        raise RuntimeError("collection mismatch")
    rows = []
    for entry in data["entries" if board else "members"]:
        book = entry["book"]
        item = card(book)
        if not item or (board and item["source"] != source):
            continue
        row = dict(item, cover=cover(book), words=book.get("word_count"), genre=zh(book.get("genre")))
        if board:
            row.update(position=entry["position"], movement=entry["movement"], change=entry.get("change"))
        else:
            row.update(note=(entry.get("note_zh") or "")[:600], stars=entry.get("curator_score"))
        rows.append(row)
    return dict(books=rows, last=payload["page"]["last"])


def normalized(value, author=False):
    text = unicodedata.normalize("NFKC", value).strip()
    if author:
        text = text.removeprefix("作者:").strip().removesuffix("著").strip()
        return "" if text in ("未知", "佚名", "未知作者") else text
    if text.startswith("《") and text.endswith("》"):
        text = text[1:-1]
    return "".join(text.split())


def progress_rows(payload, ids):
    tracks = []
    for entry in payload["data"]:
        key, status = entry["id"], entry["status"]
        if key not in ids or status not in ("found", "not_found", "moved"):
            raise RuntimeError("unexpected tracking result")
        if status == "not_found":
            tracks.append(dict(id=key, status=status))
            continue
        book = entry["book"]
        item = card(book)
        canonical = entry["canonical_id"] if status == "moved" else key
        if not item or canonical != f'{item["source"]}:{item["id"]}':
            continue
        state = (book.get("availability") or {}).get("state")
        pace = book.get("pace") or {}
        if state == "removed_at_source":
            label = "平台已下架"
        elif state != "available":
            continue
        elif book.get("status") == "completed":
            label = "平台已完结"
        elif pace.get("paused"):
            label = "近期停更"
        elif pace.get("chapters_per_week"):
            label = f'约每周 {amount(pace["chapters_per_week"])} 章'
        else:
            label = ""
        tracks.append(dict(id=key, status=status, canonical=canonical, url=item["url"], label=label))
    return dict(tracks=tracks)


class Discovery:
    def __init__(self, client, clock=time.monotonic):
        self.client, self.clock = client, clock
        self.queue = Condition()
        self.waiting = [0, 0, 0]
        self.busy = False
        self.cache = OrderedDict()
        self.validations = {}
        self.calls = deque()
        self.pause_until = self.reset = self.list_checked = 0
        self.remaining = self.listed = self.free = 0
        self.thresholds = [int(os.getenv("DISCOVERY_" + name, default)) for name, default in
                           zip(("INTERACTIVE", "PREFETCH", "BACKGROUND"), (725, 1200, 1800))]

    @contextmanager
    def slot(self, tier):
        with self.queue:
            self.waiting[tier] += 1
            try:
                if not self.queue.wait_for(lambda: not self.busy and not any(self.waiting[:tier]), 2):
                    raise Limited()
                self.busy = True
            finally:
                self.waiting[tier] -= 1
        try:
            yield
        finally:
            with self.queue:
                self.busy = False
                self.queue.notify_all()

    def upstream(self, path, params, tier, etag=None):
        now = self.clock()
        while self.calls and self.calls[0] <= now - 60:
            self.calls.popleft()
        if path != "limits/me" and now < self.reset and self.remaining < self.thresholds[tier]:
            raise Limited("daily")
        if len(self.calls) >= 40 or now < self.pause_until:
            raise Limited()
        self.calls.append(now)
        response = self.client.get(path, params=params, headers={"If-None-Match": etag} if etag else {})
        remaining = response.headers.get("RateLimit-Remaining", "")
        if remaining.isdigit():
            self.remaining = int(remaining)
            self.reset = now + int(response.headers.get("RateLimit-Reset", "3600"))
        if response.status_code == 429:
            if remaining == "0":
                raise Limited("daily")
            retry = response.headers.get("Retry-After", "")
            self.pause_until = now + (int(retry) if retry.isdigit() else 60)
            raise Limited()
        if response.status_code == 400:
            raise ValueError()
        if response.status_code not in (304, 404):
            response.raise_for_status()
        return response

    def usage(self):
        data = self.upstream("limits/me", {}, 0).json()["data"]
        self.listed, self.free = data["listed_today"], data["listed_free"]
        self.list_checked = self.clock() + 300
        self.remaining = data["remaining"]
        if self.reset <= self.clock():
            self.reset = self.clock() + 300
        return dict(remaining=self.remaining, listed=self.listed, free=self.free)

    def remember(self, key, until, result, etag=None):
        self.cache[key] = (until, result, etag)
        self.cache.move_to_end(key)
        if len(self.cache) > 256:
            self.cache.popitem(last=False)

    def cached(self, path, params, transform, ttl, tier=0, variant=""):
        key = path + variant, json.dumps(params, sort_keys=True)
        if tier == 2 and self.clock() >= self.reset:
            with self.slot(tier):
                now = self.clock()
                until, result, _ = self.cache.get(key, (0, None, None))
                if now < until:
                    return result
                if now >= self.reset:
                    self.usage()
        # Give interactive requests a turn after the free quota check.
        with self.slot(tier):
            now = self.clock()
            until, result, etag = self.cache.get(key, (0, None, None))
            if now < until:
                return result
            if path.endswith("/books") and now >= self.list_checked:
                self.usage()
            response = self.upstream(path, params, tier, etag)
            if response.status_code == 404 and variant == "#match":
                result, etag = {}, None
            elif response.status_code == 404 and ("like" in params or "/booklists" in path or
                                                "/rankings" in path or path.endswith(("/similar", "/novels-like"))):
                reason = response.json()["error"]["code"]
                result = dict(books=[], reason="not_supported" if reason == "not_supported" else "not_found")
                etag = None
            elif response.status_code != 304:
                response.raise_for_status()
                payload = response.json()
                result = transform(payload)
                etag = response.headers.get("ETag")
                if "page" in payload:
                    self.listed += payload["page"]["count"]
            elif result is None:
                raise RuntimeError()
            seconds = ttl if isinstance(ttl, int) else cache_seconds(ttl, result)
            self.remember(key, now + seconds, result, etag)
            return result

    def options(self, source, tier=0):
        sources = self.cached("sources", {}, lambda p: capabilities(p["data"]), 86400, tier)
        if source not in sources:
            raise ValueError()
        genres = self.cached(source + "/genres", {}, lambda p: {
            g["zh"]: [s["zh"] for s in g["subgenres"]] for g in p["data"]}, 86400, tier)
        tags = self.cached(source + "/tags", {}, lambda p: [t["zh"] for t in p["data"]], 86400, tier)
        result = dict(sources[source], platforms={s: SOURCES[s] for s in sources}, genres=genres, tags=tags)
        with self.slot(tier):
            paths = ("sources", source + "/genres", source + "/tags")
            until = min(self.cache[(path, "{}")][0] for path in paths)
            self.validations[source] = until, result
        return result

    def match(self, args):
        title, author = args.get("title"), args.get("author", "")
        if (args.keys() - {"title", "author"} or not isinstance(title, str) or not isinstance(author, str)
                or not 1 <= len(title.strip()) <= 100 or len(author) > 80):
            raise ValueError()
        title, author = normalized(title), normalized(author, True)
        if not title:
            raise ValueError()
        key = "match", (title, author)
        with self.slot(2):
            until, result, _ = self.cache.get(key, (0, None, None))
            if self.clock() < until:
                return result

        def candidates(p):
            return dict(rows=[card(b) for b in p["data"] if normalized(zh(b.get("title"))) == title],
                        truncated=len(p["data"]) >= 25)

        search = self.cached("search", dict(q=title, limit=25), candidates, 21600, 2)
        rows = [r for r in search["rows"] if r and (not author or normalized(r["author"], True) == author)]
        result = dict(book=None)
        if len(rows) > 1 or (not author and (search["truncated"] or None in search["rows"])):
            result["reason"] = "ambiguous"
        elif len(rows) == 1:
            row = rows[0]
            book = self.cached(f'books/{row["source"]}/{row["id"]}', {},
                               lambda p: profile(p["data"]), 21600, 2, "#match")
            if (book and (book["source"], book["id"]) == (row["source"], row["id"])
                    and normalized(book["title"]) == title
                    and normalized(book["author"], True) == normalized(row["author"], True)):
                result["book"] = {k: book[k] for k in (
                    "source", "platform", "id", "url", "title", "author", "cover", "intro", "genre", "status")}
            elif not author:
                result["reason"] = "ambiguous"
        with self.slot(2):
            self.remember(key, self.clock() + (86400 if result["book"] else 21600), result)
        return result

    def run(self, action, args):
        if action == "match":
            return self.match(args)
        if action == "track":
            ids = args.get("ids")
            if (args.keys() != {"ids"} or not isinstance(ids, list) or not 1 <= len(ids) <= 50
                    or any(not isinstance(k, str) or not re.fullmatch("[a-z0-9]+:[0-9]{1,24}", k)
                           or k.split(":")[0] not in SOURCES for k in ids)):
                raise ValueError()
            return self.cached("books", {"ids": ",".join(sorted(set(ids)))},
                               lambda p: progress_rows(p, ids), 43200, 2)
        source, raw = args.get("source"), args.get("id")
        if action == "usage" and not args:
            with self.slot(0):
                return self.usage()
        if action == "search":
            mode, term = args.get("mode", "q"), args.get("query")
            if mode not in ("q", "author") or not isinstance(term, str) or not 1 <= len(term.strip()) <= 100:
                raise ValueError()
            return self.cached("search", {mode: term.strip(), "limit": 10},
                               lambda p: {"books": cards(p["data"])}, action)
        if not isinstance(source, str) or source not in SOURCES:
            raise ValueError()
        if action == "options" and not args.keys() - {"source", "prefetch"}:
            return {"options": self.options(source, int(args.get("prefetch") == "true"))}
        tier = 1 if args.get("prefetch") == "true" else 0
        if action in ("boards", "board", "lists", "list"):
            fields = {"boards": set(), "board": {"board", "channel", "page"},
                      "lists": {"id", "page"}, "list": {"listId", "page"}}
            page = args.get("page", 1)
            if args.keys() - fields[action] - {"source"} or type(page) is not int or not 1 <= page <= 10000:
                raise ValueError()
            if action in ("boards", "board"):
                code, channel = args.get("board"), args.get("channel")
                if action == "board" and (not safe_code(code) or not isinstance(channel, str)):
                    raise ValueError()
                index = self.cached(source + "/rankings", {}, directory, 21600)
                if action == "boards" or index.get("reason"):
                    return index
                if not any(b["code"] == code and channel in b["channels"] and (page-1)*50 < b["depth"]
                           for b in index["boards"]):
                    raise ValueError()
                return self.cached(f"{source}/rankings/{code}", dict(page=page, channel=channel, view="full"),
                                   lambda p: collection_page(p, source, code, True), 3600)
            code = args.get("listId")
            if (action == "list" and not safe_code(code)) or (action == "lists" and
                    (not isinstance(raw, str) or not re.fullmatch("[0-9]{1,24}", raw))):
                raise ValueError()
            if source in ("zongheng", "shuqi"):
                return dict(reason="not_supported")
            if action == "lists":
                return self.cached(source + "/booklists", dict(contains=f"{source}:{raw}", page=page),
                    lambda p: dict(last=p["page"]["last"], lists=[
                        dict(source=source, id=b["list_id"], title=zh(b["title"])[:160])
                        for b in p["data"] if b["source"] == source and safe_code(b["list_id"]) and zh(b["title"])]),
                    21600)
            return self.cached(f"{source}/booklists/{code}", dict(page=page, view="full"),
                               lambda p: collection_page(p, source, code, False), 21600)
        if action in ("catalog", "like"):
            like = action == "like"
            if like:
                if not isinstance(raw, str) or not re.fullmatch("[0-9]{1,24}", raw):
                    raise ValueError()
                args = {k: v for k, v in args.items() if k not in ("id", "prefetch")}
            # A cold server must not spend units validating untrusted filters.
            until, options = self.validations.get(source, (0, None))
            if self.clock() >= until:
                raise OptionsExpired()
            params = catalog_params(args, options, 120 if like else 50)
            if like:
                params["like"] = f"{source}:{raw}"
            result = self.cached(source + "/books", params, lambda p: catalog_page(p, source, options),
                                 21600 if like else 3600, tier)
            return dict(result, manual=self.free > 0 and self.listed + 50 >= self.free)
        if action not in ("book", "reviews", "similar") or not isinstance(raw, str) or not re.fullmatch("[0-9]{1,24}", raw):
            raise ValueError()

        def edition(suffix, transform):
            def checked(payload):
                data = payload["data"]
                if (data.get("source"), str(data.get("source_book_id"))) != (source, raw):
                    raise RuntimeError("edition mismatch")
                return transform(data)
            return self.cached(f"books/{source}/{raw}{suffix}", {}, checked, action, tier)

        if action == "book":
            return edition("", lambda b: {"book": profile(b) or None})
        if action == "reviews":
            return edition("/comments", lambda b: {"reviews": reputation(b["comments"])})
        def matches(b):
            return {"books": cards(b["books"], (source, raw))[:8]}
        if source not in ("jjwxc", "ciweimao", "changpei", "shuqi"):
            result = edition("/similar", matches)
            if result["books"]:
                return dict(result, reason="平台相似推荐")
        return dict(edition("/novels-like", matches), reason="读者共同收藏")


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
            if not 1 <= size <= 8192:
                return self.reply(400)
            data = json.loads(self.rfile.read(size))
            if not isinstance(data, dict) or not self.path.startswith("/discovery/v1/"):
                return self.reply(400)
            result = self.server.api.run(self.path.removeprefix("/discovery/v1/"), data)
        except Limited as error:
            return self.reply(429, {"reason": str(error) or "retry"})
        except OptionsExpired:
            return self.reply(400, {"reason": "options"})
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
