"""Comprehensive offline regression tests for the Qidian catalog sync service (Phase 1A)."""

from __future__ import annotations

import datetime as dt
import json
import os
from pathlib import Path
import sqlite3
import sys
import unittest
from unittest import mock

import httpx

TOOLS_QIDIAN_DIR = Path(__file__).resolve().parents[1]
if str(TOOLS_QIDIAN_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_QIDIAN_DIR))

from catalog_service.adapters import (
    RankTrackerJsonAdapter,
    ShuhuangRadarAdapter,
    SourceFetchError,
    SourceRegistry,
)
from catalog_service.cli import discover_default_baseline, main as cli_main
from catalog_service.db import CatalogDatabase
from catalog_service.models import (
    BEIJING_TZ,
    BOARD_SLUGS,
    BOARD_SPECS_BY_SLUG,
    EXIT_ALL_SOURCES_FAILED,
    EXIT_LOCK_CONFLICT,
    EXIT_OK,
    BoardCandidate,
    BookEntry,
)
from catalog_service.service import CatalogSyncService, LockConflictError, file_lock
from catalog_service.validator import ValidationError, validate_board_candidate

BUNDLED_CATALOG = TOOLS_QIDIAN_DIR.parents[1] / "android/app/src/main/assets/qidian/catalog.json"


def make_shuhuang_html(
    *,
    board_title: str,
    updated_at: str = "2026-12-13 09:30",
    active_category: str = "全部",
    page_text: str = "第 1 页",
    platform_text: str = "起点",
    book_count: int = 20,
    id_base: int = 1050000000,
    duplicate_second_id: bool = False,
    bad_id: str | None = None,
    skip_rank: int | None = None,
    bad_cover: str | None = None,
    title_prefix: str = "测试作品",
) -> str:
    rows = []
    for idx in range(1, book_count + 1):
        rank = idx + 1 if (skip_rank is not None and idx >= skip_rank) else idx
        book_id = str(id_base + idx)
        if duplicate_second_id and idx == 2:
            book_id = str(id_base + 1)
        save_attr = f"qidian:{bad_id}" if (bad_id is not None and idx == 1) else f"qidian:{book_id}"
        cover_url = (
            bad_cover
            if (bad_cover is not None and idx == 1)
            else f"https://bookcover.yuewen.com/qdbimg/349573/{book_id}/180.webp"
        )
        rows.append(
            f"""
            <article class="book-row has-metrics">
              <a class="row-cover-link" href="/book/{idx}/">
                <span class="book-cover">
                  <img src="{cover_url}" alt="cover" />
                </span>
                <span class="row-rank" data-rank="{rank}">{rank}</span>
              </a>
              <div class="row-main">
                <a class="row-title" href="/book/{idx}/">{title_prefix}{idx}</a>
                <div class="book-meta">
                  <a href="/qidian/library/?author_id={idx}">作者{idx}</a>
                  <span>·</span>
                  <span>东方玄幻</span>
                  <span>·</span>
                  <span>连载中</span>
                  <span>·</span>
                  <span>120.5万字</span>
                </div>
                <p class="row-summary">这是第 {idx} 本书的简介。</p>
              </div>
              <div class="row-actions">
                <dl class="row-metrics">
                  <div><dt>月票</dt><dd>1.2万</dd></div>
                  <div><dt>推荐票</dt><dd>50万</dd></div>
                </dl>
                <button data-save-book="{save_attr}" type="button"></button>
              </div>
            </article>
            """
        )

    return f"""<!DOCTYPE html>
<html lang="zh-CN">
<head><title>起点{board_title} · 书荒雷达</title></head>
<body>
  <nav class="platform-tabs"><a class="selected" href="/qidian/rankings/">{platform_text}</a></nav>
  <h1 class="sr-only">{board_title}</h1>
  <div class="ranking-filter-row">
    <a class="selected" aria-current="true">{board_title}</a>
  </div>
  <div class="ranking-filter-row">
    <a class="selected" aria-current="true">{active_category}</a>
  </div>
  <div class="ranking-results-meta">
    <span>{page_text}</span>
    <span>数据更新于 {updated_at}</span>
  </div>
  {''.join(rows)}
</body>
</html>"""


def make_mock_client(handler) -> httpx.Client:
    return httpx.Client(transport=httpx.MockTransport(handler))


def make_candidate(
    slug: str = "hotsales",
    *,
    board_date: str = "2026-12-13",
    source_updated_at: str = "2026-12-13T09:30:00+08:00",
    fetched_at: str = "2026-12-13T10:00:00+08:00",
    id_base: int = 1050000000,
    title_prefix: str = "作品",
) -> BoardCandidate:
    spec = BOARD_SPECS_BY_SLUG[slug]
    books = tuple(
        BookEntry(
            rank=i,
            book_id=str(id_base + i),
            title=f"{title_prefix}{i}",
            author=f"作者{i}",
            category="玄幻",
            status="连载",
            intro=f"简介{i}",
            cover=f"https://bookcover.yuewen.com/qdbimg/349573/{id_base + i}/150",
            url=f"https://www.qidian.com/book/{id_base + i}/",
        )
        for i in range(1, 21)
    )
    return BoardCandidate(
        slug=slug,
        name=spec.name,
        channel=spec.channel,
        metric=spec.metric,
        board_date=board_date,
        date_meaning="source_updated_date",
        source_name="shuhuang-radar",
        source_url="https://shuhuang.lzys.cc/qidian/rankings/",
        source_updated_at=source_updated_at,
        fetched_at=fetched_at,
        books=books,
    )


class CatalogServiceTests(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = self._make_tempdir()
        self.db_path = self._tmp / "db" / "catalog.db"
        self.output_path = self._tmp / "public" / "catalog.json"
        self.fixed_now = dt.datetime(2026, 12, 13, 18, 0, 0, tzinfo=BEIJING_TZ)

    def _make_tempdir(self) -> Path:
        import tempfile

        td = tempfile.TemporaryDirectory()
        self.addCleanup(td.cleanup)
        return Path(td.name)

    def _default_shuhuang_handler(self, overrides: dict[str, httpx.Response | Exception] | None = None):
        overrides = overrides or {}
        rank_to_spec = {
            spec.shuhuang_rank_type: spec
            for spec in BOARD_SPECS_BY_SLUG.values()
            if spec.shuhuang_rank_type
        }

        def handler(request: httpx.Request) -> httpx.Response:
            rank_type = request.url.params.get("rank_type", "")
            spec = rank_to_spec[rank_type]
            if spec.slug in overrides:
                val = overrides[spec.slug]
                if isinstance(val, Exception):
                    raise val
                return val
            html = make_shuhuang_html(
                board_title=spec.shuhuang_expected_title or spec.name,
                updated_at="2026-12-13 09:30",
                id_base=1050000000 + (BOARD_SLUGS.index(spec.slug) * 1000),
            )
            return httpx.Response(200, text=html)

        return handler

    def _make_service(
        self,
        client: httpx.Client,
        *,
        baseline_path: Path | None = BUNDLED_CATALOG,
        now_dt: dt.datetime | None = None,
        max_age_days: int = 2,
        lock_path: Path | None = None,
    ) -> CatalogSyncService:
        now_fn = lambda: now_dt or self.fixed_now
        adapter = ShuhuangRadarAdapter(
            max_retries=1,
            backoff_seconds=0.0,
            sleep_fn=lambda _: None,
            now_fn=now_fn,
        )
        return CatalogSyncService(
            db_path=self.db_path,
            output_path=self.output_path,
            registry=SourceRegistry([adapter]),
            baseline_path=baseline_path,
            lock_path=lock_path,
            max_age_days=max_age_days,
            http_client=client,
            now_fn=now_fn,
        )

    # ---- P0: Docker path discovery & env var wiring ----
    def test_docker_shallow_path_does_not_raise_index_error(self) -> None:
        with mock.patch.dict(os.environ, {}, clear=True):
            # Simulates /app/catalog_service/cli.py inside Docker container
            found = discover_default_baseline(Path("/app/catalog_service/cli.py"))
            self.assertIsNone(found)

        with mock.patch.dict(os.environ, {"QIDIAN_BASELINE_PATH": "/baseline/catalog.json"}, clear=True):
            found = discover_default_baseline(Path("/app/catalog_service/cli.py"))
            self.assertEqual(found, Path("/baseline/catalog.json"))

    # ---- P1 #2: Same-day timestamp regression & cross-timezone comparison ----
    def test_same_day_earlier_timestamp_rejected_and_cross_timezone_equivalent_allowed(self) -> None:
        with CatalogDatabase(self.db_path) as db:
            _, prev = db.save_board_candidate(
                make_candidate(source_updated_at="2026-12-13T09:30:00+08:00"),
                attempt_at="2026-12-13T10:00:00+08:00",
            )
            assert prev is not None

            # Earlier same-day in Beijing time -> MUST raise ValidationError
            earlier_bj = make_candidate(source_updated_at="2026-12-13T09:00:00+08:00")
            with self.assertRaises(ValidationError):
                validate_board_candidate(
                    earlier_bj,
                    today_beijing=dt.date(2026, 12, 13),
                    max_age_days=2,
                    previous_snapshot=prev,
                )

            # Earlier same-day expressed in UTC (01:29Z == 09:29+08:00 < 09:30+08:00) -> MUST raise ValidationError
            earlier_utc = make_candidate(source_updated_at="2026-12-13T01:29:00+00:00")
            with self.assertRaises(ValidationError):
                validate_board_candidate(
                    earlier_utc,
                    today_beijing=dt.date(2026, 12, 13),
                    max_age_days=2,
                    previous_snapshot=prev,
                )

            # Equivalent timestamp in UTC (01:30Z == 09:30+08:00) -> MUST pass
            equal_utc = make_candidate(source_updated_at="2026-12-13T01:30:00+00:00")
            validate_board_candidate(
                equal_utc,
                today_beijing=dt.date(2026, 12, 13),
                max_age_days=2,
                previous_snapshot=prev,
            )

            # Naive earlier timestamp (treated as Beijing time) -> MUST raise ValidationError
            earlier_naive = make_candidate(source_updated_at="2026-12-13T08:00:00")
            with self.assertRaises(ValidationError):
                validate_board_candidate(
                    earlier_naive,
                    today_beijing=dt.date(2026, 12, 13),
                    max_age_days=2,
                    previous_snapshot=prev,
                )

            # Missing timestamp on same day against timestamped live snapshot -> MUST raise ValidationError
            missing_ts = make_candidate(source_updated_at="")
            with self.assertRaises(ValidationError):
                validate_board_candidate(
                    missing_ts,
                    today_beijing=dt.date(2026, 12, 13),
                    max_age_days=2,
                    previous_snapshot=prev,
                )

            # Malformed timestamp -> MUST raise ValidationError
            bad_ts = make_candidate(source_updated_at="not-a-timestamp")
            with self.assertRaises(ValidationError):
                validate_board_candidate(
                    bad_ts,
                    today_beijing=dt.date(2026, 12, 13),
                    max_age_days=2,
                    previous_snapshot=prev,
                )

    # ---- First run + female-newsign retention ----
    def test_first_run_updates_five_boards_and_retains_female_newsign(self) -> None:
        client = make_mock_client(self._default_shuhuang_handler())
        report = self._make_service(client).run_once()

        self.assertEqual(report.publish_status, "published")
        self.assertEqual(report.overall_status, "all_succeeded")
        self.assertEqual(report.exit_code, EXIT_OK)
        self.assertTrue(self.output_path.exists())

        published = json.loads(self.output_path.read_text(encoding="utf-8"))
        self.assertEqual(published["version"], 1)
        self.assertEqual(len(published["boards"]), 6)
        self.assertEqual(sum(len(b["books"]) for b in published["boards"]), 120)

    def test_missing_baseline_and_missing_sixth_board_stops_publish_but_saves_five(self) -> None:
        client = make_mock_client(self._default_shuhuang_handler())
        report = self._make_service(client, baseline_path=None).run_once()

        self.assertEqual(report.publish_status, "skipped_incomplete")
        self.assertEqual(report.exit_code, 1)
        self.assertFalse(self.output_path.exists())

        with CatalogDatabase(self.db_path) as db:
            self.assertEqual(len(db.get_all_latest_snapshots()), 5)

    # ---- P1 #4: Single-board anomaly isolation including JSON adapter malformed responses ----
    def test_single_board_anomalies_do_not_block_other_boards(self) -> None:
        self._make_service(make_mock_client(self._default_shuhuang_handler())).run_once()

        anomaly_cases = [
            ("403", httpx.Response(403, text="Forbidden")),
            ("timeout", httpx.ReadTimeout("timed out")),
            ("decoding_error", httpx.DecodingError("bad gzip")),
            ("empty_board", httpx.Response(200, text=make_shuhuang_html(board_title="畅销榜", book_count=0))),
            ("duplicate_id", httpx.Response(200, text=make_shuhuang_html(board_title="畅销榜", duplicate_second_id=True))),
            ("bad_id", httpx.Response(200, text=make_shuhuang_html(board_title="畅销榜", bad_id="abc123"))),
            ("missing_rank", httpx.Response(200, text=make_shuhuang_html(board_title="畅销榜", skip_rank=5))),
            ("wrong_channel_title", httpx.Response(200, text=make_shuhuang_html(board_title="女频畅销榜"))),
            ("wrong_category", httpx.Response(200, text=make_shuhuang_html(board_title="畅销榜", active_category="玄幻"))),
            ("wrong_page", httpx.Response(200, text=make_shuhuang_html(board_title="畅销榜", page_text="第 2 页"))),
            ("future_date", httpx.Response(200, text=make_shuhuang_html(board_title="畅销榜", updated_at="2026-12-14 08:00"))),
            ("stale_date", httpx.Response(200, text=make_shuhuang_html(board_title="畅销榜", updated_at="2026-12-10 08:00"))),
            ("date_regression", httpx.Response(200, text=make_shuhuang_html(board_title="畅销榜", updated_at="2026-12-12 08:00"))),
            ("same_day_time_regression", httpx.Response(200, text=make_shuhuang_html(board_title="畅销榜", updated_at="2026-12-13 08:00"))),
        ]

        next_time = dt.datetime(2026, 12, 13, 21, 0, 0, tzinfo=BEIJING_TZ)
        for idx, (label, bad_resp) in enumerate(anomaly_cases, start=1):
            with self.subTest(case=label):
                overrides = {
                    "hotsales": bad_resp,
                    "yuepiao": httpx.Response(
                        200,
                        text=make_shuhuang_html(
                            board_title="月票榜",
                            updated_at=f"2026-12-13 10:{idx:02d}",
                            id_base=1060000000 + idx * 100,
                        ),
                    ),
                }
                report = self._make_service(
                    make_mock_client(self._default_shuhuang_handler(overrides)),
                    now_dt=next_time,
                ).run_once()

                by_slug = {r.slug: r for r in report.board_results}
                self.assertEqual(by_slug["hotsales"].status, "failed")
                self.assertEqual(by_slug["yuepiao"].status, "updated")
                self.assertEqual(report.overall_status, "partial_failure")
                self.assertEqual(report.exit_code, EXIT_OK)

    def test_ranktracker_json_adapter_malformed_payloads_isolated_as_source_fetch_error(self) -> None:
        bad_payloads = [
            ("invalid_json", "{not-json"),
            ("root_list", "[]"),
            ("missing_board_obj", json.dumps({"date": "2026-12-13", "categories": []})),
            ("books_not_list", json.dumps({"board": {"slug": "hotsales", "channel": "male"}, "date": "2026-12-13", "categories": [{"name": "全部", "books": "bad"}]})),
            ("book_rank_wrong_type", json.dumps({"board": {"slug": "hotsales", "channel": "male"}, "date": "2026-12-13", "categories": [{"name": "全部", "books": [{"rank": "1", "bid": "1001", "title": "书"}]}]})),
            ("book_missing_bid", json.dumps({"board": {"slug": "hotsales", "channel": "male"}, "date": "2026-12-13", "categories": [{"name": "全部", "books": [{"rank": 1, "title": "书"}]}]})),
        ]
        for label, payload in bad_payloads:
            with self.subTest(case=label):
                def handler(request: httpx.Request) -> httpx.Response:
                    if request.url.path.endswith("/api/boards.json"):
                        return httpx.Response(
                            200,
                            json={
                                "updated_at": "2026-12-13T10:00:00+08:00",
                                "boards": [{"slug": "hotsales", "name": "畅销榜", "channel": "male", "metric": "畅销指数", "date": "2026-12-13"}],
                            },
                        )
                    return httpx.Response(200, text=payload)

                adapter = RankTrackerJsonAdapter("https://feed.example", supported_slugs={"hotsales"}, now_fn=lambda: self.fixed_now)
                with self.assertRaises(SourceFetchError):
                    adapter.fetch_board(BOARD_SPECS_BY_SLUG["hotsales"], make_mock_client(handler))

    # ---- P2 #8: All configured sources fail -> non-zero exit code (3), old file preserved ----
    def test_all_sources_fail_returns_nonzero_exit_code_and_retains_existing_file(self) -> None:
        self._make_service(make_mock_client(self._default_shuhuang_handler())).run_once()
        before_bytes = self.output_path.read_bytes()
        before_mtime = self.output_path.stat().st_mtime_ns

        all_fail = {
            slug: httpx.Response(503, text="Service Unavailable")
            for slug in ("hotsales", "yuepiao", "pubnewbook", "female-hotsales", "female-yuepiao")
        }
        report = self._make_service(
            make_mock_client(self._default_shuhuang_handler(all_fail))
        ).run_once()

        self.assertEqual(report.overall_status, "all_sources_failed")
        self.assertEqual(report.exit_code, EXIT_ALL_SOURCES_FAILED)
        self.assertEqual(report.publish_status, "unchanged")
        self.assertEqual(self.output_path.read_bytes(), before_bytes)
        self.assertEqual(self.output_path.stat().st_mtime_ns, before_mtime)

    # ---- P1 #5: Persistent quarantine rollback & non-republish + recovery ----
    def test_rollback_quarantines_bad_version_prevents_republish_and_allows_future_valid_version(self) -> None:
        # Publish v1 (09:30)
        v1_client = make_mock_client(self._default_shuhuang_handler())
        self._make_service(v1_client).run_once()
        v1_text = self.output_path.read_text(encoding="utf-8")
        v1_data = json.loads(v1_text)
        self.assertEqual(v1_data["boards"][0]["books"][0]["title"], "测试作品1")

        # Publish v2 (bad version at 15:45 on hotsales)
        v2_overrides = {
            "hotsales": httpx.Response(
                200,
                text=make_shuhuang_html(
                    board_title="畅销榜",
                    updated_at="2026-12-13 15:45",
                    id_base=1070000000,
                    title_prefix="错误版本作品",
                ),
            )
        }
        v2_client = make_mock_client(self._default_shuhuang_handler(v2_overrides))
        self._make_service(v2_client).run_once()
        self.assertEqual(
            json.loads(self.output_path.read_text(encoding="utf-8"))["boards"][0]["books"][0]["title"],
            "错误版本作品1",
        )

        # Rollback -> restores v1 and quarantines v2 in SQLite (preserving history)
        rb = self._make_service(v2_client).rollback(reason="bad hotsales data")
        self.assertEqual(len(rb.quarantined_snapshot_ids), 1)
        self.assertEqual(
            json.loads(self.output_path.read_text(encoding="utf-8"))["boards"][0]["books"][0]["title"],
            "测试作品1",
        )

        # Re-running sync while upstream STILL serves v2 MUST NOT re-publish v2
        report_after_rb = self._make_service(v2_client).run_once()
        by_slug = {r.slug: r for r in report_after_rb.board_results}
        self.assertEqual(by_slug["hotsales"].status, "skipped_quarantined")
        self.assertEqual(
            json.loads(self.output_path.read_text(encoding="utf-8"))["boards"][0]["books"][0]["title"],
            "测试作品1",
        )

        # Re-running sync when ALL upstreams fail MUST keep v1
        all_fail = {
            slug: httpx.ReadTimeout("offline")
            for slug in ("hotsales", "yuepiao", "pubnewbook", "female-hotsales", "female-yuepiao")
        }
        report_fail = self._make_service(make_mock_client(self._default_shuhuang_handler(all_fail))).run_once()
        self.assertEqual(report_fail.exit_code, EXIT_ALL_SOURCES_FAILED)
        self.assertEqual(
            json.loads(self.output_path.read_text(encoding="utf-8"))["boards"][0]["books"][0]["title"],
            "测试作品1",
        )

        # Later genuinely newer valid v3 (18:30) MUST publish normally
        v3_overrides = {
            "hotsales": httpx.Response(
                200,
                text=make_shuhuang_html(
                    board_title="畅销榜",
                    updated_at="2026-12-13 18:30",
                    id_base=1090000000,
                    title_prefix="修复新榜作品",
                ),
            )
        }
        report_v3 = self._make_service(
            make_mock_client(self._default_shuhuang_handler(v3_overrides))
        ).run_once()
        self.assertEqual(report_v3.publish_status, "published")
        self.assertEqual(
            json.loads(self.output_path.read_text(encoding="utf-8"))["boards"][0]["books"][0]["title"],
            "修复新榜作品1",
        )

        # Verify quarantined row is still preserved in SQLite (history not deleted)
        with CatalogDatabase(self.db_path) as db:
            quarantined_cnt = db.conn.execute(
                "SELECT COUNT(*) FROM board_snapshots WHERE status = 'quarantined'"
            ).fetchone()[0]
            self.assertEqual(quarantined_cnt, 1)

    def test_rollback_and_sync_share_exclusive_lock(self) -> None:
        lock_path = self._tmp / "db" / "shared.lock"
        client = make_mock_client(self._default_shuhuang_handler())
        service = self._make_service(client, lock_path=lock_path)

        with file_lock(lock_path):
            with self.assertRaises(LockConflictError):
                service.rollback()
            with self.assertRaises(LockConflictError):
                service.run_once()

        # Verify CLI returns EXIT_LOCK_CONFLICT (4) when lock is held
        with file_lock(lock_path):
            code = cli_main([
                "rollback",
                "--db", str(self.db_path),
                "--output", str(self.output_path),
                "--lock-file", str(lock_path),
                "--json",
            ])
            self.assertEqual(code, EXIT_LOCK_CONFLICT)

    # ---- P2 #9: Repeated fetch updates last_seen_at without duplicate history or metadata downgrade ----
    def test_repeated_fetch_updates_last_seen_at_without_duplicate_history_or_first_seen_change(self) -> None:
        t1 = dt.datetime(2026, 12, 13, 12, 0, 0, tzinfo=BEIJING_TZ)
        t2 = dt.datetime(2026, 12, 13, 18, 0, 0, tzinfo=BEIJING_TZ)
        client = make_mock_client(self._default_shuhuang_handler())

        self._make_service(client, now_dt=t1).run_once()
        with CatalogDatabase(self.db_path) as db:
            snap_count_1 = db.conn.execute("SELECT COUNT(*) FROM board_snapshots").fetchone()[0]
            book_1 = db.conn.execute(
                "SELECT first_seen_at, last_seen_at, title FROM books WHERE book_id = '1050000001'"
            ).fetchone()
            self.assertEqual(book_1["first_seen_at"], t1.isoformat())
            self.assertEqual(book_1["last_seen_at"], t1.isoformat())

        # Repeat identical fetch 6 hours later
        report2 = self._make_service(client, now_dt=t2).run_once()
        self.assertEqual(report2.publish_status, "unchanged")
        with CatalogDatabase(self.db_path) as db:
            snap_count_2 = db.conn.execute("SELECT COUNT(*) FROM board_snapshots").fetchone()[0]
            book_2 = db.conn.execute(
                "SELECT first_seen_at, last_seen_at, title FROM books WHERE book_id = '1050000001'"
            ).fetchone()
            self.assertEqual(snap_count_1, snap_count_2)
            self.assertEqual(book_2["first_seen_at"], t1.isoformat())
            self.assertEqual(book_2["last_seen_at"], t2.isoformat())

            # Older board date candidate must NOT overwrite newer book metadata
            older_cand = make_candidate(
                slug="yuepiao",
                board_date="2026-10-13",
                source_updated_at="2026-10-13T10:00:00+08:00",
                fetched_at=t2.isoformat(),
                id_base=1050000000,
                title_prefix="旧标题",
            )
            db.save_board_candidate(older_cand, attempt_at=t2.isoformat())
            book_3 = db.conn.execute(
                "SELECT title FROM books WHERE book_id = '1050000001'"
            ).fetchone()
            self.assertEqual(book_3["title"], "测试作品1")

    def test_interrupted_write_keeps_old_file_and_next_run_recovers(self) -> None:
        self._make_service(make_mock_client(self._default_shuhuang_handler())).run_once()
        old_bytes = self.output_path.read_bytes()

        newer_overrides = {
            "hotsales": httpx.Response(
                200,
                text=make_shuhuang_html(
                    board_title="畅销榜",
                    updated_at="2026-12-13 16:00",
                    id_base=1080000000,
                ),
            )
        }
        with mock.patch("catalog_service.publisher.os.replace", side_effect=OSError("disk full")):
            report_fail = self._make_service(
                make_mock_client(self._default_shuhuang_handler(newer_overrides))
            ).run_once()
        self.assertEqual(report_fail.publish_status, "failed")
        self.assertEqual(self.output_path.read_bytes(), old_bytes)
        self.assertEqual(list(self.output_path.parent.glob(".catalog-*.tmp")), [])

        report_recover = self._make_service(
            make_mock_client(self._default_shuhuang_handler(newer_overrides))
        ).run_once()
        self.assertEqual(report_recover.publish_status, "published")
        published = json.loads(self.output_path.read_text(encoding="utf-8"))
        self.assertEqual(published["boards"][0]["books"][0]["id"], "1080000001")

    # ---- Final bugfix #1: Legacy DB migration order & old index rebuild ----
    def test_legacy_database_migrates_without_index_column_error(self) -> None:
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        conn = sqlite3.connect(str(self.db_path))
        conn.executescript(
            """
            CREATE TABLE books (
                book_id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                author TEXT NOT NULL DEFAULT '',
                category TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL DEFAULT '',
                intro TEXT NOT NULL DEFAULT '',
                cover TEXT NOT NULL DEFAULT '',
                url TEXT NOT NULL,
                word_count TEXT NOT NULL DEFAULT '',
                metrics_json TEXT NOT NULL DEFAULT '{}',
                first_seen_at TEXT NOT NULL,
                last_seen_at TEXT NOT NULL
            );
            CREATE TABLE board_snapshots (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                board_slug TEXT NOT NULL,
                board_name TEXT NOT NULL,
                channel TEXT NOT NULL,
                metric TEXT NOT NULL,
                board_date TEXT NOT NULL,
                date_meaning TEXT NOT NULL,
                source_name TEXT NOT NULL,
                source_url TEXT NOT NULL,
                source_updated_at TEXT NOT NULL DEFAULT '',
                fetched_at TEXT NOT NULL,
                content_hash TEXT NOT NULL,
                is_historical_baseline INTEGER NOT NULL DEFAULT 0,
                UNIQUE(board_slug, board_date, source_updated_at, content_hash)
            );
            CREATE INDEX idx_board_snapshots_lookup
                ON board_snapshots (board_slug, board_date DESC, source_updated_at DESC, id DESC);
            CREATE TABLE board_rankings (
                snapshot_id INTEGER NOT NULL,
                rank INTEGER NOT NULL,
                book_id TEXT NOT NULL,
                title TEXT NOT NULL,
                author TEXT NOT NULL DEFAULT '',
                category TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL DEFAULT '',
                intro TEXT NOT NULL DEFAULT '',
                cover TEXT NOT NULL DEFAULT '',
                url TEXT NOT NULL,
                metric_text TEXT NOT NULL DEFAULT '',
                word_count TEXT NOT NULL DEFAULT '',
                metrics_json TEXT NOT NULL DEFAULT '{}',
                PRIMARY KEY (snapshot_id, rank)
            );
            CREATE TABLE board_sync_state (
                board_slug TEXT PRIMARY KEY,
                last_attempt_at TEXT NOT NULL,
                last_success_at TEXT,
                last_status TEXT NOT NULL,
                last_error TEXT NOT NULL DEFAULT '',
                latest_snapshot_id INTEGER
            );
            CREATE TABLE publish_runs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                published_at TEXT NOT NULL,
                snapshot_hash TEXT NOT NULL,
                output_path TEXT NOT NULL,
                status TEXT NOT NULL,
                summary_json TEXT NOT NULL
            );
            INSERT INTO board_snapshots (
                board_slug, board_name, channel, metric, board_date, date_meaning,
                source_name, source_url, source_updated_at, fetched_at, content_hash, is_historical_baseline
            ) VALUES (
                'hotsales', '畅销榜', 'male', '畅销指数', '2026-12-13', 'source_updated_date',
                'shuhuang-radar', 'https://shuhuang.lzys.cc/', '2026-12-13T09:30:00+08:00',
                '2026-12-13T10:00:00+08:00', 'legacyhash', 0
            );
            """
        )
        conn.commit()
        conn.close()

        # Opening legacy DB must succeed, preserve existing row, backfill UTC key, and rebuild index.
        with CatalogDatabase(self.db_path) as db:
            row = db.conn.execute(
                "SELECT status, source_updated_at_utc FROM board_snapshots WHERE content_hash = 'legacyhash'"
            ).fetchone()
            self.assertEqual(row["status"], "active")
            self.assertEqual(row["source_updated_at_utc"], "2026-12-13T01:30:00Z")
            idx_cols = [
                r["name"]
                for r in db.conn.execute("PRAGMA index_info(idx_board_snapshots_lookup)").fetchall()
            ]
            self.assertEqual(
                idx_cols,
                ["board_slug", "status", "board_date", "source_updated_at_utc", "id"],
            )

    # ---- Final bugfix #2: Cross-timezone UTC sorting & same-day metadata freshness ----
    def test_cross_timezone_utc_sorting_and_same_day_book_metadata_guard(self) -> None:
        with CatalogDatabase(self.db_path) as db:
            # 02:00:00Z == 10:00+08:00 (newer), even though lexicographically "02:00" < "09:00"
            db.save_board_candidate(
                make_candidate(
                    slug="hotsales",
                    board_date="2026-12-13",
                    source_updated_at="2026-12-13T02:00:00Z",
                    id_base=1050000000,
                    title_prefix="十点新标题",
                ),
                attempt_at="2026-12-13T10:05:00+08:00",
            )
            # 09:00:00+08:00 == 01:00Z (1 hour older)
            db.save_board_candidate(
                make_candidate(
                    slug="hotsales",
                    board_date="2026-12-13",
                    source_updated_at="2026-12-13T09:00:00+08:00",
                    id_base=1050000000,
                    title_prefix="九点旧标题",
                ),
                attempt_at="2026-12-13T10:06:00+08:00",
            )

            latest = db.get_latest_snapshot("hotsales")
            self.assertIsNotNone(latest)
            self.assertEqual(latest.source_updated_at, "2026-12-13T02:00:00Z")
            self.assertEqual(latest.books[0].title, "十点新标题1")

            # Book metadata must retain the 10:00 (+08:00) title and not be overwritten by 09:00 (+08:00)
            book = db.conn.execute(
                "SELECT title, metadata_updated_utc FROM books WHERE book_id = '1050000001'"
            ).fetchone()
            self.assertEqual(book["title"], "十点新标题1")
            self.assertEqual(book["metadata_updated_utc"], "2026-12-13T02:00:00Z")

    # ---- Final bugfix #3: Rollback interrupted before file write recovers cleanly on next run ----
    def test_interrupted_rollback_recovers_on_next_run_without_regression_block(self) -> None:
        # Publish v1 on 2026-12-12
        day1 = dt.datetime(2026, 12, 12, 18, 0, 0, tzinfo=BEIJING_TZ)
        v1_overrides = {
            "hotsales": httpx.Response(
                200,
                text=make_shuhuang_html(
                    board_title="畅销榜",
                    updated_at="2026-12-12 09:30",
                    id_base=1050000000,
                    title_prefix="十二日版本",
                ),
            ),
            "yuepiao": httpx.Response(200, text=make_shuhuang_html(board_title="月票榜", updated_at="2026-12-12 09:30", id_base=1051000000)),
            "pubnewbook": httpx.Response(200, text=make_shuhuang_html(board_title="公众作者新书榜", updated_at="2026-12-12 09:30", id_base=1052000000)),
            "female-hotsales": httpx.Response(200, text=make_shuhuang_html(board_title="女频畅销榜", updated_at="2026-12-12 09:30", id_base=1053000000)),
            "female-yuepiao": httpx.Response(200, text=make_shuhuang_html(board_title="女频月票榜", updated_at="2026-12-12 09:30", id_base=1054000000)),
        }
        self._make_service(
            make_mock_client(self._default_shuhuang_handler(v1_overrides)),
            now_dt=day1,
        ).run_once()

        # Publish v2 on 2026-12-13 (newer date on disk!)
        v2_client = make_mock_client(self._default_shuhuang_handler())
        self._make_service(v2_client, now_dt=self.fixed_now).run_once()
        self.assertEqual(
            json.loads(self.output_path.read_text(encoding="utf-8"))["boards"][0]["date"],
            "2026-12-13",
        )

        # Simulate crash during rollback file write (after atomic DB quarantine + rollback_pending)
        with mock.patch("catalog_service.publisher.os.replace", side_effect=OSError("crash before replace")):
            with self.assertRaises(OSError):
                self._make_service(v2_client).rollback(reason="bad 12-13")

        # Disk still has 2026-12-13, DB has rollback_pending
        self.assertEqual(
            json.loads(self.output_path.read_text(encoding="utf-8"))["boards"][0]["date"],
            "2026-12-13",
        )
        with CatalogDatabase(self.db_path) as db:
            self.assertIsNotNone(db.get_pending_rollback_run())

        # Next run (even when all upstreams fail!) must complete pending rollback FIRST
        all_fail = {
            slug: httpx.ReadTimeout("offline")
            for slug in ("hotsales", "yuepiao", "pubnewbook", "female-hotsales", "female-yuepiao")
        }
        self._make_service(make_mock_client(self._default_shuhuang_handler(all_fail))).run_once()

        published = json.loads(self.output_path.read_text(encoding="utf-8"))
        self.assertEqual(published["boards"][0]["date"], "2026-12-12")
        self.assertEqual(published["boards"][0]["books"][0]["title"], "十二日版本1")
        with CatalogDatabase(self.db_path) as db:
            self.assertIsNone(db.get_pending_rollback_run())


if __name__ == "__main__":
    unittest.main()
