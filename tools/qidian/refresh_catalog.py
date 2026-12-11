#!/usr/bin/env python3
"""Refresh the public Qidian ranking metadata snapshot; never fetch book text."""
import argparse
import datetime as dt
import json
import os
from pathlib import Path
import re
import sys
import tempfile
import urllib.request
from urllib.parse import urlsplit
from zoneinfo import ZoneInfo

BASE = "https://siweimidu.github.io/QiDianRankTracker/"
SLUGS = ("hotsales", "yuepiao", "pubnewbook", "female-hotsales", "female-yuepiao", "female-newsign")
DEFAULT = Path(__file__).resolve().parents[2] / "android/app/src/main/assets/qidian/catalog.json"


def fetch(base, path):
    req = urllib.request.Request(base + path, headers={"User-Agent": "YueJingCatalog/1.0"})
    with urllib.request.urlopen(req, timeout=30) as response:
        data = response.read(5_000_001)
    if len(data) > 5_000_000:
        raise ValueError("response too large: " + path)
    return json.loads(data)


def date(value):
    if not isinstance(value, str):
        raise ValueError("missing board date")
    return dt.date.fromisoformat(value)


def build(base=BASE):
    index = fetch(base, "api/boards.json")
    updated = index["updated_at"]
    dt.datetime.fromisoformat(updated)
    entries = index["boards"]
    if not isinstance(entries, list):
        raise ValueError("invalid board index")
    boards = []
    for slug in SLUGS:
        matches = [entry for entry in entries if entry.get("slug") == slug]
        if len(matches) != 1:
            raise ValueError("missing or duplicate board: " + slug)
        entry = matches[0]
        channel = "female" if slug.startswith("female-") else "male"
        if entry.get("channel") != channel:
            raise ValueError("wrong channel: " + slug)
        raw = fetch(base, "api/" + slug + "/latest/all.json")
        if raw["board"]["slug"] != slug or raw["board"]["channel"] != channel:
            raise ValueError("wrong board: " + slug)
        if date(raw["date"]) != date(entry["date"]):
            raise ValueError("board date mismatch: " + slug)
        categories = [c for c in raw["categories"] if c.get("name") == "全部"]
        if len(categories) != 1 or len(categories[0]["books"]) < 20:
            raise ValueError("insufficient books: " + slug)
        books = []
        seen = set()
        for b in categories[0]["books"][:20]:
            bid = b["bid"]
            if not isinstance(bid, str) or not re.fullmatch(r"[0-9]+", bid) or bid in seen:
                raise ValueError("invalid book id: " + slug)
            seen.add(bid)
            if type(b["rank"]) is not int or b["rank"] != len(books) + 1 or not isinstance(b["title"], str) or not b["title"].strip():
                raise ValueError("invalid rank or title: " + slug)
            book = {"rank": b["rank"], "id": bid, "title": b["title"]}
            for dest, source in (("author", "author"), ("category", "category"), ("status", "status"), ("intro", "intro"), ("cover", "cover"), ("url", "bookUrl"), ("metricText", "metricText")):
                value = b.get(source, "")
                if not isinstance(value, str):
                    raise ValueError("invalid " + source + ": " + slug)
                book[dest] = value
            if book["url"] != "https://www.qidian.com/book/" + bid + "/":
                raise ValueError("invalid book URL: " + slug)
            if book["cover"] and not book["cover"].startswith("https://bookcover.yuewen.com/"):
                raise ValueError("invalid cover URL: " + slug)
            books.append(book)
        for key in ("name", "metric"):
            if not isinstance(entry.get(key), str) or not entry[key]:
                raise ValueError("invalid board " + key + ": " + slug)
        boards.append({"slug": slug, "name": entry["name"], "channel": channel, "metric": entry["metric"], "date": raw["date"], "books": books})
    return {"version": 1, "updatedAt": updated, "source": base, "boards": boards}


def validate_freshness(snapshot, today, max_age_days):
    cutoff = today - dt.timedelta(days=max_age_days)
    stale = [f'{board["slug"]} ({board["date"]})' for board in snapshot["boards"]
             if date(board["date"]) < cutoff]
    if stale:
        raise ValueError(f"upstream dates earlier than {cutoff}: " + ", ".join(stale))
    future = [board["slug"] for board in snapshot["boards"] if date(board["date"]) > today]
    if future:
        raise ValueError("future board dates: " + ", ".join(future))


def write_atomic(path, snapshot):
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists():
        old = json.loads(path.read_text(encoding="utf-8"))
        old_dates = {b["slug"]: date(b["date"]) for b in old["boards"]}
        if any(date(b["date"]) < old_dates.get(b["slug"], dt.date.min) for b in snapshot["boards"]):
            raise ValueError("upstream board date regressed; keeping previous snapshot")
    tmp = None
    try:
        with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=path.parent, prefix=".catalog-", delete=False) as f:
            tmp = f.name
            json.dump(snapshot, f, ensure_ascii=False, indent=2)
            f.write("\n")
            f.flush()
            os.fsync(f.fileno())
        os.chmod(tmp, 0o644)  # The published snapshot is served by a separate HTTP process.
        os.replace(tmp, path)
    finally:
        if tmp and os.path.exists(tmp):
            os.unlink(tmp)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=DEFAULT, help="snapshot path (default: bundled Android asset)")
    parser.add_argument("--source-base", default=BASE, help="HTTPS base URL of a compatible QiDianRankTracker feed")
    parser.add_argument("--max-age-days", type=int, help="Reject boards older than this many Beijing calendar days")
    args = parser.parse_args()
    source = urlsplit(args.source_base)
    if source.scheme != "https" or not source.hostname or source.query or source.fragment or source.username:
        parser.error("--source-base must be an HTTPS base URL")
    if args.max_age_days is not None and not 0 <= args.max_age_days <= 365:
        parser.error("--max-age-days must be between 0 and 365")
    try:
        snapshot = build(args.source_base.rstrip("/") + "/")
        if args.max_age_days is not None:
            today = dt.datetime.now(ZoneInfo("Asia/Shanghai")).date()
            validate_freshness(snapshot, today, args.max_age_days)
        write_atomic(args.output, snapshot)
    except (OSError, ValueError, KeyError, TypeError) as exc:
        print("Catalog refresh failed; existing snapshot retained:", exc, file=sys.stderr)
        return 1
    print("Wrote", args.output, "from", snapshot["updatedAt"])
    return 0


if __name__ == "__main__":
    sys.exit(main())
