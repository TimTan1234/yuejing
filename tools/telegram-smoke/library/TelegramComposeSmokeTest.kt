package com.yuejing.reader.feature.library.telegram

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.yuejing.reader.core.data.telegram.*
import com.yuejing.reader.core.designsystem.theme.YueJingTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h760dp")
@LooperMode(LooperMode.Mode.PAUSED)
class TelegramComposeSmokeTest {
    @get:Rule val compose = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val connection = MutableStateFlow(TelegramConnection(TelegramStep.SETUP))
    private val channel = TelegramChannel(-10, "测试频道")
    private val book = TelegramBook(channel, 123, "《月海》作者：测试.epub", 20000L, 3, "id")
    private val botBook = TelegramBotResult(TelegramBotFile("月海", "明川", "TXT", "234KB", "9万字"), 10, 5, "test", 0)
    private var botSearches = 0
    private var botDownloads = 0
    private val fake = object : TelegramLibrary {
        override val connection = this@TelegramComposeSmokeTest.connection
        override suspend fun open() = Unit
        override suspend fun configure(id: String, hash: String) {
            connection.value = TelegramConnection(TelegramStep.PHONE)
        }
        override suspend fun authenticate(step: TelegramStep, input: String) {
            connection.value = TelegramConnection(TelegramStep.READY)
        }
        override suspend fun addChannel(input: String) {
            connection.value = TelegramConnection(TelegramStep.READY, listOf(channel))
        }
        override suspend fun removeChannel(channelId: Long) = Unit
        override suspend fun logout() {
            connection.value = TelegramConnection(TelegramStep.SETUP)
        }
        override suspend fun postLink(book: TelegramBook) = ""
        override suspend fun search(input: String, previous: TelegramResults?) =
            TelegramResults(input, listOf(book), emptyMap(), emptyMap(), 1)
        override suspend fun searchBot(input: String): List<TelegramBotResult> {
            botSearches++
            return listOf(botBook)
        }
        override suspend fun botDetail(result: TelegramBotResult) =
            TelegramBotDetail(result, result.info.copy(chapters = "80章节"), 6, byteArrayOf(1))
        override suspend fun downloadBot(detail: TelegramBotDetail, progress: (TelegramProgress) -> Unit): TelegramImport {
            botDownloads++
            return TelegramImport("bot-id", false)
        }
        override suspend fun download(book: TelegramBook, progress: (TelegramProgress) -> Unit) =
            TelegramImport("book-id", false)
    }

    @After fun stop() { scope.cancel() }
    @Test fun lightNormal() = verify(false, 1f)
    @Test fun nightLarge() = verify(true, 1.3f)
    @Test fun lightLarge() = verify(false, 1.3f)
    @Test fun nightNormal() = verify(true, 1f)

    private fun verify(night: Boolean, font: Float) {
        val controller = TelegramController(fake, scope)
        var reading = ""
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, font)) {
                YueJingTheme(darkTheme = night) {
                    TelegramPage({}, { reading = it }, controller)
                }
            }
        }
        with(compose) {
            onNodeWithText("连接 Telegram").assertIsDisplayed()
            onNodeWithText("继续").assertIsNotEnabled()
            onAllNodes(hasSetTextAction())[0].performTextInput("123")
            onAllNodes(hasSetTextAction())[1].performTextInput("0".repeat(32))
            onNodeWithText("继续").performScrollTo().assertIsDisplayed().performClick()
            onNodeWithText("手机号（含 + 和国家区号）").assertExists()
            onNode(hasSetTextAction()).performTextInput("+12345678901")
            onNodeWithText("继续").performScrollTo().performClick()
            onNodeWithText("搜书神器").assertIsDisplayed().performClick()
            onNodeWithText("取消").performClick()
            onNode(hasSetTextAction()).performTextInput("月海")
            onNodeWithText("搜索").assertIsNotEnabled()
            assertEquals(0, botSearches)
            onNodeWithText("搜书神器").performClick()
            onNodeWithText("本次启用").assertIsDisplayed().performClick()
            assertEquals(0, botSearches)
            onNodeWithText("搜索").assertIsEnabled().performClick()
            onNodeWithText("月海 · 明川").assertIsDisplayed()
            onNodeWithText("查看详情").assertIsDisplayed().performClick()
            onNodeWithText("80章节", substring = true).assertIsDisplayed()
            assertEquals(0, botDownloads)
            onNodeWithText("下载并入架").assertIsDisplayed().performClick()
            onNodeWithText("开始阅读").assertIsDisplayed().performClick()
            assertEquals("bot-id", reading)
            assertEquals(1, botDownloads)
            onNodeWithText("搜书神器").performClick()
            onNodeWithText("添加频道").assertIsDisplayed().performClick()
            onNodeWithText("管理频道").assertIsDisplayed()
            onNode(hasSetTextAction()).performTextInput("@example")
            onNodeWithText("添加频道").performClick()
            onNodeWithText("频道 · 1").assertIsDisplayed()
            onNode(hasSetTextAction()).performTextReplacement("月海")
            onNodeWithText("搜索").performClick()
            onNodeWithText(book.name.substringBeforeLast('.')).assertIsDisplayed()
            assertEquals(1, botSearches)
            onNodeWithText("加入书架").assertIsDisplayed().performClick()
            onNodeWithText("开始阅读").assertIsDisplayed().performClick()
            assertEquals("book-id", reading)
            onNodeWithText("频道 · 1").performClick()
            onNodeWithText("退出登录").assertIsDisplayed().performClick()
            onNodeWithText("确认").performClick()
            onNodeWithText("连接 Telegram").assertIsDisplayed()
        }
    }
}
