# 10 · 夜间调研：书源校验 / 晋江书城 / UI / 阅读体验

> 日期：2026-12-13。本文只做调研，没有改代码。四个主题由四个子 agent 并行调研，再汇总到本文。

## 1. 书源校验机制

### 1.1 现状：没有批量校验或健康检查

**已有的部分**

- **单源调试**：`SourceDebugRepository.debug(sourceId, keyword)`，见 `android/core/data/src/main/kotlin/com/yuejing/reader/core/data/SourceDebugRepository.kt:83-132`。
  - 按「搜索 → 详情 → 目录（取第一个非卷章节）→ 正文」的顺序执行。
  - 结果以 `SourceDebugEvent` 流输出（`:30-37`），出错时发出 `Failed(step, msg)`。
  - 引擎日志来自 `SourceEngine(client) { log }`（`:97`）。
  - UI 在 `feature/library/SourceDebugPage.kt:65`，只能手动调试单个源，结果不保存。
- **搜索时的失败计数**：`OnlineBookRepository.kt:244-290` 的搜索并发数为 16，每个源超时 15s。失败时只把 `failed` 计数加一，不记录是哪个源失败，也不持久化。
- **可复用的并发写法**：`checkUpdates`（`OnlineBookRepository.kt:504`）采用「detached `async` + `withTimeoutOrNull` + `cancel`」，可以避免 OkHttp 读阻塞导致协程卡死。
- **书源实体**：`BookSourceEntity`（`core/database/.../Entities.kt:170-185`）只有 `enabled/supported/hasJs/weight/updatedAt` 字段，没有响应时间、最近校验时间或错误信息。数据库版本是 6。
- **书源管理筛选**：`SourceFilter` 只有 All/Enabled/Disabled/Group 四种，没有按状态或耗时排序。

**缺失的部分**

- 没有批量校验，也没有 WorkManager 定时任务。
- 引擎不支持「发现」（explore）：`exploreUrl` 字段会被解析，但没有被使用。
- 不支持 `ruleSearch.checkKeyword`。
- 单元测试全部离线，不访问真实书源。
- `docs/tasks/M3.1-contract.md:434` 记录过一次人工批量测试：260 个内置源中只有 21 个四步全部通过。仓库里没有这次测试的脚本。
- 同步服务器端没有校验工具。

### 1.2 Legado 的做法（CheckSourceService）

依据 fork `hectorqin/legado` 的源码整理。`gedoor/legado` 主仓库现在只剩 README。

**配置**

- 默认检测关键词「我的」，可以用书源的 `ruleSearch.checkKeyword` 覆盖。
- 每个书源的总超时默认 180s。
- 五个步骤开关：搜索、发现、详情、目录、正文。

**执行**

- 由前台 Service 运行，用线程池并发，通知栏显示进度。

**步骤**

1. 搜索：拿第一本结果，依次测详情、目录（前 2 章）、第 1 章正文。
2. 发现：拿第一个分类的第一本书，同样走一遍。

**失败归类**

- 失败原因写进书源分组，例如「搜索失效」「发现失效」「目录失效」「正文失效」「校验超时」「js失效」「网站失效」。
- 错误信息写进 `bookSourceComment`。
- 记录 `respondTime`，可以按它排序。

**处理方式**：Legado 不会自动禁用书源。用户按失效分组筛选后，手动批量禁用或删除。

### 1.3 建议方案

**A. App 内批量校验（推荐先做，约 3–4 人日）**

1. 把 `SourceDebugRepository.debug` 的四步流程抽成 `SourceChecker`，调试页和批量校验共用。
   - 返回 `CheckResult(status, failedStep, message, respondMs)`。
   - 状态取值：`OK / SEARCH_EMPTY / TOC_EMPTY / CONTENT_EMPTY / TIMEOUT / JS_ERROR / NETWORK_ERROR / UNSUPPORTED`。
2. 并发与超时：沿用 `checkUpdates` 的写法，并发 4–8，每个源总超时 60s，每个源用独立的 CookieJar。
   - 检测关键词可配置，并支持 `checkKeyword`。
3. 存储：新建独立表 `source_checks(sourceId PK, status, step, message, respondMs, checkedAt)`，数据库升到 v7。
   - 不要放进 `BookSourceEntity`，原因有两个：
     - 订阅刷新时 `upsertAll` 会覆盖书源记录。
     - 书源参与同步，而校验结果取决于本机网络，不应同步。
4. 执行：用 WorkManager 加前台通知，任务可以取消。
5. UI：
   - 书源页支持多选或全选后「校验」。
   - 增加「失效」筛选和「按耗时排序」。
   - 每行显示状态 chip，点击进入调试页查看日志。
   - 「一键禁用失效源」复用 `batchSetEnabled(false)`。默认不自动禁用。
6. 发现校验放到第二期（约 2 人日），因为引擎还要先实现 `explore()`。

**B. 服务端定时校验（可选，约 2–3 人日）**

- 写一个 JVM CLI，复用 `core/source`，每天对订阅源跑一遍，生成 `health.json`，或者给失效源加上「失效」分组标记。
- 前提：`core/source` 不依赖 `android.*`。
- 机房 IP 和手机网络的结果会不一致，服务端结果只能作参考。

**风险**

- Cloudflare 或 WebView 验证会导致误判，把正常源判为「网站失效」。
- 批量请求同一域名可能被封，需要按 host 限制并发。
- 需要 JS 或登录的源容易误报，应单独标记，不算失效。
- 固定关键词搜不到结果会误报。
- 书源状态波动大，建议连续失败 2 次才提示。
- 260 个源最坏情况约需 45 分钟，任务必须可取消并显示进度。

## 2. 晋江数据接入书城

### 2.1 现状

**服务端**（`tools/qidian/catalog_service/`）

- `models.py` 写死了 6 个 `BoardSpec`（male/female 两个频道），每个榜 20 本。
- 封面只接受 `bookcover.yuewen.com` 的地址。
- `adapters.py` 已经有 `BoardSourceAdapter` 抽象，现有实现是 `ShuhuangRadarAdapter` 和 `RankTrackerJsonAdapter`。
- `validator.py`、`db.py`、`publisher.py` 与数据源无关，可以直接复用。
- 刷新方式：Cron 每 6 小时运行一次 Docker 任务，Caddy 提供静态文件 `/qidian/catalog.json`。

**Android 端**

- `DiscoveryCatalogDecoder`（`DiscoveryRepository.kt`）写死了以下校验规则：
  - 榜单必须正好是这 6 个，每个 20 本。
  - book id 必须是纯数字。
  - 封面域名必须在阅文白名单内。
- `DiscoveryScreen.kt:92-145` 按 male/female 分区显示。
- `BookDetailBottomBar.kt:166` 的原站链接写死为起点。

**书城里的书怎么变成可读**：`BookDetailViewModel.startAutoSourceSearch` 用书名搜索用户的书源，再按书名和作者完全一致挑出结果。书城本身只提供元数据。

### 2.2 晋江数据源

**已实测**（2026-12-13，匿名请求，共约 6 次）

- **榜单页** `https://www.jjwxc.net/topten.php?orderstr=N&t=0`
  - 返回 HTTP 200，编码是 **GBK**，需要用 GB18030 解码。每页约 200 条。
  - 每行字段：novelid、书名、作者、简介（会被截断）、类型（如「原创-言情-近代现代-爱情」）、状态、字数、积分、更新时间。
  - 页面没有统计日期。
- **orderstr 对照**（来自页面导航）：
  - 1：官推言情；`1&t=1`：官推纯爱衍生
  - 3：新晋作者
  - 4：季度
  - 5：月度
  - 6：半年
  - 7：总分
  - 8：字数
- **App API** `https://app.jjwxc.net/androidapi/novelbasicinfo?novelId=N`
  - 返回 UTF-8 JSON，不需要签名或登录。
  - 字段比榜单页完整，包括：封面、标签、完整文案、收藏数、主角/配角、章节数、是否 VIP 等。
- **封面** `i9-static.jjwxc.net/novelimage.php?...`
  - 不带 Referer 时返回 200。
  - 带外站 Referer 时返回 **403**。
  - App 的 Coil/OkHttp 默认不发 Referer，所以目前可以直接热链。
- **robots.txt**：`Allow: /`，只禁止 `/sp/`。
- **反爬**：目前较宽松，但仍要限速，每次请求间隔 1 秒以上。

**未确认（凭记忆）**

- 纯爱月榜的 `t` 参数。实测 `t=0` 几乎全是言情。
- 金榜、完结金榜对应的接口。
- 书库筛选页 `bookbase.php` 的参数。
- 社区 Legado「晋江 App API」书源使用 `androidapi/search`、`chapterList`、`chapterContent` 等接口。这类书源靠登录 token 和解密 JS 读取 VIP 章节。

### 2.3 版权边界（重要）

- **元数据可以用**：榜单、书名、作者、类型、文案、封面用于私人展示，并链接回原站，风险低。
- **VIP 正文不能碰**：VIP 章节是付费内容。用第三方书源抓取或解密 VIP 正文属于侵权，也违反晋江用户协议。
- **不抓正文**：书城和服务端都不抓取任何正文。
- **详情页**：增加「去晋江阅读」按钮，跳转到 `https://www.jjwxc.net/onebook.php?novelid=N`。
- **自动搜书源**：对晋江书弱化或关闭。这条链路搜到的基本只会是盗版站。

### 2.4 方案（约 4–5 人日）

**服务端（约 1.5–2 天）**

- 新增 `catalog_service/jjwxc.py`，实现 `BoardSourceAdapter`。目录名暂不改，避免改动部署路径。
- 解析 `topten.php`，取前 20 名。
- 对每本书调用 `novelbasicinfo` 补全封面、标签和文案，限速 1 req/s。
- `BoardSpec` 增加 `source` 字段。建议的榜单：
  - 月榜·言情
  - 月榜·纯爱（等 `t` 参数确认后再加）
  - 季榜
  - 新晋作者榜
  - 官推言情榜
- 频道改为 言情 / 纯爱 / 衍生 / 完结。
- 封面白名单按来源区分。
- 增加 `date_meaning: fetched_date`，界面上显示「采集于」。
- 发布独立快照 `/jjwxc/catalog.json`，与起点隔离，一边失败不影响另一边。刷新间隔 12–24 小时即可。
- 可选：服务端缓存封面，防止晋江收紧防盗链。

**Android（约 2 天）**

- 把 Decoder 里写死的榜单表和封面前缀改成参数，用 `DiscoverySource(slugs, coverPrefix, asset, url)` 传入。
- `DiscoveryRepository` 按来源各建一个实例。
- `DiscoveryScreen` 顶部增加「起点 / 晋江」切换，并记住上次的选择。
- 原站链接改用 `book.url`。

**部署与验证（约 0.5 天）**：部署后连续几天抽查数据。

**风险**

- 纯爱榜、金榜的参数还没确认。
- 榜单页没有日期，新鲜度只能按采集时间判断。
- App API 不是公开接口，可能改为签名。失效时可以退回只用榜单页字段。
- 页面改版会导致解析失败。现有的逐榜拒收和沿用上一版机制可以兜底。

## 3. UI 一致性

### 3.1 结论

UI 2.0 只覆盖了以下界面：
- 书架首屏
- 精选
- 作品详情
- 我的首页
- 底栏

以下界面仍是旧样式：stock `TopAppBar` 加白色 surface 和细分隔线，圆角与间距各自为政。
- 所有二级页和工具页
- 书架的管理态和搜索态
- 弹窗
- 阅读器面板

**根因**：`core/designsystem` 只有颜色、6 个字体样式和 4 个间距值，没有共享的顶栏、二级页 Scaffold、对话框和空 / 错 / 载状态组件。每个页面都复制了一套 `TopAppBar + HorizontalDivider` 写法。

`android-photo/` 里的图是 AI 插画候选，不是真机截图。下面的判断全部来自代码，需要上机确认。

### 3.2 页面判定

| 页面 | 状态 |
|---|---|
| 底栏、书架首屏、精选、详情、我的首页 | 已改版（局部有硬编码色） |
| 书架管理态 / 搜索态 / 批量栏（`BookshelfScreen.kt:221,625,692`） | 旧 |
| 书架空状态（`BookshelfScreen.kt:743`） | 旧：只有两行文字 |
| 书库工具页（`LibraryScreen.kt:336-612`） | 旧，且没有返回键 |
| WebDAV / OPDS / 远程表单 / 书源管理 / 订阅 / 书源调试 / 在线搜索（`library/*Page.kt`） | 全部旧 |
| 我的子页：统计、笔记、备份、关于（`MineSubPages.kt`，`SubPageScaffold:112`） | 旧 |
| 书架弹窗（5 个） | 半旧：容器色不统一 |
| 阅读设置 / 换源 / 目录 / 划线面板 | 用自有配色，但强调色还是旧朱红 |

### 3.3 优先级

**P0（用户一眼能看出没跟上）**

1. **新增共享骨架（M）**：在 designsystem 新增 `YueJingTopBar` 和 `YueJingSubPageScaffold`，包含返回键、`titleLarge`、`pageBackground`、16dp 边距和状态栏 inset。然后替换 9 处：
   - `LibraryScreen.kt:355`
   - `RemoteLibraryFormPage.kt:77`
   - `WebDavBrowsePage.kt:128`
   - `OpdsBrowsePage.kt:124`
   - `BookSourcesPage.kt:116/149/432`
   - `SourceSubscriptionsPage.kt:76`
   - `SourceDebugPage.kt:86`
   - `MineSubPages.kt:112`
   - `BookshelfScreen.kt:221/625`

   这一项会顺带解决第 2、3、10 项。
2. **书库工具页补返回键（S）**：`LibraryScreen.kt:355` 的 TopAppBar 没有 `navigationIcon`，目前只能靠系统返回键离开。
3. **我的子页改版（M）**：统计、笔记、备份、关于改用 token，并用分组列表样式，与首页的云海风格衔接。
4. **阅读器面板强调色（S）**：`ReaderSettingsUi.kt:140` 写死了 `#E05248`/`#D43C33`（旧品牌色），改为从主题 primary 派生。

**P1**

5. **异常文本本地化（M）**：原始 `e.message` 或类名直接显示给用户，常是英文。约 15 处，集中在：
   - `BookSourceViewModel`
   - `MineViewModel`
   - `ReaderViewModel`
   - `OnlineSearchViewModel`
   - `BookDetailViewModel`

   改为按异常类型映射到中文字符串资源。
6. **精选的错误态（S）**：拉取失败时显示「本期榜单暂无此类作品」（`DiscoveryScreen.kt:473`），会误导用户。改为显示网络错误和重试按钮。
7. **品牌化错误色（S）**：`Theme.kt` 没有定义 `error` 和 `errorContainer`，目前落回 M3 默认的粉紫色。
8. **书架空状态（S）**：加插画和「去导入」按钮。
9. **窗口主题（S）**：`AndroidManifest.xml:14` 用的是 `Theme.Material.Light.NoActionBar`，深色模式冷启动会先闪白。改为 DayNight 主题，并加 SplashScreen。
10. **统一弹窗（S）**：13 个 AlertDialog 收敛为一个 `YueJingDialog`。
11. **书架批量栏（M）**：4 个并排的 TextButton 在窄屏或大字号下会挤压，改为图标加文字的底栏。

**P2**

12. **硬编码颜色改 token**：涉及 `MineScreen.kt:417-434`、`DiscoveryScreen.kt:831-836`、`MineSubPages.kt:559`。
13. **英文硬编码**：`DiscoveryScreen.kt:1012` 写死了 `"No. ${book.rank}"`。
14. **补全字体和形状**：
    - 补全缺失的 typography 样式。
    - 定义 `YueJingShapes`（4/8/12 三档），替换现有的 11 种圆角值。
15. **扩充间距 token**：扩充 `YueJingSpacing`，统一 16dp 和 20dp 两种边距的用法。

### 3.4 大字号、深色、横屏

- **大字号**：多个控件写死了高度，字号 ≥1.3 时文字可能被裁切。改为 `heightIn(min=)`。
  - 精选搜索框（40dp）
  - OPDS 搜索框（38dp）
  - 阅读设置的字体卡片和步进按钮
  - 划线面板
- **深色**：旧页面在深色下能用，但层次很平。主要问题是第 7、9 项。
- **横屏 / 平板**：没有任何适配。
  - 书架固定 3 列（`BookshelfScreen.kt:192`）。
  - 2:1 页头在横屏下会占满首屏。
  - 建议用 `WindowSizeClass` 调整列数，并限制页头高度。

## 5. 建议的执行顺序

1. **阅读 P0（1–2 天）**：修 B1 章末卡死、屏幕常亮、修 B3。日常阅读最痛的问题。
2. **UI P0-1 共享骨架（2–3 天）**：一次带动 9 个旧页面。
3. **书源批量校验 A 方案（3–4 天）**。
4. **晋江书城（4–5 天）**：先确认纯爱榜和金榜的参数；只接元数据，不接 VIP 正文。
5. **TTS、替换规则等 P1 功能**：按需安排。

## 4. 阅读体验

路径缩写：`R/` = `android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/`，`VM` = `R/ReaderViewModel.kt`。标 [V] 的已从代码核实，标 [A] 的是推断。B1、B3 和「无常亮 / 亮度」已由主会话复核。

### 4.1 已有能力

- **翻页**：覆盖、滚动、仿真。
- **点击区域**：四种方案，包括自定义九宫格。
- **音量键翻页**。
- **排版**：字号、行距、段距、字距、边距、缩进、两端对齐、标点挤压、字重、避头尾。
- **字体**：内置字体，支持导入。
- **主题**：5 套预设，可切换日夜。
- **阅读界面**：沉浸式，处理了刘海；页眉页脚显示时间、电量和进度。
- **标注与检索**：目录、书签、划线、想法、复制；书内搜索（在线书只搜已缓存章节）。
- **统计**：阅读时长。
- **位置保持**：调整字号后位置不变。排版在 `Dispatchers.Default` 线程执行。
- **预加载**：前后各 1 章排好版；在线书磁盘预取后 2 章。
- **换源**。

**未实现**：TTS 听书、自动翻页、简繁转换、净化替换规则（路线图 M2.3）、段评、屏幕常亮、亮度调节、方向锁定。

### 4.2 Bug

- **B1 [V] 下一章预加载失败时，章末翻页静默无效**
  - 原因：错误只在 `chapterIndex == currentChapterIndex` 时显示（`VM:1355`）；`pageTriple.next == null` 时，点击、滑动、音量键全部不响应（`R/ReaderCanvasView.kt:518,714`）。
  - 在线书断网时最容易遇到：用户以为卡死了。
- **B2 [V/A] 读到全书最后一页没有反馈**
  - 继续翻页没有任何提示。
  - 翻页模式下不会标记 finished，滚动模式会标记。
- **B3 [V] 同一章并发加载时，第二个调用方拿不到结果**
  - `getOrLayoutChapter` 在该章正在加载时返回 `null`（`VM:1331`）。
  - 后果：跳到正在预加载的相邻章时，`isLoading` 不复位，进度也不保存。
  - 修法：缓存并等待同一个 `Deferred`。
- **B4 [V] 在线书跨章时整屏先清空再显示 loading**
  - 位置：`VM:1288-1296`。
  - 后果：画面闪烁，翻页动画中断。
- **B5 [A] 每次翻页在主线程对全部划线和书签做三次 filter**
  - 位置：`VM:1588`。
  - 划线多时可能掉帧，需要 profile 确认。
- **B6 [V] 交互小问题**
  - 底栏「翻页」和「设置」按钮打开同一个面板。
  - 音量键不支持长按连翻。

### 4.3 优先级建议

**P0（合计约 1–2 天）**

| 项目 | 工作量 | 位置 |
|---|---|---|
| 修 B1：预加载未完成或失败时生成占位页，显示「加载中 / 加载失败·点击重试」 | M | `VM:1534` 的 `emitPageTriple`；`ReaderCanvasView`；`PageRenderer` |
| 屏幕常亮：设置 `keepScreenOn`，超时可选，复用 `lastInteractionElapsedMs` | S | `R/ReaderScreen.kt` 加 `DisposableEffect` |
| 修 B3：`loadingChapters` 改为存 `Deferred` | S | `VM:1327-1367` |

**P1**

| 项目 | 工作量 | 位置 |
|---|---|---|
| 书末页：显示「已读完」并保存 finished | S | `VM:1147` |
| 亮度条，支持跟随系统 | S | `ReaderSettingsUi`；`window.attributes.screenBrightness` |
| 净化替换规则：同步模型里已有 `replace_rules`，在排版前应用 | M | `ReaderRepository.kt:59-66`，一处改动覆盖 TXT 和在线书 |
| 跨章不清屏（B4）；预取章数做成可配置，默认 5 | S | `VM:1288`；`OnlineBookRepository.kt:390` |
| TTS 听书：系统 `TextToSpeech` 按段朗读，高亮当前句，自动翻页，媒体通知，定时停止 | L | 新建 `R/tts/`；复用 `anchorRawOffset` 和 `jumpToOffset` |

**P2**

| 项目 | 工作量 |
|---|---|
| 自动翻页和自动滚动 | M |
| 新增平移、无动画两种翻页模式 | S |
| 方向锁定 | S |
| 音量键长按连翻 | S |
| 自定义背景色和背景图 | M |
| 按时间自动切换夜间模式 | M |
| 简繁转换（与替换规则共用同一条文本管线） | M |
| 段评和章评（见 docs/06） | L |
| 修 B5 | S |

