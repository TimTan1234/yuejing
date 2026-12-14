"""Offline regression tests for Phase 2: Qidian mobile adapter + JJWXC platform."""

from __future__ import annotations

import datetime as dt
import json
from pathlib import Path
import sys
import tempfile
import unittest

import httpx

TOOLS_QIDIAN_DIR = Path(__file__).resolve().parents[1]
if str(TOOLS_QIDIAN_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_QIDIAN_DIR))

from catalog_service.adapters import (
    QidianMobileAdapter,
    ShuhuangRadarAdapter,
    SourceFetchError,
    SourceRegistry,
)
from catalog_service.cli import discover_default_baseline, resolve_platform_paths
from catalog_service.db import CatalogDatabase
from catalog_service.jjwxc import (
    JjwxcDetailEnricher,
    JjwxcRankingAdapter,
    JjwxcRateLimiter,
    clean_jjwxc_intro,
)
from catalog_service.models import (
    BEIJING_TZ,
    EXIT_OK,
    JJWXC_PLATFORM,
    QIDIAN_PLATFORM,
)
from catalog_service.service import CatalogSyncService, parse_snapshot_file_to_candidates

BUNDLED_QIDIAN = TOOLS_QIDIAN_DIR.parents[1] / "android/app/src/main/assets/qidian/catalog.json"


def make_qidian_mobile_html(
    *,
    page_type: str = "yuepiao",
    gender: str = "male",
    page_num: int = 1,
    cat_value: int = -1,
    cat_text: str = "全站",
    yearmonth: str = "202612",
    count: int = 20,
    id_base: int = 1049000000,
    duplicate_second: bool = False,
    title_prefix: str = "起点移动作品",
) -> str:
    records = []
    for i in range(1, count + 1):
        bid = str(id_base + 1) if (duplicate_second and i == 2) else str(id_base + i)
        rec = {
            "bid": bid,
            "rankNum": i,
            "bName": f"{title_prefix}{i}",
            "bAuth": f"作者{i}",
            "cat": "玄幻",
            "subCat": "东方玄幻",
            "desc": f"这是第 {i} 本起点移动页简介。",
            "cnt": f"{50 + i}.5万字",
        }
        if page_type == "yuepiao":
            rec["rankCnt"] = f"{10 - i * 0.1:.2f}万月票"
        records.append(rec)

    filters = [
        {"key": "catId", "selectedIndex": 0, "items": [{"text": cat_text, "value": cat_value}]}
    ]
    if page_type == "yuepiao":
        filters.append(
            {"key": "yearmonth", "selectedIndex": 0, "items": [{"text": "当月", "value": yearmonth}]}
        )

    payload = {
        "pageContext": {
            "routeParams": {"pageType": page_type, "gender": gender},
            "pageProps": {
                "pageData": {
                    "gender": gender,
                    "pageNum": page_num,
                    "filters": filters,
                    "records": records,
                }
            },
        }
    }
    return (
        "<!DOCTYPE html><html><body>"
        f'<script id="vite-plugin-ssr_pageContext" type="application/json">{json.dumps(payload, ensure_ascii=False)}</script>'
        "</body></html>"
    )


def make_jjwxc_month_gb18030(
    *,
    channel: str = "romance",
    count: int = 20,
    id_base: int = 8000000,
    wrong_channel_type: bool = False,
    heading: str = "月榜",
) -> bytes:
    type_mid = "纯爱" if (channel == "danmei") ^ wrong_channel_type else "言情"
    rows = [
        "<tr><th>序号</th><th>作者</th><th>作品</th><th>类型</th><th>进度</th><th>字数</th><th>作品积分</th><th>发表时间</th></tr>"
    ]
    for i in range(1, count + 1):
        nid = id_base + i
        rows.append(
            f"<tr><td>{i}</td><td>作者{i}</td>"
            f'<td><a href="onebook.php?novelid={nid}">晋江月榜书{i}</a></td>'
            f"<td>原创-{type_mid}-近代现代-爱情</td><td>连载</td>"
            f"<td>{100000 + i * 1000}</td><td>{900000000 - i * 1000:,}</td>"
            f"<td>2026-11-20 12:00:00</td></tr>"
        )
    html = (
        f"<!DOCTYPE html><html><head><meta charset='gb18030'></head><body>"
        f"<strong class='active'>{heading}</strong><table>{''.join(rows)}</table></body></html>"
    )
    return html.encode("gb18030")


def make_jjwxc_gold_gb18030(
    *,
    heading: str = "收入金榜",
    include_romance: bool = True,
    include_danmei: bool = True,
    romance_id_base: int = 8100000,
    danmei_id_base: int = 8200000,
    overlap_first_id: int | None = None,
) -> bytes:
    sections = []
    # Add an unrelated leading section (古代言情) to verify we never blindly take the first section!
    sections.append(
        "<div><h5>古代言情</h5><ul class='list_01'>"
        "<li><a href='onebook.php?novelid=9990001'>古言不应被选中</a><a href='oneauthor.php?authorid=1'>甲</a></li>"
        "</ul></div>"
    )
    if include_romance:
        items = []
        for i in range(1, 25):
            nid = overlap_first_id if (i == 1 and overlap_first_id) else (romance_id_base + i)
            items.append(
                f"<li><a href='onebook.php?novelid={nid}'>现言金榜{i}</a>"
                f"<a href='oneauthor.php?authorid={i}'>现言作者{i}</a></li>"
            )
        items.append("<li><a href='javascript:void(0)'>上榜天数记录</a></li>")
        sections.append(f"<div><h5>现代言情</h5><ul class='list_01'>{''.join(items)}</ul></div>")

    if include_danmei:
        items = []
        for i in range(1, 25):
            nid = danmei_id_base + i
            items.append(
                f"<li><a href='onebook.php?novelid={nid}'>纯爱金榜{i}</a>"
                f"<a href='oneauthor.php?authorid={100 + i}'>纯爱作者{i}</a></li>"
            )
        items.append("<li>上榜天数记录</li>")
        sections.append(f"<div><h5>现代都市纯爱</h5><ul class='list_01'>{''.join(items)}</ul></div>")

    html = (
        f"<!DOCTYPE html><html><head><meta charset='gb18030'></head><body>"
        f"<strong class='active'>{heading}</strong>{''.join(sections)}</body></html>"
    )
    return html.encode("gb18030")


def make_jjwxc_detail_json(
    novel_id: str,
    *,
    intro: str = "第一行&lt;br/&gt;第二行&lt;br/&gt;立意:测试",
    tags: str = "甜文,爽文,HE",
    step: str = "1",
    favorites: str = "12345",
    nutrition: str = "678",
    cover_host: str = "i9-static.jjwxc.net",
) -> dict:
    return {
        "novelId": novel_id,
        "novelName": f"详情书名{novel_id}",
        "authorName": f"详情作者{novel_id}",
        "novelCover": f"https://{cover_host}/covers/{novel_id}.jpeg",
        "novelIntro": intro,
        "novelTags": tags,
        "novelSize": "123,456",
        "novelStep": step,
        "novelbefavoritedcount": favorites,
        "nutrition_novel": nutrition,
        "renewDate": "2026-12-14 08:30:00",
        "protagonist": "主角：甲，乙",
        "mainview": "女主",
        "novelStyle": "轻松",
        "novelClass": "原创-言情-近代现代-爱情",
        "ranking": "999",  # Must NEVER overwrite board rank!
    }


class QidianMobilePhase2Tests(unittest.TestCase):
    def setUp(self) -> None:
        td = tempfile.TemporaryDirectory()
        self.addCleanup(td.cleanup)
        self.tmp = Path(td.name)
        self.db_path = self.tmp / "qidian.db"
        self.output_path = self.tmp / "qidian_catalog.json"
        self.now = dt.datetime(2026, 12, 14, 10, 0, 0, tzinfo=BEIJING_TZ)

    def test_qidian_mobile_parses_yuepiao_and_rejects_anomalies(self) -> None:
        adapter = QidianMobileAdapter(max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: self.now)
        spec = QIDIAN_PLATFORM.boards_by_slug["yuepiao"]

        cand = adapter.parse_html(
            spec,
            make_qidian_mobile_html(page_type="yuepiao", yearmonth="202612"),
            source_url="https://m.qidian.com/rank/yuepiao/",
            now_dt=self.now,
        )
        self.assertEqual(cand.board_date, "2026-12-14")
        self.assertEqual(cand.date_meaning, "fetched_date")
        self.assertEqual(cand.source_updated_at, "")
        self.assertEqual(len(cand.books), 20)
        self.assertEqual(cand.books[0].word_count, "51.5万字")
        self.assertIn("万月票", cand.books[0].metric_text)

        # Wrong yearmonth, wrong gender, wrong catId, empty shell -> SourceFetchError
        bad_htmls = [
            "<html><body>empty</body></html>",
            make_qidian_mobile_html(page_type="yuepiao", yearmonth="202611"),
            make_qidian_mobile_html(page_type="yuepiao", gender="female"),
            make_qidian_mobile_html(page_type="yuepiao", cat_value=21, cat_text="玄幻"),
            make_qidian_mobile_html(page_type="yuepiao", page_num=2),
            make_qidian_mobile_html(page_type="hotsales"),  # wrong pageType
        ]
        for bad in bad_htmls:
            with self.assertRaises(SourceFetchError):
                adapter.parse_html(
                    spec,
                    bad,
                    source_url="https://m.qidian.com/rank/yuepiao/",
                    now_dt=self.now,
                )

    def test_auto_mode_uses_qidian_mobile_and_falls_back_to_shuhuang_on_202(self) -> None:
        from test_catalog_service import make_shuhuang_html

        def handler(request: httpx.Request) -> httpx.Response:
            host = request.url.host
            if host == "m.qidian.com":
                if "yuepiao" in request.url.path:
                    return httpx.Response(200, text=make_qidian_mobile_html(page_type="yuepiao", yearmonth="202612"))
                # hotsales returns HTTP 202 -> must fall back to shuhuang-radar!
                return httpx.Response(202, text="")
            rank_type = request.url.params.get("rank_type", "")
            titles = {
                "hotsales": "畅销榜",
                "yuepiao": "月票榜",
                "pubnewbook": "公众作者新书榜",
                "mm_hotsales": "女频畅销榜",
                "mm_yuepiao": "女频月票榜",
            }
            return httpx.Response(
                200,
                text=make_shuhuang_html(
                    board_title=titles[rank_type],
                    updated_at="2026-12-14 09:00",
                    id_base=1050000000 + list(titles.keys()).index(rank_type) * 1000,
                ),
            )

        client = httpx.Client(transport=httpx.MockTransport(handler))
        registry = SourceRegistry([
            QidianMobileAdapter(max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: self.now),
            ShuhuangRadarAdapter(max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: self.now),
        ])
        svc = CatalogSyncService(
            db_path=self.db_path,
            output_path=self.output_path,
            registry=registry,
            platform_config=QIDIAN_PLATFORM,
            baseline_path=BUNDLED_QIDIAN,
            http_client=client,
            now_fn=lambda: self.now,
        )
        report = svc.run_once()
        self.assertEqual(report.exit_code, EXIT_OK)
        self.assertEqual(report.publish_status, "published")

        by_slug = {r.slug: r for r in report.board_results}
        self.assertEqual(by_slug["yuepiao"].source_name, "qidian-mobile")
        self.assertEqual(by_slug["hotsales"].source_name, "shuhuang-radar")
        self.assertEqual(by_slug["female-newsign"].status, "retained_no_source")

        published = json.loads(self.output_path.read_text(encoding="utf-8"))
        self.assertEqual(published["platform"], "qidian")
        self.assertEqual(len(published["boards"]), 6)
        yuepiao_out = next(b for b in published["boards"] if b["slug"] == "yuepiao")
        self.assertEqual(yuepiao_out["dateMeaning"], "fetched_date")
        self.assertNotIn("sourceUpdatedAt", yuepiao_out)
        self.assertIn("fetchedAt", yuepiao_out)

        # Verify parse_snapshot_file_to_candidates does NOT fabricate sourceUpdatedAt from top-level updatedAt
        parsed = parse_snapshot_file_to_candidates(
            self.output_path,
            imported_at="2026-12-15T00:00:00+08:00",
            is_historical_baseline=False,
            default_source_name="recovery",
            platform_config=QIDIAN_PLATFORM,
        )
        self.assertEqual(parsed["yuepiao"].source_updated_at, "")
        self.assertEqual(parsed["yuepiao"].fetched_at, yuepiao_out["fetchedAt"])


class JjwxcPhase2Tests(unittest.TestCase):
    def setUp(self) -> None:
        td = tempfile.TemporaryDirectory()
        self.addCleanup(td.cleanup)
        self.tmp = Path(td.name)
        self.db_path = self.tmp / "jjwxc.db"
        self.output_path = self.tmp / "jjwxc_catalog.json"
        self.now = dt.datetime(2026, 12, 14, 10, 0, 0, tzinfo=BEIJING_TZ)

    def test_jjwxc_baseline_discovery_disabled(self) -> None:
        self.assertIsNone(discover_default_baseline(platform="jjwxc"))

    def test_clean_jjwxc_intro(self) -> None:
        cleaned = clean_jjwxc_intro("第一行&lt;br/&gt;&lt;br/&gt;<b>加粗</b>&lt;br/&gt;第三行")
        self.assertEqual(cleaned, "第一行\n\n加粗\n第三行")

    def test_jjwxc_full_sync_4_pages_6_boards_dedup_details_cache_and_rollback(self) -> None:
        topten_requests: list[str] = []
        detail_requests: list[str] = []
        detail_intro_version = ["初版文案&lt;br/&gt;第一版"]

        def handler(request: httpx.Request) -> httpx.Response:
            if request.url.host == "www.jjwxc.net":
                topten_requests.append(str(request.url))
                orderstr = request.url.params.get("orderstr")
                t_param = request.url.params.get("t")
                if orderstr == "5" and t_param == "0":
                    return httpx.Response(200, content=make_jjwxc_month_gb18030(channel="romance", id_base=8000000))
                if orderstr == "5" and t_param == "1":
                    return httpx.Response(200, content=make_jjwxc_month_gb18030(channel="danmei", id_base=8300000))
                if orderstr == "12":
                    # Book 8000001 appears on BOTH romance-month AND romance-gold-modern!
                    return httpx.Response(
                        200,
                        content=make_jjwxc_gold_gb18030(heading="收入金榜", overlap_first_id=8000001),
                    )
                if orderstr == "16":
                    return httpx.Response(200, content=make_jjwxc_gold_gb18030(heading="完结金榜", romance_id_base=8400000, danmei_id_base=8500000))
            if request.url.host == "app.jjwxc.net":
                nid = request.url.params.get("novelId", "")
                detail_requests.append(nid)
                if nid == "8000002":
                    raise httpx.ReadTimeout("detail timeout")
                return httpx.Response(
                    200,
                    json=make_jjwxc_detail_json(nid, intro=detail_intro_version[0]),
                )
            return httpx.Response(404)

        client = httpx.Client(transport=httpx.MockTransport(handler))
        ranking = JjwxcRankingAdapter(min_interval_seconds=0.0, max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: self.now)
        enricher = JjwxcDetailEnricher(min_interval_seconds=0.0, sleep_fn=lambda _: None, now_fn=lambda: self.now)

        svc = CatalogSyncService(
            db_path=self.db_path,
            output_path=self.output_path,
            registry=SourceRegistry([ranking]),
            platform_config=JJWXC_PLATFORM,
            detail_enricher=enricher,
            baseline_path=None,
            http_client=client,
            now_fn=lambda: self.now,
        )
        report = svc.run_once()
        self.assertEqual(report.exit_code, EXIT_OK)
        self.assertEqual(report.publish_status, "published")
        # Exactly 4 distinct ranking page HTTP requests for 6 boards!
        self.assertEqual(len(topten_requests), 4)
        # 120 ranks, 1 overlapping book (8000001) -> 119 unique books queried; 8000001 fetched once!
        self.assertEqual(len(set(detail_requests)), 119)
        self.assertEqual(detail_requests.count("8000001"), 1)

        published = json.loads(self.output_path.read_text(encoding="utf-8"))
        self.assertEqual(published["platform"], "jjwxc")
        self.assertEqual(len(published["boards"]), 6)
        self.assertEqual(sum(len(b["books"]) for b in published["boards"]), 120)

        first_book = published["boards"][0]["books"][0]
        self.assertEqual(first_book["id"], "8000001")
        self.assertEqual(first_book["rank"], 1)  # NOT detail ranking "999"
        self.assertEqual(first_book["url"], "https://www.jjwxc.net/onebook.php?novelid=8000001")
        self.assertEqual(first_book["tags"], ["甜文", "爽文", "HE"])
        self.assertEqual(first_book["favoriteCount"], 12345)
        self.assertEqual(first_book["nutritionCount"], 678)
        self.assertEqual(first_book["intro"], "初版文案\n第一版")
        # Book 8000002 timed out on detail -> still kept on board with board fields!
        second_book = published["boards"][0]["books"][1]
        self.assertEqual(second_book["id"], "8000002")
        self.assertEqual(second_book["title"], "晋江月榜书2")

        # Repeat same day within 24h -> detail cache hits (only 8000002 retried because it failed earlier),
        # and no duplicate board snapshots!
        detail_requests.clear()
        topten_requests.clear()
        later_same_day = self.now + dt.timedelta(hours=6)
        ranking2 = JjwxcRankingAdapter(min_interval_seconds=0.0, max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: later_same_day)
        enricher2 = JjwxcDetailEnricher(min_interval_seconds=0.0, sleep_fn=lambda _: None, now_fn=lambda: later_same_day)
        svc2 = CatalogSyncService(
            db_path=self.db_path,
            output_path=self.output_path,
            registry=SourceRegistry([ranking2]),
            platform_config=JJWXC_PLATFORM,
            detail_enricher=enricher2,
            http_client=client,
            now_fn=lambda: later_same_day,
        )
        report2 = svc2.run_once()
        self.assertEqual(report2.publish_status, "unchanged")
        self.assertEqual(set(detail_requests), {"8000002"})

        # Detail-only update after 25h (cache expired) -> publishes new version; rollback restores old intro!
        next_day = self.now + dt.timedelta(hours=25)
        detail_intro_version[0] = "更新后的文案&lt;br/&gt;第二版"
        ranking3 = JjwxcRankingAdapter(min_interval_seconds=0.0, max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: next_day)
        enricher3 = JjwxcDetailEnricher(min_interval_seconds=0.0, sleep_fn=lambda _: None, now_fn=lambda: next_day)
        svc3 = CatalogSyncService(
            db_path=self.db_path,
            output_path=self.output_path,
            registry=SourceRegistry([ranking3]),
            platform_config=JJWXC_PLATFORM,
            detail_enricher=enricher3,
            http_client=client,
            now_fn=lambda: next_day,
        )
        report3 = svc3.run_once()
        self.assertEqual(report3.publish_status, "published")
        pub3 = json.loads(self.output_path.read_text(encoding="utf-8"))
        self.assertEqual(pub3["boards"][0]["books"][0]["intro"], "更新后的文案\n第二版")

        # Rollback restores v1 snapshot WITH v1 intro (not mixing v2 detail into v1!)
        svc3.rollback(reason="test jjwxc rollback")
        pub_rb = json.loads(self.output_path.read_text(encoding="utf-8"))
        self.assertEqual(pub_rb["boards"][0]["books"][0]["intro"], "初版文案\n第一版")

    def test_jjwxc_missing_monthly_stops_first_publish_and_missing_gold_degrades_gracefully(self) -> None:
        # Case 1: danmei-month fails -> first publish skipped_incomplete, romance-month still saved
        def handler_missing_month(request: httpx.Request) -> httpx.Response:
            if request.url.host == "www.jjwxc.net":
                orderstr = request.url.params.get("orderstr")
                t_param = request.url.params.get("t")
                if orderstr == "5" and t_param == "0":
                    return httpx.Response(200, content=make_jjwxc_month_gb18030(channel="romance"))
                if orderstr == "5" and t_param == "1":
                    return httpx.Response(503, text="unavailable")
                if orderstr == "12":
                    return httpx.Response(200, content=make_jjwxc_gold_gb18030(include_danmei=False))
                if orderstr == "16":
                    return httpx.Response(503, text="unavailable")
            return httpx.Response(404)

        client1 = httpx.Client(transport=httpx.MockTransport(handler_missing_month))
        svc1 = CatalogSyncService(
            db_path=self.db_path,
            output_path=self.output_path,
            registry=SourceRegistry([JjwxcRankingAdapter(min_interval_seconds=0.0, max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: self.now)]),
            platform_config=JJWXC_PLATFORM,
            http_client=client1,
            now_fn=lambda: self.now,
        )
        r1 = svc1.run_once()
        self.assertEqual(r1.publish_status, "skipped_incomplete")
        self.assertFalse(self.output_path.exists())
        with CatalogDatabase(self.db_path, platform_config=JJWXC_PLATFORM) as db:
            self.assertIn("romance-month", db.get_all_latest_snapshots())

        # Case 2: both monthly boards succeed, optional gold boards partially missing -> publishes cleanly!
        def handler_partial_gold(request: httpx.Request) -> httpx.Response:
            if request.url.host == "www.jjwxc.net":
                orderstr = request.url.params.get("orderstr")
                t_param = request.url.params.get("t")
                if orderstr == "5" and t_param == "0":
                    return httpx.Response(200, content=make_jjwxc_month_gb18030(channel="romance"))
                if orderstr == "5" and t_param == "1":
                    return httpx.Response(200, content=make_jjwxc_month_gb18030(channel="danmei", id_base=8300000))
                if orderstr == "12":
                    return httpx.Response(200, content=make_jjwxc_gold_gb18030(include_danmei=False))
                if orderstr == "16":
                    return httpx.Response(503, text="unavailable")
            return httpx.Response(404)

        client2 = httpx.Client(transport=httpx.MockTransport(handler_partial_gold))
        svc2 = CatalogSyncService(
            db_path=self.db_path,
            output_path=self.output_path,
            registry=SourceRegistry([JjwxcRankingAdapter(min_interval_seconds=0.0, max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: self.now)]),
            platform_config=JJWXC_PLATFORM,
            http_client=client2,
            now_fn=lambda: self.now,
        )
        r2 = svc2.run_once()
        self.assertEqual(r2.publish_status, "published")
        pub = json.loads(self.output_path.read_text(encoding="utf-8"))
        slugs = [b["slug"] for b in pub["boards"]]
        self.assertEqual(slugs, ["romance-month", "romance-gold-modern", "danmei-month"])

    # ---- Bug 1: Mobile 12:00 -> Shuhuang 09:00 rejected; 14:00 allowed ----
    def test_qidian_mobile_rejects_older_same_day_backup_source(self) -> None:
        from test_catalog_service import make_shuhuang_html

        t12 = dt.datetime(2026, 12, 14, 12, 0, 0, tzinfo=BEIJING_TZ)
        t18 = dt.datetime(2026, 12, 14, 18, 0, 0, tzinfo=BEIJING_TZ)
        mobile_down = [False]
        shuhuang_time = ["2026-12-14 09:00"]

        def handler(request: httpx.Request) -> httpx.Response:
            if request.url.host == "m.qidian.com":
                if mobile_down[0]:
                    return httpx.Response(202, text="")
                ptype = "yuepiao" if "yuepiao" in request.url.path else "hotsales"
                return httpx.Response(
                    200,
                    text=make_qidian_mobile_html(page_type=ptype, yearmonth="202612", title_prefix="官方12点"),
                )
            rank_type = request.url.params.get("rank_type", "")
            titles = {
                "hotsales": "畅销榜",
                "yuepiao": "月票榜",
                "pubnewbook": "公众作者新书榜",
                "mm_hotsales": "女频畅销榜",
                "mm_yuepiao": "女频月票榜",
            }
            return httpx.Response(
                200,
                text=make_shuhuang_html(
                    board_title=titles[rank_type],
                    updated_at=shuhuang_time[0],
                    id_base=1060000000 + list(titles.keys()).index(rank_type) * 1000,
                    title_prefix="书荒备用",
                ),
            )

        client = httpx.Client(transport=httpx.MockTransport(handler))
        qdb = self.tmp / "bug1.db"
        qout = self.tmp / "bug1.json"

        # 12:00: qidian-mobile succeeds
        reg1 = SourceRegistry([
            QidianMobileAdapter(max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: t12),
            ShuhuangRadarAdapter(max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: t12),
        ])
        CatalogSyncService(
            db_path=qdb, output_path=qout, registry=reg1, platform_config=QIDIAN_PLATFORM,
            baseline_path=BUNDLED_QIDIAN, http_client=client, now_fn=lambda: t12,
        ).run_once()

        # 18:00: mobile fails (202), Shuhuang has 09:00 (< 12:00) -> MUST be rejected, retain mobile 12:00!
        mobile_down[0] = True
        reg2 = SourceRegistry([
            QidianMobileAdapter(max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: t18),
            ShuhuangRadarAdapter(max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: t18),
        ])
        r2 = CatalogSyncService(
            db_path=qdb, output_path=qout, registry=reg2, platform_config=QIDIAN_PLATFORM,
            baseline_path=BUNDLED_QIDIAN, http_client=client, now_fn=lambda: t18,
        ).run_once()
        by_slug = {r.slug: r for r in r2.board_results}
        self.assertEqual(by_slug["yuepiao"].status, "failed")
        self.assertEqual(by_slug["yuepiao"].source_name, "qidian-mobile")
        pub2 = json.loads(qout.read_text(encoding="utf-8"))
        yuepiao2 = next(b for b in pub2["boards"] if b["slug"] == "yuepiao")
        self.assertEqual(yuepiao2["books"][0]["title"], "官方12点1")

    # ---- Bug 3: JJWXC gold section malformed book in top 20 fails instead of shifting rank 21+ ----
    def test_jjwxc_gold_section_rejects_malformed_slot_in_top_20(self) -> None:
        items = []
        for i in range(1, 25):
            if i == 5:
                # Malformed 5th book slot (missing novelid link)
                items.append("<li><a href='broken.php'>缺失ID的作品</a></li>")
            else:
                items.append(
                    f"<li><a href='onebook.php?novelid={8100000 + i}'>现言金榜{i}</a>"
                    f"<a href='oneauthor.php?authorid={i}'>作者{i}</a></li>"
                )
        html = (
            "<!DOCTYPE html><html><body><strong class='active'>收入金榜</strong>"
            f"<div><h5>现代言情</h5><ul class='list_01'>{''.join(items)}</ul></div></body></html>"
        )
        adapter = JjwxcRankingAdapter(min_interval_seconds=0.0, sleep_fn=lambda _: None, now_fn=lambda: self.now)
        spec = JJWXC_PLATFORM.boards_by_slug["romance-gold-modern"]
        with self.assertRaises(SourceFetchError):
            adapter.parse_html(spec, html, source_url="https://www.jjwxc.net/topten.php?orderstr=12&t=0", now_dt=self.now)

    # ---- Bug 5: Same-day A -> B -> A publishes latest A without deleting history ----
    def test_same_day_a_b_a_restoration_publishes_latest_a(self) -> None:
        t09 = dt.datetime(2026, 12, 14, 9, 0, 0, tzinfo=BEIJING_TZ)
        t12 = dt.datetime(2026, 12, 14, 12, 0, 0, tzinfo=BEIJING_TZ)
        t18 = dt.datetime(2026, 12, 14, 18, 0, 0, tzinfo=BEIJING_TZ)
        state = ["A"]

        def handler(request: httpx.Request) -> httpx.Response:
            orderstr = request.url.params.get("orderstr")
            t_param = request.url.params.get("t")
            if orderstr == "5" and t_param == "0":
                base = 8000000 if state[0] == "A" else 8900000
                return httpx.Response(200, content=make_jjwxc_month_gb18030(channel="romance", id_base=base))
            if orderstr == "5" and t_param == "1":
                return httpx.Response(200, content=make_jjwxc_month_gb18030(channel="danmei", id_base=8300000))
            return httpx.Response(503)

        client = httpx.Client(transport=httpx.MockTransport(handler))

        def run_at(ts: dt.datetime):
            return CatalogSyncService(
                db_path=self.db_path,
                output_path=self.output_path,
                registry=SourceRegistry([JjwxcRankingAdapter(min_interval_seconds=0.0, max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: ts)]),
                platform_config=JJWXC_PLATFORM,
                http_client=client,
                now_fn=lambda: ts,
            ).run_once()

        # 09:00 -> A
        r1 = run_at(t09)
        self.assertEqual(r1.publish_status, "published")
        # 09:30 -> A again (consecutive A -> A must be unchanged, no duplicate row)
        r1_dup = run_at(t09 + dt.timedelta(minutes=30))
        self.assertEqual(r1_dup.publish_status, "unchanged")

        # 12:00 -> B
        state[0] = "B"
        r2 = run_at(t12)
        self.assertEqual(r2.publish_status, "published")
        self.assertEqual(
            json.loads(self.output_path.read_text(encoding="utf-8"))["boards"][0]["books"][0]["id"],
            "8900001",
        )

        # 18:00 -> A restored! Must publish A and keep all 3 history rows (A, B, A).
        state[0] = "A"
        r3 = run_at(t18)
        self.assertEqual(r3.publish_status, "published")
        self.assertEqual(
            json.loads(self.output_path.read_text(encoding="utf-8"))["boards"][0]["books"][0]["id"],
            "8000001",
        )
        with CatalogDatabase(self.db_path, platform_config=JJWXC_PLATFORM) as db:
            cnt = db.conn.execute(
                "SELECT COUNT(*) FROM board_snapshots WHERE board_slug = 'romance-month'"
            ).fetchone()[0]
            self.assertEqual(cnt, 3)

    # ---- Bug 6: CLI default paths isolated per platform ----
    def test_cli_default_paths_isolated_per_platform(self) -> None:
        import os
        from unittest import mock

        env = {
            "QIDIAN_DB_PATH": "/srv/qidian/db/catalog.db",
            "QIDIAN_OUTPUT_PATH": "/srv/qidian/public/catalog.json",
            "QIDIAN_LOCK_PATH": "/srv/qidian/db/catalog.lock",
        }
        with mock.patch.dict(os.environ, env, clear=True):
            q_db, q_out, q_lock = resolve_platform_paths("qidian")
            j_db, j_out, j_lock = resolve_platform_paths("jjwxc")

            self.assertEqual(q_db, Path("/srv/qidian/db/catalog.db"))
            self.assertEqual(q_out, Path("/srv/qidian/public/catalog.json"))
            self.assertEqual(q_lock, Path("/srv/qidian/db/catalog.lock"))

            # JJWXC must NOT inherit QIDIAN_* paths!
            self.assertEqual(j_db, Path("/data/jjwxc/db/catalog.db"))
            self.assertEqual(j_out, Path("/data/jjwxc/public/catalog.json"))
            self.assertEqual(j_lock, Path("/data/jjwxc/db/catalog.lock"))

    # ---- Bug 8: Shared rate limiter spaces retries and ranking->detail requests >= 1s ----
    def test_jjwxc_shared_rate_limiter_enforces_interval_across_retries_and_detail(self) -> None:
        clock = [0.0]
        sleeps: list[float] = []

        def fake_sleep(sec: float) -> None:
            sleeps.append(sec)
            clock[0] += sec

        limiter = JjwxcRateLimiter(min_interval_seconds=1.0, sleep_fn=fake_sleep, monotonic_fn=lambda: clock[0])
        attempts = [0]

        def handler(request: httpx.Request) -> httpx.Response:
            if request.url.host == "www.jjwxc.net":
                attempts[0] += 1
                if attempts[0] == 1:
                    return httpx.Response(503)  # Triggers retry -> must wait >= 1s!
                return httpx.Response(200, content=make_jjwxc_month_gb18030(channel="romance"))
            if request.url.host == "app.jjwxc.net":
                nid = request.url.params.get("novelId", "")
                return httpx.Response(200, json=make_jjwxc_detail_json(nid))
            return httpx.Response(404)

        client = httpx.Client(transport=httpx.MockTransport(handler))
        ranking = JjwxcRankingAdapter(max_retries=1, backoff_seconds=0.0, sleep_fn=fake_sleep, rate_limiter=limiter, now_fn=lambda: self.now)
        enricher = JjwxcDetailEnricher(sleep_fn=fake_sleep, rate_limiter=limiter, now_fn=lambda: self.now)

        cand = ranking.fetch_board(JJWXC_PLATFORM.boards_by_slug["romance-month"], client)
        with CatalogDatabase(self.db_path, platform_config=JJWXC_PLATFORM) as db:
            enricher.enrich_candidates([cand], db=db, client=client)

        # 2 ranking attempts (1 retry) + 20 detail calls = 22 requests -> 21 sleeps of 1.0s each!
        self.assertEqual(len([s for s in sleeps if s >= 1.0]), 21)

    # ---- Bug 9: Phase 1 legacy quarantine hash (without wordCountText) still blocks re-publish ----
    def test_legacy_phase1_quarantine_hash_still_matches_with_word_count_text(self) -> None:
        from test_catalog_service import make_candidate

        cand = make_candidate(slug="hotsales", board_date="2026-12-14", source_updated_at="2026-12-14T09:30:00+08:00")
        # Add word_count (wordCountText) as ShuhuangRadarAdapter does
        from dataclasses import replace
        cand_with_wc = replace(
            cand,
            books=tuple(replace(b, word_count="120.5万字") for b in cand.books),
        )
        legacy_hash = cand_with_wc.legacy_v1_content_hash()
        self.assertNotEqual(legacy_hash, cand_with_wc.content_hash())

        with CatalogDatabase(self.db_path, platform_config=QIDIAN_PLATFORM) as db:
            # Simulate a Phase 1 quarantined snapshot stored with the old 10-field hash
            with db.conn:
                db.conn.execute(
                    """
                    INSERT INTO board_snapshots (
                        board_slug, board_name, channel, metric, board_date, date_meaning,
                        source_name, source_url, source_updated_at, source_updated_at_utc,
                        fetched_at, fetched_at_utc, content_hash, is_historical_baseline,
                        status, quarantined_at, quarantine_reason
                    ) VALUES (
                        'hotsales', '畅销榜', 'male', '畅销指数', '2026-12-14', 'source_updated_date',
                        'shuhuang-radar', 'https://shuhuang.lzys.cc/', '2026-12-14T09:30:00+08:00',
                        '2026-12-14T01:30:00Z', '2026-12-14T10:00:00+08:00', '2026-12-14T02:00:00Z',
                        ?, 0, 'quarantined', '2026-12-14T10:05:00+08:00', 'phase1 rollback'
                    )
                    """,
                    (legacy_hash,),
                )
            outcome, _ = db.save_board_candidate(cand_with_wc, attempt_at="2026-12-14T12:00:00+08:00")
            self.assertEqual(outcome, "quarantined")

    # ---- Final Bug 1: 06:00 A -> 12:00 A (unchanged) -> 18:00 mobile fails, backup 09:00 B rejected ----
    def test_qidian_mobile_unchanged_refreshes_observed_time_and_blocks_older_backup(self) -> None:
        from test_catalog_service import make_shuhuang_html

        t06 = dt.datetime(2026, 12, 14, 6, 0, 0, tzinfo=BEIJING_TZ)
        t12 = dt.datetime(2026, 12, 14, 12, 0, 0, tzinfo=BEIJING_TZ)
        t18 = dt.datetime(2026, 12, 14, 18, 0, 0, tzinfo=BEIJING_TZ)
        mobile_down = [False]

        def handler(request: httpx.Request) -> httpx.Response:
            if request.url.host == "m.qidian.com":
                if mobile_down[0]:
                    return httpx.Response(202, text="")
                ptype = "yuepiao" if "yuepiao" in request.url.path else "hotsales"
                return httpx.Response(
                    200,
                    text=make_qidian_mobile_html(page_type=ptype, yearmonth="202612", title_prefix="官方A"),
                )
            rank_type = request.url.params.get("rank_type", "")
            titles = {
                "hotsales": "畅销榜",
                "yuepiao": "月票榜",
                "pubnewbook": "公众作者新书榜",
                "mm_hotsales": "女频畅销榜",
                "mm_yuepiao": "女频月票榜",
            }
            return httpx.Response(
                200,
                text=make_shuhuang_html(
                    board_title=titles[rank_type],
                    updated_at="2026-12-14 09:00",
                    id_base=1060000000 + list(titles.keys()).index(rank_type) * 1000,
                    title_prefix="备用九点B",
                ),
            )

        client = httpx.Client(transport=httpx.MockTransport(handler))
        qdb = self.tmp / "final_bug1.db"
        qout = self.tmp / "final_bug1.json"

        def run_at(ts: dt.datetime):
            reg = SourceRegistry([
                QidianMobileAdapter(max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: ts),
                ShuhuangRadarAdapter(max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: ts),
            ])
            return CatalogSyncService(
                db_path=qdb, output_path=qout, registry=reg, platform_config=QIDIAN_PLATFORM,
                baseline_path=BUNDLED_QIDIAN, http_client=client, now_fn=lambda: ts,
            ).run_once()

        # 06:00: mobile succeeds with A
        r06 = run_at(t06)
        self.assertEqual(r06.publish_status, "published")
        mtime_after_06 = qout.stat().st_mtime_ns

        # 12:00: mobile succeeds with identical A -> unchanged (no republish!), observed_at advances to 12:00
        r12 = run_at(t12)
        self.assertEqual(r12.publish_status, "unchanged")
        self.assertEqual(qout.stat().st_mtime_ns, mtime_after_06)

        # 18:00: mobile fails, backup Shuhuang returns 09:00 B -> MUST be rejected (09:00 < 12:00)!
        mobile_down[0] = True
        r18 = run_at(t18)
        by_slug = {r.slug: r for r in r18.board_results}
        self.assertEqual(by_slug["yuepiao"].status, "failed")
        self.assertEqual(by_slug["yuepiao"].source_name, "qidian-mobile")
        pub = json.loads(qout.read_text(encoding="utf-8"))
        yuepiao = next(b for b in pub["boards"] if b["slug"] == "yuepiao")
        self.assertEqual(yuepiao["books"][0]["title"], "官方A1")

    # ---- Final Bug 2: JJWXC ranking 403/429 stops remaining requests & caches failed page ----
    def test_jjwxc_ranking_stops_on_403_and_429_and_caches_failed_page(self) -> None:
        for limit_status in (403, 429):
            with self.subTest(status=limit_status):
                requested_urls: list[str] = []

                def handler(request: httpx.Request) -> httpx.Response:
                    requested_urls.append(str(request.url))
                    orderstr = request.url.params.get("orderstr")
                    t_param = request.url.params.get("t")
                    if orderstr == "5" and t_param == "0":
                        return httpx.Response(200, content=make_jjwxc_month_gb18030(channel="romance"))
                    if orderstr == "12":
                        return httpx.Response(limit_status, text="blocked")
                    return httpx.Response(200, content=make_jjwxc_month_gb18030(channel="danmei"))

                client = httpx.Client(transport=httpx.MockTransport(handler))
                adapter = JjwxcRankingAdapter(min_interval_seconds=0.0, max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: self.now)

                # Board 1 (orderstr=5&t=0) succeeds
                cand1 = adapter.fetch_board(JJWXC_PLATFORM.boards_by_slug["romance-month"], client)
                self.assertEqual(len(cand1.books), 20)
                # Board 2 (orderstr=12&t=0) hits 403/429 -> raises & sets _rate_limited
                with self.assertRaises(SourceFetchError):
                    adapter.fetch_board(JJWXC_PLATFORM.boards_by_slug["romance-gold-modern"], client)
                # Remaining boards must NOT issue any further HTTP requests!
                for slug in ("romance-finished-modern", "danmei-month", "danmei-gold-urban", "danmei-finished-urban"):
                    with self.assertRaises(SourceFetchError):
                        adapter.fetch_board(JJWXC_PLATFORM.boards_by_slug[slug], client)

                self.assertEqual(len(requested_urls), 2)

        # Normal 503 failure on shared page (orderstr=12&t=0) is cached across both gold sections,
        # while independent page (orderstr=16&t=0) still succeeds!
        shared_reqs: list[str] = []

        def handler_503(request: httpx.Request) -> httpx.Response:
            shared_reqs.append(str(request.url))
            orderstr = request.url.params.get("orderstr")
            if orderstr == "12":
                return httpx.Response(503, text="temp error")
            if orderstr == "16":
                return httpx.Response(200, content=make_jjwxc_gold_gb18030(heading="完结金榜"))
            return httpx.Response(404)

        client_503 = httpx.Client(transport=httpx.MockTransport(handler_503))
        adapter_503 = JjwxcRankingAdapter(min_interval_seconds=0.0, max_retries=0, sleep_fn=lambda _: None, now_fn=lambda: self.now)

        with self.assertRaises(SourceFetchError):
            adapter_503.fetch_board(JJWXC_PLATFORM.boards_by_slug["romance-gold-modern"], client_503)
        with self.assertRaises(SourceFetchError):
            adapter_503.fetch_board(JJWXC_PLATFORM.boards_by_slug["danmei-gold-urban"], client_503)
        # orderstr=12&t=0 was only requested ONCE despite two sections sharing it!
        self.assertEqual(len([u for u in shared_reqs if "orderstr=12" in u]), 1)

        # Independent page orderstr=16&t=0 still succeeds!
        fin = adapter_503.fetch_board(JJWXC_PLATFORM.boards_by_slug["romance-finished-modern"], client_503)
        self.assertEqual(len(fin.books), 20)


if __name__ == "__main__":
    unittest.main()
