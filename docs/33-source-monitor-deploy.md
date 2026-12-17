# 阅境书源检测部署手册（给执行 Agent）

目标是每天独立抽测 8 站 16 组样本，私有保存 Markdown。当前实现为阶段 A 加文件报告和定时入口。没有 SQLite、自动修复、订阅发布或通知服务。不要改书城、反向代理、手机规则和已有订阅，不开放端口。不要把报告或日志放进公开目录。无需 DaoSearch 或任何站点凭据。

## 1. 确定环境

- 源码为 https://github.com/TimTan1234/yuejing 的 main。记录实际 commit，使用独立干净检出，保留现有工作树。先读本文件、[维护计划](31-book-source-maintenance-plan.md)和[样本说明](../tools/book-sources/README.md)。
- 构建机使用 JDK 17、Android 项目的 SDK 环境及 Gradle Wrapper。NAS 仅需 Linux、Java 17、Bash、flock、GNU coreutils、awk 和可信 CA，允许 DNS 与七站出站 HTTPS。检查 NAS 的 CPU 架构、时区、可写持久卷、可用调度器及任务用户。缺工具时可用已有兼容 Linux 容器，勿直接替换系统工具。
- 下文示例假设专用普通用户可写 /srv/yuejing-monitor。按实际持久卷替换所有路径。程序和规则只读，state 仅任务用户可读写。不要在构建机和 NAS 之间传送整个仓库、配置或密钥。

## 2. 从仓库根目录打包

在 Bash 执行。依赖齐备时可给 gradlew 加 --offline。

```bash
set -eu
rev=$(git rev-parse HEAD)
(cd android && bash gradlew :source-monitor:test :source-monitor:installDist)
out=$(mktemp -d)
mkdir "$out/$rev"
cp -R android/source-monitor/build/install/source-monitor/{bin,lib} "$out/$rev/"
cp tools/book-sources/{run-daily.sh,yuejing-free.json,yuejing-community.json} "$out/$rev/"
(cd "$out" && tar -czf "$rev.tar.gz" "$rev" && sha256sum "$rev.tar.gz" > "$rev.tar.gz.sha256")
echo "$out $rev"
```

通过已有授权通道将压缩包和校验文件传到 NAS 私有暂存目录。核对构建端摘要。没有 NAS 访问权限时停在交付包和命令，不声称已部署。

## 3. 先验证再切换

在 NAS 暂存目录用任务用户执行。将 rev 换成构建输出的完整哈希。相同版本已部署时复用已核实的目录，不覆盖运行中的文件。

```bash
set -eu
umask 077
base=/srv/yuejing-monitor
rev=REPLACE_WITH_FULL_COMMIT
sha256sum -c "$rev.tar.gz.sha256"
mkdir -p "$base/releases" "$base/state"
test ! -e "$base/releases/$rev"
tar -xzf "$rev.tar.gz" -C "$base/releases"
rc=0
bash "$base/releases/$rev/run-daily.sh" "$base/state" || rc=$?
echo "exit=$rc"
case "$rc" in 0|10) cat "$base/state/latest.md" ;; *) exit "$rc" ;; esac
```

核对本次新报告的时间、站点、样本和阶段。脚本从自身目录加载规则，不能只复制 jar。原始检测器退出 1 也可能是程序异常，包装脚本会核对行数、站点分布和结果再更新 latest.md。退出 0 为全通过，10 为完整但需复核，75 为已有任务，其他值为部署或执行失败。失败时查看对应 .partial 和 .stderr，勿把原始异常发到公开渠道。若全站失败，先排查 DNS、CA、出站权限和规则摘要，禁止切换。单本超时不下架，17K 长目录有超时历史。

确认运行正常后记录旧链接并原子切换。保留旧版本。

```bash
readlink "$base/current" || true
ln -s "$base/releases/$rev" "$base/current.$$"
mv -Tf "$base/current.$$" "$base/current"
```

## 4. 每天运行与回滚

在 NAS 任务计划或用户 crontab 二选一。默认主机本地时间 04:20，记录实际时区。先查重，保留其他任务。确保非交互 PATH 能找到 java、bash、flock、timeout，必要时在任务中显式设置 JAVA_HOME 和 PATH。cron 示例为

```cron
20 4 * * * /bin/bash /srv/yuejing-monitor/current/run-daily.sh /srv/yuejing-monitor/state
```

安装后读回任务和下次执行时间。退出 10 应提醒人工复核，无需立即重跑。报告按 UTC 命名，单轮上限 45 分钟。每天检查磁盘和报告，连续 7 天应有 112 组计划样本，手动试跑单列。记录漏跑、失败阶段、手机 Wi-Fi 和移动网络复核结果。未满 7 天不得宣称观察完成。

回滚时先停本任务，等待运行结束，用上述链接切换命令将 rev 改为旧版本，验证后恢复任务。首次部署无旧版本时仅停本任务。保留 state。交付时报告版本、路径、调度、首轮统计、异常、回滚目标和未验证项。
