import json
from pathlib import Path
import sys
import threading
import unittest

import httpx

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from catalog_service.discovery_api import (
    Discovery, Handler, Limited, ThreadingHTTPServer, card, profile, reputation,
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
        data = self.responses.pop(0)
        return data if isinstance(data, httpx.Response) else httpx.Response(200, json={"data": data})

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
