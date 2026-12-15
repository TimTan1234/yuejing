from __future__ import annotations

import json
import sqlite3
import tempfile
import threading
import unittest
from pathlib import Path
from urllib.request import urlopen

from catalog_service.cover_lookup import (
    QidianCoverLookupService,
    create_cover_lookup_server,
    parse_qidian_mobile_search_html,
)


SAMPLE_HTML = """
<!doctype html>
<html>
<body>
<script id="vite-plugin-ssr_pageContext" type="application/json">
{
  "pageContext": {
    "pageProps": {
      "pageData": {
        "bookInfo": {
          "records": [
            {"bid": 1040855767, "bName": "<em>深空之影</em>", "bAuth": "虚伪王庭"},
            {"bid": 1027339371, "bName": "深空彼岸", "bAuth": "辰东"}
          ]
        }
      }
    }
  }
}
</script>
</body>
</html>
"""


class CoverLookupTest(unittest.TestCase):
    def test_parse_mobile_search_html_strips_tags(self) -> None:
        books = parse_qidian_mobile_search_html(SAMPLE_HTML)
        self.assertEqual(
            books,
            [
                {"id": "1040855767", "title": "深空之影", "author": "虚伪王庭"},
                {"id": "1027339371", "title": "深空彼岸", "author": "辰东"},
            ],
        )

    def test_lookup_uses_sqlite_then_upstream_and_caches(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            db_path = Path(tmp) / "catalog.db"
            conn = sqlite3.connect(db_path)
            conn.execute("CREATE TABLE books (book_id TEXT PRIMARY KEY, title TEXT, author TEXT)")
            conn.execute("INSERT INTO books VALUES ('1010868264', '诡秘之主', '爱潜水的乌贼')")
            conn.commit()
            conn.close()

            upstream_calls: list[str] = []
            now = [100.0]

            def fake_fetch(title: str) -> str:
                upstream_calls.append(title)
                return SAMPLE_HTML

            svc = QidianCoverLookupService(
                db_path=db_path,
                fetch_html=fake_fetch,
                clock=lambda: now[0],
            )

            # Hit from local SQLite -> 0 upstream calls
            db_hit = svc.lookup("诡秘之主", "爱潜水的乌贼")
            self.assertEqual(db_hit, [{"id": "1010868264", "title": "诡秘之主", "author": "爱潜水的乌贼"}])
            self.assertEqual(upstream_calls, [])

            # Miss in SQLite -> 1 upstream call, then cached
            first = svc.lookup("《深空之影》", "作者：虚伪王庭")
            self.assertEqual(first, [{"id": "1040855767", "title": "深空之影", "author": "虚伪王庭"}])
            second = svc.lookup("深空之影", "虚伪王庭")
            self.assertEqual(second, first)
            self.assertEqual(upstream_calls, ["《深空之影》"])

    def test_http_endpoint_returns_expected_json(self) -> None:
        svc = QidianCoverLookupService(fetch_html=lambda _: SAMPLE_HTML)
        server = create_cover_lookup_server("127.0.0.1", 0, svc)
        port = server.server_address[1]
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            with urlopen(f"http://127.0.0.1:{port}/qidian/cover-lookup?title=%E6%B7%B1%E7%A9%BA%E4%B9%8B%E5%BD%B1") as resp:
                self.assertEqual(resp.status, 200)
                payload = json.loads(resp.read().decode("utf-8"))
                self.assertEqual(
                    payload,
                    {"books": [{"id": "1040855767", "title": "深空之影", "author": "虚伪王庭"}]},
                )
        finally:
            server.shutdown()
            server.server_close()


if __name__ == "__main__":
    unittest.main()
