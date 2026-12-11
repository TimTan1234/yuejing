# projectmem - android-book

_Last updated: 2026-12-11_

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

## Notes
- gotcha: Compose grid card with custom long-press pointerInput plus .clickable: release after a long press without moving also fired onClick. Fix: put the drag pointerInput after .clickable (inner node, sees events first) and consume the final up change. [android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfGrid.kt]
- gotcha: ValueAnimator.end() on an animator that already finished restarts and re-fires onAnimationEnd, so a page-turn callback ran twice per tap (pages skipped). Guard with isRunning before end(). [android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderCanvasView.kt]
- gotcha: reader relayout must keep the original charOffset anchor; re-anchoring to the current page's rawStart on each relayout (first layout runs at a pre-immersive viewport size) drifted the restored position back one page. Save progress with the anchor too. [android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderViewModel.kt]
- New feature: feat(reader): M1.4b — vertical scroll mode (Gemini), page curl geometry/renderer (GPT-Sol) [android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/PageRenderer.kt]
- New feature: feat: M1.5a engine selection/search (GPT-Sol) and annotation/search data layer (Sonnet) [android/core/data/src/main/kotlin/com/yuejing/reader/core/data/AnnotationLogic.kt]
- New feature: feat(reader): M1.5a selection, highlights, notes, bookmarks, in-book search (Gemini) [android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/PageRenderer.kt]
- New feature: feat: M1.5b Mine tab — reading stats, notes, Markdown export, backup/restore [android/app/src/main/java/com/yuejing/reader/YueJingApp.kt]
- New feature: feat: M2.1 WebDAV/OPDS remote libraries [android/core/data/src/main/kotlin/com/yuejing/reader/core/data/BookImportRepository.kt]
- gotcha: Honor/MagicOS release apps produce almost no logcat output; to debug on device, surface the exception chain in UI text temporarily. Also: app had no INTERNET permission until M2.1 (sockets fail with EPERM, mapped to 网络连接失败). [android/app/src/main/AndroidManifest.xml]
- New feature: feat(bookshelf): M3.3 shelf visuals and continue-reading entry (Gemini) [android/core/designsystem/src/main/kotlin/com/yuejing/reader/core/designsystem/theme/Color.kt]

## Key files
- `docs/02-reader-typography-engine.md`
- `docs/03-sync-and-roadmap.md`
- `docs/01-product-and-architecture.md`
- `android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfGrid.kt`
- `android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderCanvasView.kt`
- `android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderViewModel.kt`
- `android/app/src/main/java/com/yuejing/reader/YueJingApp.kt`
- `android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderScrollView.kt`
- `android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/PageRenderer.kt`
- `android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderScreen.kt`
- `android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderSettingsUi.kt`
- `android/core/database/src/main/kotlin/com/yuejing/reader/core/database/Daos.kt`
- `android/core/data/build.gradle.kts`
- `android/core/data/src/main/kotlin/com/yuejing/reader/core/data/BookImportRepository.kt`
- `android/app/src/main/AndroidManifest.xml`
- `android/`
- `-contract.md`
- `docs/tasks/M1.1-contract.md`
- `android/core/parser/src/main/kotlin/com/yuejing/reader/core/parser/txt/BufferedTxtRange.kt`
- `docs/tasks/M1.2-txt-bench.kt.txt`

## Open questions
- None logged yet.
