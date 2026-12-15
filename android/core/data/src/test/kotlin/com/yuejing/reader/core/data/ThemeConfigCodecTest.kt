package com.yuejing.reader.core.data

import com.yuejing.reader.core.model.ThemeColorHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeConfigCodecTest {

    @Test
    fun parsesSingleLegadoThemeJson() {
        val raw = """
            {
              "accentColor": "#ffae6b62",
              "backgroundColor": "#ffdbdbd9",
              "bottomBackground": "#ffdbdbd9",
              "isNightTheme": false,
              "primaryColor": "#ffdbdbd9",
              "themeName": "小被子·白猫"
            }
        """.trimIndent()

        val themes = ThemeConfigCodec.parse(raw).getOrThrow()
        assertEquals(1, themes.size)
        val theme = themes.single()
        assertEquals("小被子·白猫", theme.themeName)
        assertFalse(theme.isNightTheme)
        assertEquals("#ffae6b62", theme.accentColor)
        assertEquals("#ffdbdbd9", theme.backgroundColor)
        assertEquals("#ffdbdbd9", theme.bottomBackground)
        assertEquals("#ffdbdbd9", theme.primaryColor)
    }

    @Test
    fun parsesThemeArrayWithUnknownFieldsAndSixDigitHex() {
        val raw = """
            [
              {
                "themeName": "暖纸",
                "primaryColor": "#F5EFE6",
                "accentColor": "#B85C38",
                "backgroundColor": "#FAF6F0",
                "isNightTheme": false,
                "extraField": "ignored"
              },
              {
                "themeName": "墨夜",
                "primaryColor": "#ff1b1e28",
                "accentColor": "#ff7aa2f7",
                "backgroundColor": "#ff13151c",
                "bottomBackground": "#ff1a1d27",
                "isNightTheme": true
              }
            ]
        """.trimIndent()

        val themes = ThemeConfigCodec.parse(raw).getOrThrow()
        assertEquals(2, themes.size)
        assertEquals("#fff5efe6", themes[0].primaryColor)
        assertEquals("#fffaf6f0", themes[0].bottomBackground) // falls back to backgroundColor
        assertTrue(themes[1].isNightTheme)
        assertEquals("#ff7aa2f7", themes[1].accentColor)
    }

    @Test
    fun roundTripsSingleThemeExportAndParse() {
        val raw = """
            { "accentColor": "#ffae6b62", "backgroundColor": "#ffdbdbd9", "bottomBackground": "#ffdbdbd9", "isNightTheme": false, "primaryColor": "#ffdbdbd9", "themeName": "小被子·白猫" }
        """.trimIndent()
        val original = ThemeConfigCodec.parse(raw).getOrThrow().single()
        val exported = ThemeConfigCodec.encodeSingle(original)
        val reparsed = ThemeConfigCodec.parse(exported).getOrThrow().single()
        assertEquals(original, reparsed)
    }

    @Test
    fun rejectsInvalidJsonAndInvalidColors() {
        assertTrue(ThemeConfigCodec.parse("").isFailure)
        assertTrue(ThemeConfigCodec.parse("{not json}").isFailure)
        assertTrue(
            ThemeConfigCodec.parse(
                """{"themeName":"坏颜色","primaryColor":"not-a-color","accentColor":"#ff0000","backgroundColor":"#ffffff","bottomBackground":"#ffffff"}""",
            ).isFailure,
        )
        assertTrue(
            ThemeConfigCodec.parse(
                """{"themeName":"  ","primaryColor":"#ffffff","accentColor":"#ff0000","backgroundColor":"#ffffff","bottomBackground":"#ffffff"}""",
            ).isFailure,
        )
        assertNull(ThemeColorHex.normalize("#12345"))
    }
}
