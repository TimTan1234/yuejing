package com.yuejing.reader.feature.library

/**
 * Cleans book synopses for display without mutating stored data.
 * Strips high-confidence trailing promotional/SEO templates and normalizes abnormal whitespace
 * while preserving normal narrative prose.
 */
internal object IntroTextCleaner {

    private val LONG_ELLIPSIS = Regex("[.…。]{3,}")
    private val HORIZONTAL_SPACES = Regex("[ \\t\\u00A0\\u3000]+")
    private val EXCESS_NEWLINES = Regex("\\n{3,}")
    private val DECORATIVE_ONLY_LINE = Regex("""^[\s\-=*_~#·•…☆★◆◇■□※「」{}【】<>|丨｜—–]{3,}$""")
    private val TRAILING_TEMPLATE_LINE = Regex(
        """^(?:本书由.{0,40}(?:整理|制作|收集)|本站所有小说均来自网络|本作品来自互联网|欢迎广大书友收藏)[。！!，,、；;\s]*$""",
    )

    /**
     * High-confidence QQ群 / 微博 / 微信 推荐 promotional boilerplate, e.g.:
     * "各位书友要是觉得《夜无疆》还不错的话请不要忘记向您QQ群和微博里的朋友推荐哦！"
     */
    private val TRAILING_RECOMMEND_PROMO = Regex(
        """[\s，,；;|/]*(?:各位书友(?:要是|如果|若)?觉得|如果(?:您|各位书友|大家)?觉得)\s*《[^》\n]{1,60}》\s*(?:还)?不错(?:的话)?[，,]?\s*(?:请)?(?:不要忘记|别忘了|记得)向您?(?:的)?(?:QQ群|qq群|微博|微信|朋友圈|书友)[^\n]*$""",
    )

    /**
     * Standalone ultra-high-confidence trailing SEO suffixes that do not appear in narrative prose.
     * Deliberately excludes bare "最新章节", "手机阅读", "在线阅读" to prevent prose false positives.
     */
    private val TRAILING_SINGLE_SEO = Regex(
        """(?:^|(?<=[。！？!?\n])|[\s，,、；;|/]+)(?:《[^》\n]{1,40}》)?(?:最新章节(?:列表|目录|无弹窗|全文阅读)|全文免费阅读|免费全文阅读|无弹窗(?:全文)?阅读|无弹窗|手机免费阅读|在线免费阅读)[。！!，,、；;\s]*$""",
    )

    private val PAIRED_SEO_SUFFIXES = listOf(
        "最新章节列表",
        "最新章节目录",
        "最新章节无弹窗",
        "最新章节全文阅读",
        "最新章节",
        "全文免费阅读",
        "免费全文阅读",
        "全文阅读",
        "免费阅读",
        "无弹窗全文阅读",
        "无弹窗阅读",
        "无弹窗",
        "手机免费阅读",
        "手机阅读",
        "在线免费阅读",
        "在线阅读",
        "笔趣阁",
        "顶点小说",
    )

    private val CLAUSE_SPLIT_DELIMITERS = charArrayOf('，', ',', '、', '；', ';', '|', '/', ' ')
    private val SENTENCE_BOUNDARY_CHARS = charArrayOf('。', '！', '!', '？', '?', '\n', '…')
    private val TRAILING_PUNCT_CHARS = charArrayOf('。', '！', '!', '，', ',', '、', '；', ';', ' ', '\t', '\n')

    /** Narrative pronouns/particles/verbs that disqualify a prefix from being a repeated SEO title. */
    private val NARRATIVE_MARKERS = listOf(
        "他", "她", "它", "我", "你", "追", "找", "打开", "决定", "已经", "正在",
        "继续", "开始", "看到", "读到", "写到", "更新", "了", "的", "把", "被", "又", "就", "却", "并",
    )

    fun clean(intro: String?, bookTitle: String? = null): String {
        if (intro.isNullOrBlank()) return ""

        val normalizedTitle = bookTitle?.trim()?.takeIf { it.isNotEmpty() }
        var text = intro
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { line -> line.replace(HORIZONTAL_SPACES, " ").trim() }
            .filterNot { line -> line.matches(DECORATIVE_ONLY_LINE) || line.matches(TRAILING_TEMPLATE_LINE) }
            .joinToString("\n")
            .replace(EXCESS_NEWLINES, "\n\n")
            .trim()

        var previous: String
        do {
            previous = text
            text = stripTrailingPairedSeo(text, normalizedTitle)
                .replace(TRAILING_RECOMMEND_PROMO, "")
                .replace(TRAILING_SINGLE_SEO, "")
                .trimEnd()
        } while (text != previous)

        return text
            .replace(EXCESS_NEWLINES, "\n\n")
            .replace(LONG_ELLIPSIS, "……")
            .trim()
    }

    /**
     * Strips trailing paired SEO keyword clusters (at least 2 clauses) such as:
     * "夜无疆最新章节，夜无疆全文阅读。" or "《夜无疆》最新章节，夜无疆无弹窗，笔趣阁"
     *
     * Requires high confidence on prefixes:
     * - exact match with [bookTitle] (bare or wrapped in 《...》), OR
     * - wrapped in 《...》, OR
     * - empty prefix (bare SEO keyword), OR
     * - identical non-narrative repeated prefix across >= 2 trailing clauses.
     *
     * Arbitrary narrative prefixes ("他追到了最新章节，又打开手机阅读") are never stripped.
     */
    private fun stripTrailingPairedSeo(text: String, bookTitle: String?): String {
        val trimmed = text.trimEnd { it in TRAILING_PUNCT_CHARS }
        if (trimmed.isEmpty()) return text

        // Only inspect the trailing segment after the last sentence boundary to stay O(tail) and safe.
        val lastBoundaryIdx = trimmed.lastIndexOfAny(SENTENCE_BOUNDARY_CHARS)
        val segmentStart = if (lastBoundaryIdx >= 0) lastBoundaryIdx + 1 else 0
        val tailSegment = trimmed.substring(segmentStart).trim()
        if (tailSegment.isEmpty()) return text

        val clauses = splitClauses(tailSegment)
        if (clauses.size < 2) {
            // Check single-clause exact bookTitle + SEO suffix (e.g. "夜无疆全文阅读")
            if (clauses.size == 1 && bookTitle != null) {
                val parsed = parseSeoClause(clauses[0])
                if (parsed != null && isTitlePrefix(parsed.prefix, bookTitle)) {
                    return text.substring(0, segmentStart).trimEnd()
                }
            }
            return text
        }

        // Walk backward from the last clause to find a contiguous run of SEO clauses.
        val parsedClauses = clauses.map { parseSeoClause(it) }
        var runStart = clauses.size
        while (runStart > 0 && parsedClauses[runStart - 1] != null) {
            runStart--
        }
        val seoRun = parsedClauses.subList(runStart, clauses.size).filterNotNull()
        if (seoRun.size < 2) return text

        if (!isHighConfidenceSeoRun(seoRun, bookTitle)) {
            return text
        }

        // Keep any non-SEO clauses before runStart in this tail segment.
        if (runStart == 0) {
            return text.substring(0, segmentStart).trimEnd()
        }
        val keptTail = clauses.subList(0, runStart).joinToString("，")
        val prefixBeforeSegment = text.substring(0, segmentStart)
        return (prefixBeforeSegment + keptTail).trimEnd()
    }

    private data class SeoClause(
        val raw: String,
        val prefix: String,
        val suffix: String,
    )

    private fun splitClauses(segment: String): List<String> {
        val result = ArrayList<String>(4)
        val current = StringBuilder()
        for (ch in segment) {
            if (ch in CLAUSE_SPLIT_DELIMITERS) {
                val item = current.toString().trim { it in TRAILING_PUNCT_CHARS }
                if (item.isNotEmpty()) result.add(item)
                current.clear()
            } else {
                current.append(ch)
            }
        }
        val last = current.toString().trim { it in TRAILING_PUNCT_CHARS }
        if (last.isNotEmpty()) result.add(last)
        return result
    }

    private fun parseSeoClause(clause: String): SeoClause? {
        for (suffix in PAIRED_SEO_SUFFIXES) {
            if (clause.endsWith(suffix)) {
                val prefix = clause.removeSuffix(suffix).trim()
                if (prefix.length <= 40) {
                    return SeoClause(raw = clause, prefix = prefix, suffix = suffix)
                }
            }
        }
        return null
    }

    private fun isHighConfidenceSeoRun(
        seoRun: List<SeoClause>,
        bookTitle: String?,
    ): Boolean {
        val nonEmptyPrefixes = seoRun.map { it.prefix }.filter { it.isNotEmpty() }

        // 1. All clauses are bare SEO keywords (e.g. "最新章节，全文阅读，无弹窗").
        if (nonEmptyPrefixes.isEmpty()) return true

        // 2. Every non-empty prefix matches the real bookTitle or is wrapped in 《...》.
        if (nonEmptyPrefixes.all { isTitlePrefix(it, bookTitle) || isBracketedTitle(it) }) {
            return true
        }

        // 3. Repeated identical short non-narrative prefix across >= 2 clauses (e.g. "夜无疆最新章节，夜无疆全文阅读").
        val normalizedPrefixes = nonEmptyPrefixes.map { stripTitleBrackets(it) }
        val distinct = normalizedPrefixes.distinct()
        if (distinct.size == 1 && normalizedPrefixes.size >= 2) {
            val candidate = distinct.first()
            if (candidate.length in 1..20 && NARRATIVE_MARKERS.none { candidate.contains(it) }) {
                return true
            }
        }

        return false
    }

    private fun isTitlePrefix(prefix: String, bookTitle: String?): Boolean {
        if (bookTitle.isNullOrBlank()) return false
        return stripTitleBrackets(prefix) == bookTitle
    }

    private fun isBracketedTitle(prefix: String): Boolean =
        prefix.length >= 3 && prefix.startsWith('《') && prefix.endsWith('》') && !prefix.contains('\n')

    private fun stripTitleBrackets(value: String): String =
        if (isBracketedTitle(value)) value.substring(1, value.length - 1).trim() else value.trim()
}

internal fun cleanIntro(intro: String?, bookTitle: String? = null): String =
    IntroTextCleaner.clean(intro, bookTitle)

private val kindSeparator = Regex("""[,，、/|·\s]+""")

/** Book sources pack categories, status, word counts and update times into one field. Keep only the words. */
internal fun sourceKindLabels(kind: String?): List<String> = kind.orEmpty().split(kindSeparator)
    .filter { label -> label.any(Char::isLetter) && label.none(Char::isDigit) }
    .distinct()
