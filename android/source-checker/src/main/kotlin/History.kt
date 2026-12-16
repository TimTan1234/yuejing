package com.yuejing.checker

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.sql.Connection
import java.sql.DriverManager
import java.time.LocalDate

class History(private val dir: Path) : AutoCloseable {
    private val db: Connection = DriverManager.getConnection("jdbc:sqlite:${dir.resolve("checks.db")}")
    init {
        db.createStatement().use {
            it.execute("""CREATE TABLE IF NOT EXISTS checks(
                day TEXT, source TEXT, title TEXT, channel TEXT, version TEXT, stage TEXT,
                reason TEXT, chapters INTEGER, positions TEXT, timing TEXT, requests INTEGER, bytes INTEGER,
                PRIMARY KEY(day,source,title))""")
        }
    }

    fun baseline(target: Target): Int? = db.prepareStatement(
        """SELECT chapters FROM checks WHERE source=? AND title=? AND stage='通过'
           ORDER BY day DESC LIMIT 1"""
    ).use {
        it.setString(1, target.sample.id)
        it.setString(2, target.sample.title)
        it.executeQuery().use { rows -> if (rows.next()) rows.getInt(1) else null }
    }

    fun save(day: LocalDate, results: List<Result>) {
        db.autoCommit = false
        try {
            db.prepareStatement("INSERT OR REPLACE INTO checks VALUES (?,?,?,?,?,?,?,?,?,?,?,?)").use { stmt ->
                for (r in results) {
                    val sample = r.target.sample
                    listOf(day.toString(), sample.id, sample.title, sample.channel, r.target.version,
                        r.stage, r.reason, r.count, r.positions, r.timing, r.requests, r.bytes)
                        .forEachIndexed { i, value -> stmt.setObject(i + 1, value) }
                    stmt.addBatch()
                }
                stmt.executeBatch()
            }
            db.commit()
        } catch (e: Exception) {
            db.rollback()
            throw e
        } finally {
            db.autoCommit = true
        }
    }

    private fun consecutiveErrors(day: LocalDate): Set<String> = db.prepareStatement(
        """SELECT c.source FROM checks c JOIN checks p ON c.source=p.source AND c.title=p.title
           AND c.version=p.version AND c.stage=p.stage AND c.reason=p.reason
           WHERE c.day=? AND p.day=? AND c.stage IN ('搜索','详情','目录','正文')
           AND c.reason NOT LIKE 'HTTP %' AND c.reason NOT LIKE '网络%'
           AND c.reason NOT IN ('本站已暂停','疑似错误页')
           GROUP BY c.source,c.stage,c.reason HAVING COUNT(*)>=2"""
    ).use {
        it.setString(1, day.toString())
        it.setString(2, day.minusDays(1).toString())
        it.executeQuery().use { rows -> buildSet { while (rows.next()) add(rows.getString(1)) } }
    }

    fun report(day: LocalDate, results: List<Result>): String = buildString {
        val failed = results.filterNot { it.passed }
        val groups = results.groupBy { it.target.sample.id }
        val repairs = consecutiveErrors(day)
        appendLine("# 阅境书源日报 · $day")
        appendLine()
        appendLine("全部样本通过的书源 ${groups.values.count { group -> group.all { it.passed } }}/${groups.size}，样本通过 ${results.size - failed.size}/${results.size}。")
        results.groupBy { it.target.sample.channel }.forEach { (channel, items) ->
            appendLine("- $channel 样本通过 ${items.count { it.passed }}/${items.size}")
        }
        appendLine()
        appendLine("请求 ${results.sumOf { it.requests }} 次，读取解压后内容 ${results.sumOf { it.bytes } / 1024} KiB。仅观察，未改订阅。")
        if (failed.map { it.target.sample.host }.distinct().size >= 3) appendLine("**多站异常，请先检查网络。**")
        appendLine()
        appendLine("|频道|站点|作品|结果|目录数|正文位置|详情核对|分段耗时（毫秒）|")
        appendLine("|---|---|---|---|---:|---|---|---|")
        results.sortedBy { it.target.sample.channel }.forEach { r ->
            val s = r.target.sample
            val detail = if (r.independent) "有独立规则" else "可能沿用搜索"
            appendLine("|${s.channel}|${s.host}|${s.title}|${r.stage} ${r.reason}|${r.count}|${r.positions}|$detail|${r.timing}|")
        }
        appendLine()
        appendLine("## 复核清单")
        for ((id, group) in groups) {
            val first = group.first().target
            val unverified = first.rule?.source?.bookSourceGroup.orEmpty().split(',')
                .filter { it in listOf("男频", "女频") && group.none { r -> r.target.sample.channel == it } }
            if (unverified.isNotEmpty()) appendLine("- ${first.sample.host} 尚未验证${unverified.joinToString()}。")
            if (group.any { !it.passed }) {
                val action = if (id in repairs) "连续两天多本复现，安排修复" else "待复核，保留原规则"
                appendLine("- ${first.sample.host} ${first.version.take(10)} $action。")
            }
        }
        appendLine()
        appendLine("## 最近七天")
        db.prepareStatement("SELECT day,count(*),sum(stage='通过') FROM checks WHERE day BETWEEN ? AND ? GROUP BY day").use {
            it.setString(1, day.minusDays(6).toString())
            it.setString(2, day.toString())
            it.executeQuery().use { rows ->
                val daily = mutableMapOf<LocalDate, Pair<Int, Int>>()
                while (rows.next()) daily[LocalDate.parse(rows.getString(1))] = rows.getInt(3) to rows.getInt(2)
                appendLine("有记录 ${daily.size}/7 天，共 ${daily.values.sumOf { pair -> pair.second }} 组。")
                for (offset in 6L downTo 0L) {
                    val date = day.minusDays(offset)
                    val totals = daily[date]
                    appendLine(if (totals == null) "- $date 无记录" else "- $date 通过 ${totals.first} / ${totals.second}")
                }
            }
        }
        appendLine()
        appendLine("同日重跑取最后一轮。正文位置按过滤卷名后的目录计数，分页书源按页计算。仅抽查，未验证全书完整性。")
    }

    fun publishReport(day: LocalDate, results: List<Result>) {
        val tmp = dir.resolve("report.tmp")
        Files.writeString(tmp, report(day, results))
        Files.move(tmp, dir.resolve("$day.md"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    override fun close() = db.close()
}
