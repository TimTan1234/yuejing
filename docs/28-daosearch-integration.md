# 阅境 · DaoSearch 接入计划与首期实现

2026-12-15 · 基于 main 的 f687f06 · [前期体验方案](27-qidian-experience-upgrade.md) · [目录服务](../tools/qidian/README.md)

**决定**　先在起点、晋江的榜单书详情中补充“最近收录章节”和平台章节数，让选书的人知道平台收录到了哪里。继续使用现有榜单顺序、书源匹配和正文目录。首期可独立开关，尚未配置生产密钥或进行线上发布。

## 1. GitHub 更新审查

从 38b5f6a 快进到 f687f06，检查了三次提交的主要变更。范围为代码、离线测试与 Debug 打包，本次没有重新操作手机。

| 提交 | 已有能力 | 本轮处理 |
|---|---|---|
| 24e2023 | 统一进度展示、搜源慢提示与停止、阅读设置及卷角手势改动 | 不改进度存储与读页。卷角手感、后翻及首帧仍需实机验收 |
| 52c344a | 在线决策区、本地目录预览、最近两条标注 | 保留原目录语义。扩展放在线书简介之后、未获取目录提示之前 |
| f687f06 | 精选预览去重、完本分组与位置恢复 | 发现下述两处问题，修复后再验证接入 |

- 原有测试 deduplicatesBooksAcrossAllPreviewSections 失败。无完本分组时只处理后续榜单，样例应为 2、3、4、5、6、7，实际缺 5。统一两条分支的补充逻辑，保留首榜剩余预览。
- 完本区跨榜取书，“更多”却跳到首个有完本的榜单。改为当前频道按平台与作品 ID 去重的完本合集，预览最多三本。合集不显示单榜的日期和排名。新增混合状态、跨榜重复及预览上限测试。
- 修复后 Android 单测及 Debug 构建通过。上述检查无法替代整机交互、性能或真实上游验证。

## 2. 首期数据流

```text
现有榜单采集 → 校验与 SQLite 版本管理 → 生成 v1 快照
                                        ↓
                       可选 DaoSearch 批量章节摘要
                                        ↓
                 原发布校验与原子替换 → Caddy 静态目录
                                        ↓
           Android 解析可选字段 → 在线榜单书详情 → DaoSearch 作品页
```

仅提交榜单中的公开平台标识与作品 ID。客户端不向 DaoSearch 上传书架、搜索词、阅读位置、授权凭据或正文。点击来源链接才打开对应网页。手机端的多书源查找仍可能耗时，这次没有改变调度或首命中速度。

| 文件 | 实现职责 |
|---|---|
| [daosearch.py](../tools/qidian/catalog_service/daosearch.py) | 读取运行时密钥、去重、分批、缓存、验证身份与链接、裁剪字段 |
| [cli.py](../tools/qidian/catalog_service/cli.py) / [service.py](../tools/qidian/catalog_service/service.py) | 仅正常 run 注入可选增强逻辑。回滚、历史榜与封面查询不调用该接口 |
| [docker-compose.yml](../tools/qidian/deploy/docker-compose.yml) | 仅两个同步任务读取 DAOSEARCH_KEY |
| [DiscoveryRepository.kt](../android/core/data/src/main/kotlin/com/yuejing/reader/core/data/DiscoveryRepository.kt) | 独立解析可选 JSON，拒绝错误类型、错平台、错 ID、非官方域名和路径穿越 |
| [BookDetailScreen.kt](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookDetailScreen.kt) | 详情显示最近收录章名、可选章数与可见来源链接。已有书架详情时优先展示真实目录 |

### 接口与数据契约

按 [DaoSearch 开发文档](https://daosearch.io/developers) 调用 GET /api/v1/books，使用 Bearer 认证和 YueJingCatalog/1.0 标识。ids 形如 qidian:1010868264,jjwxc:123，各平台任务分开请求。每批最多 50 本，按请求作品数计费。只接受 found、平台和作品 ID 对应、可用状态、未标为成人且存在章名及有效作品链接的结果。跳转项、下架项、查无结果和未知状态跳过。章名最多 160 字，章数只取 1 到 100 万的整数。

下列为合成样例，字段放在 boards[].books[] 的单本书对象内。checkedAt 为同步开始的 Unix 秒数，供服务端复用上一次发布结果，与章节发布时间无关。

```json
{
  "id": "123",
  "daoSearch": {
    "url": "https://daosearch.io/qidian/book/123/example",
    "latestChapter": "第七章 月光",
    "chapterCount": 7,
    "checkedAt": 1797292800
  }
}
```

扩展字段不进榜单历史表，不参与选源、章节映射、书架更新红点或阅读进度。原 v1 解析器忽略未知字段。没有扩展的旧快照继续工作。DaoSearch 自身有采集延迟，静态发布和手机缓存还会增加延迟，因此文案使用“最近收录章节”。

### 失败处理与预算

- 无密钥直接沿用基础快照。复用同平台同 ID 且距上次检查不足 6 小时的成功结果。过期后如果请求失败，下一次成功发布基础榜时隐藏对应扩展，保留已成功批次。旧快照离线展示仍可能保留旧数据。
- HTTPX 超时参数 5 秒，禁止自动重定向。HTTP 错误、超时、异常批次或剩余额度归零时停止后续批次。下次定时任务再尝试。意外异常只记录异常类别，基础榜单仍走原发布流程。增强后超过 2,000,000 字节退回基础快照。
- 单平台最多 6 榜 × 20 本。按现有起点每天 4 次、晋江每天 2 次计算，全冷启动上限约 **720 单位、18 次请求/日**，未扣除历史榜、重复及缓存命中。手动重跑另计。账号实际额度以响应头为准。
- 按[官方条款](https://daosearch.io/developers)保留可见的作品来源链接，不转发原始 API，不复制完整目录，不批量展示评论。商用或存储、展示超过 2 万本作品前先取得许可。后续扩展到其他页面时同步增加署名。

## 3. 上线与回退

1. 在部署机通过受保护的运行环境注入 DAOSEARCH_KEY。建议将变量放在仓库外的 /etc/yuejing/catalog.env，权限 0600，仅部署用户可读。凭据不写进 APK、构建参数、Git 或示例。避免输出完整 Compose 配置。以下命令沿用原部署目录和挂载，先在测试目录验证。
2. 构建镜像，先跑起点，核对结果后再跑晋江。使用已有独立数据目录时，环境文件一并保留原来的路径变量。实际 Cron 也要带上相同 --env-file 参数，否则下一次同步会关闭扩展。

```bash
cd tools/qidian/deploy
docker compose --env-file /etc/yuejing/catalog.env config --quiet
docker compose --env-file /etc/yuejing/catalog.env build catalog-sync
docker compose --env-file /etc/yuejing/catalog.env run --rm catalog-sync
docker compose --env-file /etc/yuejing/catalog.env run --rm jjwxc-sync
```

3. 观察同步日志 DaoSearch 平台及命中数量。可按下例统计默认发布路径下的唯一作品数。全为零时先查密钥注入、HTTP 状态、available 字段及链接格式，严禁以放宽身份检查解决。

```bash
python3 - <<'PY'
import json, pathlib
for platform in ("qidian", "jjwxc"):
    data = json.loads(pathlib.Path(f"/srv/{platform}/public/catalog.json").read_text())
    books = [b for board in data["boards"] if not board.get("isHistorical") for b in board["books"]]
    print(platform, len({b["id"] for b in books if b.get("daoSearch")}), "/", len({b["id"] for b in books}))
PY
```

4. 手机端需使用已配置 catalogUrl、jjwxcCatalogUrl 的新构建。刷新精选，两平台各核对 10 本书名、作者和章名，点击来源确认同书，同名不同作者重点复查。再验证已在架、本地、无扩展、断网、深色和大字模式。任何跳错作品或正文目录被覆盖都应停止启用。
5. 回退时移除运行环境中的 DAOSEARCH_KEY 并重新跑两项任务。成功发布后刷新客户端。若旧榜因其他上游故障未能重新发布，原文件和客户端缓存可能仍显示上一版摘要。无需数据库迁移。

## 4. 后续 PLAN

| 阶段 | 实施方案 | 验收与约束 |
|---|---|---|
| A · 本次代码 | 双平台详情章节摘要、署名、缓存、降级 | 离线测试、打包及真实密钥抽样通过 |
| B · 线上观察（已完成首次抽样） | 连续 7 天记录两平台命中率、慢批次、采集延迟、每日用量。仅记汇总 | 无串书、无榜单发布回归，再决定是否扩大。连续零命中先停用调查 |
| C · 榜单补源 | 先对起点女频签约新书等缺口查榜单代码，与原站对照日期、频道、前 20 名和排序。先生成独立对照报告 | 不能确认榜单含义及日期时保留旧榜。番茄先验证作品 ID、封面域名、分类、来源链接，再增加独立平台配置 |
| D · 搜书与推荐 | 另建受控查询服务，按书名作者返回有限候选，用户确认后进入原选源。相似书按需查，本地按偏好重排 | 禁止通用透传。需先做好认证、限频、预算与删除缓存机制。测首屏时间和正文首命中时间两项 |
| E · 追更与口碑 | 协调平台章名、目录实际进度和更新时间。评论仅做分析或带作品链接的短引用 | 不将总章数差值直接作为未读数，不把作品级评论当作章评或段评 |

已完成 B 的首次抽样。尚未部署服务端、连续观测 7 天或实施 C 至 E。

## 5. 本轮验证记录

| 验证 | 结果 |
|---|---|
| android 目录下 JDK 17 执行 `bash gradlew testDebugUnitTest :app:assembleDebug` | 构建成功，XML 汇总 231 项，失败、错误、跳过均为 0 |
| 仓库根目录执行 `python3 -m unittest discover -s tools/qidian/tests` | Python 3.11，37 项通过。安装依赖见 tools/qidian/requirements.txt |
| `docker compose -f tools/qidian/deploy/docker-compose.yml config --quiet` | 配置解析通过，未启动生产容器 |
| `git diff --check` | 已跟踪文件无空白错误 |

新增测试覆盖完本合集、可选字段解码、作品链接校验、无密钥、批量去重、缓存过期、跨平台错配、限流、超时、无效响应、部分批次失败及扩展异常时基础榜单正常发布。自动化用例的 HTTP 由 MockTransport 模拟。真实接口抽样另见下节，Android 真机视觉效果待验收。

## 6. 2026-12-15 首次真实接口联调

临时授权密钥只用于本次进程。通过现有目录地址读取 2026-12-14 两平台首榜，各取前 10 本，调用真实批量接口，在临时目录运行服务端增强逻辑。按作品 ID 对照中文书名，核对章节字段与来源链接格式。未改线上目录。

| 样本 | HTTP | 找到作品且中文书名一致 | 有章名和章数 | 通过展示规则 |
|---|---|---|---|---|
| 起点 | 200 | 10/10 | 10/10 | 10/10 |
| 晋江 | 200 | 10/10 | 10/10 | 9/10 |

晋江有 1 本被上游标记为 mature，按当前规则跳过该书的 DaoSearch 摘要，原榜单条目不受影响。起点同批模拟 60 秒后再运行，未触发新请求且输出一致。晋江未展示的作品没有成功缓存，下次任务仍会查询。

另有两批探索请求，起点历史及示例 ID 通过 10/10，晋江混合 ID 通过 4/10，未逐项确认未通过原因。这两组不计入实际榜单覆盖率。共 4 批请求，响应头显示日限额 2,000 单位，最后剩余 1,960 单位。单次抽样不代表长期覆盖率，也未验证上游章名相对原站的延迟。密钥轮换后需给部署环境单独配置新密钥。

## 7. 第二期 · 口碑、个性化、相似书、全平台搜索和作品资料

本节更新第 4 节的 D、E 进度。五项功能已在本地实现，D 的公开多用户服务、E 的追更仍未实施。第一期的静态快照继续运行。新增的四个在线动作需要单独启用私有服务。

### 手机端路径

| 入口 | 操作与结果 |
|---|---|
| 精选 → 点搜索框 → 全平台搜书 | 带入当前关键词，选择书名或作者后主动提交。书名按上游最佳版本合并，最多 10 项。作者模式按上游每平台最多 10 项，跨平台总数可能更多。原搜索键继续搜正文书源 |
| 精选 → 猜你喜欢 | 从当前平台选最多十二本候选，在当前频道每批显示四本，展示作者、标签或分类理由。点击进入原详情。无可靠匹配时隐藏，不用热门榜冒充个人偏好 |
| 在线榜单详情 → 作品口碑 | 连接后停留 500 毫秒，按平台和作品 ID 依次请求资料、评论信号与相似作品。只有本地书籍身份时，预填书名，由用户确认作品 |
| 作品资料 → 分析读者口碑 | 展开时复用缓存或获取一页高赞评论。显示观点关键词分组和讨论话题，不展示评论全文 |
| 作品资料 → 查看相似小说 | 先取平台相似书，空时取共同书单。晋江、刺猬猫、长佩、书旗直接走共同书单。排除本书和重复版本，最多八本，标注推荐依据 |
| 作品资料 → 查找正文书源 | 带书名进入原搜索，仍需核对作者和版本。DaoSearch 不提供正文。作品旁的 DaoSearch 链接可打开来源页 |

### 分析与推荐规则

- **口碑**　服务端对前 20 条热门评论取中文正文，正文为空时使用中文标题，去空白与重复。分别统计只含肯定词、只含批评词、两者都有和未识别四组。人物、情节、节奏、设定、文笔、更新、结局按每条每话题一次计数，取前五。热评存在样本偏差，反讽、复杂否定和一词多义可能误判。没有将词频换算成作品评分。
- **个性化**　取本机未删除、最近读过或加入的 20 本书。已阅读基础权重 3，未阅读 1，置顶加 2，前三本加 1。进度或完读状态加 0～3，累计时长每半小时加 1，最多加 3。作者按书架直接累计，分类与标签只从能唯一匹配的当前平台榜单作品提取。候选得分为作者权重 × 4 + 最高共同标签权重 × 2 + 分类权重，平分沿用榜单遍历顺序，排除书架同名书。书架和阅读记录不发往服务器。书架作品不在榜单、作者缺失时覆盖率有限。
- **作品资料**　展示平台、作者、分类、标签、状态、字数、章数、最近收录章及最多 600 字简介。只认原站 score 指标，单独显示评分人数。起点缺评分时显示暂无，番茄 5.8 可能是占位值，首版保守隐藏该值，可能漏掉真实 5.8 分。平台间不混算。数据含义见 [DaoSearch 文档](https://daosearch.io/developers)及 [OpenAPI](https://daosearch.io/api/v1/openapi.json)。

### 部署私有接口

本版针对自用环境。服务端代码见 [discovery_api.py](../tools/qidian/catalog_service/discovery_api.py)，Android 网络层见 [DiscoveryInsights.kt](../android/core/data/src/main/kotlin/com/yuejing/reader/core/data/DiscoveryInsights.kt)，交互见 [InsightPanel.kt](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/InsightPanel.kt)。

1. 使用仓库外受保护的 /etc/yuejing/catalog.env。配置服务端 DAOSEARCH_KEY 及单独的 YUEJING_DISCOVERY_TOKEN。后者可用密码管理器生成 32 字节随机值并转成 64 位十六进制串。两个值必须不同。只向手机提供阅境访问码。轮换后重建 discovery-api 容器。
2. 目录域名须为自有 HTTPS 域名。Android 根据 catalogUrl 推导同一域名根路径 /discovery/v1/，禁止重定向。现有反向代理合并 Caddyfile.example 中的 @insights 规则并重载。容器只在 Compose 内网监听 18083，已有外部代理需确认可以访问该服务。不要把私有服务端口直接暴露到公网。
3. 在 tools/qidian/deploy 目录运行以下配置检查与启动命令。使用示例 Caddy 时需同时启用 caddy 和 insights 两个 profile，并配置 QIDIAN_DOMAIN。已有代理无需另起一个 Caddy。

```bash
docker compose --env-file /etc/yuejing/catalog.env --profile insights config --quiet
docker compose --env-file /etc/yuejing/catalog.env --profile insights up -d --build discovery-api
```

4. 在新 APK 的精选页点“找书”，确认域名后输入阅境访问码。新版访问码加密保存在本机，断开或收到 401 后重新输入。找书及额度策略见 [35 号文档](35-daosearch-full-integration.md)。接口错误时应能关闭面板继续使用书架、精选和原有查源。
5. 关闭时停止 discovery-api 并撤掉对应代理规则，静态目录不受影响。需要同时停用第一期摘要时另按第 3 节操作。

**原版协议**　四个动作均为 POST JSON，要求 Authorization Bearer 访问码。search 接收 query 与 mode（q 或 author），book、reviews、similar 接收 source 与 id。上游只允许固定路径和 11 个平台，返回裁剪后的作品、话题计数或候选。凭据错误返回 401，繁忙或限流返回 429。只缓存处理结果，NAS 单进程最多 256 条，手机单会话最多 64 条。空结果保留 10 分钟，搜索和含最新章节的作品资料保留 30 分钟，口碑和相似推荐保留 24 小时。缓存包含搜索词，重启清空。命中缓存不再访问上游。每分钟最多 40 个上游请求，串行执行，等待锁超过 2 秒提示稍后重试。上游剩余额度 ≤725 时暂停新请求一小时，给静态任务留余量。此机制无法跨进程或重启保证硬预算，服务不适合直接开放给公众。

### 验证记录

- 实际联调经本机 HTTP 服务访问外部 API。搜索、作品、评论、相似书均返回 200。番茄样本返回 9.9 分、评分人数和 3 个标签。另测书名“诡秘之主”返回 10 项，作者“墨香铜臭”返回 9 项。起点与晋江样本分别走平台相似和共同书单，各 8 项。上述数据只代表测试当时，未逐个平台验证。
- 起点热评样本 20 条，4 条只含肯定词，1 条两类词都有，15 条未识别。该样本说明不能将少量关键词命中当作好评率。
- Android 单测 234 项，Python 单测 44 项。另通过 Debug APK 构建、Docker 镜像构建及模块导入、Compose 配置和 Caddy 配置校验。未部署生产服务、未在手机上实测新面板。正式启用前验证窄屏大字、键盘、返回路径、访问码失效和断网。
- 回归中 BookSourceUiStateTest 有一次间歇性失败。取消后模拟清理等待会被父协程中断，改用带 3 秒超时的 NonCancellable 等待来验证原有互斥断言。未改书源业务逻辑，强制重跑 library 测试通过。

## 8. 现有服务器快捷升级

在原 checkout 的 tools/qidian/deploy 目录执行，沿用原 Compose 项目名与数据目录。需要 Bash、Python 3、Docker Compose v2 或更高版本。脚本会提示输入新密钥，保留已有访问码或生成随机访问码，文件权限 0600。默认更新已存在的 /etc/yuejing/catalog.env，否则更新本目录 .env。可用 CATALOG_ENV 指定原配置的绝对路径。使用外部文件时，定时同步也要传入相同的 --env-file 参数，若两份文件同时使用，先 .env 后外部文件。

- 原先使用仓库 Caddy 且已配置 QIDIAN_DOMAIN 时执行 `bash deploy-insights.sh caddy`。会重建 Caddy 容器，HTTPS 可能短暂中断。仅适用于使用仓库示例配置的实例。
- 已有宿主机 Nginx 或 Caddy 时执行 `bash deploy-insights.sh host`。在 catalogUrl 的同域 HTTPS 站点将 /discovery/v1/ 代理到 127.0.0.1:18083，保留完整路径及 Authorization。后续管理该服务需同时使用 -f docker-compose.yml -f compose.host.yml。
- 已有同一 Docker 网络的代理时执行 `bash deploy-insights.sh internal`，上游为 discovery-api:18083。

脚本仅启动在线服务及所选代理，执行容器内未授权检查和一次真实书名搜索，消耗上游额度。外网另用无凭据 POST 验证返回 401，再从手机输入 YUEJING_DISCOVERY_TOKEN 搜索。回退时撤销新增代理规则并执行 `docker compose --profile insights stop discovery-api`，保留目录与数据库。
