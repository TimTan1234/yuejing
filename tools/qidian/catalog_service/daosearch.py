"""Optional edition metadata for ranked details. Never used for book identity or reading."""
from __future__ import annotations

import json
import logging
import os
from pathlib import Path
import re

import httpx

from .models import MAX_SNAPSHOT_BYTES
from .publisher import load_existing_snapshot

log = logging.getLogger(__name__)
ENDPOINT = "https://daosearch.io/api/v1/books"
TTL = 6 * 3600


def _books(snapshot):
    for board in snapshot["boards"]:
        if not board.get("isHistorical"):
            yield from board["books"]


def _parse(item, platform, requested, now):
    if not isinstance(item, dict) or item.get("status") != "found":
        return None
    book = item.get("book")
    if not isinstance(book, dict) or book.get("source") != platform:
        return None
    raw = str(book.get("source_book_id"))
    key = f"{platform}:{raw}"
    if raw not in requested or item.get("id") != key or item.get("canonical_id", key) != key:
        return None
    availability = book.get("availability")
    if not isinstance(availability, dict) or availability.get("state") != "available" or book.get("mature"):
        return None
    url = book.get("url")
    if not isinstance(url, str) or not re.fullmatch(
        rf"https://daosearch\.io/{platform}/book/{raw}(?:/[a-zA-Z0-9_-]{{1,240}})?/?", url
    ):
        return None
    chapter = book.get("latest_chapter")
    if not isinstance(chapter, str) or not chapter.strip():
        return None
    result = {"url": url, "latestChapter": " ".join(chapter.split())[:160], "checkedAt": now}
    count = book.get("chapter_count")
    if type(count) is int and 0 < count <= 1_000_000:
        result["chapterCount"] = count
    return raw, result


def enrich(snapshot: dict, output: Path, now: int, *, transport=None) -> dict:
    """Use the previous publication as a bounded cache, never persisting an API response."""
    token = os.getenv("DAOSEARCH_KEY", "").strip()
    if not token:
        return snapshot
    platform = snapshot["platform"]
    ids = dict.fromkeys(b["id"] for b in _books(snapshot) if re.fullmatch(r"[0-9]+", b["id"]))
    previous = load_existing_snapshot(output)
    extras = {}
    if previous and previous.get("platform") == platform:
        for book in _books(previous):
            entry = book.get("daoSearch")
            if isinstance(entry, dict) and type(entry.get("checkedAt")) is int:
                if book["id"] in ids and 0 <= now - entry["checkedAt"] < TTL:
                    extras[book["id"]] = entry

    pending = [raw for raw in ids if raw not in extras]
    if pending:
        with httpx.Client(timeout=5, follow_redirects=False, transport=transport) as client:
            for start in range(0, len(pending), 50):
                batch = pending[start:start + 50]
                try:
                    response = client.get(
                        ENDPOINT,
                        params={"ids": ",".join(f"{platform}:{raw}" for raw in batch)},
                        headers={"Authorization": f"Bearer {token}", "User-Agent": "YueJingCatalog/1.0"},
                    )
                    response.raise_for_status()
                    items = response.json()["data"]
                    if not isinstance(items, list):
                        raise ValueError("invalid batch")
                    for item in items:
                        parsed = _parse(item, platform, batch, now)
                        if parsed:
                            extras[parsed[0]] = parsed[1]
                    if response.headers.get("RateLimit-Remaining") == "0":
                        break
                except (httpx.HTTPError, ValueError, KeyError, TypeError) as exc:
                    log.warning("DaoSearch batch stopped: %s", type(exc).__name__)
                    break

    log.info("DaoSearch %s: %d/%d books enriched", platform, len(extras), len(ids))
    if not extras:
        return snapshot
    enriched = {**snapshot, "boards": []}
    for board in snapshot["boards"]:
        books = [
            {**b, "daoSearch": extras[b["id"]]} if b["id"] in extras and not board.get("isHistorical") else b
            for b in board["books"]
        ]
        enriched["boards"].append({**board, "books": books})
    if len((json.dumps(enriched, ensure_ascii=False, indent=2) + "\n").encode()) > MAX_SNAPSHOT_BYTES:
        log.warning("DaoSearch omitted: snapshot too large")
        return snapshot
    return enriched
