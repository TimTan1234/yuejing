package com.yuejing.reader.core.data.telegram

import org.drinkless.tdlib.TdApi

data class TelegramBotFile(
    val title: String,
    val author: String,
    val format: String,
    val size: String,
    val words: String = "",
    val chapters: String = "",
)

// The link parameter stays in the current request. Do not include it in UI keys or toString().
class TelegramBotResult(
    val info: TelegramBotFile,
    internal val chatId: Long,
    internal val messageId: Long,
    internal val parameter: String,
    index: Int,
) {
    val key = "sosd:$messageId:$index"
}

/** Only the book-list and description formats of @sosdbot. Never interpret arbitrary chat links. */
internal object SosdParser {
    private val start = Regex("""https://t\.me/$SOSD_USERNAME\?start=(tsp_[a-zA-Z0-9_-]{1,60})""")
    private val count = Regex("""^共\s*(\d+)\s*本""")
    private val number = Regex("""^(?:[①-⑳]|\d{1,2}[.、)])\s*""")
    private val versions = Regex("""\s*·\s*共\s*\d+\s*个版本\s*$""")
    private val file = Regex("""(?i)(TXT|EPUB)\s*·\s*(\d+(?:\.\d+)?)\s*(KB|MB|B)\b""")
    private val words = Regex("""\d+(?:\.\d+)?[万亿]?字""")
    private val chapters = Regex("""\d+章节?""")
    private val unsafe = Regex("""[\p{Cc}\p{Cf}]""")
    private val downloadButton = Regex("""(?:⬇️?\s*)?下载""")

    private class Link(val offset: Int, val parameter: String)
    private class Group(val title: String, val author: String, val links: List<Link>) {
        val rows = mutableListOf<Pair<TelegramBotFile, List<Link>>>()
    }

    private fun TdApi.Message.buttons() = (replyMarkup as? TdApi.ReplyMarkupInlineKeyboard)
        ?.rows.orEmpty().flatMap { it.asList() }

    // TDLib offsets count UTF-16 units, just like Kotlin String indices. Keep the source intact.
    private fun TdApi.FormattedText.links(): List<Link> = entities.orEmpty().mapNotNull { entity ->
        val offset = entity.offset
        if (offset < 0 || entity.length <= 0 || offset > text.length - entity.length) return@mapNotNull null
        val url = when (val type = entity.type) {
            is TdApi.TextEntityTypeTextUrl -> type.url
            is TdApi.TextEntityTypeUrl -> text.substring(offset, offset + entity.length)
            else -> null
        } ?: return@mapNotNull null
        val parameter = start.matchEntire(url)?.groupValues?.get(1) ?: return@mapNotNull null
        Link(offset, parameter)
    }

    /** Null means an unrelated or still-loading message. An explicit zero is an empty success. */
    fun results(message: TdApi.Message, query: String? = null): List<TelegramBotResult>? {
        val value = (message.content as? TdApi.MessageText)?.text ?: return null
        val text = value.text ?: return null
        val lines = text.split('\n')
        val heading = lines.first().trim()
        if (!heading.startsWith("🔍") && !heading.startsWith("🔎")) return null
        if (query != null && heading.drop(2).removePrefix("\uFE0F").trim() != query) return null
        val total = lines.drop(1).mapNotNull { count.find(it.trim()) }.firstOrNull()
            ?.groupValues?.get(1)?.toIntOrNull() ?: return null
        if (total == 0) return emptyList()

        val links = value.links()
        val buttons = message.buttons()
        val groups = mutableListOf<Group>()
        var group: Group? = null
        var offset = 0
        for (line in lines) {
            val row = line.trim()
            val lineStart = offset
            val here = links.filter { it.offset in lineStart until lineStart + line.length }
            offset += line.length + 1
            val prefix = number.find(row)
            if (prefix != null) {
                val header = row.drop(prefix.value.length)
                val hasAuthor = '·' in header && !versions.containsMatchIn(header)
                val name = if (hasAuthor) header.substringBeforeLast('·') else header
                val title = name.replace(versions, "").trim().title()
                val author = if (hasAuthor) header.substringAfterLast('·').trim().author() else ""
                val titleLinks = here.filter { it.offset < lineStart + line.indexOf(title) + title.length }
                // Some lists link the numbered key below the results instead of the title.
                val keys = buttons.mapNotNull { button ->
                    val url = (button.type as? TdApi.InlineKeyboardButtonTypeUrl)?.url ?: return@mapNotNull null
                    val label = button.text.trim()
                    if (label != prefix.value.trim() && label != title) return@mapNotNull null
                    start.matchEntire(url)?.let { Link(lineStart, it.groupValues[1]) }
                }
                group = if (title.isEmpty()) null else Group(title, author, titleLinks + keys).also(groups::add)
                continue
            }
            val current = group ?: continue
            val info = fileInfo(current.title, current.author, row) ?: continue
            current.rows += info to here
        }

        val found = mutableListOf<TelegramBotResult>()
        for (entry in groups) {
            for ((info, rowLinks) in entry.rows) {
                val candidates = if (rowLinks.isEmpty() && entry.rows.size == 1) entry.links else rowLinks
                val link = candidates.distinctBy { it.parameter }.singleOrNull() ?: continue
                found += TelegramBotResult(info, message.chatId, message.id, link.parameter, link.offset)
            }
        }
        // A link shared between different versions doesn't identify either of them reliably.
        val unique = found.groupBy { it.parameter }.values.mapNotNull { it.distinctBy { row -> row.info }.singleOrNull() }
        return unique.ifEmpty { fail(TelegramProblem.BOT_RESPONSE) }
    }

    fun details(text: String): TelegramBotFile? {
        val lines = text.lines()
        fun field(name: String) = lines.map { it.trim() }
            .singleOrNull { it.startsWith("$name：") || it.startsWith("$name:") }?.drop(name.length + 1)?.trim()
        val title = field("书名")?.title()?.takeIf { it.isNotEmpty() } ?: return null
        val author = field("作者")?.author() ?: return null
        return fileInfo(title, author, field("文件") ?: return null)
    }

    private fun String.title() = removeSurrounding("《", "》").trim()
        .takeIf { it.length <= 150 && !unsafe.containsMatchIn(it) }.orEmpty()

    private fun String.author() = removePrefix("🔎").removePrefix("🔍").trim()

    private fun fileInfo(title: String, author: String, line: String): TelegramBotFile? {
        if (author.length > 100 || unsafe.containsMatchIn(author)) return null
        val match = file.findAll(line).singleOrNull() ?: return null
        val (format, amount, unit) = match.destructured
        return TelegramBotFile(
            title, author, format.uppercase(), amount + unit.uppercase(),
            words.find(line)?.value.orEmpty(), chapters.find(line)?.value.orEmpty(),
        )
    }

    fun download(message: TdApi.Message): ByteArray? {
        val button = message.buttons()
            .singleOrNull { downloadButton.matches(it.text.orEmpty().trim()) } ?: return null
        val callback = button.type as? TdApi.InlineKeyboardButtonTypeCallback ?: return null
        return callback.data?.takeIf { it.size in 1..64 }?.copyOf()
    }
}
