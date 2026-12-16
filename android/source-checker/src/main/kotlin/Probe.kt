package com.yuejing.checker

import com.yuejing.reader.core.source.SourceEngine
import com.yuejing.reader.core.source.TocChapter
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.math.min

data class Result(
    val target: Target,
    val stage: String,
    val reason: String,
    val count: Int = 0,
    val positions: String = "",
    val timing: String = "",
    val independent: Boolean = false,
    val requests: Int = 0,
    val bytes: Long = 0
) {
    val passed get() = stage == "通过"
}

private val shortNotice = Regex("公告|通知|感言|上架|序言|请假|致读者|前言")
private val errorText = Regex("404NotFound|403Forbidden|访问过于频繁|请.{0,3}登录后阅读|请先购买|安全验证|验证码验证|章节不存在|Justamoment\\.\\.\\.", RegexOption.IGNORE_CASE)
private val chapterNumber = Regex("^第(\\d+)章")

private fun validate(chapters: List<TocChapter>, start: Int, previous: Int?) {
    if (chapters.size - start < 3) throw Stop("可抽查条目不足")
    if (previous != null && chapters.size < previous * 0.7) throw Stop("目录减少超过30%")
    val numbers = chapters.drop(start).take(10).mapNotNull {
        chapterNumber.find(it.title)?.groupValues?.get(1)?.toIntOrNull()
    }
    if (numbers.zipWithNext().count { (a,b) -> a > b } >= 2) throw Stop("疑似目录倒序")
}

private fun inspect(
    chapters: List<TocChapter>,
    start: Int,
    positions: MutableList<Int>,
    read: (Int) -> String
) {
    val bodies = mutableSetOf<String>()
    val middle = maxOf(start + 2, chapters.size / 2)
    for (index in (start until min(middle, start + 5)) + (middle until min(chapters.size, middle + 3))) {
        if (index < middle && positions.size >= 2) continue
        if (index >= middle && positions.size < 2) throw Stop("开头正文不足")
        val text = read(index).filterNot { it.isWhitespace() }
        if (errorText.containsMatchIn(text.take(300))) throw Stop("疑似错误页")
        if (text.length < 300 && shortNotice.containsMatchIn(chapters[index].title)) continue
        if (text.length < 300) throw Stop("正文过短待复核")
        if (!bodies.add(text)) throw Stop("章节正文重复")
        positions.add(index + 1)
        if (positions.size == 3) return
    }
    throw Stop("正文抽查不足")
}

private fun classify(e: Exception): String {
    val causes = generateSequence<Throwable>(e) { it.cause }.take(12).toList()
    return causes.filterIsInstance<Stop>().firstOrNull()?.reason ?: when {
        causes.any { it is InterruptedIOException } -> "网络超时"
        causes.any { it is IOException } -> "网络异常"
        else -> "解析异常"
    }
}

fun checkBook(target: Target, engine: SourceEngine, previous: Int?): Result {
    val sample = target.sample
    val rule = target.rule ?: return Result(target, "配置", "规则缺失或重复")
    if (!approved(rule)) return Result(target, "配置", "规则未经批准")
    val s = rule.source
    val independent = !s.ruleBookInfo?.name.isNullOrBlank() && !s.ruleBookInfo?.author.isNullOrBlank()
    val times = mutableListOf<String>()
    val positions = mutableListOf<Int>()
    var count = 0
    var stage = "搜索"
    var start = System.nanoTime()
    fun recordTime() {
        val elapsed = (System.nanoTime() - start) / 1_000_000
        times += "$stage=$elapsed"
        start = System.nanoTime()
    }
    fun next(name: String) {
        recordTime()
        stage = name
    }
    fun finish(status: String, reason: String = ""): Result {
        recordTime()
        return Result(target, status, reason, count, positions.joinToString("/"), times.joinToString(" "), independent)
    }
    try {
        val hit = engine.search(s, sample.title).firstOrNull {
            it.name.trim() == sample.title && it.author.trim() == sample.author
        } ?: throw Stop("未精确命中书名及作者")
        next("详情")
        val detail = engine.bookDetail(s, hit.bookUrl)
        if (detail.name.trim() != sample.title || detail.author.trim() != sample.author) throw Stop("作品身份不符")
        next("目录")
        val chapters = engine.toc(s, detail).filterNot { it.isVolume }
        count = chapters.size
        validate(chapters, sample.first, previous)
        next("正文")
        inspect(chapters, sample.first, positions) { i ->
            engine.content(s, detail, chapters[i], chapters.getOrNull(i + 1)?.url)
        }
        return finish("通过")
    } catch (e: Exception) {
        return finish(stage, classify(e))
    }
}
