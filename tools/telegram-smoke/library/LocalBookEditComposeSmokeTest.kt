package com.yuejing.reader.feature.library

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import com.yuejing.reader.core.designsystem.theme.YueJingTheme
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.SourceType
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h760dp")
@LooperMode(LooperMode.Mode.PAUSED)
class LocalBookEditComposeSmokeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun light() = verify(false, 1f)
    @Test fun lightLarge() = verify(false, 1.3f)
    @Test fun night() = verify(true, 1f)
    @Test fun nightLarge() = verify(true, 1.3f)

    private fun verify(night: Boolean, font: Float) {
        val book = Book("local", "key", "月海 164章", "", SourceType.LOCAL_TXT, 203, null,
            ReadStatus.READING, null, false, null, 1, 1, 1, false)
        val editor = mutableStateOf<LocalBookEdit?>(null)
        val saves = mutableListOf<Pair<String, String>>()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, font)) {
                YueJingTheme(darkTheme = night) {
                    DetailToolbar(false, false, null, book.title, "TXT", null, {}, { editor.value = LocalBookEdit(book) })
                    editor.value?.let { edit ->
                        LocalBookEditor(edit, { title, author ->
                            saves += title to author
                            editor.value = null
                        }, { editor.value = null })
                    }
                }
            }
        }
        with(compose) {
            onNodeWithContentDescription("编辑书籍信息").assertIsDisplayed().performClick()
            onNodeWithText("保存并匹配").assertIsNotEnabled()
            onNodeWithText("去掉章节数").assertIsDisplayed().performClick()
            onNodeWithText("月海").assertIsDisplayed()
            onNodeWithText("取消").performClick()
            assertTrue(saves.isEmpty())
            onNodeWithContentDescription("编辑书籍信息").performClick()
            onNodeWithText(book.title).assertIsDisplayed()
            onAllNodes(hasSetTextAction())[0].performTextReplacement("  ")
            onNodeWithText("书名不能为空").assertIsDisplayed()
            onNodeWithText("保存并匹配").assertIsNotEnabled()
            onAllNodes(hasSetTextAction())[0].performTextReplacement(" 月海 ")
            onAllNodes(hasSetTextAction())[1].performTextInput(" 明川 ")
            onNodeWithText("保存并匹配").assertIsDisplayed().assertIsEnabled().performClick()
            onNodeWithText("编辑书籍信息").assertDoesNotExist()
            assertEquals(listOf("月海" to "明川"), saves)
            runOnIdle { editor.value = LocalBookEdit(book.copy(sourceType = SourceType.LOCAL_EPUB)) }
            onNodeWithText("去掉章节数").assertDoesNotExist()
            onAllNodes(hasSetTextAction())[1].performTextInput("乙")
            onAllNodes(hasSetTextAction())[1].performImeAction()
            runOnIdle { assertEquals(book.title to "乙", saves.last()) }
        }
    }
}
