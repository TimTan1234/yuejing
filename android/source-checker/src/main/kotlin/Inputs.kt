package com.yuejing.checker

import com.yuejing.reader.core.source.BookSourceJson
import com.yuejing.reader.core.source.ParsedSource
import com.yuejing.reader.core.source.hasJs
import com.yuejing.reader.core.source.isSupported
import java.security.MessageDigest

data class Sample(val id: String, val channel: String, val title: String, val author: String, val first: Int, val host: String)
data class Target(val sample: Sample, val rule: ParsedSource?) {
    val version = rule?.let {
        MessageDigest.getInstance("SHA-256").digest(it.rawJson.toByteArray()).toHex()
    } ?: "missing"

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}

private fun resource(name: String) = requireNotNull(Sample::class.java.getResourceAsStream("/$name"))
    .bufferedReader().use { it.readText() }

fun inputs(): List<Target> {
    val rules = listOf("free", "community").flatMap { pack ->
        BookSourceJson.parse(resource("yuejing-$pack.json")).sources
    }.groupBy { it.source.bookSourceUrl }
    val samples = resource("samples.tsv").lineSequence().filter { it.isNotBlank() && !it.startsWith('#') }.map {
        val fields = it.split('\t')
        require(fields.size == 6 && fields.none(String::isBlank))
        val (id, channel, title, author, first) = fields
        val host = fields.last()
        require(id.substringBefore('#') == "https://$host" && first.toInt() > 0)
        Sample(id, channel, title, author, first.toInt() - 1, host)
    }.toList()
    require(samples.isNotEmpty() && samples.distinctBy { it.id to it.title }.size == samples.size)
    require(rules.keys.all { id -> samples.any { it.id == id } }) { "存在未配置样本的书源" }
    return samples.map { Target(it, rules[it.id]?.singleOrNull()) }
}

// Only the built-in URL placeholders are allowed. Never treat the entire {{...}} syntax as inert.
fun approved(rule: ParsedSource): Boolean {
    val source = rule.source
    val url = source.searchUrl ?: return false
    return source.isSupported() && source.enabled && source.header.isNullOrEmpty() &&
        source.loginUrl.isNullOrEmpty() && source.exploreUrl.isNullOrEmpty() &&
        !source.copy(searchUrl = url.replace("{{key}}", "").replace("{{page}}", "")).hasJs() &&
        source.ruleSearch != null && source.ruleToc != null && source.ruleContent != null
}
