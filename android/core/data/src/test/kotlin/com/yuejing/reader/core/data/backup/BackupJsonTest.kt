package com.yuejing.reader.core.data.backup

import com.yuejing.reader.core.model.PageTurnMode
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.ReaderColorPreset
import com.yuejing.reader.core.model.ReaderSettings
import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.model.TapAction
import com.yuejing.reader.core.model.TapZoneMode
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BackupJsonTest {
    @Test
    fun oldSettingsFollowSystemAndNewSettingsRestoreKeepAwake() {
        val old = BackupJson.json.decodeFromString<ReaderSettingsDto>("{}").toModel()
        assertEquals(false, old.keepScreenOn)
        val updated = old.copy(keepScreenOn = true, pullBookmark = false)
        val json = BackupJson.json.encodeToString(updated.toDto())
        assertEquals(updated, BackupJson.json.decodeFromString<ReaderSettingsDto>(json).toModel())
    }

    @Test
    fun allSixTableDtosRoundTripThroughJsonAndEntities() {
        val book = bookFixture.copy(
            sourceType = SourceType.LOCAL_EPUB.name,
            readStatus = ReadStatus.FINISHED.name,
            pinnedAt = 99,
            isPinned = true,
            tocRegex = "^第.+章",
            lastReadAt = 101,
        )
        val group = ShelfGroupDto("group", "分组", 5, 120, true, true, 23)
        val progress = ReadingProgressDto(book.bookKey, 3, 11, 1000, "第三章", 72.5f, "device", 321)
        val bookmark = bookmarkFixture.copy(globalCharOffset = 42, isDeleted = true)
        val highlight = highlightFixture.copy(globalStartOffset = 40, globalEndOffset = 45, isDeleted = true)
        val session = ReadingSessionDto("session", book.bookKey, 20800, 330, "device", 44)
        assertRoundTrip(book)
        assertRoundTrip(group)
        assertRoundTrip(progress)
        assertRoundTrip(bookmark)
        assertRoundTrip(highlight)
        assertRoundTrip(session)
        assertEquals(book, book.toEntity().toDto())
        assertEquals(group, group.toEntity().toDto())
        assertEquals(progress, progress.toEntity().toDto())
        assertEquals(bookmark, bookmark.toEntity().toDto())
        assertEquals(highlight, highlight.toEntity().toDto())
        assertEquals(session, session.toEntity().toDto())
    }

    @Test
    fun settingsRoundTripAllFieldsAndEncodeDefaults() {
        val model = ReaderSettings(
            fontSizeSp = 24f, lineHeightMultiplier = 1.7f, paragraphSpacingEm = 1.2f, letterSpacingEm = 0.1f,
            horizontalMarginDp = 26f, firstLineIndent = false, justify = false, punctuationCompression = true,
            fontWeight = 450, fontId = "file:test.ttf", colorPreset = ReaderColorPreset.AMOLED_BLACK,
            pageTurnMode = PageTurnMode.CURL, localOverride = true, volumeKeyTurn = false,
            volumeKeyReversed = true, tapZoneMode = TapZoneMode.CUSTOM,
            customTapGrid = List(8) { TapAction.NEXT } + TapAction.MENU, lastLightPreset = ReaderColorPreset.PARCHMENT,
        )
        val dto = model.toDto()
        assertRoundTrip(dto)
        assertEquals(model, dto.toModel())
        val defaults = BackupJson.json.encodeToString(ReaderSettingsDto())
        val keys = BackupJson.json.parseToJsonElement(defaults).jsonObject.keys
        assertTrue("pageTurnMode" in keys && "customTapGrid" in keys && "horizontalMarginDp" in keys)
    }

    @Test
    fun manifestRoundTripsAndUnknownJsonKeysAreIgnored() {
        val manifest = BackupManifest("yuejing-backup", 1, 1765420000000, "device", "0.1.0", false, true, mapOf("books" to 2))
        assertRoundTrip(manifest)
        val encoded = BackupJson.json.encodeToString(manifest)
        assertEquals(manifest, BackupJson.json.decodeFromString<BackupManifest>(
            encoded.dropLast(1) + ""","future":{"compatible":true}}""",
        ))
    }

    @Test
    fun unknownEnumNamesUseDefaultsWithoutRejectingTheJson() {
        val encoded = BackupJson.json.encodeToString(bookFixture.copy(sourceType = "future-source", readStatus = "future-status"))
        val entity = BackupJson.json.decodeFromString<BookDto>(encoded).toEntity()
        assertEquals(SourceType.LOCAL_TXT, entity.sourceType)
        assertEquals(ReadStatus.UNREAD, entity.readStatus)

        val dto = BackupJson.json.decodeFromString<ReaderSettingsDto>(
            """{"colorPreset":"future","pageTurnMode":"future","tapZoneMode":"future","lastLightPreset":"future","customTapGrid":["future","future","future","future","future","future","future","future","future"]}""",
        )
        assertEquals(ReaderSettings(), dto.toModel())
    }

    private inline fun <reified T> assertRoundTrip(value: T) {
        val json = BackupJson.json
        assertEquals(value, json.decodeFromString<T>(json.encodeToString(value)))
    }
}
