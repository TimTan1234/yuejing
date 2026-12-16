# 阅读器真机帧测试

此工具用于荣耀 AAK-AN00 竖屏、1272 × 2800、560 dpi、默认字体和默认书架布局。使用 JDK 17、Android SDK、Python 3、Git、tar 和一台 Android 12 以上测试机。坐标使用窗口比例，换设备需校准。运行前设置 ANDROID_SERIAL，保持解锁、前台、关闭录屏。不要在测试中使用手机。

## 构建

在仓库根目录运行以下命令。stage.py 从指定提交导出临时副本，只从 local.properties 取 SDK 路径。两个 Kotlin 文件只编入临时副本。测试应用使用独立包名 com.yuejing.reader.perftest，包含模拟触摸和测试书导入入口，只供本地测试，禁止分发。

```sh
work=$(mktemp -d)
python3 tools/reader-benchmark/stage.py HEAD "$work/run"
(cd "$work/run/android" && bash gradlew :app:assembleRelease)
adb install -r --user 0 "$work/run/android/app/build/outputs/apk/release/app-release.apk"
adb shell pm clear --user 0 com.yuejing.reader.perftest
python3 tools/reader-benchmark/run.py seed
python3 tools/reader-benchmark/run.py cold --count 10 > "$work/results.log"
python3 tools/reader-benchmark/run.py suite >> "$work/results.log"
python3 tools/reader-benchmark/report.py "$work/results.log"
```

每个版本都用空白的测试副本开始。seed 生成单章 1700 段 TXT，选择仿真翻页并首次打开。测试后用 `adb shell pm uninstall --user 0 com.yuejing.reader.perftest` 移除该副本。切换版本重复上述步骤。测试中断时不要把部分结果当作完整对照。

## 计量

- launch 为 am start -S -W 的 TotalTime，单位毫秒。冷启动到书架后等待 1.1 秒再模拟点续读。suite 在同一进程内连续进阅读页 30 次，第一次也计入。
- read 记录序号、触摸按下到正文首次绘制的时间、到该帧提交回调执行的时间（纳秒），以及章节、页号和字符偏移。用 Choreographer 在绘制前注册 registerFrameCommitCallback，仅接受首次绘制有效正文的那一帧。回调包含主线程调度延迟，不包含硬件触摸延迟和屏幕扫描，也不能单独证明无闪白。首帧超时会终止测试，旧版按 VSYNC 配对的日志请勿混用。
- frames 记录阶段、刷新率、采集帧数、耗时超过刷新周期的帧数、超过系统 DEADLINE 的帧数、缺失指标数、P95 和最大耗时（纳秒）。menu 为开关各 20 次，middle 为中部拖动 100 页，corner 为上下角交替拖动 100 页。每次翻页都会校验页号。corner 表示手势起点，回退开关关闭卷角后，此组也走直卷。阶段内包含手势、动画、翻页提交和短暂停留期间应用提交的帧。百分位采用最近秩法。
- 只读取测试副本外部专属目录中按进程号写入的计时文件，不记录真实书名、正文、账号或其他应用信息。报告检查样本数、首帧匹配、位置一致性和阶段完成标记。

## 对照验收

两份日志都从第一个 cold 开始，按相同顺序完成，保留各自的 revision 文件。运行 `python3 tools/reader-benchmark/report.py base.log candidate.log`。新版热续读 P95 需 ≤ 500 ms，两组拖动各自的超预算比例需 < 5% 且不高于旧版中部直卷。检查使用未舍入的数值。任一条件未满足或样本不完整时退出码非零。统计工具单测可在本目录运行 `python3 -B -m unittest`。

测试副本可用 `bash gradlew --offline :app:assembleRelease -x lintVitalRelease` 复现本轮离线构建。此命令跳过发布 lint，仅用于性能对照。
