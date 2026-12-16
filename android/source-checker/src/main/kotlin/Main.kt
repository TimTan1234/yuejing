package com.yuejing.checker

import com.yuejing.reader.core.source.SourceEngine
import okhttp3.OkHttpClient
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors

internal fun runChecks(targets: List<Target>, previous: Map<Target, Int?>): List<Result> {
    val workers = Executors.newFixedThreadPool(3)
    val client = OkHttpClient()
    try {
        return targets.groupBy { it.sample.host }.map { (host, group) ->
            workers.submit<List<Result>> {
                val budget = Budget(host)
                group.map { target ->
                    val before = budget.requests
                    val bytes = budget.bytes
                    val result = try {
                        if (budget.paused) Result(target, "跳过", "本站已暂停")
                        else checkBook(target, SourceEngine.withoutScripts(budget.client(client)), previous[target])
                    } catch (_: Exception) {
                        Result(target, "内部", "检测异常")
                    }
                    result.copy(requests = budget.requests - before, bytes = budget.bytes - bytes)
                }
            }
        }.flatMap { it.get() }
    } finally {
        workers.shutdownNow()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
}

fun main(args: Array<String>) {
    require(args.size == 1 || (args.size == 3 && args[1] == "--probe")) {
        "用法 source-checker <私有输出目录> [--probe 完整书名]"
    }
    val dir = Files.createDirectories(Path.of(args.first()))
    val day = LocalDate.now(ZoneId.of("Asia/Shanghai"))
    FileChannel.open(dir.resolve("check.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { file ->
        checkNotNull(file.tryLock()) { "已有检测运行" }.use {
            History(dir).use { db ->
                val title = args.getOrNull(2)
                val targets = inputs().filter { title == null || it.sample.title == title }
                require(targets.isNotEmpty()) { "未配置该作品" }
                val results = runChecks(targets, targets.associateWith(db::baseline))
                if (title != null) {
                    for (r in results) {
                        println("${r.target.sample.host} $title ${r.stage} ${r.reason} 目录=${r.count} 正文位置=${r.positions} ${r.timing}")
                    }
                    return
                }
                db.save(day, results)
                db.publishReport(day, results)
                println("$day 完成 ${results.size} 组，${results.count { it.passed }} 通过，详见 $day.md")
            }
        }
    }
}
