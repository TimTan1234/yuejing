import json
from pathlib import Path
import sys
import threading
import unittest

import httpx

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from catalog_service.discovery_api import (
    Discovery, Handler, capabilities, Limited, ThreadingHTTPServer, amount, card, profile, reputation,
)


def book(raw="123", source="qidian"):
    return dict(source=source, source_book_id=raw, url=f"https://daosearch.io/{source}/book/{raw}/demo",
                title={"zh": "样书"}, author={"zh": "某作者"}, availability={"state": "available"})


class DiscoveryApiTest(unittest.TestCase):
    def setUp(self):
        self.responses = []
        self.requests = []
        self.now = 0
        self.client = httpx.Client(base_url="https://daosearch.io/api/v1/", transport=httpx.MockTransport(self.send))
        self.addCleanup(self.client.close)
        self.api = Discovery(self.client, lambda: self.now)
        self.args = {"source": "qidian", "id": "123"}

    def send(self, req):
        self.requests.append(req.url)
        self.headers = req.headers
        data = self.responses.pop(0)
        return data if isinstance(data, httpx.Response) else httpx.Response(200, json={"data": data})

    def options(self):
        self.responses = [[dict(source="fanqie", catalogue=dict(
            sorts=["reads", "score"], default_sort="reads", length_steps=[1000000],
            facets=[dict(param="audience", values=["female"])]),
            metrics=[dict(key="score", sort="score", zh="评分", min_param="min_score", min_steps=[9.5])])],
            [dict(zh="历史", subgenres=[dict(zh="架空")])], [dict(zh=t) for t in ["种田", "系统", "后宫"]]]
        return self.api.run("options", {"source": "fanqie"})["options"]

    def test_whitelist_before_catalog_request(self):
        self.options()
        for filters in [dict(access="free"), dict(pov="女主"), dict(tags=["未知"]),
                        dict(tags=["系统"] * 11), dict(tags=["系统"], excludeTags=["系统"]),
                        dict(minWords=True), dict(subgenre="架空"), dict(minWords=3, maxWords=2),
                        dict(minimum=dict(param="min_score", value=9)), dict(unknown=1)]:
            with self.assertRaises(ValueError):
                self.api.run("catalog", dict(source="fanqie", filters=filters))
        self.assertEqual(len(self.requests), 3)

    def test_catalog_pagination_and_credit(self):
        self.options()
        row = dict(book(source="fanqie"), mature=False, synopsis_excerpt="omit",
                   metrics=[dict(key="score", value=8, few_raters=True)])
        rows = [row, dict(row, mature=True), dict(row, title={"en": "omit"})]
        self.responses = [dict(remaining=3000, listed_today=948, listed_free=1000)] + [
            httpx.Response(200, json=dict(data=rows, page=dict(count=3, total=58, total_capped=False, last=2)))
            for _ in range(2)]
        args = dict(source="fanqie", filters=dict(tags=["种田", "系统"], excludeTags=["后宫"],
                    status="completed", minWords=1000000, minimum=dict(param="min_score", value=9.5)))
        result = self.api.run("catalog", args)
        params = self.requests[-1].params
        self.assertEqual(params.get_list("tag"), ["种田", "系统"])
        for k, v in dict(view="full", tag_not="后宫", status="completed", min_words="1000000", min_score="9.5").items():
            self.assertEqual(params[k], v)
        self.assertEqual(len(result["books"]), 1)
        self.assertEqual(result["books"][0]["metric"], "")
        self.assertEqual(result["books"][0]["url"], row["url"])
        self.assertNotIn("omit", str(result))
        self.assertTrue(result["manual"])
        self.assertEqual(result["last"], 2)
        self.api.run("catalog", dict(args, page=2))
        self.assertEqual(self.requests[-1].params["page"], "2")

    def test_cached_page_needs_no_usage_check(self):
        self.options()
        self.responses = [dict(remaining=3000, listed_today=0, listed_free=1000), httpx.Response(200, json=dict(
            data=[dict(book(source="fanqie"), metrics=[])], page=dict(count=1, total=1, total_capped=False, last=1)))]
        first = self.api.run("catalog", {"source": "fanqie"})
        self.now = 301
        self.assertEqual(first, self.api.run("catalog", {"source": "fanqie"}))

    def test_sort_without_chinese_name_gets_one(self):
        row = dict(source="fanqie", catalogue=dict(sorts=["reads_all"], default_sort="reads_all", length_steps=[], facets=[]),
                   metrics=[dict(key="reads_all_time", zh=None, sort="reads_all")])
        self.assertEqual(capabilities([row])["fanqie"]["sortLabels"], {"reads_all": "总阅读"})

    def test_etag_renewal(self):
        self.responses = [httpx.Response(200, headers={"ETag": '"v1"'}, json={"data": book()}),
                          httpx.Response(304)]
        first = self.api.run("book", self.args)
        self.now = 1801
        self.assertEqual(first, self.api.run("book", self.args))
        self.assertEqual(self.headers["If-None-Match"], '"v1"')
        self.assertEqual(first, self.api.run("book", self.args))
        self.assertEqual(len(self.requests), 2)

    def test_tiers_and_uncached_usage(self):
        self.responses = [dict(remaining=1300, listed_today=0, listed_free=0),
                          dict(remaining=950, listed_today=0, listed_free=0), book(),
                          dict(remaining=100, listed_today=0, listed_free=0)]
        self.api.run("usage", {})
        with self.assertRaisesRegex(Limited, "daily"):
            self.api.cached("test", {}, dict, 60, tier=2)
        self.api.run("usage", {})
        with self.assertRaisesRegex(Limited, "daily"):
            self.api.run("book", dict(self.args, prefetch="true"))
        self.api.run("book", self.args)
        self.api.run("usage", {})
        with self.assertRaisesRegex(Limited, "daily"):
            self.api.run("search", {"query": "测试"})
        self.assertEqual(len(self.requests), 4)

    def test_hot_comments_counted_once_no_raw_text(self):
        rows = [{"content": {"zh": text}} for text in
                ["不推荐，剧情拖沓", "不推荐，剧情拖沓", "人物精彩，结局烂尾", "文笔流畅", "催更", "abc"]]
        result = reputation(rows)
        self.assertEqual(result["sample"], 4)
        for key in ("positive", "negative", "mixed", "other"):
            self.assertEqual(result[key], 1)
        self.assertEqual(result["topics"]["情节"], 1)
        self.assertNotIn("剧情拖沓", json.dumps(result, ensure_ascii=False))

    def test_profile_omit_unknown_or_placeholder_scores(self):
        b = book(source="fanqie")
        for value in (0, 5.8, 11, "9.9", None):
            self.assertIsNone(profile(dict(b, metrics=[dict(key="score", value=value)]))["score"])
        result = profile(dict(b, tags=[{"zh": "奇幻"}]*2, metrics=[dict(key="score", value=9.3)]))
        self.assertEqual(result["tags"], ["奇幻"])
        self.assertEqual(result["score"], 9.3)
        self.assertFalse(profile(dict(b, mature=True)))
        self.assertIsNone(card(dict(b, url="https://example.org")))

    def test_profile_detail_fields(self):
        b = dict(book(source="fanqie"), cover_url="https://p3-novel.byteimg.com/novel-pic/1~tplv-resize:480:0.jpeg", booklist_count=3,
                 pace=dict(chapters_per_week=14.0, paused=False, days=90),
                 rankings=[dict(board_zh="阅读榜", channel_zh="男频", position=4), dict(board_zh=None, position=1)],
                 other_names=[dict(name=n, kind=k) for n, k in [
                     ("旧名", "former"), ("样书", "former"), ("别名", "source_alias"), ("旧名", "source_alias"),
                     (None, "rt"), ("Nick", "nickname")]],
                 also_on=[dict(source="qimao", source_book_id="9", url="https://daosearch.io/qimao/book/9/demo"),
                          dict(source="unknown", source_book_id="9", url="https://daosearch.io/unknown/book/9")])
        result = profile(b)
        self.assertEqual(result["aliases"], ["旧名", "别名"])
        self.assertEqual([(e["source"], e["title"]) for e in result["editions"]], [("qimao", "样书")])
        self.assertEqual((result["pace"], result["boards"]), ("每周约 14 章", ["男频 · 阅读榜 第4名"]))
        self.assertEqual((result["cover"], result["listCount"]), (b["cover_url"], 3))
        for url in ("http://daosearch.io/1.jpg", "https://user@host/1.jpg", "file:///1.jpg", None):
            self.assertEqual(profile(dict(b, cover_url=url))["cover"], "")
        bare = profile(book())
        self.assertEqual((bare["aliases"], bare["editions"], bare["pace"], bare["boards"]), ([], [], "", []))

    def test_large_numbers_are_shortened(self):
        self.assertEqual([amount(n) for n in (9.3, 9999, 10000, 848768, 3757961, 230000000)],
                         ["9.3", "9999", "1万", "84.9万", "375.8万", "2.3亿"])

    def test_search_modes_cache_and_ttl(self):
        self.responses = [[book(), book(), book(source="faloo")], [], []]
        for _ in range(2):
            self.assertEqual(len(self.api.run("search", {"query": " 样书 "})["books"]), 2)
        self.assertEqual(len(self.requests), 1)
        self.api.run("search", {"mode": "author", "query": "样书"})
        self.assertIn("author", self.requests[-1].params)
        self.now += 21601
        self.api.run("search", {"query": "样书"})
        self.assertEqual(len(self.requests), 3)

    def test_empty_cache_expires_before_successful_results(self):
        self.responses = [[], [book()], [book()]]
        args = {"query": "样书"}
        self.assertFalse(self.api.run("search", args)["books"])
        self.now = 600
        self.assertTrue(self.api.run("search", args)["books"])
        self.now = 2399
        self.api.run("search", args)
        self.assertEqual(len(self.requests), 2)
        self.now = 2400
        self.api.run("search", args)
        self.assertEqual(len(self.requests), 3)

    def test_similar_excludes_self_and_falls_back(self):
        self.responses = [dict(book(), books=[book()]), dict(book(), books=[book("124")])]
        result = self.api.run("similar", self.args)
        self.assertEqual(result["books"][0]["id"], "124")
        self.assertTrue(self.requests[-1].path.endswith("/novels-like"))
        self.responses = [dict(book(source="jjwxc"), books=[])]
        self.api.run("similar", dict(self.args, source="jjwxc"))
        self.assertEqual(len(self.requests), 3)

    def test_identity_and_parameter_guards(self):
        for args in (dict(self.args, id="12/34"), dict(self.args, source="evil")):
            with self.assertRaises(ValueError):
                self.api.run("book", args)
        self.assertFalse(self.requests)
        self.responses = [book("999")]
        with self.assertRaises(RuntimeError):
            self.api.run("book", self.args)

    def test_quota_pause_and_retry(self):
        self.responses = [httpx.Response(429, headers={"Retry-After": "5"}), book()]
        for _ in range(2):
            with self.assertRaises(Limited):
                self.api.run("book", self.args)
        self.assertEqual(len(self.requests), 1)
        self.now = 6
        self.assertEqual(self.api.run("book", self.args)["book"]["id"], "123")

    def test_private_http_actions(self):
        self.responses = [book()]
        with ThreadingHTTPServer(("127.0.0.1", 0), Handler) as server:
            server.api, server.auth = self.api, b"Bearer test"
            thread = threading.Thread(target=server.serve_forever, daemon=True)
            thread.start()
            try:
                with httpx.Client(base_url=f"http://127.0.0.1:{server.server_port}/discovery/v1/", trust_env=False) as c:
                    self.assertEqual(c.post("book", json=self.args).status_code, 401)
                    c.headers["Authorization"] = "Bearer test"
                    self.assertEqual(c.post("invalid", json=self.args).status_code, 400)
                    self.assertEqual(c.post("book", json=self.args).json()["book"]["title"], "样书")
            finally:
                server.shutdown()
                thread.join()

    def page(self, data):
        return httpx.Response(200, json=dict(data=data, page=dict(count=1, total=1, total_capped=False, last=1)))

    def test_like_limits_filters_and_missing_list(self):
        self.options()
        args = dict(source="fanqie", id="12", filters=dict(status="completed"), page=120)
        for bad in [dict(page=121), dict(id="x"), dict(filters=dict(pov="xx")), dict(extra="1")]:
            with self.assertRaises(ValueError):
                self.api.run("like", {**args, **bad})
        self.responses = [dict(remaining=1100, listed_today=0, listed_free=0),
                          self.page([book(source="fanqie"), dict(book(source="fanqie"), mature=True)]),
                          httpx.Response(404, json={"error": {"code": "not_found"}})]
        with self.assertRaises(Limited):
            self.api.run("like", dict(args, prefetch="true"))
        self.assertEqual(len(self.api.run("like", args)["books"]), 1)
        self.assertEqual(self.requests[-1].params["like"], "fanqie:12")
        self.assertEqual(self.requests[-1].params["status"], "completed")
        self.now += 1
        self.assertFalse(self.api.run("like", dict(args, page=1))["books"])

    def test_dynamic_board(self):
        self.responses = [[dict(board="week", zh="周榜", depth=100, default_channel="all",
                                channels=[dict(channel="all", zh="全部")])],
                          self.page(dict(source="qidian", board="week", entries=[
                              dict(book=dict(book(), title=None)), dict(book=dict(book(), mature=True)),
                              dict(book=book(), position=3, movement="up", change=2)]))]
        args = dict(source="qidian", board="week", channel="all")
        for bad in [dict(board="../"), dict(channel="bad"), dict(page=3), dict(board="new")]:
            with self.assertRaises(ValueError):
                self.api.run("board", {**args, **bad})
        self.assertEqual(len(self.requests), 1)
        rows = self.api.run("board", args)["books"]
        self.assertEqual([(r["position"], r["movement"], r["change"]) for r in rows], [(3, "up", 2)])
        self.assertEqual(self.requests[-1].params["view"], "full")

    def test_cross_source_members_and_unsupported(self):
        self.assertEqual(self.api.run("lists", dict(self.args, source="zongheng"))["reason"], "not_supported")
        with self.assertRaises(ValueError):
            self.api.run("list", dict(source="jjwxc", listId="a/b"))
        self.assertFalse(self.requests)
        self.responses = [self.page([dict(source="qidian", list_id="1", title={"zh": "推荐"}),
                                     dict(source="qidian", list_id="2", title={"en": "omit"})]),
                          self.page(dict(source="qidian", list_id="1", members=[
                              dict(book=book(source="jjwxc"), note="omit", note_zh="推荐语", curator_score=4),
                              dict(book=book(), note="omit"), dict(book=dict(book(), mature=True))])),
                          httpx.Response(404, json={"error": {"code": "not_supported"}})]
        lists = self.api.run("lists", self.args)["lists"]
        self.assertEqual(self.requests[-1].params["contains"], "qidian:123")
        self.assertEqual(len(lists), 1)
        rows = self.api.run("list", dict(source="qidian", listId="1"))["books"]
        self.assertEqual([(r["source"], r["note"], r["stars"]) for r in rows],
                         [("jjwxc", "推荐语", 4), ("qidian", "", None)])
        self.assertEqual(self.api.run("lists", dict(self.args, source="faloo"))["reason"], "not_supported")

    def test_match_conflicts_and_detail_verification(self):
        self.api.reset, self.api.remaining = 3600, 3000
        row = book(source="fanqie")
        other = dict(book(), author={"zh": "另一位"})
        self.responses = [[row, other], dict(row, author={"zh": "另一位"}), dict(row, mature=True)]
        self.assertEqual(self.api.run("match", dict(title="样书", author="未知"))["reason"], "ambiguous")
        self.assertIsNone(self.api.run("match", dict(title="样书", author="某作者"))["book"])
        self.assertIsNone(self.api.run("match", dict(title="样书", author="无此人"))["book"])
        self.assertEqual(len(self.requests), 2)
        self.responses = [[row], dict(row, mature=True)]
        self.now = 21601
        self.api.reset = 30000
        self.assertIsNone(self.api.run("match", dict(title="样书", author="某作者"))["book"])
        for args in (dict(title=" "), dict(title="样书", url="url"), dict(title="样书", author=1)):
            with self.assertRaises(ValueError):
                self.api.run("match", args)

    def test_match_hit_and_ttl(self):
        row = book(source="fanqie")
        self.responses = [dict(remaining=3000, listed_today=0, listed_free=0), [row], dict(row, status="ongoing")]
        args = dict(title="《样 书》", author="作者：某作者 著")
        result = self.api.run("match", args)
        self.assertEqual(result["book"]["platform"], "番茄")
        self.assertEqual(self.requests[1].params["q"], "样书")
        self.assertTrue(self.requests[2].path.endswith("/books/fanqie/123"))
        self.now = 86399
        self.assertEqual(self.api.run("match", args), result)
        self.assertEqual(len(self.requests), 3)

    def test_background_quota_preserves_manual_access(self):
        self.responses = [dict(remaining=1799, listed_today=0, listed_free=0), book()]
        with self.assertRaises(Limited):
            self.api.run("track", dict(ids=["qidian:123"]))
        with self.assertRaises(Limited):
            self.api.run("match", dict(title="样书", author="某作者"))
        self.assertEqual(self.api.run("book", self.args)["book"]["id"], "123")
        self.assertEqual(len(self.requests), 2)

    def test_track_statuses_and_revalidation(self):
        for ids in ([], ["qidian:1"] * 51, ["bad:1"], ["qidian:a"], "qidian:1"):
            with self.assertRaises(ValueError):
                self.api.run("track", dict(ids=ids))
        self.assertFalse(self.requests)
        self.api.reset, self.api.remaining = 90000, 3000
        rows = [
            dict(id="qidian:1", status="found", book=dict(book("1"), pace=dict(chapters_per_week=7))),
            dict(id="qidian:2", status="moved", canonical_id="fanqie:2", book=dict(book("2", "fanqie"), status="completed")),
            dict(id="qidian:3", status="not_found", book=None),
            dict(id="qidian:4", status="found", book=dict(book("4"), availability=dict(state="removed_at_source"))),
            dict(id="qidian:5", status="found", book=dict(book("5"), pace=dict(paused=True))),
            dict(id="qidian:6", status="found", book=dict(book("6"), mature=True)),
        ]
        self.responses = [httpx.Response(200, headers={"ETag": '"batch"'}, json=dict(data=rows)), httpx.Response(304)]
        args = dict(ids=[r["id"] for r in rows])
        tracks = self.api.run("track", args)["tracks"]
        self.assertEqual([t.get("label") for t in tracks], ["约每周 7 章", "平台已完结", None, "平台已下架", "近期停更"])
        self.assertEqual(tracks[1]["canonical"], "fanqie:2")
        self.assertNotIn("title", str(tracks))
        self.now = 43201
        self.assertEqual(self.api.run("track", args)["tracks"], tracks)
        self.assertEqual(self.headers["If-None-Match"], '"batch"')
