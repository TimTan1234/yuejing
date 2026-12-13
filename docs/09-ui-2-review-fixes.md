# 阅境 UI 2.0 代码审查专项修复记录

本文记录 UI 2.0 改版后针对 P1 / P2 / P3 审查意见的全部专项修复、验证结果与待真机验收项。

---

## 1. 问题根因与实际修改方案

### P1-1. 修复书源选择错乱
- **问题根因**：`BookDetailUiState` 原使用列表下标 `selectedHitIndex: Int` 记录选中书源；而 `OnlineBookRepository.search()` 会随着多源异步返回持续插入更高权重或重新排序的结果，导致同一数组下标指向其他书源，或已选书源消失时被静默切换到下标 0。
- **修改方案**：
  - 新增 [BookSourceSelection.kt](file:///workspace/android-book/android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookSourceSelection.kt)，定义稳定标识 `OnlineSourceKey(sourceId, bookUrl)` 与纯状态机 `SourceSelectionState`。
  - 用户尚未主动选择时（`userSelectedKey == null`），`resolveActiveHit(hits)` 默认取推荐首项 `hits.firstOrNull()`。
  - 用户主动选择后，仅按 `sourceId + bookUrl` 精确匹配；异步插入或重排时保持原选择不变。
  - 已选书源从后续结果中消失时，`selectedHitMissing = true`、`activeHit = null`，禁止静默切换；书源行与弹窗以 `MaterialTheme.colorScheme.error` 提示“已选书源已失效，请重新选择”，底栏切换为“重新选源”按钮，避免误用其他书源入架或开读。
  - 加入书架、开始阅读、书源弹窗全部读取同一份 `uiState.activeHit` / `uiState.selectedHitMissing`；重试搜索 `retrySourceSearch()` 时调用 `sourceSelection.reset()` 重置选中与失效状态。

### P1-2. 修复书架吸顶栏与系统状态栏重叠
- **问题根因**：`YueJingApp` 全局 `Scaffold` 移除顶部 `WindowInsets` 以实现沉浸式页头后，`BookshelfScreen` 的 `LazyColumn` 从 `y = 0` 开始排版，`stickyHeader` 吸顶时会贴到 `y = 0`，与系统状态栏/刘海重叠。
- **修改方案**：
  - 移除 `stickyHeader`，在 `LazyColumn` 中将 `BookshelfActionBar(pinned = false)` 作为普通项紧贴 2:1 插画页头渲染。
  - 通过 `WindowInsets.statusBars.getTop(density)`（动态读取系统真实 inset，不使用硬编码 dp）与 `top_brand_bar` 的实时底部像素 `headerItem.offset + headerItem.size <= statusBarTopPx` 计算 `isActionBarPinned`。
  - 吸顶瞬间在顶层 `Box` 中无缝叠加 `BookshelfActionBar(pinned = true)`：其背景色 `surface` 延伸至状态栏下方，交互行通过 `statusBarsPadding()` 固定在状态栏下方，实现零跳动、零双重留白、零背景断层。
  - 下拉刷新 `PullToRefreshBox` 使用自定义 `PullToRefreshDefaults.Indicator` 并添加 `statusBarsPadding()`；搜索态与管理态 `TopAppBar` 使用 `WindowInsets.statusBars`。

### P2-3. 修复简介清洗误删正常正文
- **问题根因**：旧版 `TRAILING_PAIRED_SEO` 允许在“最新章节 / 手机阅读 / 在线阅读”前匹配任意 0–30 个字符，导致“他追到了最新章节，又打开手机阅读。”、“少年失踪了。她找到了最新章节，决定在线阅读。”等包含正常动词/代词的正文被误判为双段 SEO 尾缀而整句删除。
- **修改方案**：
  - 重写 [IntroTextCleaner.kt](file:///workspace/android-book/android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/IntroTextCleaner.kt)，新增可选真实书名参数 `cleanIntro(intro: String?, bookTitle: String? = null)`，并在 `DiscoveryScreen.kt` 和 `BookDetailScreen.kt` 调用时传入真实书名。
  - 将易回溯的复杂正则替换为线性尾部扫描 `stripTrailingPairedSeo`（仅检查最后一句边界之后的尾部片段，避免主线程正则回溯性能隐患）。
  - 严格收紧判定：仅当尾缀前缀满足以下高置信度条件之一时才清理——(1) 精确匹配真实 `bookTitle`（含或不含书名号）；(2) 带 `《...》` 书名号；(3) 无前缀纯 SEO 词；(4) 连续 ≥ 2 段尾缀拥有**完全相同的短前缀**且不含常见叙事代词/动词（如“他/她/追/找/打开/决定/了/的”等）。无法确认时一律保留原文。
  - 清洗仅作用于展示层，不修改数据库原始数据。

### P2-4. 统一系统状态栏图标颜色管理
- **问题根因**：`YueJingApp`、`BookshelfScreen`、`MineScreen` 各自维护 `LaunchedEffect` 直接写入 `WindowCompat.getInsetsController`，存在状态竞争覆盖；且滚动离开深色插画页头后状态栏图标未随背景切换；`ReaderAnnotationUi` 中的 `ModalBottomSheetSystemBarsEffect` 使用 `SideEffect` 导致每次重组都重复写入窗口属性并同时操作主 Activity 窗口。
- **修改方案**：
  - 在设计系统层新增 [SystemBars.kt](file:///workspace/android-book/android/core/designsystem/theme/SystemBars.kt)，定义单一窗口归属协议 `LocalStatusBarAppearanceReporter` 与 `ReportStatusBarAppearance(routeKey, darkIcons)`。
  - [YueJingApp.kt](file:///workspace/android-book/android/app/src/main/java/com/yuejing/reader/YueJingApp.kt) 作为主 Activity 窗口的唯一控制者：按当前 `activeRouteKey` 解析路由覆盖值或默认值，仅在状态变化时通过单一 `LaunchedEffect` 更新 `isAppearanceLightStatusBars` / `isAppearanceLightNavigationBars`；进入 `ReaderRoute` 时交由阅读器沉浸控制器，退出时立即自动恢复。
  - `BookshelfScreen`、`MineScreen`、`BookDetailScreen` 均移除直接 `WindowCompat` 调用，改为根据页面模式与实时滚动位置（是否滚过深色插画页头）上报 `ReportStatusBarAppearance`；`MineScreen` 和 `BookDetailScreen` 滚过页头后同步显示状态栏高度的背景遮挡层，防止正文与状态栏图标重叠。
  - `ReaderAnnotationUi.kt` 的 `ModalBottomSheetSystemBarsEffect` 改为 `DisposableEffect(dialogWindow, view, sheetIsLight)`，仅配置弹窗自身 `DialogWindow`，不每帧写入且不干扰主窗口，关闭时恢复原值。

### P2-5. 修复阅读进度真实性
- **问题根因**：`BookDetailRepository.load()` 原将缺失的 `ReadingProgress` 强行转为 `progressPercent = 0f`、`progressChapterIndex = 0`，而 `BookDetailScreen` 仅以 `lastReadAt != null` 判断是否已读，导致“已打开但无真实进度记录”被误显示为虚假 `0%`；同时从阅读器返回详情页时未刷新进度。
- **修改方案**：
  - 在 [BookDetailModels.kt](file:///workspace/android-book/android/core/model/src/main/kotlin/com/yuejing/reader/core/model/BookDetailModels.kt) 中新增 `BookReadingProgressState`（`UNREAD`、`OPENED_NO_PROGRESS`、`ZERO_PERCENT`、`IN_PROGRESS`、`FINISHED`），将 `ShelfBookDetail` 的进度字段升级为 `hasReadingProgress: Boolean`、`progressPercent: Float?`、`progressChapterIndex: Int?`。
  - [BookDetailRepository.kt](file:///workspace/android-book/android/core/data/src/main/kotlin/com/yuejing/reader/core/data/BookDetailRepository.kt) 直接透传真实 `ReadingProgressDao` 查询结果（无记录时为 `null`，真实 `0f` 保留为 `0f`）。
  - `BookDetailScreen` 的 `DetailProgressAndStatusStrip` 严格区分五种状态：`OPENED_NO_PROGRESS` 显示“已打开 · 暂无阅读进度”且不展示虚假 0% 与进度条；`ZERO_PERCENT` / `IN_PROGRESS` 进度条与整数百分比严格一致；`FINISHED` 显示“已读完”。
  - `BookDetailViewModel.refreshShelfDetail()` 配合 `LifecycleEventEffect(Lifecycle.Event.ON_RESUME)` 在从阅读器返回详情页时无闪烁刷新最新进度与章节。

### P3-6. 精选页横幅适配
- **问题根因**：此前仅在 `fontScale > 1.2f` 时切换为固定 `108.dp`，在 `320dp` 窄屏（4:1 高度仅 72dp）或 `1.15x / 1.5x` 字号下，两行标题和榜单徽章存在垂直裁切风险；且自动轮播在页面不可见时仍在后台运行。
- **修改方案**：
  - 在 [DiscoveryScreen.kt](file:///workspace/android-book/android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/DiscoveryScreen.kt) 中改用 `BoxWithConstraints` 计算 `bannerHeight = maxOf(maxWidth / 4f, ((16f + 4f + 44f) * fontScale + 22f).dp)`，在标准宽度保持 4:1 画幅，同时保证 320–430dp 宽度与 1.0–1.5× 字号下均不裁切。
  - 自动轮播接入 `lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED)`，页面不可见或进入后台时自动暂停；仅有 1 张横幅时隐藏指示点并关闭轮播；切换频道时保持 `pagerState.currentPage` 合法边界。

### P3-7. 统一设计系统与资源合规
- `BookshelfDialogs.kt` 单书弹窗的「移出书架」与 `BookshelfScreen.kt` 批量管理栏的「移出」改为使用 `MaterialTheme.colorScheme.error` 语义色（不再复用品牌 `primary`）。
- 书源失效提示使用 `MaterialTheme.colorScheme.error`；主要交互按钮和行项统一复用 `YueJingSpacing.MinTouchTarget`（48dp）与 `YueJingThemeTokens`。
- 已核验 APK 内容：仅包含 `res/drawable-nodpi-v4/` 下的 10 张压缩 WebP，无任何 `android-photo/` 原始 PNG 打包进 APK。

### P3-8. 拆分大型组件
在不改变业务与模块边界的前提下完成组件拆分：
- `feature/bookshelf`：`BookshelfScreen.kt`（1387 行 -> 825 行）拆出 [BookshelfHeader.kt](file:///workspace/android-book/android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfHeader.kt) 与 [BookshelfActionBar.kt](file:///workspace/android-book/android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfActionBar.kt)。
- `feature/library`：`BookDetailScreen.kt`（1095 行 -> 470 行）拆出 [BookDetailHeader.kt](file:///workspace/android-book/android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailHeader.kt)、[BookDetailSourceSection.kt](file:///workspace/android-book/android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailSourceSection.kt) 与 [BookDetailBottomBar.kt](file:///workspace/android-book/android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailBottomBar.kt)。

---

## 2. 本次专项修复涉及文件列表

### 新增文件
- `android/core/designsystem/src/main/kotlin/com/yuejing/reader/core/designsystem/theme/SystemBars.kt`
- `android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfHeader.kt`
- `android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfActionBar.kt`
- `android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookSourceSelection.kt`
- `android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailHeader.kt`
- `android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailSourceSection.kt`
- `android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailBottomBar.kt`
- `android/feature/library/src/test/kotlin/com/yuejing/reader/feature/library/BookSourceSelectionTest.kt`
- `android/feature/library/src/test/kotlin/com/yuejing/reader/feature/library/BookDetailProgressStateTest.kt`
- `docs/09-ui-2-review-fixes.md`

### 修改文件
- `android/app/src/main/java/com/yuejing/reader/YueJingApp.kt`
- `android/core/model/src/main/kotlin/com/yuejing/reader/core/model/BookDetailModels.kt`
- `android/core/data/src/main/kotlin/com/yuejing/reader/core/data/BookDetailRepository.kt`
- `android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfScreen.kt`
- `android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfDialogs.kt`
- `android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailViewModel.kt`
- `android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailScreen.kt`
- `android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/DiscoveryScreen.kt`
- `android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/IntroTextCleaner.kt`
- `android/feature/library/src/test/kotlin/com/yuejing/reader/feature/library/IntroTextCleanerTest.kt`
- `android/feature/library/src/main/res/values/strings.xml`
- `android/feature/settings/src/main/kotlin/com/yuejing/reader/feature/settings/MineScreen.kt`
- `android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderAnnotationUi.kt`

---

## 3. 新增测试与全量测试结果

全部单元测试共 **117 项，全部通过（0 失败，0 错误）**：

| 模块 | 测试类 | 用例数 | 结果 |
| --- | --- | --- | --- |
| `:feature:library` | `BookSourceSelectionTest`（新增：异步插入、重排、同源不同 URL、选中消失不静默切换、重试重置） | 6 | PASSED |
| `:feature:library` | `BookDetailProgressStateTest`（新增：未读/已打开无进度/真实 0%/阅读中/已读完 5 态） | 5 | PASSED |
| `:feature:library` | `IntroTextCleanerTest`（扩充至 16 项，含两例已确认误删正文、书名匹配、混合正文/推广边界） | 16 | PASSED |
| `:feature:library` | `DiscoveryBannerMapperTest` | 8 | PASSED |
| `:feature:settings` | `MineFormattingTest` | 6 | PASSED |
| `:feature:reader` | `CatalogRowsTest` + `CurlGeometryTest` | 10 | PASSED |
| `:core:data` | 14 个测试类（含 `OnlineBookUpdateTest` 等） | 66 | PASSED |
| `:feature:bookshelf` / `:app` | 无单测源码 | — | `NO-SOURCE` |

---

## 4. APK 构建、签名与代码检查结果

- **APK 路径**：`android/app/build/outputs/apk/debug/app-debug.apk`
- **APK 体积**：**28 MB**
- **`apksigner verify --verbose`**：
  - `Verifies`
  - `Verified using v2 scheme (APK Signature Scheme v2): true`
  - `Number of signers: 1`
- **`git diff --check`**：通过（0 空白/冲突标记错误）
- **APK 图片资源审计**：仅打包 10 张压缩 WebP（`shelf_*` / `banner_*` / `profile_*`），未包含任何 `android-photo/` 原始 PNG。

---

## 5. 仍需真机验证的场景

**当前环境无连接的 Android 真机或模拟器（`adb devices` 为空），视觉验收尚未完成。** 以下场景需在真机上实际确认：

1. **书架吸顶过渡与状态栏**：在不同刘海/挖孔屏高度下快速上下滑动书架，确认 `BookshelfActionBar` 吸顶切换无像素跳动、无状态栏重叠，且下拉刷新指示器、搜索、管理、分组、空书架均表现正常。
2. **多屏宽与大字号**：在 320dp / 360dp / 393dp / 430dp 宽度与 1.0 / 1.15 / 1.3 / 1.5× 字体缩放下，验证精选 4:1 横幅无垂直裁切、书架 3 套壁纸人物面部与手部不被遮挡。
3. **系统栏图标动态切换**：在浅色 / 深色 / 跟随系统三种模式下，验证书架、我的、详情页滚动前后状态栏图标明暗切换，以及阅读器夜间打开目录/设置/笔记/换源弹窗及关闭返回后的图标恢复。
4. **阅读进度回流与书源实测**：从详情页进入阅读器翻页后返回，确认章节与进度实时刷新；在弱网/多书源异步返回场景下验证选源锁定与失效提示。

---

## 6. 尚未解决的问题

- **无真机自动化截图与 UI 渲染回归测试**：当前缺少设备/模拟器，Compose UI 层视觉效果与系统栏实际渲染尚待真机核验。
- **`OnlineBookUpdateTest` 历史并发敏感性**：在极高并行度下偶发超时/抖动（本次 `--rerun-tasks` 66/66 全部通过），属既有数据层测试范围，未在本次 UI 修复中改动。
