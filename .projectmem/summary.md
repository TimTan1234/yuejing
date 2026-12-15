# projectmem - android-book

_Last updated: 2026-12-14_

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
- New feature: feat(ui): M3.5 storefront, shelf drawer and book detail page (Gemini) [android/app/src/main/java/com/yuejing/reader/YueJingApp.kt]
- New feature: feat(bookshelf): original anime-style reading wallpaper for the shelf header [android/feature/bookshelf/src/main/res/drawable-nodpi/shelf_reading_wallpaper.webp]
- New feature: feat(ui): 阅境东方幻想主题、精选与书架改版及目录定位 [android/app/src/main/java/com/yuejing/reader/MainActivity.kt]
- New feature: feat(android): 阅境 UI 2.0、书源与进度修复及 GitHub Actions APK 构建 [android/app/src/main/java/com/yuejing/reader/YueJingApp.kt]
- New feature: feat(discovery): 实现书城服务第一期 A/B、隔离回滚与 Docker 部署 [android/core/data/src/main/kotlin/com/yuejing/reader/core/data/DiscoveryRepository.kt]
- New feature: feat(discovery): 接入起点官方移动页与晋江双平台书城 [android/core/data/src/main/kotlin/com/yuejing/reader/core/data/DiscoveryRepository.kt]
- New feature: feat(ui): 统一二级页、弹窗与错误提示，适配横屏和深色启动 [android/app/src/main/java/com/yuejing/reader/YueJingApp.kt]
- gotcha: no java on PATH on dev box; use JAVA_HOME=/home/tim/opt/jdk17. core:source is a JVM module, so run :core:source:test (testDebugUnitTest does not exist there). [android/core/source/build.gradle.kts]
- gotcha: OnlineBookRepository tests with several sources need CoroutineScope(SupervisorJob() + Dispatchers.IO); a plain Job lets one failing source cancel the others ("请求已中断"), silently dropping doneSources. [android/core/data/src/test/kotlin/com/yuejing/reader/core/data/OnlineExactSearchTest.kt]
- gotcha: local builds need catalogUrl/jjwxcCatalogUrl gradle properties (now in ~/.gradle/gradle.properties on dev box). Without them jjwxc_catalog_endpoint is empty, so the 起点/晋江 platform switch is hidden and qidian falls back to bundled data. CI injects them from repo vars. [android/core/data/build.gradle.kts:15]

## Key files
- `android/app/src/main/java/com/yuejing/reader/YueJingApp.kt`
- `android/core/data/build.gradle.kts`
- `android/core/data/src/main/kotlin/com/yuejing/reader/core/data/OnlineBookRepository.kt`
- `android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfGrid.kt`
- `android/core/designsystem/src/main/kotlin/com/yuejing/reader/core/designsystem/theme/Theme.kt`
- `docs/02-reader-typography-engine.md`
- `docs/03-sync-and-roadmap.md`
- `android/app/src/main/AndroidManifest.xml`
- `android/core/designsystem/src/main/kotlin/com/yuejing/reader/core/designsystem/theme/Color.kt`
- `android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookCover.kt`
- `docs/01-product-and-architecture.md`
- `android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderCanvasView.kt`
- `android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderViewModel.kt`
- `android/core/data/src/main/kotlin/com/yuejing/reader/core/data/ReaderRepository.kt`
- `android/core/database/src/main/kotlin/com/yuejing/reader/core/database/Daos.kt`
- `android/core/database/src/main/kotlin/com/yuejing/reader/core/database/Entities.kt`
- `android/core/data/src/test/kotlin/com/yuejing/reader/core/data/OnlineBookTest.kt`
- `.github/workflows/android-debug.yml`
- `android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderScrollView.kt`
- `android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/PageRenderer.kt`

## Open questions
- None logged yet.
