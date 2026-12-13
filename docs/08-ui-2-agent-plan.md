# 阅境 UI 2.0 改版与交接

## 可直接复制给实现 agent 的提示词

> 你负责在现有阅境 Android 项目中完成 UI 2.0。请先阅读 docs/07-visual-redesign.md 和 docs/08-ui-2-agent-plan.md，打开 docs/art-review.html 检查推荐图，核对 git status。按本文完成 Kotlin 和 Jetpack Compose 实现、资源处理、测试、Debug APK 构建与交付说明。请直接改项目，保留现有功能、用户数据和其他人的改动。若只分配到一个任务，按下方任务边界工作，列出交接依赖。
>
> 用户反馈上一版与旧版差异太小。沿用「起点式阅读体验 × 东方幻想」方向，重点改变首屏构图和操作层级。书架让人物露脸并能一键续读，精选让不同题材有不同画面，详情让人知道读到哪里，我的突出今天读了多久。阅读正文保持安静。用真实数据与现有回调，示例文案仅用于预览。浅色、夜间、跟随系统都要可用。
>
> 以本文的任务 A 至 F 和验收清单为准。优先完成书架和精选，再完成详情、我的和阅读器修复。每完成一组运行对应检查。交付时列出改动、验证结果、APK 路径和未验证项，有设备时提供相同数据下的前后对比截图。没有设备就明确说明。不要覆盖原图、提交整批素材、改签名或自行发布版本。

## 基线与交接

- 上一版基线为 `64cfb80`。开始时核对当前分支与工作区，保留此后的修改。Android 工程在 `android/`，下文模块名以该目录为根。
- 本地 `android-photo/` 有 58 张 PNG，约 107 MB。选样页用相对路径读取它们。两者在本次交接时都未跟踪，远端克隆可能缺失。若缺图，先做布局、逻辑和测试，标明缺失文件，向交付人索取下表原图。禁止把预览截图当成正式资源。
- 下列尺寸是以 363 dp 宽为基准的设计起点。文字放大时允许重排。首屏只设一个最显眼的动作，书封、书名和进度优先于装饰。正文区域不叠插画。

## 选图表

| 页面 | 相对 android-photo/ 的文件名 | 建议 Android 资源名 |
| --- | --- | --- |
| 默认书架 | yuejing_banner_00002_.png | shelf_starlight |
| 樱窗书架 | yuejing_sakura_v3_00001_.png | shelf_sakura |
| 霓虹书架 | yuejing_cyber_00001_.png | shelf_cyber |
| 我的背景 | profile_bg_00002_.png | profile_library |
| 境灵头像 | avatar_v2_00003_.png | profile_jingling |
| 玄幻 | yongye_banner_v4_00004_.png | banner_fantasy |
| 仙侠 | xianxia_banner_00001_.png | banner_xianxia |
| 都市 | dushi_banner_v3_00003_.png | banner_city |
| 科幻 | space_banner_00001_.png | banner_space |
| 校园 | campus_banner_v2_00004_.png | banner_campus |

五张横幅为 2048 × 512，书架和个人背景为 2048 × 1024，头像为 1536 × 1536。其余大图和角色设定留作备选。原图含 prompt 和 workflow 元数据。仅导出选中图，去掉元数据，优先 WebP，建议背景宽 1440 px、头像宽 384 px，质量从 85 起试。对照原图检查暗部、发丝、文字区域和色带。记录处理前后体积。资源放入各自 feature 的 res/drawable-nodpi，避免重复打包。列表滚动和轮播时避免在主线程反复解码大图。

## 拆分给多个 agent

主负责人先完成 A，约定主题、资源名和系统栏归属。B、C、D、E 可分开执行，C 负责共享简介函数，D 调用。F 由主负责人集成。每位 agent 只改自己负责的文件，遇到共享改动先交接。单人实现时按 A 到 F 顺序。

### A · 设计系统与窗口

入口为 `core/designsystem` 的 `Theme.kt`、`app` 的 `YueJingApp.kt` 和 `MainActivity.kt`。

- 复用现有主题。页面左右留 16 dp，主要区块间距 20–24 dp，列表内间距 8–12 dp。标题约 20–22 sp，书名 15–17 sp，辅助信息 12–13 sp。按钮可见尺寸可紧凑，触控区至少 48 dp。
- 金色用于暗色画面上的重点和续读，朱红用于选中态与关键操作。浅色表面选用有足够对比度的深色字。减少大圆角容器嵌套，使用留白和细分隔线分组。保留三项底栏与返回栈。
- 对照现有 Scaffold 内边距，明确谁消费顶部 inset。书架和我的背景延伸到状态栏，文字与按钮避开刘海。检查切换页面、滚动、弹窗和退出时的状态栏图标明暗，避免双重留白和旧的绿色顶条。

### B · 书架

入口为 `feature/bookshelf` 的 `BookshelfScreen.kt`、`BookshelfGrid.kt`、`BookshelfDialogs.kt`，偏好沿用 `BookshelfPreferencesDataSource.kt` 现有链路。

- 重排 BookshelfBrandHeader 与 RecentReadingSection。整幅 2:1 图作为页头，顶部左侧放阅境，右侧放搜索和更多。底部用渐深遮罩，左下书名、章节和进度，右下金色「继续读」。移除横跨人物的深色卡片和重复小封面。点击书名或续读按钮保持原阅读落点。
- 更多菜单提供三套壁纸缩略图，选中后立即更新并在重启后恢复。默认星夜。检查三套图的脸、眼睛、手和书未被按钮遮挡。大字体空间不足时将续读行移至图下。无阅读记录时隐藏续读区，空书架保留现有导入路径。
- 保留三列、列表切换、搜索、排序、分组、批量管理及单书菜单。网格书名最多两行，同排进度基线对齐。移除书架操作单独成行，保留确认。核对已读完、无进度和继续阅读的语义。

### C · 精选与简介处理

入口为 `feature/library` 的 `DiscoveryScreen.kt`，重点看 DiscoveryBannerPager、QuickActionAndTickerCard 和 cleanIntro。

- 使用真实分类匹配五组横幅，优先细分类，例如仙侠先于泛幻想。缺失或未知分类沿用 discovery_landscape。不要按榜单序号随机分图。为映射、空值和兜底写测试。
- 移除轮播右侧 49 dp 重复封面，显式设置约 4:1 的画幅，避免去掉封面后高度坍缩。左侧渐暗，榜名、名次和书名占左侧约一半，指示器避开标题，只有一项时隐藏。长标题两行省略，放大字号时增加高度。点击仍打开对应作品。
- 快捷入口沿用现有四个绘制图标，统一尺寸，减弱发光。榜单采用连续列表，名次只出现一次。保留频道、排行榜返回位置、搜索和书库。检查切换频道后轮播索引及软键盘焦点。
- 提取共享的展示层简介处理函数。保留叙事，清理末尾高置信度推广模板和异常空白，保留原始数据。测试「那一天太阳落下再也没有升起…… 各位书友要是觉得《夜无疆》还不错的话请不要忘记向您QQ群和微博里的朋友推荐哦！夜无疆最新章节，夜无疆全文阅读。」应仅留下第一句。普通正文提到微博、推荐或书名时不能误删。处理空简介、多段文字和重复调用。

### D · 作品详情

入口为 `feature/library/…/BookDetailScreen.kt`。与 C 协调共享函数，避免双份规则。

- 保留封面取色或模糊背景、作者和作品信息。将 DetailStatsBar 三等分改成紧凑的阅读进度区。已有进度时显示读到的章节、百分比和细进度条，未读时显示可用的分类与状态。进度未知时不要伪造 0%。
- 将书源单独排成可读的横行，长名称允许换行，完整名称可查看。保留当前已有的书源选择、查找进度和重试能力。本地书不展示无效在线操作。
- 简介可展开收起，目录行显示真实章数和最新章。区块用留白分隔，避免重复标签。底栏保留加入书架、已在书架和开始或继续阅读。检查长书名、缺封面、无作者、离线和查源中状态。目录条数和章节编号可能不同，沿用真实数据。

### E · 我的

入口为 `feature/settings` 的 `MineScreen.kt` 和 `MineChartsAndFormatting.kt`。

- 将 MineHomeContent 的绿色渐变三列换成云海页头。左侧小头像与「我的」，下方突出今日时长，累计与连续阅读降为辅助信息，右侧留给楼阁。头像用圆形裁切，不虚构账号或等级。
- 使用 ReadingOverview 真值。近七天图表保留今日高亮和统计详情入口。明确给 mine_title 和 mine_last_7_days 设置与各自背景匹配的颜色，修复夜间黑字。检查零时长、不足一分钟、长时长和大字体。
- 外观切换、笔记、阅读统计、备份与恢复、关于保持可达。切换外观后立即检查标题、图表及底栏。

### F · 阅读器与集成验收

入口为 `feature/reader` 的 `ReaderScreen.kt`、`ReaderAnnotationUi.kt`、`CatalogRows.kt`。

- 复现夜间打开目录时黑色系统图标。检查 ModalBottomSheet 所属窗口，按实际背景设置图标，关闭后恢复。保留定位当前章、正逆序、卷名、书签、笔记和章节跳转。遇到 12 章后接 14 章先核对源数据，禁止补造章节。
- 不改变阅读正文字号、行距、分页算法、独立阅读配色和阅读位置存储。

## 交付检查

- [ ] 同一数据下对比书架、精选、详情、我的和夜间目录。检查 320 dp、363 dp 和较宽屏幕，至少一轮 1.3 倍字号。留意插画裁切、文字对比度、系统栏与手势区域。
- [ ] 空书架、长书名、多本书、切换壁纸并重启。续读后返回，阅读位置不丢。
- [ ] 精选切换频道、打开榜单、进详情、查源或换源、读书、返回。检查每步选中态和滚动位置。
- [ ] 核对 Git 差异仅包含所需代码、测试与压缩资源。记录 APK 大小、签名检查、测试结果和无法实测的场景。

在本工作区可使用以下命令。其他环境按已有 JDK、Gradle 和 SDK 路径调整。

```bash
cd android
export JAVA_HOME="$HOME/opt/jdk17"
export PATH="$JAVA_HOME/bin:$HOME/opt/gradle-8.9/bin:$PATH"
gradle --offline :app:assembleDebug :feature:bookshelf:testDebugUnitTest \
  :feature:library:testDebugUnitTest :feature:settings:testDebugUnitTest \
  :feature:reader:testDebugUnitTest :core:data:testDebugUnitTest --max-workers=3 --continue
"$HOME/opt/android-sdk/build-tools/35.0.0/apksigner" verify --verbose app/build/outputs/apk/debug/app-debug.apk
```

无测试源的模块标注 NO-SOURCE。若离线依赖缺失，按实际环境恢复依赖再验证。没有设备时列出待真机检查项，勿把编译通过写成视觉验收通过。
