package moe.antimony.hoshi.features.reader

import kotlinx.serialization.json.Json
import moe.antimony.hoshi.epub.EpubTextLanguage
import org.junit.Assert.*
import org.junit.Test

class BookFuriganaLanguageTest {
    @Test fun explicitBookChoiceWinsInBothModes() {
        for (mode in ReaderViewMode.entries) for (language in EpubTextLanguage.entries) {
            for (enabled in listOf(true, false)) for (choice in listOf(null, true, false)) {
                val global = ReaderSettings(viewMode = mode, autoFuriganaEnabled = enabled)
                val style = BookAppearanceOverride(autoFuriganaEnabled = choice)
                val effective = resolveEffectiveReaderSettings(global, null, style, language)
                val skip = language == EpubTextLanguage.Chinese || language == EpubTextLanguage.Other
                assertEquals(choice ?: (enabled && !skip), effective.autoFuriganaEnabled)
                assertEquals(mode, effective.viewMode)
            }
        }
    }

    @Test fun cancellationDoesNotWriteAndConfirmationPersistsUntilReset() {
        val global = ReaderSettings(autoFuriganaEnabled = true)
        val language = EpubTextLanguage.Chinese
        var style = BookAppearanceOverride()
        fun current() = resolveEffectiveReaderSettings(global, null, style, language)
        fun commit(value: Boolean) {
            val before = current()
            style = style.edited(before, before.copy(autoFuriganaEnabled = value))
        }
        assertFalse(current().autoFuriganaEnabled)
        assertTrue(requestAutoFurigana(true, language, true, ::commit))
        // Dismiss without calling the confirm action.
        assertNull(style.autoFuriganaEnabled)
        assertFalse(current().autoFuriganaEnabled)
        assertTrue(requestAutoFurigana(true, language, true, ::commit))
        commit(true)
        style = Json.decodeFromString<BookAppearanceOverride>(Json.encodeToString(style))
        assertTrue(current().autoFuriganaEnabled)
        assertFalse(requestAutoFurigana(true, language, false, ::commit))
        assertFalse(current().autoFuriganaEnabled)
        assertTrue(requestAutoFurigana(true, language, true, ::commit))
        commit(true)
        style = BookAppearanceOverride()
        assertFalse(current().autoFuriganaEnabled)
        assertTrue(requestAutoFurigana(true, language, true, ::commit))
    }

    @Test fun globalAndJapaneseSwitchesDoNotPrompt() {
        var writes = 0
        assertFalse(requestAutoFurigana(false, EpubTextLanguage.Other, true) { writes++ })
        assertFalse(requestAutoFurigana(true, EpubTextLanguage.Japanese, true) { writes++ })
        assertFalse(requestAutoFurigana(true, EpubTextLanguage.Unknown, true) { writes++ })
        assertTrue(requestAutoFurigana(true, EpubTextLanguage.Other, true) { writes++ })
        assertEquals(3, writes)
    }
}
