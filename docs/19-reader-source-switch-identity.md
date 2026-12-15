# 阅读器换源时保留入架作品的完整作者名

## 目标与复现

延续 17、18 号文档的晋江精确匹配规则，修复从书城入架后在阅读器里无法换源的问题。保留现有普通搜索和起点详情行为。

1. 用两个模拟书源提供同一本《同名书》，作者分别写成「作者小明」和「作者：作者小明」。另提供同名但作者为「小明」的干扰项。
2. 从晋江远端详情精确匹配，选择源 A 入架。此时书架作者是「作者小明」，bookKey 由完整笔名生成。
3. 打开阅读器换源。当前 findSources 调用普通 search，可能把「作者小明」清洗成「小明」再分组，导致正确候选消失或混入错误分组。即便手动提供正确候选，changeSource 还会执行 cleanAuthor(hit.author)，再次截断笔名并拒绝换源。

验收目标是源 B 可以被找到并成功切换，「小明」的同名作品在任何一帧都不能成为「作者小明」的候选，反向也成立。

## 修改范围

- 主要修改 `android/core/data/src/main/kotlin/com/yuejing/reader/core/data/OnlineBookRepository.kt`。重点检查 searchSources、searchExact、groupHits、addToShelf、findSources、changeSource。
- `ReaderViewModel.kt` 使用 findSources 返回的候选直接调用 changeSource。保持调用方式和 UI 不变。
- 扩展 `OnlineExactSearchTest.kt`、`OnlineBookUpdateTest.kt`，按需复用现有假 DAO 和 MockWebServer。
- 不改数据库、同步、服务器、书源校验、评论和普通搜索规则。不新增平台字段，不重算或重写已有 bookKey。

## 推荐实现

### 1. 用已存书架身份约束每一个换源候选

书架记录里的 author 是入架后已处理的值，bookKey 是身份依据。原始书源作者只在进入候选列表时清洗一次。不要根据书名猜测平台，也不要对已存笔名再次剥离「作者」前缀。

复用现有 searchSources 的调度、取消、进度和限流。每次只发起一轮搜索。对作者可信且与已存 key 一致的记录，使用已存书名和作者作为目标，在 groupHits 和 mergeLooseAuthors 前逐条过滤原始命中。

- 书名去除首尾空格后必须一致。候选作者使用 exactAuthor，要求非空且与已存作者一致。保留明确标签兼容，例如「作者：作者小明」应得到「作者小明」。
- 将通过校验的作者原样传入 OnlineSearchHit，确保分组不会给候选替换作者。每次发射结果时仍按已存 bookKey 核对，保留 doneSources、totalSources、failedSources 和 finished。
- 可提取与 searchExact 共用的私有方法，区分尚未清洗的榜单作者与已规范化的书架作者。不要先执行普通搜索再过滤已合并的组，也不要在精确搜索为空时回退到宽松搜索。
- 书架记录没有可用作者时，保留原有兼容入口和 bookKey 限制。对于空作者记录，不得仅因同名就接纳明确署名为其他作者的候选。若旧记录的身份无法可靠还原，保持原记录并返回空候选，避免猜测或自动改写。
- 沿用书籍不存在时的结束状态。不改变普通 search、起点榜单和晋江详情的现有行为。

**取舍**　当前书架没有可靠的晋江来源标识，因此按已存作品身份决定换源规则。作者明确的其他在线书籍也可能少看到作者缺失、截断或仅前缀一致的候选。保留可确认的候选优先于增加数量。

### 2. 执行换源时使用与入架一致的身份判断

findSources 返回的 hit 已完成清洗。changeSource 应与 addToShelf 使用相同的键计算方式，建议复用以下判断。

```kotlin
if (onlineBookKey(hit.name, hit.author) != book.bookKey) {
    throw SourceException("书名或作者不一致")
}
```

不要再次执行 cleanAuthor 或将宽松清洗后的 key 作为第二个可接受值。校验必须在取消缓存任务、请求详情、读取目录和修改数据库之前完成。不要改变现有成功换源的目录替换、缓存清理、封面保留和阅读器刷新逻辑。拒绝换源时不能修改原书源、章节或缓存。

## 回归验收

| 场景 | 预期 |
| --- | --- |
| 晋江精确搜索 → 源 A 入架 → findSources → 选择源 B → changeSource | 完整执行真实仓库调用链。B 可选且切换成功，bookId、bookKey、书名和作者保持不变，原书架记录没有重复 |
| 「作者小明」和「小明」同名作品，错误源更早返回或权重更高 | 双向验证每次发射的候选 sourceId、bookUrl、author 和组 key，不能只检查最终组名 |
| 候选带明确标签「作者：作者小明」 | 只剥离一次标签，换源时保留完整笔名 |
| 目标作者「纪婴」，候选为「作者: 纪婴」、空白、未知、纪婴…、纪婴甲 | 仅明确匹配项可选。没有精确命中时正常结束，不重跑宽松搜索 |
| 将错误作者或错误书名的 hit 直接传入 changeSource | 拒绝，未发起新网络请求，原书源、目录和缓存不变 |
| 普通在线书籍和旧空作者记录 | 正常同作者换源仍可用，空作者仅保留符合旧身份的候选，普通搜索宽松分组测试仍通过 |
| 新源目录为空或加载失败 | 沿用原失败保护，原书仍可阅读 |

优先复用离线测试设施。至少有一条测试从搜索及入架实际走到成功切换，避免只验证字符串转换或手工构造最终状态。无需访问真实书源。

从仓库根目录执行以下命令。

```bash
cd android
./gradlew :core:data:testDebugUnitTest :feature:reader:testDebugUnitTest :app:assembleDebug
```

交付时列出改动文件、兼容策略、测试和构建结果以及未覆盖场景。保留其他 agent 的工作区修改，不提交、推送或部署。
