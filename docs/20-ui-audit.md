# 阅境 UI 审查与修复清单

审查日期 2026-12-14 · 基线 `6b8b5b4` 加当前工作区未提交改动 · Android Compose

## 先看结论

最值得先改的是**详情页目录、搜索和换源底板、阅读笔记编辑**。它们直接影响找章节、选书和保存内容。视觉上最明显的断层在书库工具页的表单、书源管理和多种底板内部。继续给每页加大图，会挤掉操作空间。建议把插画留给首页和详情，二级页靠清楚的标题、信息层级、选中态和操作位置体现同一产品风格。

本次对照用户提供的多版截图，检查当前源码、路由、状态和颜色值。没有连接到 Android 设备，未运行真机截图或 TalkBack 测试。下文「确定」表示能由代码或配色计算直接确认，「风险」需要按场景复测，「优化」是设计建议。P0 优先保护用户输入和关键操作，P1 解决高频路径及可读性，P2 做一致性提升。优先级不代表问题已在所有设备复现。

### 已经跟上的部分

- 旧截图的分类长弹窗已在工作区换成 [DiscoveryCategorySheet:38](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/DiscoveryCategorySheet.kt#L38) 的自适应网格，有关闭键、选中态和初始定位。[DiscoveryScreen:489](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/DiscoveryScreen.kt#L489) 支持从分类标题重新选择。无需重写。
- [BookshelfHeader:442](../android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfHeader.kt#L442) 已在最近阅读文字右边、按钮左边放置 30dp 宽的小封面，并清除重复朗读语义。保留这个位置。
- [YueJingPage:19](../android/core/designsystem/src/main/kotlin/com/yuejing/reader/core/designsystem/component/YueJingPage.kt#L19) 已提供 760dp 二级框架、顶栏和确认弹窗。书库、远程表单、WebDAV、OPDS、在线搜索、书源、订阅、调试均有接入。「我的」子页通过 [MineSubPages:108](../android/feature/settings/src/main/kotlin/com/yuejing/reader/feature/settings/MineSubPages.kt#L108) 复用。书库有返回入口，调试页退出时有停止逻辑。
- [ReaderSettingsUi:132](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderSettingsUi.kt#L132) 已按阅读预设选用日夜强调色。阅读目录已有定位和倒序。旧图出现的缺章、异常简介和进度差异需要用同一书源和版本重现，本次不据此判定现有数据错误。

## 第一批 · 保证主要操作可达

| 编号与证据 | 问题及触发条件 | 修改方案 | 验收 |
|---|---|---|---|
| P0-01 风险 · [ReaderAnnotationUi:211](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderAnnotationUi.kt#L211) | 笔记草稿只用 remember，关闭回调才自动保存。活动重建可能丢草稿。编辑区不可滚动，摘录、输入、色点、删除和保存争用高度。 | 按书和划线 ID 保存草稿与光标，恢复时区分已保存内容和未提交草稿。缩小时先收起摘录，正文可滚动，操作区避开键盘。明确关闭时自动保存，失败保留草稿，删除后不得重新保存。 | 输入多段文字后旋转、重建、切换键盘、下滑关闭再打开。内容一致，删除不会复活，保存始终可达。 |
| P0-02 风险 · [OnlineSearchPage:394](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/OnlineSearchPage.kt#L394)、[BookDetailSourceSection:269](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailSourceSection.kt#L269)、[ReaderSettingsUi:426](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderSettingsUi.kt#L426) | 选书源有三套布局。列表分别限高 220、260、320dp，外层内容还包括书名、简介、提示或操作。横屏和大字号下，列表可能占完按钮所需空间。 | 统一底板的布局规则，保留各入口的业务动作。先测量底部操作区，余下区域用一个 LazyColumn 容纳标题、简介和来源。极矮窗口切全屏。选中项沿用稳定来源标识，失效时显示原因并禁用提交。 | 320dp 高横屏、长书名、四行简介、30 个来源、错误提示同时出现时，能选最后一项并确认。异步重排后选中来源不变。 |
| P1-01 确定 · [BookDetailScreen:275](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailScreen.kt#L275)、[ReaderRoute:6](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderRoute.kt#L6) | 详情「目录」和「继续阅读」都调用打开书籍，路由无打开目录参数。点目录无法直接选章。 | 推荐在详情展示复用的章节列表，点章才带 chapterIndex 进阅读器。也可给阅读路由增加一次性打开目录动作，消费后清除。保留当前章、倒序及卷名。 | 打开目录再关闭不改进度。点章进入正确正文，旋转不重复弹出。「继续阅读」仍回原位置。 |
| P1-02 确定 · [OnlineSearchPage:86](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/OnlineSearchPage.kt#L86)、[OnlineSearchViewModel:46](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/OnlineSearchViewModel.kt#L46) | 输入框虽保存状态，重新进入组合后仍以初始词覆盖并发起搜索。加书提示以累计次数大于零触发，复用 ViewModel 时可能重播。 | 分离编辑词和已提交词，首次进入才初始化。恢复时按最后提交词恢复结果，取消中的查询按需重启。成功消息使用带消费确认的事件。 | 从 A 搜到 B，编辑为 C 未提交，重建后输入仍为 C、结果属于 B。加书一次只提示一次。 |
| P1-03 确定 · [ReaderAnnotationUi:142](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderAnnotationUi.kt#L142)、[ReaderSettingsUi:1247](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderSettingsUi.kt#L1247) | 选区色点 22dp、编辑色点 28dp，颜色无名称。34dp 自绘滑杆依靠点击和拖动，缺少可调整语义。 | 色点保留视觉大小，外层提供独立 48dp 热区、中文色名和选中状态。窄屏分两行或将颜色放进子菜单。滑杆提供当前值、档位和 setProgress，工具条定位用实测高度。 | TalkBack 能逐项报色、调行距和边距。选中首行、末行时工具条不出屏，邻近色点不误触。 |

## 第二批 · 二级页逐项处理

### 精选、搜索与书籍详情

| 编号与入口 | 现状 | 方案与验收 |
|---|---|---|
| P1-04 确定 · [DiscoveryScreen:479](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/DiscoveryScreen.kt#L479) | 榜单、分类结果仍在首页列表中，标题和「返回精选」随列表滚走。平台与频道使用 clickable，未提供选中语义。 | 结果态收起无关频道，显示固定返回键、榜名或分类切换、日期。共用系统返回的清理逻辑，切换用 selectableGroup 和 Tab 角色。滚到第 50 项仍可返回，首页保留原滚动位置。 |
| P1-05 风险 · [BookDetailBottomBar:55](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailBottomBar.kt#L55)、[BookDetailHeader:110](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailHeader.kt#L110) | 书封固定 92dp，长标题最多两行。底部不同来源状态在同一 Row 放两个按钮或状态加按钮，字号放大后空间紧张。 | 紧凑布局减小书封，允许展开完整标题。按可用宽度和文本实测值切换单列按钮，保持主动作靠近拇指。验证本地、已上架、查找中、未匹配及外站跳转的主动作均可读。 |
| P2-01 确定 · [BookDetailComments:83](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailComments.kt#L83) | 两个平台的评论行外观接近，只有晋江单条能跳转。正文四行截断，作者、章节和日期共用一行。 | 可跳转行加外链标识与朗读说明，长评提供原地展开或明确的原站入口。作者优先，日期可移到次行。验证两平台、无评论、失败重试及外链打不开。 |
| P2-02 优化 · [DiscoveryScreen:718](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/DiscoveryScreen.kt#L718)、[DiscoveryCategorySheet:67](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/DiscoveryCategorySheet.kt#L67) | 横幅、封面和排行同时吸引注意，分类网格主要靠颜色和字重区分当前项。 | 横幅优先书名，排行降一级，检查各平台插画的文字安全区。分类加勾选或描边及单选组语义。用浅色横幅、长分类名、空分类和最后一项重开验收。 |

### 书架、分组、管理和弹窗

| 编号与入口 | 现状 | 方案与验收 |
|---|---|---|
| P1-06 风险 · [BookshelfScreen:229](../android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfScreen.kt#L229)、[BookshelfHeader:387](../android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfHeader.kt#L387) | 矮屏页头固定 168dp。新增小封面、进度、长章名和按钮同排时，文字空间进一步缩小。 | 保留封面在书名右侧，书名优先，章名省略，百分比独立。宽度不足把按钮下移并允许页头增高。验证 320dp 宽、2 倍字号、无封面、已读完及长章名。 |
| P1-07 确定 · [BookshelfDialogs:98](../android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfDialogs.kt#L98)、[BookshelfDialogs:637](../android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfDialogs.kt#L637) | 首页按宽度算列数，分组固定三列和 62% 高度。移入分组列表以每行 48dp 估算高度。 | 共用可用宽度和最小封面宽度计算列数。分组编辑时允许底板展开，移入列表按剩余空间滚动。测试 1、5、50 个分组和横竖屏重排，末项可点、名称可改。 |
| P1-08 风险 · [BookshelfGrid:145](../android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfGrid.kt#L145)、[BookshelfScreen:704](../android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfScreen.kt#L704)、[BookSourcesPage:784](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookSourcesPage.kt#L784) | 封面更多按钮布局为 40dp。书架多选四个图文动作，书源多选四个文字动作，两者都与底部导航共存。 | 更多按钮外层预留 48dp，避免与打开书籍热区重叠。统一选择态顶栏和底栏，窄屏收纳低频项，选择时隐藏主导航或清晰隔开。验证取消、全选、删除确认和系统返回顺序。 |
| P1-09 风险 · [BookshelfCoverDialog:55](../android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfCoverDialog.kt#L55)、[BookshelfDialogs:761](../android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfDialogs.kt#L761) | 封面重试在弹窗内同时放长书名、状态、链接输入。移出书架还有删除文件选项。 | 输入类内容可滚动并支持键盘提交，重试区分自动查找和指定链接。移出确认明确书籍数量、是否删除本地文件，默认保留文件。验证错误链接、取消和只移出书架。 |

### 书库、远程书库与书源工具

| 编号与入口 | 现状 | 方案与验收 |
|---|---|---|
| P2-03 优化 · [LibraryScreen:394](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/LibraryScreen.kt#L394) | 本地导入大按钮、远程库列表、书源入口分散在不同样式的区块。新增入口和空态操作容易重复。 | 统一为「本地文件 / 远程书库 / 书源管理」三个分区，行首统一图标，行尾显示数量或状态。空库只突出一个新增入口。用无库、多个库、部分导入失败验收。 |
| P1-10 风险 · [RemoteLibraryFormPage:78](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/RemoteLibraryFormPage.kt#L78)、[SourceSubscriptionsPage:255](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/SourceSubscriptionsPage.kt#L255)、[BookSourcesPage:846](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookSourcesPage.kt#L846) | 远程表单可滚动，另两种 URL 输入弹窗使用普通 Column。长地址、错误文案和键盘同时出现时高度不足。 | 统一输入区、辅助说明和字段下错误。外层可滚动，焦点自动带入可视区，提交期间防重复。证书确认保留完整主机和指纹及风险说明。验收长路径、错误密码、长订阅地址和证书变化。 |
| P2-04 优化 · [WebDavBrowsePage:119](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/WebDavBrowsePage.kt#L119)、[OpdsBrowsePage:117](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/OpdsBrowsePage.kt#L117) | WebDAV 有路径和底部批量下载，OPDS 有独立搜索行及分页。加载、失败、空目录和条目布局各自实现。 | 共享目录行、文件行、下载状态和重试区。路径保留末级且可查看全文，分页失败只替换页尾。验证深层返回、断网重试和下载时列表位置不变。 |
| P1-11 风险 · [BookSourcesPage:267](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookSourcesPage.kt#L267)、[BookSourcesPage:900](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookSourcesPage.kt#L900)、[BookSourcesPage:972](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookSourcesPage.kt#L972) | 横向筛选、校验进度、状态标签、批量工具条叠加。校验范围弹窗多项纵排，短屏可用列表区域小。 | 只常驻当前筛选与数量，提供完整筛选面板。校验进度收成一行，可展开失败原因，范围选择可滚动。验证筛选后全选范围、校验取消、无效项处理及横屏列表可用性。 |
| P2-05 优化 · [SourceSubscriptionsPage:170](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/SourceSubscriptionsPage.kt#L170)、[SourceSubscriptionsPage:328](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/SourceSubscriptionsPage.kt#L328) | 刷新和删除并列，长 URL 与操作争宽。删除订阅还涉及是否删除关联书源。 | 保留刷新，删除收进更多菜单，显示最近结果。确认框明确关联范围，复选行只提供一个无障碍操作。验证长名称、刷新中、失败重试、保留关联书源。 |
| P2-06 确定 · [SourceDebugPage:197](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/SourceDebugPage.kt#L197) | 日志为 11sp 等宽字，搜索、详情、目录、正文和失败分别绘制卡片，长日志难以定位。 | 顶部显示当前阶段、耗时和停止按钮，结果按阶段折叠。摘要用中文，技术详情支持展开、选择和复制，复制前遮盖凭据。验证连续长日志、失败定位和返回停止。 |

### 阅读器、目录和高级设置

| 编号与入口 | 现状 | 方案与验收 |
|---|---|---|
| P1-12 确定 · [ReaderAnnotationUi:363](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderAnnotationUi.kt#L363)、[ReaderAnnotationUi:498](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderAnnotationUi.kt#L498) | 页签和倒序存在局部 remember 中。目录进入组合或行数变化时会滚到当前章前两行，可能打断正在浏览其他章节的用户。 | 在底板层按书 ID 持有页签、顺序和每个列表的位置。首次进入定位当前章，刷新保留首个可见章节的稳定标识。倒序时保留锚点，点定位才主动跳转。验证翻到远处、切到笔记再回来、追加章节和旋转。 |
| P1-13 风险 · [ReaderAnnotationUi:816](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderAnnotationUi.kt#L816)、[ReaderSettingsUi:1904](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderSettingsUi.kt#L1904) | 书内搜索顶栏固定 56dp，输入区固定 38dp。高级设置另有固定高度顶栏。阅读路由未继承普通页面的横向安全边距。 | 顶栏设置最小高度并按字体增长，输入热区至少 48dp。仅给控制层补横向安全区和最大内容宽度，正文排版单独管理。测试横屏挖孔、长搜索词、清空、无结果和键盘返回。 |
| P1-14 确定 · [ReaderSettingsUi:487](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderSettingsUi.kt#L487)、[ReaderSettingsUi:1872](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderSettingsUi.kt#L1872)、[ReaderAnnotationUi:317](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderAnnotationUi.kt#L317) | 换源错误色来自应用主题，面板底色来自阅读预设。触摸区域确认键固定白字，删除划线也用普通强调色。 | 给阅读配色增加 onAccent、error 和 onError，按实际面板背景配对。删除与保存区分颜色和位置。日间应用配黑色阅读背景、夜间应用配浅纸色都检查按钮、提示和弹窗。 |
| P2-07 优化 · [ReaderAnnotationUi:366](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderAnnotationUi.kt#L366)、[ReaderSettingsUi:815](../android/feature/reader/src/main/kotlin/com/yuejing/reader/feature/reader/ReaderSettingsUi.kt#L815) | 目录固定占高 85%，设置、目录和换源各自负责顶部信息与关闭方式。 | 共用底板标题、关闭入口和分隔线，保留阅读配色。横屏压缩非必要说明，给章节列表更多空间。验证关闭只返回上一层，系统栏图标恢复且正文位置不变。 |

### 「我的」及子页

| 编号与入口 | 现状 | 方案与验收 |
|---|---|---|
| P1-15 确定 · [MineChartsAndFormatting:95](../android/feature/settings/src/main/kotlin/com/yuejing/reader/feature/settings/MineChartsAndFormatting.kt#L95)、[MineChartsAndFormatting:183](../android/feature/settings/src/main/kotlin/com/yuejing/reader/feature/settings/MineChartsAndFormatting.kt#L183) | 7 天和 30 天柱状图由 Canvas 绘制，没有给柱值提供对应的读屏语义。数据稀疏时仅凭高度难以读出分钟数。 | 给图表加日期范围、总时长与峰值摘要，支持点选查看日期和时长，提供可朗读的逐日明细。验证全零、仅一天有值、跨月和不足一分钟。 |
| P2-08 优化 · [MineSubPages:283](../android/feature/settings/src/main/kotlin/com/yuejing/reader/feature/settings/MineSubPages.kt#L283)、[MineSubPages:478](../android/feature/settings/src/main/kotlin/com/yuejing/reader/feature/settings/MineSubPages.kt#L478) | 笔记汇总与单书页面复用同一空文案。单书列表有章节、摘录、想法、书签等多层信息。 | 总览空态说明如何创建划线，单书空态指向当前书。统一章节标题和日期层级，个人想法与原文用缩进区分。验证仅书签、仅划线、长笔记、导出和回跳定位。 |
| P1-16 确定 · [MineSubPages:869](../android/feature/settings/src/main/kotlin/com/yuejing/reader/feature/settings/MineSubPages.kt#L869)、[BookshelfDialogs:782](../android/feature/bookshelf/src/main/kotlin/com/yuejing/reader/feature/bookshelf/BookshelfDialogs.kt#L782)、[SourceSubscriptionsPage:333](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/SourceSubscriptionsPage.kt#L333) | 恢复设置、移出文件和删除关联项采用可点击行与复选框组合。恢复选项默认勾选，重建时局部选择可能重置。 | 整行用 toggleable，子 Checkbox 只显示状态。按待处理对象保存选择，确认前显示实际范围。取消后重开遵循原始默认值。验证读屏仅一个焦点，取消勾选后旋转不恢复勾选。 |
| P2-09 优化 · [MineSubPages:931](../android/feature/settings/src/main/kotlin/com/yuejing/reader/feature/settings/MineSubPages.kt#L931) | 关于页用纯文字卡片，版本读取失败会显示固定 0.1.0，可能误导问题反馈。 | 使用现有应用图标、真实版本和构建号。读取失败显示「版本未知」，支持复制版本信息。保留许可信息可滚动，核对安装包实际版本。 |

## 跨页面规范与可验证的配色

### P1-17 · 确定 · 主题颜色

依据 [Color:10](../android/core/designsystem/src/main/kotlin/com/yuejing/reader/core/designsystem/theme/Color.kt#L10) 和 [Theme:157](../android/core/designsystem/src/main/kotlin/com/yuejing/reader/core/designsystem/theme/Theme.kt#L157) 的不透明 sRGB 值计算。每通道归一化后按 0.04045 分段线性化，亮度权重为 0.2126、0.7152、0.0722，对比度取较亮与较暗亮度分别加 0.05 后的比值。这里建议普通文字至少 4.5∶1，必要控件边界至少 3∶1。透明层、壁纸和禁用态需单独取样。

| 使用场景 | 当前前景 / 背景 | 对比度 | 候选改法 |
|---|---|---|---|
| 夜间实心主按钮、平台选中项 | #FFFFFF / #FF5766 | 3.08∶1 | onPrimary 改 #14151B，可达 5.90∶1。复核按钮、复选标记、进度圈及阅读器独立白字。 |
| 日间 primaryContainer 上的小字 | #D82F45 / #FFDAD6 | 3.68∶1 | onPrimaryContainer 改 #AD2036，可达 5.35∶1。核查书源状态徽标。 |
| 日间主按钮 | #FFFFFF / #D82F45 | 4.76∶1 | 保留，避免对日夜色一起做全局替换。 |
| 夜间主色文字 | #FF5766 / #181A22 | 5.63∶1 | 保留，实心按钮的文字配色与独立文字分开定义。 |
| 日间及夜间 outline | #E9E7E2 / #FFFFFF，#282B36 / #181A22 | 1.24∶1，1.23∶1 | 分隔线保留。输入框等依赖轮廓辨识的控件另设较强 outline，核查组件最终使用的实际色值。 |

### P2-10 · 优化 · 共用组件边界

| 组件 | 建议统一的部分 | 保留的差异 |
|---|---|---|
| 顶栏与搜索 | [YueJingPage:33](../android/core/designsystem/src/main/kotlin/com/yuejing/reader/core/designsystem/component/YueJingPage.kt#L33) 继续管理返回、标题、操作槽。精选、书架、在线、OPDS 搜索复用输入高度、焦点、清空和提交规则。 | 保留各自的搜索范围和触发时机。WebDAV 可显示双行路径。 |
| 内容与反馈 | 沿用 16dp 页边距、760dp 二级内容宽度、880dp 主内容宽度。统一空态、加载、失败、重试和保留旧内容的刷新提示。 | 调试详情允许展示技术信息，普通页面仅展示可执行的中文提示。 |
| 底板与确认 | 统一标题、关闭、可滚动内容、底部操作及危险动作。短确认用现有 YueJingDialog，多项选择和长表单用可展开面板。 | 阅读器注入自己的背景与前景配色。证书和恢复确认保留完整风险说明。 |
| 导航与状态栏 | [YueJingApp:124](../android/app/src/main/java/com/yuejing/reader/YueJingApp.kt#L124) 当前非全屏路由共享底栏。先解决选择态双底栏，键盘与系统栏边距明确由一层负责。 | 普通浏览保留底栏。宽屏优先验证内容居中与横向安全区，再评估侧栏。 |

## 执行顺序和回归记录

1. **先保输入和操作。** 完成 P0 两项，再修目录、搜索恢复和选区工具。每项保留复现步骤与修前修后截图。
2. **再做共用样式。** 先校准颜色、焦点、触控与底板结构，再迁移书架、书源和阅读器。确保来源匹配、书架操作和阅读进度逻辑不受视觉调整影响。
3. **最后逐页收尾。** 处理工具页分区、调试日志、统计、笔记和关于。每批独立提交，便于回归定位。

以下为待执行项目，本次未将静态检查记为设备测试通过。

- [ ] 320dp 和 390dp 竖屏、320dp 高横屏、600dp 分屏、840dp 平板。默认字号跑全流程，1.3 和 2 倍复测底板、表单、批量栏及长标题。
- [ ] 系统浅色配应用深色、系统深色配应用浅色、跟随系统。强制停止再冷启，检查首帧、状态栏、底栏、弹层关闭和阅读预设切换。
- [ ] 书架 → 分组 → 管理 → 取消，精选 → 分类 → 榜单 → 详情 → 目录 → 阅读，精选 → 在线搜索 → 选源 → 加书，逐层验证返回落点和滚动位置。
- [ ] 书库 → WebDAV / OPDS → 编辑、浏览、搜索、下载，书源 → 订阅、校验、批量选择、调试。用无数据、慢网、断网、部分失败、重试成功覆盖反馈。
- [ ] 阅读器 → 划线 → 写笔记 → 旋转 → 保存 → 我的笔记 → 跳回正文。备份恢复使用测试数据，先验证取消路径。
- [ ] TalkBack 检查选中项、色点、滑杆、图表、复选行与关闭按钮。键盘覆盖场景检查焦点可见、末项可达和返回先收键盘。
- [ ] 自动化优先覆盖目录入口、搜索事件只消费一次、笔记恢复、来源重排和主题对比度。运行 Android 模块单元测试与 debug 构建，设备上另做 Compose 交互及同尺寸截图对照。
