# 阅境书源观察 · 运行手册

第一期和第二期共用一个命令行程序。它只读取编译时打包的两个 JSON 和 `samples.tsv`，不会联网获取候选规则，不发布订阅，不访问手机数据库。系统包括七个站点、十四组书源与作品配对，综合站只对实测频道给出结论。新增样本或修订规则后要重新构建。

## 开发机直接运行

从仓库根目录开始，需要 JDK 17 和现有 Android Gradle 构建环境。依赖已经缓存时可以附加 `--offline`。

```sh
cd android
./gradlew :source-checker:test :core:source:test :source-checker:installDist
umask 077
checker=source-checker/build/install/source-checker/bin/source-checker
"$checker" "$HOME/.local/share/yuejing-checks"
"$checker" "$HOME/.local/share/yuejing-checks" --probe 修罗武神
```

第一条检测一次跑完全部样本，第二条仅打印指定书名在各个已配置来源的复测结果，不改日报和检测记录。两者共用输出目录中的进程锁。检查进程成功返回只表示整轮执行完，单条失败看报告。

## 书城主机部署方式

当前采用独立用户服务，主机无需安装 Java、Docker 或开放新端口。安装用户需有可在退出登录后持续运行的 systemd 用户管理器。先用 `loginctl show-user "$(id -un)" -p Linger` 核对。构建机与目标机需同架构、兼容的 Linux 和 glibc。包内含 jlink 精简的 Java 17、程序和配置，更新时重新打包。

```sh
# 在构建机的仓库根目录执行，JAVA_HOME 指向 JDK 17
tools/book-sources/deploy/user/package.sh
sha256sum android/source-checker/build/checker-linux-*.tar.gz
```

将包通过已有受信任的连接传到目标机，核对 SHA-256，解压到新的私有临时目录。在该目录用普通用户执行 `./install.sh`。脚本将版本放在 `~/.local/share/yuejing-checker/releases/`，切换 `current` 软链接并启用每天北京时间 03:25 的定时器。初次安装可执行一次 `systemctl --user start yuejing-checker.service`，先确认当前没有正在运行的任务。日常命令如下。

```sh
cd "$HOME/.local/share/yuejing-checker"
systemctl --user list-timers yuejing-checker.timer
systemctl --user show yuejing-checker.service -p Result -p ExecMainExitTimestamp
cat "data/$(TZ=Asia/Shanghai date +%F).md"
current/probe.sh 修罗武神
```

定时器处于 active，任务完成后服务处于 inactive 且 Result 为 success 属于正常状态。日志通过 `journalctl --user -u yuejing-checker.service` 查看。定时器启用 Persistent，主机离线期间遗漏的运行恢复时只触发一次，不补造过往记录。

**暂停与回退**　执行 `systemctl --user disable --now yuejing-checker.timer`。等正在执行的检查结束，保留 data 目录。在安装目录查看 `ls -l current releases/`，将 current 原子切换回已核实的历史版本，复测通过后执行 `systemctl --user enable --now yuejing-checker.timer`。首次安装无旧版本时保持暂停。服务器上无须长期保留部署用临时 SSH 身份。

## Docker 备选方式

有 Docker Compose 权限的普通用户可以从仓库根目录运行以下两条命令。选择此方式时不要同时启用上述用户定时器。容器不暴露端口，数据放在 `tools/book-sources/deploy/data/`，不进入版本控制。

```sh
tools/book-sources/deploy/build.sh
tools/book-sources/deploy/run.sh
```

如需定时运行，将 `run.sh` 的绝对路径加入现有调度器，确认主机时区。SQLite JDBC 解压本机库需要可执行的临时文件系统，Compose 仅给容器临时目录该权限。

## 如何看报告

- 输出为私有目录的 `YYYY-MM-DD.md` 和 `checks.db`。使用上海日期，完整运行同日重跑会替换相同来源和书名的当天记录，排查单书请用 `--probe`。错过的日期显示无记录。不要把目录映射到静态文件服务。
- 当日 14 行应覆盖 7 个来源。每条先精确匹配书名作者，再取详情、目录和三个正文位置。有些站点详情沿用搜索字段，日报会提示。基准检查跳过短公告，章节不足、短正文、重复文本、疑似错误页、目录显著减少都只触发复核。倒序检查目前识别以“第 + 阿拉伯数字 + 章”开头的标题。按页站点只验证页面。
- 正文只在内存使用，记录阶段、固定错误类别、规则哈希、目录数、抽测位置、分段耗时、请求数及解压后字节数。同一版本连续两天多本出现相同解析问题才提示修复。网络失败、HTTP 限流和疑似拦截页均不自动删源。多站异常先核对网络。
- 仅使用已在仓库审查的文本规则。运行时禁用脚本，限制同站 HTTPS、公共地址和重定向。全局并发 3，同站串行，每站最多 40 次请求、5 分钟内开始请求，单次超时 25 秒，单响应解压后上限 4 MiB。收到 429 后该站本轮暂停。版本更新前需重新审核规则和目标站点。不要把未受信任的第三方抓取结果写入这两个文件。
- 观察满 7 个自然日，核对实际天数、98 组计划记录、异常原因和手机两种网络上的结果。当前没有自动发布逻辑。后续交付见 `docs/32-book-source-handoff.md`。
