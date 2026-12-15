package com.yuejing.reader.feature.library

import com.yuejing.reader.core.data.SourceDebugEvent
import com.yuejing.reader.core.source.BookDetail
import com.yuejing.reader.core.source.SearchResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceDebugRedactionTest {

    @Test
    fun summaryExcludesRawLogsCookiesTokensAndJsonPasswords() {
        val events = listOf(
            SourceDebugEvent.Log("GET https://secret.example.com/search?token=tok_secret_123"),
            SourceDebugEvent.Log("Cookie: a=1; sid=second_cookie_secret_999; theme=dark"),
            SourceDebugEvent.Log("Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig"),
            SourceDebugEvent.Log("""{"username":"u","password":"json_password_secret_456"}"""),
            SourceDebugEvent.Searched(
                listOf(
                    SearchResult(
                        name = "诡秘之主",
                        author = "爱潜水的乌贼",
                        bookUrl = "https://secret.example.com/book/1?key=url_secret_777",
                        coverUrl = null,
                        intro = null,
                        kind = null,
                        lastChapter = null,
                        wordCount = null,
                    ),
                ),
            ),
            SourceDebugEvent.Detail(
                BookDetail(
                    name = "诡秘之主",
                    author = "爱潜水的乌贼",
                    bookUrl = "https://secret.example.com/book/1",
                    tocUrl = "https://secret.example.com/toc/1",
                    coverUrl = null,
                    intro = null,
                    kind = null,
                    lastChapter = null,
                    wordCount = null,
                ),
            ),
            SourceDebugEvent.Toc(total = 1432, preview = emptyList()),
            SourceDebugEvent.Content(chapterTitle = "第一章", text = "绯红之月照耀着大地。"),
            SourceDebugEvent.Failed(step = "正文", message = "raw exception with secret_err_888"),
        )

        val summary = buildDebugSummaryText(
            sourceName = "测试书源",
            keyword = "诡秘之主",
            isRunning = false,
            elapsedSec = 3L,
            events = events,
        )

        assertTrue(summary.contains("书源：测试书源"))
        assertTrue(summary.contains("耗时：3s"))
        assertTrue(summary.contains("搜索结果：1 条"))
        assertTrue(summary.contains("目录章节：1432 章"))
        assertTrue(summary.contains("失败阶段：正文"))

        // None of the sensitive values from logs, URLs, cookies, JSON, or exceptions may appear
        assertFalse(summary.contains("tok_secret_123"))
        assertFalse(summary.contains("second_cookie_secret_999"))
        assertFalse(summary.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(summary.contains("json_password_secret_456"))
        assertFalse(summary.contains("url_secret_777"))
        assertFalse(summary.contains("secret_err_888"))
        assertFalse(summary.contains("https://secret.example.com"))
    }
}
