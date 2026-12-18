# 36 · 阅境 Telegram 找书实施计划

2026-12-17 开始。频道版已完成开发与本地验证。2026-12-18 增补机器人找书，进度见文末。真机、真实账号及真实下载未验收。每完成一项就更新复选框，代码、自动化验证和真机验收分别记录。未勾选表示尚未完成或没有足够证据。

## 频道版目标与使用流程

在「精选 → 书库 → Telegram 找书」连接本机账号，添加公开频道或已加入的私密频道，输入书名搜索。结果显示文件名、格式、大小、频道。点选一份自己有权保存的文件后，阅境自动下载并导入。重复文件复用书架记录。用户可以直接开始阅读，也可以退出 Telegram 并保留已导入的书。

- 使用 TDLib 的用户授权和文件接口，手机直连 Telegram。网页预览没有可靠文件直链，搜索机器人也无法代表当前账号读取任意频道。
- 默认不连接、不加入频道、不发送消息、不监听新帖、不搜索个人聊天、不预置任何私人链接。只在用户明确搜索时提交关键词，普通在线书源搜索保持独立。
- 仅支持已有账号和可保存的 TXT、EPUB。首版一次下载一本，离开页面取消未完成下载。禁止绕开付费、私密访问和禁止保存限制。无需额外存储、联系人、短信权限。
- 不搭建代理服务器，不更改 Room、bookKey、同步和备份格式。正常入架后沿用已有封面与资料补全、阅读进度和笔记逻辑。
- 私人开发测试在设备上配置应用参数。公开分发需使用开发者为本应用申请的 API ID，不能要求普通读者申请自己的开发者账号。禁止将参数、手机号、验证码、密码、邀请链接、会话或截图写入仓库和日志。

## 任务清单

### A · 核实与构建

- [x] A1 检查已有改动、书库导航、导入入口、凭据工具、备份边界。确认 BookImportRepository.importLocalFile 会移动或删除传入文件，必须传独立临时副本。
- [x] A2 核对 Telegram 官方授权、搜索、文件权限及频道规则。核验 Maven Central 社区预编译包 core 0.1.6 的 SHA-256、四种 ABI 和 Java API。
- [x] A3 固定 TDLib 依赖和版本，确认与现有 JDK、AGP、minSdk 兼容，未配置账号也可构建。记录体积和许可证。

### B · 本机连接与隐私

- [x] B1 在 core/data 封装可替换的 TDLib 请求、更新与错误映射，按需初始化，处理超时、取消、限流和关闭。
- [x] B2 用 Android Keystore 保护本机应用参数及随机数据库密钥。TDLib 数据、频道配置和缓存放在私有且不备份的目录，关闭敏感日志。
- [x] B3 处理已有账号的手机号、验证码、两步验证密码、邮箱验证、会话恢复、异常状态、重试及退出。退出后清除连接数据，不影响书架。
- [x] B4 自动化验证授权分支、失败脱敏、关闭与重试。

### C · 频道与搜索

- [x] C1 解析 @用户名、公开频道链接和邀请链接。仅接受频道，校验邀请对应的是已加入频道。保存 ID、名称和是否要求成员身份，支持去重、移除，不留邀请令牌。
- [x] C2 用户提交后按已配置频道搜索文档，限制请求并发和分页，处理单频道失败、所有失败、空结果、过期响应及限流。
- [x] C3 过滤非书籍、异常文件名和超限文件，按文件标识去重，保留不同版本及同名不同文件，优先书名匹配。
- [x] C4 自动化验证链接、权限、结果筛选、聚合、翻页、失败与取消。

### D · 下载与入架

- [x] D1 下载前核验原消息、文件身份和 canBeSaved，处理缓存、进度、超时、取消、权限变化和下载失败。
- [x] D2 校验路径、实际字节数和内容，限制 EPUB 解压规模。复制到私有临时文件，经现有导入器入架并回传书籍 ID。清理临时副本和下载缓存。
- [x] D3 自动化验证受限消息、文件被替换、重复、损坏、越界、取消与清理。

### E · 界面

- [x] E1 书库增加独立入口。连接页说明 Telegram API 的使用、授权和本机存储，输入凭据不写入保存状态。提供退出确认。
- [x] E2 频道管理、搜索、结果、空态及错误恢复沿用阅境主题。支持加载更多、取消、失败重试、已入架和开始阅读。逐级返回。
- [x] E3 核实频道访问和官方赞助消息义务。阅境只做文档搜索，不提供聊天流。打开频道或原帖交给 Telegram，发布前单独核查条款。
- [x] E4 验证界面状态流转、连续操作和取消后的旧结果隔离。

### F · 构建与验收

- [x] F1 在 android/ 用 JDK 17 跑 testDebugUnitTest :core:parser:test :app:assembleDebug，核对 APK、测试统计、差异和敏感信息。
- [x] F1a 用独立的 Robolectric 脚本验证真实 Room 写入、去重、首章读取和清理后的本地副本。
- [x] F1b 本地模拟连接状态，验证日夜主题与不同字号下的登录、搜索和阅读入口。
- [x] F1c 保留可选的本地 Room、Compose 测试脚本，复跑确认不改变默认构建依赖。
- [x] F1d 在独立构建目录生成带不同应用名和包名的本地预览 APK，校验签名和包名，不安装。
- [ ] F2 独立包验收未配置、登录表单、返回、日夜主题和大字体。先核对包名，构建失败不安装，不操作原应用。
- [ ] F3 由持有人在设备上配置本应用参数并登录。实测会话恢复、公开与已加入私密频道、拒绝未加入频道、跨频道搜索和限流提示。
- [ ] F4 使用有权保存的测试文件验证 TXT、EPUB 下载、取消、重试、重复、阅读、退出登录后可读和临时文件清理。受限文件必须不可入架。
- [x] F5 记录结果、操作路径、限制和未验收项。公开发布前另行核查分发配置及平台要求。

## 验收与回退

| 场景 | 通过条件 |
| --- | --- |
| 未启用或无法访问 Telegram | 原有本地、WebDAV、OPDS 和在线书源照常工作 |
| 同名、多格式、不同版本 | 展示来源和大小，用户选择后才下载，不按书名覆盖 |
| 搜索仅命中机器人、外链或其他附件 | 不执行链接或命令，不伪造结果 |
| 文件损坏、空间不足、权限撤销 | 不入架，提供可理解的提示，可重试或返回 |
| 切换账号、重启与退出 | 不串频道和结果，退出清理本机连接数据，书架和笔记保留 |
| 回退 | 退出后可移除独立入口及 TDLib 依赖，导入的书继续使用现有本地文件格式 |

## 依据

- [应用参数申请](https://core.telegram.org/api/obtaining_api_id) · [API 条款](https://core.telegram.org/api/terms) · [赞助消息](https://core.telegram.org/api/sponsored-messages)
- [TDLib Android 构建](https://github.com/tdlib/td/tree/master/example/android) · [社区预编译包](https://central.sonatype.com/artifact/io.github.tdlib-android/core/0.1.6)
- [频道内搜索](https://core.telegram.org/tdlib/docs/classtd_1_1td__api_1_1search_chat_messages.html) · [消息权限](https://core.telegram.org/tdlib/docs/classtd_1_1td__api_1_1message_properties.html) · [下载](https://core.telegram.org/tdlib/docs/classtd_1_1td__api_1_1download_file.html)

## 实施记录

- A1–A2 已完成。当前 minSdk 26、compileSdk 35、Kotlin 2.0.21。预编译 AAR 的 SHA-256 为 `07457bd11b30a084af6ebda954a5d1dfb954dad8f24e9b3cf23e9a31ab57333a`。仓库已有未提交的界面与项目记录改动，保留原状。
- F2–F4 本轮按用户要求只做本地测试，不连接或操作手机。实际账号和设备行为保持未验收。
- A3 已通过 :app:assembleDebug。未压缩的四 ABI 调试包从 30,891,560 增至 116,190,637 字节。TDLib 采用 Boost 1.0，OpenSSL 采用 Apache 2.0，许可证随包放在 assets/licenses/tdlib.txt。
- B1–B4 已实现。TelegramSessionTest 8 项通过，使用替代传输层和临时目录。真实 JNI、Android Keystore、登录和远程退出未验收。
- C1–C4 已实现。TelegramSearchTest 10 项通过。最多 8 个频道，并发 2 个，每个频道每页 20 条，最多 5 页。单文件上限 64 MiB。真实可见性、搜索命中率和频道限流未验收。
- D1–D3 已实现。TelegramDownloadTest 最终 12 项通过。合成 TXT 和 EPUB 走实际解析器，单个 ZIP 条目限 16 MiB，总解压限 256 MiB。模拟了下载响应、入架回调及重复返回值，未在设备上验证 TDLib 和 Room 联动。
- E1–E2 入口与页面编译通过，:app:assembleDebug 成功。首次启用原生库压缩后通用包约 72 MB，包含四种 ABI。输入只在当前页面持有，敏感页面临时设置 FLAG_SECURE。原帖链接由 TDLib 生成，限定 HTTPS 和 t.me 消息路径。
- E3–E4 已核对 API 条款第 2.1、2.2、3.3 条和频道打开规则。当前仅搜索文档，不调用 openChat，不展示频道流，原帖交给外部客户端。不能据此认定已获分发许可。公开上线前需确认这一形态的赞助消息与客户端义务。TelegramControllerTest 7 项通过，覆盖快速重复操作、延迟回调、退出清理、重试和复用已有书籍 ID。
- F1a 临时 Robolectric 4.14.1 / API 33 测试通过。模拟 TDLib，使用实际 Room 内存数据库、BookImportRepository 和解析器，两种格式分别入架两次，复用相同 ID，首章可读，删除连接目录后两份书架文件仍在。测试环境只在指定脚本时加载，不增加默认构建依赖。
- F1b 本地 Robolectric / Compose 测试 4 项通过。360 × 760 dp，浅色、深色各跑 1.0 与 1.3 倍字号。使用模拟 Telegram 服务，逐步输入开发参数、手机号、频道及书名，检查添加、打开对应 ID、退出和返回配置页。未验证真实验证码和设备渲染。
- F1c 可选脚本已复跑，5 项通过。仅使用 -I ../tools/telegram-smoke/test.gradle 时，相关模块才有额外的测试源和 testImplementation 依赖。

- F1 通过。JDK 17 常规回归共 374 项，其中 Android 354 项含 Telegram 37 项，parser 20 项。独立集成测试另有 5 项，合计 379 项通过，失败、跳过均为 0。下载测试已增至 12 项，新增写入过程中取消的回归。APK 经 aapt2 和 apksigner 核对，四种 ABI 的原生文件与已校验 AAR 一致。未新增存储、联系人或短信权限。
- F1d 独立预览包已用 aapt2 核对应用名、包名和四种 ABI，用 apksigner 验证签名。仅生成本地文件。

## 频道版使用与复测

1. 在书库打开「Telegram 找书」。开发测试时由应用持有人在 [Telegram 开发者页面](https://my.telegram.org/apps) 申请本应用的 API ID 与 API Hash，在手机表单本机输入。不能用 BotFather 的令牌代替，也不能复用其他应用的会话。账号需要能直接连接 Telegram。
2. 使用带国家区号的手机号，按 Telegram 返回的步骤完成验证。若遇到注册、购买或其他不支持的验证步骤，回到官方客户端处理。配置错误可用「重新配置」清除本机连接。
3. 未添加频道时点「添加频道」，已有频道时点右上角的频道数量。填写公开频道用户名或链接，或者粘贴已加入频道的邀请链接。阅境不代替用户加入，移除只改本机清单。通过邀请链接添加的频道在搜索、下载、入架前都会重新查验成员状态。
4. 输入书名，点「搜索」。按文件名和来源选定版本后点「加入书架」。未完成传输可取消，已进入安装阶段会等文件和 Room 写入结束。入架或复用后点「开始阅读」。用户主动点「查看原帖」才将消息链接交给系统。
5. 有频道时从「管理频道」退出登录，没有频道时用找书页右上角的「退出登录」。正常退出需要网络。TDLib 关闭后再清理本机连接目录。书架文件按阅境原有策略处理。
6. 频道搜索只返回文档附件。仅发布站外链接、搜索机器人按钮、压缩包的频道不会返回可导入的书。没有内置频道名单，也没有后台监控或批量抓取。单独启用机器人见 G1–G8。

### 本地命令

从 android/ 执行，使用 JDK 17。常规回归不要求账号或应用参数。

```bash
bash gradlew testDebugUnitTest :core:parser:test :app:assembleDebug
```

可选集成测试通过独立 Gradle 初始化脚本加载。首次运行需下载 Robolectric 的 Android 运行环境，测试数据全为合成，默认 APK 不包含这些测试依赖。

```bash
bash gradlew --no-parallel -I ../tools/telegram-smoke/test.gradle \
  :core:data:testDebugUnitTest --tests '*TelegramRoomSmokeTest' \
  :feature:library:testDebugUnitTest --tests '*TelegramComposeSmokeTest'
```

## 频道版交付

| 本机产物 | 路径 | 包名 |
| --- | --- | --- |
| 阅境 · 频道测试 | `android/app/build/telegram-review/outputs/apk/debug/app-debug.apk` | `com.yuejing.reader.telegramreview` |
| 常规调试构建 | `android/app/build/outputs/apk/debug/app-debug.apk` | `com.yuejing.reader` |

独立预览包 71,890,073 字节，SHA-256 为 `f0b44a099c046bb0f2cbfc77b268e806549d3f727933b736511097bd0a4bd415`。预览包通过临时 Gradle 初始化脚本覆盖构建目录、应用名和 applicationIdSuffix，常规构建保持原包名。两者均未安装。

常规回归 374 项和独立集成测试 5 项全部通过。待验收项为 F2、F3、F4。本机模拟不覆盖实际设备加载 JNI、Keystore 持久化、Telegram 网络连通性、验证码渠道、权限动态变化和真实文件传输。TDLib 下载缓存通过其接口尽力清理，进程异常结束或接口失败时可能保留至退出。未把频道或账号信息加到书架备份。

公开分发前需确认开发者应用参数的提供方式、第三方原生库来源与许可、Telegram 客户端和赞助消息义务。当前构建适用于开发测试。

## 2026-12-18 · 搜书神器

同一页搜索频道和第三方机器人 @sosdbot。频道仍可单独使用，不需要重登、搭建服务器或配置机器人令牌。机器人默认关闭，只对本次页面启用。启用时告知用户书名、详情请求和下载操作会通过自己的 Telegram 账号发给第三方，消息可留在 Telegram 对话中。未添加频道也能单独使用机器人。

- [x] G1 核对现有源码、预编译 TDLib 接口和消息样式。频道入口原先在没有频道时强制显示管理页，文档过滤器只允许频道帖。示例详情和附件均引用搜索结果，不能假定只回复上一条指令。截图不能确定按钮实际类型。
- [x] G2 解析分组、不同版本、书名、作者、文件信息与消息内的详情链接。只识别本机器人指定格式。用合成消息验证 UTF-16 位置、无结果、歧义、异常链接和广告。
- [x] G3 核实私聊及机器人身份，限定接收本次请求的消息。用户搜索时发送书名，点详情时发送指定启动参数。处理临时消息 ID、乱序、编辑、超时、限流和取消。
- [x] G4 用户确认入架后才触发核验过的下载回调。校验附件与所选版本、发送者及可保存权限，复用现有 TXT、EPUB 校验、下载、入架、去重和清理。
- [x] G5 在同一搜索页选择来源、查看版本和详情、取消或重试。频道翻页不重复发消息，一个来源失败时另一个仍可使用。退出页面或退出登录后清理授权和临时结果。
- [x] G6 用模拟传输、Room 与 Compose 测试从搜索到阅读，覆盖误触、拒绝授权、串书、日夜主题及 1.0、1.3 倍字号。
- [x] G7 JDK 17 常规回归，独立预览包名与签名校验，记录结果、隐私边界和未验收项。
- [ ] G8 由账号持有人在独立包中实测机器人搜索、链接位置、按钮类型、新消息或编辑回复、合法测试文件下载、重复入架和阅读。真机未获授权前只做本地验证。

不预置个人链接，不自动加群、订阅、付款、点击推广或打开站外页面，不操作其他私聊。即使用户取消等待，已经发到 Telegram 的消息也可能保留。机器人更改格式或要求人工操作时停止，不能据截图宣称实测通过。

接口依据见 [机器人深链接](https://core.telegram.org/bots/features#deep-linking)、[文本实体](https://core.telegram.org/tdlib/docs/classtd_1_1td__api_1_1text_entity.html)、[发送成功通知](https://core.telegram.org/tdlib/docs/classtd_1_1td__api_1_1update_message_send_succeeded.html)、[详情启动](https://core.telegram.org/tdlib/docs/classtd_1_1td__api_1_1send_bot_start_message.html)、[键盘回调](https://core.telegram.org/tdlib/docs/classtd_1_1td__api_1_1get_callback_query_answer.html) 和 [Telegram API 条款](https://core.telegram.org/api/terms)。

### 机器人版使用与复测

1. 在「精选 → 书库 → Telegram 找书」登录原有会话，选择「搜书神器」，阅读提示后点「本次启用」。取消或只用频道时不会向机器人发消息。没有频道也可直接启用。
2. 可同时选中「我的频道」和「搜书神器」，也可取消一个。输入书名并点「搜索」。两边分别显示结果，点选已经返回的书会停止等待另一边。「加载更多」仅翻阅频道结果。当前机器人适配首屏返回的那一页，不自动翻页或遍历版本。
3. 对照作者、格式和大小选择版本。点「查看详情」后，阅境会重新核对原消息和链接并请求详情。书名、作者、格式或大小不符时停止。点「下载并入架」才请求文件，成功后可「开始阅读」。
4. 机器人必须返回能对应到该书的详情链接和唯一的普通下载回调。若出现验证、广告、订阅、外链、不同的机器人或未知排版，请自行在 Telegram 查看。不要把私人链接、验证码或登录参数填进书名框。

独立包从 `android/` 用 JDK 17 构建。脚本只在本次命令生效，应用名沿用「阅境 · 频道测试」。使用独立的项目缓存，避免切换构建时 Gradle 将另一份 APK 当作过期输出删除。构建失败时不要使用目录中的旧 APK。把 JDK 和 SDK Build Tools 加入 PATH 后，用 `aapt2` 和 `apksigner` 检查新产物，确认包名为 `com.yuejing.reader.telegramreview`。

```bash
bash gradlew --project-cache-dir .gradle/telegram-review -I ../tools/telegram-smoke/preview.gradle :app:assembleDebug &&
  apk=app/build/telegram-review/outputs/apk/debug/app-debug.apk &&
  test "$(aapt2 dump packagename "$apk")" = com.yuejing.reader.telegramreview &&
  apksigner verify --verbose "$apk"
```

### 机器人版实施记录

- G1–G3 使用现有 TDLib 会话，核对私聊类型、用户名、机器人身份和收费标记。只在单次操作期间接收该对话的更新，不遍历历史记录。以发送成功后的消息 ID、回复关系和书名筛选消息，同时支持先到的回复及已观察消息的编辑。只从本机器人返回的结果中解析指向它自身的书籍链接。测试使用合成数据。
- G4 对下载按钮的标签、类型、数量和回调内容做二次检查。附件须回复本次搜索、详情指令或详情消息，也可以直接替换原详情。核对描述、文件名、类型和取整前后的大小。按钮确认超时但已收到匹配文件时不重复点击。复用原有 64 MiB 限制、下载前及入架前的权限校验、临时副本和导入器。未改依赖、系统权限、数据库和备份格式。
- G5–G6 页面只保留当前使用的机器人结果，离开后清除。模拟 TDLib 返回 TXT，经实际 Room 和解析器重复入架后只有一条记录，清理 Telegram 目录后首章仍可读。Compose 覆盖拒绝启用、无频道搜书、详情确认、打开阅读、频道搜索及退出登录。
- G7 常规回归通过 408 项（Android 388 项，含 Telegram 71 项，另有解析器 20 项）。其中新增 34 项，覆盖消息解析 9 项、机器人会话 10 项、下载 8 项及页面控制器 7 项。独立集成测试另通过 Room 2 项与 Compose 4 项，合计 414 项，失败和跳过均为 0。
- 常规调试包与独立预览包均构建成功，交替构建后两份产物均保留。预览包 `android/app/build/telegram-review/outputs/apk/debug/app-debug.apk` 为 71,969,477 字节，SHA-256 为 `7ec1c2da72a6e4d07d2523f0ebd753eeb23f51e307d4f85e10a3ff0906194a47`。已核对独立包名、v2 签名、四种 ABI 和应用名。
- 额外检查中，`:core:data:lintDebug` 通过，有 2 条原有警告。`:feature:library:lintDebug` 未通过，原有的 `CatalogScreen.kt:127` 中 `remember` 返回 `Unit`，另有 3 条原有警告。未更改相关目录逻辑。
- G8 未验收。本轮没有连接手机、安装 APK、使用真实账号发消息或请求文件。真实消息格式、按钮和附件的回复关系可能与模拟数据不同，机器人首屏以外的内容未适配。
