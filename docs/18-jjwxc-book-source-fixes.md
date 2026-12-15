# 晋江书源匹配审查后的三项修复

本轮在 [17 号接入方案](17-jjwxc-book-source-matching.md) 上修复三个边界问题。保留现有详情路由、普通搜索和起点匹配规则，复用当前搜索任务及入架逻辑。只修改相关 Android 代码、文案和测试，无需改动数据库、服务器、书源校验或评论解析。

## 1. P2 加入书架后保留「去晋江阅读」

**触发路径**　从晋江榜单打开远端详情，选源并点击「加入书架」。加载 shelfDetail 后，BookDetailUiState.originalSiteInSourceRow 变为 false，底栏也进入已入架分支，原站入口消失。

**实现建议**　联合检查 BookDetailViewModel.kt、BookDetailScreen.kt、BookDetailSourceSection.kt 和 BookDetailBottomBar.kt。按当前是否仍持有晋江 rankedDetail 决定是否保留入口，再按底栏是否已经提供入口决定位置。不要只在原表达式中删除 shelfDetail 的判空，因为已入架时 matchedGroup 也可能为空。

| 当前详情状态 | 「去晋江阅读」的位置 |
| --- | --- |
| 晋江远端，搜索中或已命中 | 书源行 |
| 晋江远端，搜索结束且未命中，未入架 | 底栏，与重试并列 |
| 晋江远端，已加载 shelfDetail，含入架后返回 | 书源行，即使 matchedGroup 为空 |
| 仅有本地 bookId，或起点详情 | 不新增晋江入口 |

可以沿用以下派生条件，确保书源行的外层可见性与之相容。

```kotlin
val originalSiteInSourceRow: Boolean
    get() = rankedDetail?.book?.platform == DiscoveryPlatform.JJWXC &&
        (shelfDetail != null || matchedGroup != null || !searchFinished)
```

继续使用 ranked.book.resolvedUrl 和现有打开失败提示。已入架的「开始阅读／继续阅读」使用本地 ID。保留本地路由优先策略，无需给纯书架详情反查平台。不要把入口放进评论折叠区。

**验收**　覆盖搜索中、命中、未命中、入架成功、从阅读器返回、已入架但无 matchedGroup 的状态。晋江远端详情应始终只有一个原站入口。纯本地及起点详情不出现晋江入口。

## 2. P2 搜索异常不能误报为没有启用书源

**触发路径**　BookDetailViewModel.startAutoSourceSearch 在首次收到进度前抛错，catch 只将 searchFinished 置为 true。此时 totalSources 仍为初始值 0，BookDetailSourceSection.kt 显示「请先在书源管理中启用书源」。中途异常也可能被误报为没有匹配结果。

**实现建议**

- 在 BookDetailUiState 增加独立的搜索异常标记，例如 searchFailed，默认 false。每次开始或重试时与进度一起重置。
- 仅当前 searchGeneration 的搜索异常可将 searchFailed 和 searchFinished 置为 true。CancellationException 继续抛出，过期任务不得写状态。正常完成、主动结束、入架成功均不标记异常。
- 注意现有 collect 中还调用了 bookDetailRepository.load。加载书架详情失败不能归因于搜源失败。可在上游 Flow 使用 catch 处理搜索错误，另行处理下游加载失败，保留可操作的候选或已有书架 ID。
- 已经收到有效候选时保留候选和手选项。无候选时按下表顺序判定，优先级由上到下。新增文案放入字符串资源，不展示底层异常原文。

| 条件 | 页面行为 |
| --- | --- |
| 搜索未结束 | 显示搜索进度 |
| 搜索异常退出 | 提示「书源搜索失败，请重试」 |
| 正常完成且 totalSources 为 0 | 提示先启用支持的书源 |
| totalSources 大于 0 且全部请求失败 | 提示「所有书源请求均失败，请稍后重试」 |
| 正常完成，部分或全部请求成功但没有匹配 | 提示「未找到匹配的书源」 |

**验收**　覆盖首个结果前抛错、收到部分进度后抛错、正常零源、全部请求失败、正常无匹配、失败后重试成功、取消和旧请求迟到。核对无匹配时重试及原站入口仍可用。只修复状态表达，不改变起点的搜索和分组策略。

## 3. P3 晋江精确匹配保留以「作者」开头的笔名

**触发路径**　OnlineBookRepository.kt 的 AUTHOR_LABEL 允许冒号和空格同时缺失。trustedAuthor 又调用 cleanAuthor，可能把「作者小明」变成「小明」。即使只修复匹配判断，searchSources 构造 OnlineSearchHit 时仍会调用 cleanAuthor，分组和入架用的作者仍可能错误。

**实现建议**

1. 普通搜索和起点继续使用原 cleanAuthor、AUTHOR_LABEL 及宽松合并。为晋江精确路径单独清洗，去除 HTML 和外层空白后，仅当「作者」后紧跟明确的中英文冒号时剥离一次标签，允许冒号前后有空格。无明确分隔符时保留完整笔名。保留对不完整 HTML、未知作者、空值、尾部省略号的拒绝。
2. 目标作者与候选使用相同的精确规则。避免再调用会剥离裸前缀的 cleanAuthor。对「作者：作者小明」只剥离第一层标签。
3. 在 groupHits 前过滤并传递同一个清洗结果。可将现有 accept 回调改为返回 String? 的候选作者解析函数，null 表示丢弃候选，普通搜索返回 cleanAuthor 结果并保留空字符串的旧语义。精确模式只返回与目标相同的非空候选作者。不要用目标作者替换未知作者。
4. 检查 OnlineSearchHit.author、OnlineSearchGroup.author、onlineBookKey 和 addToShelf 使用一致的作者值。保持既有 key 算法，不改历史数据。

**验收**　以下用例均假设书名相同。

| 目标作者 | 书源原始作者 | 预期 |
| --- | --- | --- |
| 作者小明 | 作者小明 | 命中，作者完整保留 |
| 作者小明 | 作者：作者小明 | 命中，作者为「作者小明」 |
| 作者小明 | 小明 | 拒绝 |
| 小明 | 作者小明 | 拒绝 |
| 纪婴 | 作者: 纪婴 | 命中 |
| 纪婴 | 空白、未知作者、纪婴…、纪婴...、纪婴甲 | 全部拒绝 |

用模拟书源验证每次中间结果及最终候选。断言「作者小明」与「小明」的 bookKey 不同，错误候选不能出现在可选列表，也不能复用另一位作者的书架记录。保留普通搜索原有宽松合并测试。

## 交付检查

优先扩展 OnlineExactSearchTest.kt 和 JjwxcDetailSearchStateTest.kt。状态逻辑可抽取为小型纯函数，测试应调用实际生产逻辑，避免在测试中复制判定。使用离线样本或本机模拟 HTTP 服务，不依赖真实书源覆盖率。

从仓库根目录执行以下命令。

```bash
cd android
./gradlew :core:data:testDebugUnitTest :feature:library:testDebugUnitTest :app:assembleDebug
```

交付时逐项说明修改位置和测试结果，标明未完成验证的场景。保留其他 agent 的工作区修改，不提交、推送或部署。
