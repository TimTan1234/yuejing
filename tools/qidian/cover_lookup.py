#!/usr/bin/env python3
"""Serve exact Qidian cover lookups from local book metadata."""

import argparse
import json
import re
import unicodedata
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

BOOK_ID = re.compile(r"[0-9]{5,12}")


def normalize_title(value):
    title = unicodedata.normalize("NFKC", value).strip()
    if title.startswith("《") and title.endswith("》"):
        title = title[1:-1]
    return "".join(title.split())


def normalize_author(value):
    author = unicodedata.normalize("NFKC", value).strip()
    author = author.removeprefix("作者:").strip().removesuffix("著").strip()
    return "" if author in {"未知", "佚名", "未知作者"} else author


class CoverIndex:
    def __init__(self, paths):
        self.paths = paths
        self.index = {}
        self.versions = None
        self.reload()

    def reload(self):
        versions = tuple(path.stat().st_mtime_ns for path in self.paths)
        if versions == self.versions:
            return
        index = {}
        for path in self.paths:
            document = json.loads(path.read_text(encoding="utf-8"))
            rows = (
                (row for board in document["boards"] for row in board["books"])
                if "boards" in document else document["books"]
            )
            for row in rows:
                book_id = str(row["id"])
                title, author = row["title"], row.get("author") or ""
                if not BOOK_ID.fullmatch(book_id) or not normalize_title(title):
                    continue
                by_title = index.setdefault(normalize_title(title), {})
                by_title[(book_id, normalize_author(author))] = {
                    "id": book_id, "title": title, "author": author,
                }
        self.index = index
        self.versions = versions

    def lookup(self, title, author):
        try:
            self.reload()
        except (OSError, ValueError, KeyError, TypeError, AttributeError):
            # Continue serving the previous index during a failed refresh.
            pass
        matches = self.index.get(normalize_title(title), {})
        author_key = normalize_author(author)
        by_id = {
            book_id: row for (book_id, candidate_author), row in matches.items()
            if not author_key or candidate_author == author_key
        }
        # Ambiguity is encoded as no result, never a first hit.
        return list(by_id.values()) if len(by_id) == 1 else []


def handler_for(index):
    class Handler(BaseHTTPRequestHandler):
        def do_GET(self):
            url = urlsplit(self.path)
            if url.path != "/qidian/cover-lookup":
                self.send_error(404)
                return
            try:
                params = parse_qs(url.query, max_num_fields=8)
            except ValueError:
                self.send_error(400)
                return
            title = params.get("title", [""])[0]
            author = params.get("author", [""])[0]
            if not title.strip() or len(title) > 240 or len(author) > 120:
                self.send_error(400)
                return
            body = json.dumps({"books": index.lookup(title, author)}, ensure_ascii=False).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def log_request(self, code="-", size="-"):
            # The bridge does not log the app's shelf queries.
            pass

    return Handler


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("index", nargs="+", type=Path, help="Ranking snapshot(s) or Qidian book-index JSON")
    parser.add_argument("--port", type=int, default=8087)
    args = parser.parse_args()
    index = CoverIndex(args.index)
    with HTTPServer(("127.0.0.1", args.port), handler_for(index)) as server:
        server.serve_forever()


if __name__ == "__main__":
    main()
