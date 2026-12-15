# 阅境自用版订阅修复计划

依据 [第 24 号复审记录](24-ui-2.2-fix-review.md)。本轮只解决两个问题：刷新异常误删书源，以及添加失败重试留下多条订阅。以下为待执行计划。

## 1. 刷新失败时保留原书源

入口为 `android/core/data` 下的 `BookSourceRepository.kt`。手动刷新和自动刷新都经过 `refreshSubscription`。当前 `importText` 仅在有效数与无效数同时为零时拒绝导入。接口即使返回 HTTP 200 和错误对象，也可能被解析为零条有效、一条无效，随后清空该订阅的有效书源。

- [x] 下载与解析放在数据库事务外，复用现有解析器。按下表处理订阅数据，保留现有按书源 URL 去重逻辑。
- [x] 将“允许移除缺失项”与“更新刷新时间”分开判断。不要仅把部分有效的导入改成 `prune = false`，否则会跳过现有时间更新。

| 订阅返回内容 | 写入规则 | 用户反馈 |
|---|---|---|
| 下载失败、解析失败、空数组、全部条目无效 | 不写库，不改刷新时间、书源归属、启用状态及校验结果 | 中文失败提示，可重试 |
| 有有效条目也有无效条目 | 只导入有效项，不移除缺失项。沿用已变更书源的校验失效逻辑，保留未涉及项的校验记录。记录本次获取时间 | 沿用导入摘要，显示无效数量，移除数为 0 |
| 至少一条有效且无无效条目 | 沿用正常同步，仅软删除本订阅中此次缺失的项，更新刷新时间 | 显示真实新增、更新、无效和移除数量 |

这里按个人使用偏好把空数组视作异常，确实需要清空时使用已有手动删除入口。保留协程取消传播，单个订阅失败不阻断后续自动刷新。

## 2. 新增订阅成功后才落库

当前 `addSubscription` 在下载前写入随机 ID，每次重试都会多留一条记录。

- [x] 先下载、解析并校验。零条有效时直接失败。部分有效时按上表处理。每次尝试只下载、解析一次。
- [x] 将待新增的订阅与有效书源放在同一个 Room 事务内写入。可给现有导入函数添加可选的新订阅参数，或提取共享的已解析数据写入函数。事务内写入失败应全部回滚。
- [x] 保留 `BookSourceViewModel.addSubscription` 和 `SourceSubscriptionsPage` 已有的提交中防重复、失败保留输入、成功关闭弹窗。失败原因应在弹窗仍打开时可见。必要时只补一条行内提示。

不自动清理历史重复记录，不改变用户主动重复添加相同 URL 的既有行为。不修改数据库结构、内置书源、本地文件、剪贴板或单次 URL 导入语义。不引入新依赖。

## 3. 最小回归清单

只用模拟数据。每个刷新用例都从本订阅含 A、B，另一订阅含 C 的初始状态单独开始。

- [x] 依次模拟断网、无效 JSON、`[]` 和 `{"error":"暂时不可用"}`。A、B、C 和上次成功刷新时间均不变。
- [x] 返回更新后的 A 和一个无效对象。A 更新，B、C 保留，B 的校验结果不丢，无效 1、移除 0。
- [x] 仅返回有效 A。B 从该订阅移除，C 保留，移除 1。确认自动刷新时一个订阅异常不影响另一个。
- [x] 新增连续失败两次再取消，订阅数不变。另测失败两次后成功，仅新增一条且关联正确。若可模拟数据库写入失败，确认没有孤立订阅。
- [x] 优先复用现有单测，覆盖真实导入判断。没有 Room 测试环境时可抽取生产代码使用的判断函数单测，明确记录未验证的事务和界面行为。

在仓库根目录运行：

```bash
git diff --check
cd android
export JAVA_HOME="$HOME/opt/jdk17"
export PATH="$JAVA_HOME/bin:$HOME/opt/gradle-8.9/bin:$PATH"
gradle --offline :app:assembleDebug testDebugUnitTest --max-workers=1 --continue
```

## 执行记录

- **执行日期**：2026-12-14
- **修改文件**：
  - [BookSourceRepository.kt](file:///workspace/android-book/android/core/data/src/main/kotlin/com/yuejing/reader/core/data/BookSourceRepository.kt)：新增 `SubscriptionImportAction` / `decideSubscriptionImport`、`importSubscriptionText` 与 `upsertParsedSourcesInTransaction`，分离“是否移除缺失项”与“是否更新刷新时间”；`addSubscription` 改为先下载、解析、校验，通过后与书源在同一 Room 事务内原子写入。
  - [UserMessage.kt](file:///workspace/android-book/android/core/designsystem/src/main/kotlin/com/yuejing/reader/core/designsystem/component/UserMessage.kt)：白名单加入 `"订阅内容无有效书源"` 中文提示。
  - [BookSourceViewModel.kt](file:///workspace/android-book/android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/BookSourceViewModel.kt)、[LibraryScreen.kt](file:///workspace/android-book/android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/LibraryScreen.kt)、[SourceSubscriptionsPage.kt](file:///workspace/android-book/android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/SourceSubscriptionsPage.kt)：添加订阅弹窗内直接展示失败原因，失败保留输入、成功关闭弹窗。
  - [BookSourceSubscriptionTest.kt](file:///workspace/android-book/android/core/data/src/test/kotlin/com/yuejing/reader/core/data/BookSourceSubscriptionTest.kt)：新增 5 组回归单测，基于 `MockWebServer` 与可回滚内存 DAO 直接驱动 `BookSourceRepository` 生产代码，覆盖断网/错误 JSON/空数组/错误对象、部分有效、完整有效、自动刷新失败隔离、连续失败重试与事务回滚无孤立订阅。
- **验证结果**：
  - `git diff --check`：通过（0 错误）
  - `gradle --offline :app:assembleDebug testDebugUnitTest --max-workers=1 --continue`：**BUILD SUCCESSFUL**，全量单元测试共 **208 项全部通过（0 失败，0 错误，0 跳过）**
  - Debug APK：`android/app/build/outputs/apk/debug/app-debug.apk`（29 MB）
- **未实测项**：当前环境无真实 SQLite/Room 运行时测试环境与 Android 真机设备，Room 真实 SQLite 事务回滚和弹窗行内错误提示的界面展示仍需在手机上实测确认。
