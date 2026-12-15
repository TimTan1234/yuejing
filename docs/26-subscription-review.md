# 阅境订阅管理复审

2026-12-14，范围为 [第 25 号修复计划](25-subscription-fix-plan.md) 涉及的订阅页面、提示和导入流程。

## 已通过

- 无有效书源时拒绝写库。部分有效时保留缺失书源和对应校验记录，更新获取时间。完整有效时仅清理该订阅缺失项。自动刷新能跳过失败项。
- 新增订阅和书源在同一事务写入。模拟连续失败、写入异常和再次成功后，未发现孤立或重复订阅。
- 代码检查确认添加失败后弹窗保留输入，地址框下显示中文错误，修改输入会清除提示。成功回调关闭弹窗。

## 建议修复 · 刷新期间删除订阅会恢复已删除书源

**已通过临时测试复现。** 在 MockWebServer 收到刷新请求后暂缓响应，删除订阅并勾选同时删除书源，确认 A 已删除，再返回包含 A 的有效响应。最终订阅仍为已删除，A 却重新可用。用户在订阅列表中已找不到它的管理入口。

- [SourceSubscriptionsPage.kt](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/SourceSubscriptionsPage.kt#L253) 刷新时仍可打开删除菜单。启动自动刷新也可能与手动删除重叠。
- [BookSourceRepository.kt](../android/core/data/src/main/kotlin/com/yuejing/reader/core/data/BookSourceRepository.kt#L292) 在写入前没有重新确认订阅仍有效。第 296 行写回书源并重置删除标记，第 308 行才检查订阅，查不到时仅跳过更新时间。
- 最小修复是在刷新事务开始时调用现有的 subscriptionDao.getById。若查不到就中止本次写入，避免显示成功摘要。若查到就复用该记录更新时间。新增订阅路径保持原样。
- 回归测试覆盖删除时的两种选择。勾选时书源保持删除，未勾选时保留的书源仍与订阅解绑。两种情况下都不能导入迟到响应里的新书源。

## 可选优化 · 旋转屏幕后添加弹窗消失

[SourceSubscriptionsPage.kt](../android/feature/library/src/main/kotlin/com/yuejing/reader/feature/library/SourceSubscriptionsPage.kt#L78) 的弹窗开关使用 remember，内部名称和地址使用 rememberSaveable。Activity 重建会丢失开关，ViewModel 里的错误提示却可能残留。建议将开关改为 rememberSaveable，并验证提交期间旋转后成功能关闭、失败能保留输入。此项仅做静态检查。

## 验证范围

git diff --check 和 Debug 构建通过。强制重跑现有单元测试 208 项，全部通过。额外临时用例 deleteDuringRefresh 在最后的书源删除状态断言失败，未加入项目。测试使用内存 DAO 和模拟网络，未验证真实 SQLite 事务。现有异常响应测试使用 HTTP 500 模拟服务错误，未模拟断网。没有连接 Android 设备，未实测弹窗、旋转和视觉效果。

## 复审修复记录（2026-12-14）

### 修改内容
1. **刷新期间删除订阅防恢复（`BookSourceRepository.kt`）**：在 `importSubscriptionText` 进入数据库事务开头时（`newSubscription == null` 刷新路径），通过 `subscriptionDao.getById(subscriptionId)` 重新确认订阅有效；若订阅已删除则直接抛出 `IllegalArgumentException("订阅不存在")` 中止写入，不恢复已删除书源、不重新绑定已解绑书源、不导入迟到响应的新书源，且不触发成功摘要；若有效则复用查询结果更新 `lastFetchedAt`。同时覆盖手动刷新和 `refreshDueSubscriptions()` 自动刷新，新增订阅与普通/内置导入逻辑保持不变。
2. **添加订阅弹窗旋转状态保存与安全关闭（`BookSourceViewModel.kt`、`LibraryScreen.kt`、`SourceSubscriptionsPage.kt`）**：`showAddDialog` 改为 `rememberSaveable`；在 `BookSourceUiState` 中新增单调递增的 `addSubscriptionSuccessId` 替代易捕获重建前状态的闭包回调，`SourceSubscriptionsPage` 通过 `LaunchedEffect(addSuccessId)` 与 `rememberSaveable` 追踪已消费 ID，确保旋转屏幕后保留弹窗与输入、提交中不重复提交、成功后重建的弹窗也能可靠关闭、失败时保留输入并显示中文错误。
3. **补充并发回归测试（`BookSourceSubscriptionTest.kt`）**：新增 `deleteSubscriptionWithSourcesDuringRefreshDoesNotResurrectOrImportNewSources` 与 `deleteSubscriptionKeepingSourcesDuringRefreshDoesNotRebindOrImportNewSources`，使用 `MockWebServer` `Dispatcher` + `CountDownLatch` 复现请求在途期间删除订阅（同时删书源 / 保留书源）两种场景，验证迟到响应不会恢复书源、不会重新绑定书源、不会导入新书源。

### 测试与构建结果
- `git diff --check`：通过（0 错误）
- `gradle --offline :app:assembleDebug testDebugUnitTest --max-workers=1 --continue`：**BUILD SUCCESSFUL**
- 全量单元测试：**210 项全部通过（0 失败，0 错误，0 跳过）**
- Debug APK：`android/app/build/outputs/apk/debug/app-debug.apk`（29 MB）

### 未验证事项
- 当前环境无连接的 Android 真机或模拟器，未在真机实测添加订阅弹窗提交期间旋转屏幕后的状态保留与自动关闭效果。
- 回归测试基于内存 DAO 与 `MockWebServer`，未在真实 Android SQLite/Room 运行时环境执行事务测试。
