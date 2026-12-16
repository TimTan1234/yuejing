# projectmem - android-book

_Last updated: 2026-12-16_

## Project purpose
Replace this placeholder with a concise description of what this project does, who it serves, and the main technologies or runtime assumptions.

## Recent issues
- No issues logged yet.

## Decisions
- Distribution: self-use + private APK sharing with friends (fixed release key, no in-app updater). No "起点" in user-visible app text; docs/code constants may keep it. [docs/01-product-and-architecture.md]
- Positioning: charOffset = in-chapter UTF-16 offset on raw decoded text with clean/purify offset map. TXT authority = file-global char offset; EPUB = spineIndex+offset; source books match by chapter title. [docs/01-product-and-architecture.md]
- Data: bookKey = SHA-256(fileSize + head 64KB + tail 64KB). Synced entities use UUID PKs; device fields moved to local-only book_files. Credentials: Keystore AES-GCM, ciphertext in Room. [docs/01-product-and-architecture.md]
- Sync server: one instance, multiple tokens (CLI user add/revoke, hashed), one SQLite per user. LWW by server receive order. Scope adds replace rules, book sources, reader settings (per-device override), tocRegex. [docs/03-sync-and-roadmap.md]
- Book sources: shared build ships Legado engine + bundled initial sources (copyright risk accepted); subscriptions from sync server GET /api/v1/sources and arbitrary URLs. [docs/03-sync-and-roadmap.md]
- Roadmap: split M1.4 into M1.4a (engine + cover page-turn + settings panel) and M1.4b (scroll + curl). Backup = ZIP of versioned JSON matching sync payload. Reference screenshots go in docs/reference/. [docs/03-sync-and-roadmap.md]
- Bookshelf: drag-to-merge removed (user decision 2026-12-10). Grouping only via long-press menu / batch "移入分组"; long-press on a grid book opens the menu. mergeIntoNewGroup removed from repository and UI. [android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfGrid.kt]
- Typography: lock body font at 20sp (measured from Qidian screenshots: 70.5px glyph at 3.5x on Honor AAK-AN00, 16 chars/line). Chars-per-line varies by screen. Kinsoku pushes chars down, no compression; …… and —— may start a line. [docs/02-reader-typography-engine.md]
- Font: default reader font is bundled HanYiZhongHeiJian.ttf (fontId hanyi_zhonghei_jian, static weight, user-provided; personal non-commercial license, user accepts redistribution risk for private APK sharing). Source Han Sans SC VF subset stays bundled as optional variable font. [docs/02-reader-typography-engine.md]
- Library tab + Qidian data: deferred to Phase 3 (book-source engine). Feasible scope = public web metadata only (search, details, rankings, update notices). Do not reverse-engineer Qidian app API signing, and never fetch/decrypt paid chapter content. [docs/03-sync-and-roadmap.md]
- JJWXC remote details auto-search book sources via OnlineBookRepository.searchExact: raw hits filtered (trimmed title equal + trustedAuthor equal, truncated/placeholder authors rejected) before groupHits/mergeLooseAuthors. Replaces doc 12 "no auto search for JJWXC". [android/core/data/src/main/kotlin/com/yuejing/reader/core/data/OnlineBookRepository.kt]
- JJWXC exact match uses exactAuthor (strips "作者" label only before an explicit colon; keeps pen names like 作者小明). searchSources takes resolveAuthor returning String? so grouping, bookKey and addToShelf share the same author. Detail UI: searchFailed flag + SourceSearchOutcome. [android/core/data/src/main/kotlin/com/yuejing/reader/core/data/OnlineBookRepository.kt]
- Reader findSources filters raw hits by the stored shelf identity (title + already-normalized author, exactAuthor on candidates) before groupHits; blank-author legacy records accept only unsigned hits; unrebuildable keys get no candidates. changeSource checks onlineBookKey(hit.name, hit.author)... [android/core/data/src/main/kotlin/com/yuejing/reader/core/data/OnlineBookRepository.kt]
- CURL page turn always uses a vertical crease (CurlCorner.MIDDLE) for drags and taps, matching the reference app; finger height ignored. Back of the page: bg overlay 0xCC (faint mirrored text) plus a fold-local light gradient (dim free edge, bright before crease) and an edge shadow cast on the... [android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/curl/CurlRenderer.kt]

## Notes
- New feature: feat(ui): 统一二级页、弹窗与错误提示，适配横屏和深色启动 [android/app/src/main/java/com/yuejing/reader/YueJingApp.kt]
- gotcha: no java on PATH on dev box; use JAVA_HOME=/home/tim/opt/jdk17. core:source is a JVM module, so run :core:source:test (testDebugUnitTest does not exist there). [android/core/source/build.gradle.kts]
- gotcha: OnlineBookRepository tests with several sources need CoroutineScope(SupervisorJob() + Dispatchers.IO); a plain Job lets one failing source cancel the others ("请求已中断"), silently dropping doneSources. [android/core/data/src/test/kotlin/com/yuejing/reader/core/data/OnlineExactSearchTest.kt]
- gotcha: local builds need catalogUrl/jjwxcCatalogUrl gradle properties (now in ~/.gradle/gradle.properties on dev box). Without them jjwxc_catalog_endpoint is empty, so the 起点/晋江 platform switch is hidden and qidian falls back to bundled data. CI injects them from repo vars. [android/core/data/build.gradle.kts:15]
- New feature: feat(android): 支持自定义 JSON 主题配置并合入 UI 2.2、书源校验与书评更新 [android/app/src/main/java/com/yuejing/reader/MainActivity.kt]
- Merge: feat: upgrade discovery page layout
- New feature: feat: 接入 DaoSearch 作品发现服务，修复阅读锚点与并发排版并补充部署和真机审查文档 [android/core/data/src/main/kotlin/com/yuejing/reader/core/data/DiscoveryInsights.kt]
- New feature: feat: unify ranked detail links and sections, refine collapsing header and reading actions [android/app/src/main/java/com/yuejing/reader/YueJingApp.kt]
- New feature: feat: show session-scoped DaoSearch signals and recommendations inline with bounded caching [android/core/data/src/main/kotlin/com/yuejing/reader/core/data/DiscoveryInsights.kt]
- New feature: feat: personalize channel shelves locally and prefetch bounded cover thumbnails [android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailHeader.kt]

## Key files
- `android/app/src/main/java/com/yuejing/reader/YueJingApp.kt`
- `android/core/data/src/main/kotlin/com/yuejing/reader/core/data/OnlineBookRepository.kt`
- `android/core/data/build.gradle.kts`
- `android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfGrid.kt`
- `android/core/designsystem/src/main/kotlin/com/yuejing/reader/core/designsystem/theme/Theme.kt`
- `android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/DiscoveryScreen.kt`
- `android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailScreen.kt`
- `docs/02-reader-typography-engine.md`
- `docs/03-sync-and-roadmap.md`
- `android/app/src/main/AndroidManifest.xml`
- `android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookCover.kt`
- `android/core/designsystem/src/main/kotlin/com/yuejing/reader/core/designsystem/theme/Color.kt`
- `.github/workflows/android-debug.yml`
- `android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailViewModel.kt`
- `docs/01-product-and-architecture.md`
- `android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderCanvasView.kt`
- `android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderViewModel.kt`
- `android/core/database/src/main/kotlin/com/yuejing/reader/core/database/Daos.kt`
- `android/core/data/src/main/kotlin/com/yuejing/reader/core/data/ReaderRepository.kt`
- `android/core/data/src/main/kotlin/com/yuejing/reader/core/data/BookImportRepository.kt`

## Open questions
- None logged yet.
