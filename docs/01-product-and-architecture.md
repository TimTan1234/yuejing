# 阅境 (YueJing) — 产品与系统架构总览

> **定位**：原生仿起点读书的纯净安卓阅读器（手机竖屏优先，适配高刷与深色模式）。  
> **分发范围**：自用 + 小范围私下分享 APK（固定 release 签名密钥并离线备份，无 App 内更新检查）。**App 内所有用户可见文案不出现“起点”字样**（预设名改中性名称）；文档与代码常量可保留“起点”作为参考说明。  
> **应用信息**：暂定名 `阅境 (YueJing)` ｜ 包名 `com.yuejing.reader` ｜ `minSdk 26` (Android 8.0+) ｜ `targetSdk 35`

---

## 1. 产品定位与功能边界

### 1.1 保留与强化（仿起点核心价值）
- **起点经典视觉质感**：朱砂红主色、极简白/暖纸/护眼绿/炭灰暗黑/AMOLED 纯黑主题、起点风格书架与阅读器底部弹出面板。
- **高还原书架**：宫格/列表切换、拖拽合并文件夹分组、置顶、批量管理、读完/在读状态标签、书架内搜索与多维排序。
- **像素级复刻阅读器**：自定义 Android View + Canvas 渲染引擎，支持仿真翻页/覆盖翻页/上下滚动、起点级排版微调、长按选词多色划线与本地想法、书签、音量键翻页、点击区自定义、全书搜索。
- **多源接入（分阶段）**：本地 TXT/EPUB → 通用 WebDAV/OPDS 自托管书库 → 兼容 Legado 书源 JSON 核心子集。
- **离线优先 + 自建同步**：Room 本地优先，支持对接自部署的 Go + SQLite 同步服务（一个服务多 Token，每个 Token 一个独立用户），实现跨设备同步书架元数据、进度、书签、划线笔记、阅读时长、净化规则、书源、排版设置与自定义分章正则。

### 1.2 明确砍掉
- 书城推荐流、榜单、广告、开屏推送、付费/充值体系、联网章评/段评社区、多账号社交系统。

---

## 2. 信息架构与导航设计

底部导航精简为 **3 个 Tab**（Material 3 BottomBar，起点经典红灰配色）：

| Tab | 核心职责 | 核心页面/入口 |
| :--- | :--- | :--- |
| **书架** | 日常阅读主入口 | 宫格/列表书架、文件夹分组（拖拽合并）、顶部搜索与视图切换、批量管理模式、长按书籍菜单（置顶/移入分组/状态标记/详情/删除） |
| **书库** | 书籍获取与源管理 | 本地导入（TXT/EPUB 文件与目录扫描）、WebDAV/OPDS 书库浏览下载（Phase 2）、Legado 书源搜索与书源管理（Phase 3） |
| **我的** | 本地阅读资产与系统设置 | 每日/总阅读时长统计、全部划线与想法汇总（支持导出 Markdown）、书签汇总、阅读器默认排版预设、同步服务配置（Phase 2）、本地备份/恢复 |

---

## 3. 视觉设计规范（起点经典体系）

### 3.1 品牌与界面色彩 Token
| 语义 | 日间模式 | 夜间暗黑模式 | 说明 |
| :--- | :--- | :--- | :--- |
| `Primary` (品牌主色) | `#D43C33` | `#E05248` | 起点经典朱砂红，用于选中态、关键按钮、进度高亮 |
| `Background` (页面底色) | `#F7F7F7` | `#121212` | 书架/列表页面底色 |
| `Surface` (卡片/弹窗) | `#FFFFFF` | `#1E1E1E` | 顶部栏、底部菜单、卡片容器 |
| `OnSurface` (主文字) | `#1F1F1F` | `#D9D9D9` | 书名、主标题 |
| `OnSurfaceVariant` (次文字) | `#757575` | `#8F8F8F` | 作者、章节进度、辅助信息 |
| `Divider` (分割线) | `#EAEAEA` | `#2A2A2A` | 0.5dp 极细分割线 |

### 3.2 内置阅读器配色预设
| 预设名称 | 背景色 | 正文色 | 页眉色 | 页脚色 | 特点 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **起点暗黑（实测复刻）** | `#181818` | `#B2B2B2` | `#838383` | `#626262` | 低眩光炭灰底，防 OLED 拖影 |
| **极简白** | `#F9F9F9` | `#222222` | `#757575` | `#999999` | 日间清晰纸感 |
| **经典羊皮纸（暖纸）** | `#F4ECD8` | `#332B21` | `#7D7160` | `#998D7B` | 起点招牌护眼米黄 |
| **护眼淡绿** | `#CCE8CF` | `#233326` | `#5F7563` | `#7A917E` | 柔和冷色调护眼 |
| **AMOLED 纯黑** | `#000000` | `#A8A8A8` | `#707070` | `#555555` | 极致省电纯黑 |

> App 内显示名不含“起点”：「起点暗黑（实测复刻）」在界面中显示为「炭灰暗黑」。

---

## 4. Monorepo 仓库结构

```text
/workspace/android-book
├── docs/                                # 设计文档与开发计划
│   ├── 01-product-and-architecture.md   # 本文件：产品、架构、数据模型
│   ├── 02-reader-typography-engine.md   # 起点像素级排版引擎与翻页设计
│   └── 03-sync-and-roadmap.md           # 同步协议、自托管与三阶段路线图
├── android/                             # Kotlin + Compose + Custom Canvas Android 工程
│   ├── app/                             # 应用壳、导航、DI 组装、Application
│   ├── core/
│   │   ├── model/                       # 纯 Kotlin 领域模型（Book, Chapter, Note 等）
│   │   ├── database/                    # Room DB、DAO、Migration
│   │   ├── datastore/                   # Proto/Preferences DataStore（排版与偏好设置）
│   │   ├── designsystem/                # 起点视觉主题、通用 Compose 组件
│   │   └── parser/                      # TXT 智能分章与编码识别、EPUB 解析引擎
│   ├── reader-engine/                   # 核心自定义 Android View + Canvas 排版与翻页引擎
│   ├── feature/
│   │   ├── bookshelf/                   # 书架（宫格/列表、拖拽分组、批量管理）
│   │   ├── library/                     # 书库（本地导入、WebDAV/OPDS、书源）
│   │   ├── reader/                      # 阅读页宿主（Compose 浮层菜单 + Engine View 桥接）
│   │   ├── notes/                       # 划线、想法、书签、Markdown 导出、阅读统计
│   │   └── settings/                    # 设置、主题/字体管理、同步配置、备份恢复
│   └── sync/                            # Phase 2: 离线优先同步引擎与 WorkManager 调度
└── server/                              # Phase 2: Go + SQLite 单二进制自建同步后端
    ├── cmd/server/
    ├── internal/
    ├── Dockerfile
    └── docker-compose.yml
```

---

## 5. Android 端技术栈与架构规范

- **语言与并发**：Kotlin 2.x + Coroutines + StateFlow / SharedFlow。
- **UI 层**：Jetpack Compose（书架、书库、我的、阅读器菜单浮层、笔记与统计页）+ 自定义 Android `View` / `Canvas`（阅读器正文渲染、手势翻页、选词高亮）。
- **架构模式**：分层 MVVM + Clean Architecture（UI → ViewModel → UseCase/Repository → Local Room / Remote DataSource），单向数据流（UDF）。
- **依赖注入**：Hilt。
- **本地存储**：Room（关系数据与全文索引）+ DataStore（用户阅读排版设置）。
- **网络与图片**：OkHttp + Retrofit（Phase 2/3）+ Coil（书籍封面与 EPUB 插图解码缓存）。

---

## 6. 核心数据模型（Room Schema 设计）

### 6.1 跨设备书籍唯一标识（Book Identity）
- `bookKey`（全局同步主键）：
  - 本地 / WebDAV / OPDS 导入书籍：`sha256:<SHA-256(文件字节大小 + 头部 64KB + 尾部 64KB)>`（导入快；只改中间章节的修订版视为同一本书，进度与笔记延续）
  - 书源在线书籍：`source:<normalizedTitle>::<normalizedAuthor>`
- **`charOffset` 定义**：章节内 UTF-16 偏移，基于**原始解码文本**（非清洗/净化后文本）计算。文本清洗与净化替换生成「显示文本 ↔ 原始文本」偏移映射表，引擎渲染用显示文本，存储一律换算回原始偏移，净化规则变更不会让划线和进度错位。
- **权威定位（按来源区分）**：
  - **TXT**：以「文件内全局字符偏移」为权威；`(chapterIndex, charOffset)` 仅作缓存，自定义正则重新分章后由全局偏移重算。
  - **EPUB**：`(spineIndex, charOffset)`。
  - **书源书籍**：`(chapterIndex, charOffset)` + `chapterTitle`；换源后按章节标题模糊匹配，匹配失败时提示用户。
- 以上定位均不依赖屏幕分辨率与字号，换设备或改排版均能精准还原。

### 6.2 核心数据表

**主键规则**：所有参与同步的实体使用 **UUID 字符串主键**（跨表引用同样用 UUID），避免多设备自增 ID 冲突。设备相关字段放入不同步的本地表。

| 表名 | 关键字段 | 说明 |
| :--- | :--- | :--- |
| `books` | `id` (UUID), `bookKey` (UNIQUE), `title`, `author`, `sourceType` (`LOCAL_TXT`/`LOCAL_EPUB`/`WEBDAV`/`OPDS`/`BOOK_SOURCE`), `totalChapters`, `tocRegex`（自定义分章正则，可空）, `readStatus` (`UNREAD`/`READING`/`FINISHED`), `groupId` (UUID), `isPinned`, `pinnedAt`, `lastReadAt`, `addedAt`, `updatedAt`, `isDeleted` | 书架主表（同步），支持软删除 |
| `book_files` | `bookId` (PK), `localFilePath`, `charset`, `coverPath`, `fileSize` | **仅本地，不同步**：设备相关的文件信息 |
| `shelf_groups` | `id` (UUID), `name`, `sortOrder`, `updatedAt`, `isDeleted` | 书架文件夹分组（同步） |
| `chapters` | `id`, `bookId`, `chapterIndex`, `title`, `contentOffset`, `contentLength`, `globalCharStart`, `sourceUrl`, `isCached` | **仅本地**。TXT 存文件字节偏移实现秒开，`globalCharStart` 用于全局偏移换算；EPUB/书源存缓存正文或索引 |
| `reading_progress` | `bookKey` (PK), `chapterIndex`, `charOffset`, `globalCharOffset`（TXT）, `chapterTitle`, `progressPercent`, `deviceId`, `updatedAt` | 当前阅读进度（同步核心表） |
| `bookmarks` | `id` (UUID), `bookKey`, `chapterIndex`, `charOffset`, `globalCharOffset`（TXT）, `chapterTitle`, `excerpt`, `createdAt`, `updatedAt`, `isDeleted` | 书签表（同步） |
| `highlight_notes` | `id` (UUID), `bookKey`, `chapterIndex`, `startOffset`, `endOffset`, `globalStartOffset`/`globalEndOffset`（TXT）, `chapterTitle`, `selectedText`, `noteContent`, `colorHex`, `createdAt`, `updatedAt`, `isDeleted` | 多色划线与本地想法笔记（同步） |
| `reading_sessions` | `id` (UUID), `bookKey`, `dateEpochDay`, `durationSeconds`, `deviceId`, `updatedAt` | 每日阅读时长统计（同步） |
| `replace_rules` | `id` (UUID), `name`, `pattern`, `replacement`, `isRegex`, `scopeBookKey`（空 = 全局）, `enabled`, `sortOrder`, `updatedAt`, `isDeleted` | Phase 2 正文净化替换规则（同步） |
| `remote_libraries` | `id`, `name`, `protocol` (`WEBDAV`/`OPDS`), `baseUrl`, `username`, `encryptedPassword`, `lastSyncAt` | Phase 2 自托管书库配置（**仅本地**）。`encryptedPassword` 用 Android Keystore 中的 AES-GCM 密钥加密 |
| `book_sources` | `id` (UUID), `name`, `url`, `group`, `enabled`, `rawLegadoJson`, `weight`, `subscriptionId`（空 = 用户手动导入）, `updatedAt`, `isDeleted` | Phase 3 Legado 书源存储（同步） |
| `source_subscriptions` | `id` (UUID), `name`, `url`, `lastFetchedAt`, `updatedAt`, `isDeleted` | Phase 3 书源订阅地址（同步服务器或任意 URL） |

**阅读器排版设置**存于 DataStore，作为单条同步记录上传；设置中提供「本机单独设置」开关，开启后该设备不再应用远端排版。

---

## 7. 书架交互详细设计（Phase 1）

1. **双视图模式**：
   - **宫格模式（默认，3 列）**：起点经典封面比例 `3:4`、右上角未读/读完/百分比角标、书名最多 2 行、底部显示阅读进度或章节数；文件夹以 `2×2` 缩略图宫格呈现。
   - **列表模式**：左侧小封面 + 右侧书名、作者、当前读至章节与百分比、最近阅读时间。
2. **文件夹分组**（不做拖拽合并，2026-12-10 决定）：
   - 长按书籍弹出菜单，「移入分组」选择已有分组或新建；批量管理同样支持移入分组。点击文件夹弹出半屏宫格面板管理组内书籍与重命名；组内只剩 1 本时自动解散。
3. **置顶、状态与批量管理**：
   - 置顶书籍固定排在最前并带朱砂红小角标。
   - 阅读状态标签：`未读` / `在读` / `已读完`（支持自动识别末章读完与手动切换）。
   - 批量管理模式：多选移动分组、批量置顶、批量标记读完、批量移出书架（可选是否删除源文件）。
4. **排序与检索**：
   - 支持按「最近阅读」「添加时间」「书名拼音」排序；顶部实时搜索书名/作者。
