# 阅境 (YueJing) — 多源接入、自建同步协议与三阶段开发路线图

---

## 1. 自建同步后端设计（Phase 2：`server/`）

### 1.1 技术选型与部署
- **语言与存储**：Go 1.23+ + SQLite（WAL 模式，纯 Go `modernc.org/sqlite` 或 CGO `mattn/go-sqlite3`，零外部数据库依赖）。
- **部署方式**：提供单二进制构建与 `Dockerfile` + `docker-compose.yml`，内存占用 `< 30MB`，直接跑在个人 NAS / VPS 上，SQLite 文件挂载宿主机持久化卷即可。
- **多 Token 鉴权（小范围分享）**：
  - 一个服务实例支持多个用户，每个 Token 对应一个用户。
  - 用服务端 CLI 子命令管理：`yuejing-server user add <name>` 生成并打印高熵 Token；`yuejing-server user revoke <name>` 吊销。服务端只存 Token 的哈希。无 Web 管理后台。
  - **数据隔离**：每个用户一个独立 SQLite 文件（`data/<userId>.db`），`server_seq` 各自独立；单人备份/删除只涉及一个文件。
  - 所有 API 请求携带 `Authorization: Bearer <token>` 与 `X-Device-Id: <uuid>`。
  - App 端在「我的 → 同步设置」填入服务器地址与 Token（支持二维码扫描配置），测试连通即启用。

### 1.2 同步范围与增量协议
- **同步数据**：书架元数据（`books`，含自定义分章正则 `tocRegex`；`shelf_groups`）、阅读进度（`reading_progress`）、书签（`bookmarks`）、划线与想法（`highlight_notes`）、每日阅读时长（`reading_sessions`）、净化替换规则（`replace_rules`）、书源与订阅（`book_sources`、`source_subscriptions`）、阅读器排版设置（单条记录，设备可开启「本机单独设置」不应用远端值）。
- **不同步的本地表**：`book_files`、`chapters`、`remote_libraries`。
- **不同步原文件**：TXT/EPUB 书籍文件通过本地导入或 WebDAV/OPDS 获取，以 `bookKey`（SHA-256 或书名+作者）自动关联。
- **核心 REST API**：
  - `GET  /api/v1/health` — 健康检查与鉴权校验
  - `GET  /api/v1/sync/pull?since=<serverSeq>` — 拉取增量变更（基于单调递增的 `server_seq` 水位线，避免设备时钟偏移问题）
  - `POST /api/v1/sync/push` — 推送本地脏数据批次，服务端事务写入并返回最新 `serverSeq` 与冲突项
  - `GET  /api/v1/sources` — 书源订阅（所有 Token 共享同一份书源 JSON，由管理员用 CLI 更新）

### 1.3 冲突解决策略
- **通用实体（书架、分组、书签、划线笔记、净化规则、书源、排版设置）**：Last-Write-Wins，**按服务端接收 push 的顺序裁决**（不比较设备时钟 `updatedAt`），配合软删除 `isDeleted` 合并；阅读时长按 `(bookKey, dateEpochDay, deviceId)` 维度独立累加，天然无冲突。
- **阅读进度（特殊保护）**：
  - 后台拉取到另一台设备的更新进度时（服务端顺序晚于本地最后一次推送），若位置差异超过阈值（不同章或偏移差 `> 500` 字），**不强行打断当前阅读**，而是弹出起点风格轻量提示条：
    > 「检测到另一台设备读至：第 48 章 · 32.5%，是否同步跳转？」`[忽略]` `[立即跳转]`

---

## 2. 自托管书库接入设计（Phase 2）

在「书库」Tab 中统一支持两种开放协议，一次覆盖 Calibre-Web、Kavita、Komga、群晖/飞牛 NAS、坚果云等：

1. **WebDAV**：
   - 基于 OkHttp 实现 `PROPFIND` / `GET` 客户端，支持目录浏览、按扩展名过滤 `.txt` / `.epub`、断点续传下载到本地并自动导入书架。
2. **OPDS（1.2 / 2.0）**：
   - 解析 Atom XML / OPDS JSON 目录流，支持搜索、封面预览、元数据（书名/作者/简介）直采与一键下载加入书架。
- 凭据用 Android Keystore 中的 AES-GCM 密钥加密，密文存入 Room `remote_libraries.encryptedPassword`（不使用已弃用的 `EncryptedSharedPreferences`）。

---

## 3. 在线书源引擎设计（Phase 3）

兼容开源阅读（Legado）书源 JSON 核心子集，方便直接复用社区书源：
- **支持核心字段**：
  - 基础信息：`bookSourceName`, `bookSourceUrl`, `bookSourceGroup`, `header`
  - 搜索规则：`searchUrl`, `ruleSearch`（`bookList`, `name`, `author`, `bookUrl`, `coverUrl`, `lastChapter`）
  - 详情与目录：`ruleBookInfo`, `ruleToc`（`chapterList`, `chapterName`, `chapterUrl`, `nextTocUrl`）
  - 正文规则：`ruleContent`（`content`, `nextContentUrl`, `replaceRegex`）
- **规则解析器**：支持 CSS Selector（Jsoup）、XPath、JSONPath、正则替换（`##regex##replacement`）四大核心语法。
- **缓存与追更**：支持后台预加载后 3 章、一键缓存后续 N 章/全本、手动下拉刷新检查最新章节。
- **内置书源与订阅**：
  - APK 自带一份初始书源 JSON。
  - 书源订阅同时支持两种地址：同步服务器 `GET /api/v1/sources`（默认），以及用户添加的任意 URL（如 Gist）。App 定期拉取更新。
  - 风险提示：书源抓取第三方网站内容，存在版权风险；分享版包含引擎与内置书源是已知并接受的决定。
- **换源定位**：换源后按章节标题模糊匹配恢复进度与笔记，匹配失败时提示用户。

---

## 4. 三阶段详细开发路线图

### Phase 1：安卓端核心闭环（本地极致阅读体验）
> **目标**：单机可用的完整仿起点阅读器，达到日常主力自用标准。

- [x] **M1.1 工程骨架与基础设施**
  - 初始化 `/workspace/android-book/android` Gradle（Kotlin DSL + Version Catalog）、Hilt、Room、DataStore、Compose Navigation 3-Tab 框架与起点视觉主题。
- [x] **M1.2 TXT / EPUB 解析与本地导入**
  - 实现 TXT 自动编码检测 + 智能正则分章 + 偏移量索引；实现 EPUB 元数据/封面/目录/图文提取；打通「书库」Tab 的 SAF 文件导入。
- [x] **M1.3 起点高还原书架**
  - 完成宫格/列表视图切换、文件夹分组（长按菜单，无拖拽）、置顶、读完/在读状态标签、批量管理、书架内搜索与排序。
- [ ] **M1.4a 自研 Canvas 排版引擎 + 覆盖翻页（核心里程碑，先跑通日常阅读）**
  - 实现「起点默认」像素级排版预设（`20sp`、`1.40x` 行高、`+0.70em` 段距、`5.6%` 边距、`2.0em` 缩进、避头尾、两端对齐），以 `docs/reference/` 截图做像素对比验收。
  - 内置汉仪中黑简（默认）与思源黑体 VF 子集。
  - 实现覆盖翻页。
  - 实现沉浸页眉页脚、音量键翻页、点击区域自定义、完整起点风底部设置面板（字号/行距/字距/段距/边距/字重/5 套主题/自定义字体导入）。
- [ ] **M1.4b 上下滚动与仿真翻页**
  - 实现上下滚动模式与仿真翻页（卷页）。
- [ ] **M1.5 本地阅读资产与检索**
  - 实现长按选词、4 色划线、本地想法弹窗、书签管理、书内全文搜索。
  - 实现「我的」Tab 阅读时长统计、笔记汇总、Markdown 导出与本地备份包导入/导出（ZIP + 各表 JSON，结构与同步 payload 一致并带版本号；可选是否包含书籍文件与字体）。

### Phase 2：自托管书库 + 自建同步 + 阅读增强
> **目标**：实现多设备无缝续读、NAS 书库直连与听书/净化增强。

- [ ] **M2.1 WebDAV & OPDS 客户端**
  - 接入 WebDAV 目录浏览下载与 OPDS 书库检索下载。
- [ ] **M2.2 Go + SQLite 自建同步后端与端侧联调**
  - 完成 `server/` Go 服务、多 Token 鉴权与 CLI 用户管理、每用户独立 SQLite、增量 Pull/Push API、Docker 打包。
  - 完成 Android `sync/` 模块（WorkManager 后台同步 + 进度差异跳转弹窗）。
- [ ] **M2.3 阅读器增强**
  - 系统/自定义引擎 TTS 朗读（后台播放通知栏控制、定时停止、语速音调调节）。
  - 正文净化替换规则（支持全局/单书正则替换去广告、修错别字）。

### Phase 3：在线书源引擎
> **目标**：补齐 Legado 书源生态兼容。

- [ ] **M3.1 书源解析引擎与管理页**
  - 实现书源 JSON 导入（文件/剪贴板/URL）、启用分组、调试测试。
  - 内置初始书源；书源订阅（同步服务器 `GET /api/v1/sources` + 任意 URL）。
- [ ] **M3.2 搜书、目录更新与离线缓存**
  - 接入「书库」Tab 聚合搜索、阅读页换源、批量章节缓存与书架更新提醒。
- [ ] **M3.3 书架视觉与续读体验**
  - 在 M1.3 书架功能和 M3.2 更新提醒的基础上，完成顶部续读入口、三列封面布局与阅读状态层级，验收日夜主题、混合书目及管理交互。[书架设计与验收标准](04-bookshelf-design.md)
- [ ] **M3.4 起点精选书城与每日榜单快照**
  - 完成 M3.3 后验证起点书目来源，将「书库」调整为「精选」，保留本地导入入口，由服务端每日更新榜单。[数据源调研与接入计划](05-qidian-discovery.md)

**阅读器增强候选（待验证）**：先核对起点章评，再验证段评气泡和评论归属，依据实测结果决定是否排期。[起点章评与段评调研](06-qidian-reader-comments.md)
