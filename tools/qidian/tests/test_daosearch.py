import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

import httpx

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from catalog_service import daosearch


def item(raw="1", platform="qidian"):
    return {"id": f"{platform}:{raw}", "status": "found", "book": {
        "source": platform, "source_book_id": raw, "availability": {"state": "available"},
        "url": f"https://daosearch.io/{platform}/book/{raw}/example",
        "latest_chapter": "第七章  月光", "chapter_count": 7, "synopsis_zh": "unpublished",
    }}


class DaoSearchTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.output = Path(tmp.name) / "catalog.json"
        self.snapshot = {"platform": "qidian", "boards": [{"books": [{"id": "1"}, {"id": "1"}]}]}
        env = patch.dict("os.environ", DAOSEARCH_KEY="fake-private-token")
        env.start()
        self.addCleanup(env.stop)

    def run_sync(self, handler, now=100):
        return daosearch.enrich(self.snapshot, self.output, now, transport=httpx.MockTransport(handler))

    def test_no_key(self):
        with patch.dict("os.environ", DAOSEARCH_KEY=""):
            self.assertIs(self.run_sync(lambda _: self.fail()), self.snapshot)

    def test_cache_and_fields(self):
        def respond(request):
            self.assertEqual(request.url.params["ids"], "qidian:1")
            self.assertEqual(request.headers["authorization"], "Bearer fake-private-token")
            self.assertIn("YueJing", request.headers["user-agent"])
            return httpx.Response(200, json={"data": [item()]})
        result = self.run_sync(respond)
        books = result["boards"][0]["books"]
        self.assertEqual(books[0], books[1])
        self.assertEqual(books[0]["daoSearch"]["chapterCount"], 7)
        self.assertEqual(books[0]["daoSearch"]["latestChapter"], "第七章 月光")
        self.assertNotIn("daoSearch", self.snapshot["boards"][0]["books"][0])
        payload = json.dumps(result)
        self.assertNotIn("fake-private-token", payload)
        self.assertNotIn("unpublished", payload)
        self.output.write_text(payload)
        self.assertEqual(self.run_sync(lambda _: self.fail(), 200), result)
        self.assertEqual(self.run_sync(respond, 21700)["boards"][0]["books"][0]["daoSearch"]["checkedAt"], 21700)

    def test_invalid_or_moved(self):
        for change in ({"source": "jjwxc"}, {"source_book_id": "9"}, {"mature": True},
                       {"availability": {"state": "removed_at_source"}}, {"url": "https://evil.invalid/"}):
            entry = item()
            entry["book"].update(change)
            moved = dict(item(), status="moved")
            invalid = [entry, moved, None, {"status": "not_found"}]
            self.assertIs(self.run_sync(lambda _: httpx.Response(200, json={"data": invalid})), self.snapshot)

    def test_limits_and_failures(self):
        def timeout(_):
            raise httpx.ReadTimeout("timeout")
        self.assertIs(self.run_sync(timeout), self.snapshot)
        for status in (200, 301, 403, 429, 500):
            self.assertIs(self.run_sync(lambda _: httpx.Response(status, text="invalid")), self.snapshot)

    def test_partial_batch(self):
        self.snapshot["platform"] = "jjwxc"
        self.snapshot["boards"][0]["books"] = [{"id": str(i)} for i in range(1, 110)]
        calls = []
        def respond(request):
            calls.append(request.url.params["ids"].split(","))
            if len(calls) == 2:
                return httpx.Response(429)
            return httpx.Response(200, json={"data": [item(platform="jjwxc")]})
        books = self.run_sync(respond)["boards"][0]["books"]
        self.assertEqual([len(c) for c in calls], [50, 50])
        self.assertIn("daoSearch", books[0])
        self.assertNotIn("daoSearch", books[50])
