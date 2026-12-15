# 阅境书城二期施工单 · 给实现 agent

> 在 android-book 仓库直接实现本施工单，完成服务端、Android、离线测试和部署配置。先阅读[方案与调研结论](11-discovery-platform-plan.md)和仓库的 tools/qidian/README.md，再按下列顺序施工。交付可运行的代码、变更清单、验证结果、部署和回退步骤。本任务不包含改动线上环境或推送代码。

## 0. 工作边界

- 只动书城、从书城进入的详情、对应构建配置和部署示例。先看 git status，保留其他工作的未提交改动。目录继续使用 `tools/qidian/`，保留原 CLI、数据库、APK 资产、URL 与缓存升级路径。
- 同一个镜像、两份 SQLite、Cron、Caddy。无需新增常驻 API、队列、登录、图片代理或付费依赖。只读公开或获授权的榜单与作品元数据，不采集正文。遇到访问限制就保留有效数据，禁止绕过验证。
- 先完成起点，再接晋江。每一步能独立检查。没有可用的线上访问条件时用本地样本完成实现，明确列出未验证的项目。

## 1. 先定数据契约

以下服务端文件均相对 `tools/qidian/catalog_service/`。更新 `models.py`、`validator.py`、`publisher.py`、`service.py`、`db.py` 和 `cli.py` 中依赖固定起点榜单的部分。通过平台配置提供榜单清单、必需榜、顺序、数量、原站 URL 和封面规则。避免把两站共 12 张榜放进同一个全局必需列表。

### 1.1 文件与作品标识

| 项目 | 起点 | 晋江 |
|---|---|---|
| platform | qidian，旧文件缺省按起点读 | jjwxc，必须明确 |
| 路径 | /qidian/catalog.json | /jjwxc/catalog.json |
| 必需榜 | 保持原六榜、顺序和频道，每榜 20 本 | 两张月榜各 20 本，四张金榜可选 |
| 作品 URL | https://www.qidian.com/book/{id}/ | https://www.jjwxc.net/onebook.php?novelid={id} |
| 封面主机 | bookcover.yuewen.com | i9-static.jjwxc.net 起步，其他主机经实测再加入 |

- 顶层沿用 `version=1`、`updatedAt`、`source`、`boards`，新增 `platform`。source 继续表示实际数据提供方，混合来源沿用 mixed。旧版起点只增加可忽略字段。每份 UTF-8 文件上限 2,000,000 字节。
- 每榜保留 `slug/name/channel/metric/date/books/source/sourceUrl/dateMeaning`。每本保留 `rank/id/title/author/category/intro/cover/status/url/metricText`。文件中的 id 是数字字符串，内部跨平台标识用 `平台:数字ID`。服务端根据平台与 ID 构造原站链接，客户端同样构造或严格核对。封面 URL 校验 HTTPS 和准确主机，不可信地址置空。
- 新增可选字段建议统一为 `wordCount`、`favoriteCount`、`nutritionCount`（非负整数），`tags`（字符串数组），`protagonist`、`viewpoint`、`style`、`lastChapterUpdatedAt`（字符串）。原始数据缺失或无法可靠换算时省略，展示用的“万字”等可保留为 `wordCountText`。起点旧文件继续可解码。
- 详情字段要能完成采集、存储、读取、发布、Android 解码的完整往返。检查 `BookEntry.to_catalog_dict()`、`BoardCandidate.content_hash()`、数据库排名明细、快照恢复和发布摘要。仅详情变化也应能发布。旧起点快照的摘要和隔离记录继续有效，避免为缺省新字段改变旧摘要。

### 1.2 时间和旧版兼容

| 字段 | 写入规则 |
|---|---|
| updatedAt | 整份文件发布时间，沿用现有字段，无需再加 publishedAt |
| sourceUpdatedAt | 仅在来源明确提供时写入，未知时省略 |
| fetchedAt | 本榜有效采集时间，ISO 8601 带时区。沿用旧榜时保留旧值 |
| date、dateMeaning | 有可靠上游日期就保留原语义。无日期的官方移动页与晋江用采集日及 fetched_date，按北京时间计算 |

- 修正 `service.py::parse_snapshot_file_to_candidates` 导入时把顶层 updatedAt 填进无源时间榜的行为。旧基线和已发布文件要能恢复，不能凭恢复时间把旧榜变新。
- 保留未来日期、超过两天的有日期新候选、日期倒退和同日来源时间倒退的保护。同日已有真实来源时间时不以缺时间候选覆盖它，可继续用同口径旧源或等待跨日。两个 fetched_date 版本按有效采集时间排序。同日切源无法证明更新时保留原榜。
- 同日内容相同的重复抓取只记最近检查，避免仅因运行时钟变化产生新版本。采集日跨天且成功取得有效内容时可记录新观测。失败不能改榜期。Android 对 fetched_date 显示「采集于」，旧榜继续显示历史提示。

## 2. 起点官方移动页

- [ ] 在 `adapters.py` 或相邻模块加入移动页适配器。只接 `https://m.qidian.com/rank/yuepiao/` 和 `https://m.qidian.com/rank/hotsales/`。用现有 HTTPX、BeautifulSoup 和 JSON 解析即可。
- [ ] 从 `script#vite-plugin-ssr_pageContext` 读取 `pageContext.pageProps.pageData.records`。核对 `routeParams.pageType`、男频、第一页、全站筛选。月票榜核对 yearmonth 当前选中值是北京时间当月。拒绝错误页面、空壳、HTTP 202、缺字段及非预期结构。
- [ ] 映射 bid → id、rankNum → rank、bName → title、bAuth → author、subCat 或 cat → category、desc → intro、cnt → wordCountText、rankCnt → metricText。缺指标时留空。取原排名 1–20，校验 20 个不同 ID。只按同一作品 ID 补充缺失资料，不混用其他来源的名次。
- [ ] CLI 与 Compose 增加 `--source auto`，示例让起点使用 auto，同时保留显式 shuhuang、ranktracker 和现有环境变量。检查已有 .env 指定 shuhuang 时的升级说明。auto 对上述两榜先尝试官方页，抓取、解析或校验失败再试书荒雷达，最后保留旧榜。记录每次拒收原因和最终来源。
- [ ] 公众作者新书榜、女频两榜继续由书荒雷达提供。女生签约新书榜沿用历史值。禁止将移动页 newbook 直接当成 pubnewbook，禁止用男频签约榜替代女生榜。

## 3. 晋江采集与发布

新增 `jjwxc.py` 或等价模块，每轮最多获取四个不同的榜单页面，同一页解析出的多个分类共享响应。根地址为 `https://www.jjwxc.net/topten.php`。

| slug | channel | 请求参数 | 显示名与取数范围 |
|---|---|---|---|
| romance-month | romance | orderstr=5&t=0 | 言情月榜，表格前 20 名 |
| romance-gold-modern | romance | orderstr=12&t=0 | 现代言情 · 收入金榜 |
| romance-finished-modern | romance | orderstr=16&t=0 | 现代言情 · 完结金榜 |
| danmei-month | danmei | orderstr=5&t=1 | 纯爱月榜，表格前 20 名 |
| danmei-gold-urban | danmei | orderstr=12&t=0 | 现代都市纯爱 · 收入金榜 |
| danmei-finished-urban | danmei | orderstr=16&t=0 | 现代都市纯爱 · 完结金榜 |

- [ ] 从受限大小的原始字节按 GB18030 解码榜单，避免现有文本读取函数提前按 UTF-8 替换字符。验证当前高亮榜名。月榜按序号、作者、作品链接中的 novelid、类型、进度、字数、作品积分解析，按类型第二段核对言情或纯爱，兼容衍生。末列“发表时间”不能当作榜期。
- [ ] 金榜按 `h5` 标题精确选择同一容器内的 `ul.list_01`，从直接子项按原顺序取作品和作者，忽略末尾所有“上榜天数记录”。不跨栏凑数。首发四个目标栏目实测各 24 本，均要求前 20 本完整。将数量放进各榜配置，今后接只有 10 本的栏目可单独设置，不能把截断响应当短榜。
- [ ] 首次发布要求两个有效月榜。选填金榜缺失时仅略过该榜，之后恢复即可补入。已发布榜抓取失败时保留上次完整版本和日期，其他榜照常更新。无有效新数据时保留原文件。首次缺月榜时保存已验证结果并明确报缺项，绝不导入起点基线。

### 3.1 补全作品详情

- [ ] 合并所有榜的 novelid，按唯一 ID 串行请求 `https://app.jjwxc.net/androidapi/novelbasicinfo?novelId={id}`。解析 UTF-8 JSON，验证 novelId 匹配。晋江请求间隔至少 1 秒，设置超时和响应上限，遇 403、429 停止本轮对受限接口的补充请求。
- [ ] SQLite 按作品保存最近一次有效详情和成功时间。首次入榜补充，连载缓存 24 小时，完结缓存 7 天。失败不刷新成功时间。单本失败优先用旧详情，再退到榜单字段，不能丢书或改排名。
- [ ] 映射 novelCover、novelIntro、novelTags、novelSize、novelbefavoritedcount、nutrition_novel、renewDate、protagonist、mainview、novelStyle。将文案清理为含正常换行的纯文本。核实字段格式与状态枚举后再转换。月榜保留积分，金榜无公开金额时不填金额。详情中的 ranking 与当前榜排名无关。
- [ ] 有效新榜先合并详情再保存快照。回滚读取当时的快照内容，不能把新详情重新混进旧版本。诊断日志记录页面数、去重作品数、详情缓存命中数与失败数。

## 4. Android 接入

文件名按模块列出，保留当前 Compose 布局、主题和本地续读行为。

- [ ] **core:model** 的 `DiscoveryModels.kt` 增加平台、作品组合标识、可选详情及时间含义。兼容原构造调用。**core:data** 的 `DiscoveryRepository.kt` 将 DTO、解码器、文件存储、刷新状态按平台配置，解码时核对文件所属平台、必需榜、允许的 slug、频道、数量、排名、唯一 ID 和日期。不能全局放宽起点校验。
- [ ] 保留起点文件 `discovery-catalog.json` 与 `qidian/catalog.json` 内置资产。晋江单独用 `discovery-jjwxc-catalog.json`，允许无内置资产。首次无缓存仍能发起网络请求并结束加载。各平台各自合并并发请求，进入时满 6 小时才自动刷新，下拉仅强制刷新当前平台。
- [ ] 更新 `android/core/data/build.gradle.kts` 和 `.github/workflows/android-debug.yml`。原有 `catalogUrl` / `CATALOG_URL` 保持不变，增加可选 `jjwxcCatalogUrl` / `JJWXC_CATALOG_URL`。只允许 HTTPS。缺少晋江配置则不显示晋江入口，已保存晋江偏好时回到起点。两个地址均为空仍可离线构建。
- [ ] **feature:library** 的 `DiscoveryViewModel.kt`、`DiscoveryScreen.kt`、`DiscoveryBoardDatePolicy.kt` 和字符串资源增加平台切换，持久化上次选择。晋江显示言情、纯爱及对应榜名，未就绪的可选榜不显示。检查快捷入口、推荐位去重、搜索筛选、焦点榜、滚动位置、空态和刷新动画。切换时清理不适用状态，迟到的网络响应只写回原平台。
- [ ] 检查 `BookDetailRoute.kt` 和 `BookDetailViewModel.kt`。可复用 rankedBookId 传 `jjwxc:123` 或 `qidian:123`，老路由裸数字按起点解析。详情按路由所属平台查找，不能依赖当前切换状态。保留书架 bookId 及原有书名、作者唯一匹配。晋江远端详情不触发默认自动搜源，保留原站阅读入口。
- [ ] `BookDetailBottomBar.kt` 改为按平台展示「去起点阅读」或「去晋江阅读」。在详情展示有效的晋江特有字段，缺值隐藏。`BookDetailHeader.kt` 与书城列表的本地封面查找都只对起点生效。`QidianCoverIndex.kt` 继续只读取起点。晋江使用已验证的远端 URL，加载失败显示占位图。

## 5. 调度、部署与回退

- [ ] 复用 `sync_catalog.py` 的 run、status、rollback，新增平台选项或等效环境变量，默认起点。晋江关闭起点默认基线发现。按平台传入数据库、输出和锁路径。保留原有原子替换、.prev、隔离回滚和锁冲突处理，检查启动恢复和回滚路径也使用本平台榜单配置。
- [ ] 更新 `tools/qidian/deploy/` 的 Compose、.env.example、Cron、Caddy 示例及 `tools/qidian/README.md`。保留 catalog-sync，新加 jjwxc-sync，两者共用镜像，挂载独立目录。起点默认 /srv/qidian，晋江建议 /srv/jjwxc。数据库、锁、日志在公开目录外，容器 UID 10001 能读写所需路径。
- [ ] Caddy 仅为两个精确路径提供 GET/HEAD，拒绝目录、.prev、数据库、锁和日志。起点每 6 小时，晋江每 12 小时错峰。保留现有域名和证书配置，示例仅用占位地址。
- [ ] 在 README 写清上线顺序。先备份两站当前文件及数据库，以临时目录验证新镜像，再依次启用起点 auto、晋江任务、静态地址和 APK 构建变量。写明如何单站 rollback、如何切回 shuhuang 和如何停用晋江。已缓存较新版本的 Android 保留防回退保护，服务器回滚不能保证设备立即降级。

## 6. 验收清单

离线用合成 HTML、JSON 和可控时钟。真实站点抽查独立记录，不作为 CI 依赖。

| 场景 | 必须观察到的结果 |
|---|---|
| 旧资产、旧缓存、旧数据库、旧 APK | 起点六榜共 120 条，旧客户端仍能解码，旧数据与回滚记录保留 |
| 官方页正常、202、空 JSON、错月份、错频道、重复 ID | 正常时采用官方页，异常时逐榜切备用源，备用也不合格则留旧榜 |
| 晋江页面正常 | 4 个榜单请求得到 6 榜共 120 个名次，中文无乱码，两类金榜都取到指定栏 |
| 首次缺月榜、金榜缺一栏、跨榜重复作品、详情超时 | 缺月榜不首次发布，金榜独立降级，同一作品每轮只补一次详情，失败保留书卡 |
| 只更新详情、同日重复采集、跨日失败、恢复已发布文件 | 详情能更新，重复运行不制造新版本，失败和恢复均不刷新旧榜日期 |
| 两站都有 ID 123，快速切换后旧请求返回，重启后打开详情 | 不串榜、封面、原站或详情，恢复所选平台，旧路由仍可用 |
| 无晋江地址、首次断网、已有缓存断网、封面 403 | 入口按配置显示，空态可重试，缓存仍可看，封面有占位 |
| 两站同时运行、单站回滚、静态文件访问 | 互不抢锁或覆盖，另一站内容不变，非公开文件不可访问 |

从仓库根目录执行，使用已安装 tools/qidian/requirements.txt 的 Python 环境。

```bash
python3 -m unittest discover -s tools/qidian/tests -v
(cd android && ./gradlew :core:data:testDebugUnitTest :feature:library:testDebugUnitTest :app:assembleDebug)
(cd tools/qidian/deploy && docker compose --profile caddy config --quiet)
```

另外用临时目录执行两套同步任务，把各自产物交给真实 Android 解码器，核对日期、作品链接和栏目。构建一次双地址 APK，检查平台切换和详情跳转。交付时分别列出已通过、未运行及原因、真实源抽查时间与仍缺来源的榜单。只有实际在目标主机运行后才报告部署完成。
