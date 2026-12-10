# projectmem - android-book

_Last updated: 2026-12-10_

## Project purpose
Replace this placeholder with a concise description of what this project does, who it serves, and the main technologies or runtime assumptions.

## Recent issues
- No issues logged yet.

## Decisions
- Distribution: self-use + private APK sharing with friends (fixed release key, no in-app updater). No "起点" in user-visible app text; docs/code constants may keep it. [docs/01-product-and-architecture.md]
- Typography: lock body font at 21sp, chars-per-line varies by screen (16 chars on 908px/~2.4x is acceptance case). Kinsoku pushes chars down, no compression by default; …… and —— may start a line. [docs/02-reader-typography-engine.md]
- Font: bundle Source Han Sans SC VF subset (8105 chars, ~3-5MB) as default; system font optional; wght slider only for variable fonts. [docs/02-reader-typography-engine.md]
- Positioning: charOffset = in-chapter UTF-16 offset on raw decoded text with clean/purify offset map. TXT authority = file-global char offset; EPUB = spineIndex+offset; source books match by chapter title. [docs/01-product-and-architecture.md]
- Data: bookKey = SHA-256(fileSize + head 64KB + tail 64KB). Synced entities use UUID PKs; device fields moved to local-only book_files. Credentials: Keystore AES-GCM, ciphertext in Room. [docs/01-product-and-architecture.md]
- Sync server: one instance, multiple tokens (CLI user add/revoke, hashed), one SQLite per user. LWW by server receive order. Scope adds replace rules, book sources, reader settings (per-device override), tocRegex. [docs/03-sync-and-roadmap.md]
- Book sources: shared build ships Legado engine + bundled initial sources (copyright risk accepted); subscriptions from sync server GET /api/v1/sources and arbitrary URLs. [docs/03-sync-and-roadmap.md]
- Roadmap: split M1.4 into M1.4a (engine + cover page-turn + settings panel) and M1.4b (scroll + curl). Backup = ZIP of versioned JSON matching sync payload. Reference screenshots go in docs/reference/. [docs/03-sync-and-roadmap.md]
- Bookshelf: drag-to-merge removed (user decision 2026-12-10). Grouping only via long-press menu / batch "移入分组"; long-press on a grid book opens the menu. mergeIntoNewGroup removed from repository and UI. [android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfGrid.kt]

## Notes
- Build env: JDK 17 at ~/opt/jdk17, Android SDK at ~/opt/android-sdk (local.properties sdk.dir, gitignored). Build with `JAVA_HOME=~/opt/jdk17 ./gradlew assembleDebug` from android/. No system java on PATH. [android/]
- gotcha: app Scaffold innerPadding already includes status-bar inset; YueJingApp consumes it via consumeWindowInsets so tab-screen TopAppBars must not re-apply top insets (EmptyTabScreen uses WindowInsets(0,0,0,0)). [android/app/src/main/java/com/yuejing/reader/YueJingApp.kt:84]
- Team workflow: Sonnet (subagent), GPT-Sol 6.2 and Gemini Neon (user relays prompts) each own paths per docs/tasks/<milestone>-contract.md; only Sonnet edits Gradle files; Claude Opus reviews and builds. [docs/tasks/M1.1-contract.md]
- gotcha: TXT parser GB18030 fast path uses a lazily built 2-byte lookup table (Gb18030DoubleByte) and falls back to the platform decoder per block on 4-byte/unmapped sequences. 49MB GB18030 parse ~0.6s desktop JVM (was 4.7s); not yet measured on device. [android/core/parser/src/main/kotlin/com/yuejing/reader/core/parser/txt/BufferedTxtRange.kt]
- TXT benchmark harness kept at docs/tasks/M1.2-txt-bench.kt.txt; copy into core/parser/src/test/kotlin/tmpbench/ to run, then delete (do not commit as a test). [docs/tasks/M1.2-txt-bench.kt.txt]
- Device delivery: private GitHub repo TimTan1234/yuejing; debug APKs published as prerelease per milestone (gh release create v0.1.0-mX.Y). Debug-signed; switch to fixed release key before sharing with friends. [android/app/build/outputs/apk/debug/]
- gotcha: Test phone Honor AAK-AN00 (MagicOS, Android 16/SDK 36), wireless adb at 192.168.3.6 (ports change; discover with `adb mdns services`). Its package installer UI can spin on "installing" forever even though install already succeeded; check `pm list packages com.yuejing` and launch with `am... [android/app]
- gotcha: Compose debug builds jank on first scroll (TOC 560 items: 19 janky frames debug vs 1 release on Honor AAK-AN00). Always judge performance and do device acceptance on assembleRelease (currently signed with debug key). [android/app/build.gradle.kts]
- gotcha: Compose grid card with custom long-press pointerInput plus .clickable: release after a long press without moving also fired onClick. Fix: put the drag pointerInput after .clickable (inner node, sees events first) and consume the final up change. [android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfGrid.kt]

## Key files
- `docs/01-product-and-architecture.md`
- `docs/03-sync-and-roadmap.md`
- `docs/02-reader-typography-engine.md`
- `android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfGrid.kt`
- `android/`
- `android/app/src/main/java/com/yuejing/reader/YueJingApp.kt`
- `docs/tasks/M1.1-contract.md`
- `-contract.md`
- `android/core/parser/src/main/kotlin/com/yuejing/reader/core/parser/txt/BufferedTxtRange.kt`
- `docs/tasks/M1.2-txt-bench.kt.txt`
- `android/app/build/outputs/apk/debug/`
- `android/app`
- `android/app/build.gradle.kts`

## Open questions
- None logged yet.
