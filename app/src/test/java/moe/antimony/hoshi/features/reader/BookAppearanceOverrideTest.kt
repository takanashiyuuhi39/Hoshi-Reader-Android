package moe.antimony.hoshi.features.reader

import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class BookAppearanceOverrideTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun directionPriorityIncludesExplicitFalseAndAbsentMetadata() {
        for (system in listOf(true, false)) {
            for (native in listOf(true, false, null)) {
                for (local in listOf(true, false, null)) {
                    val settings = resolveEffectiveReaderSettings(
                        ReaderSettings(verticalWriting = system), native, BookAppearanceOverride(verticalWriting = local),
                    )
                    assertEquals(local ?: native ?: system, settings.verticalWriting)
                }
            }
        }
    }

    @Test fun changingOnlyDirectionLeavesThePaletteTypographyAndEngineLive() {
        val global = ReaderSettings(verticalWriting = false, fontSize = 19, theme = ReaderTheme.Light)
        val original = resolveEffectiveReaderSettings(global, true, BookAppearanceOverride())
        val style = BookAppearanceOverride().edited(original, original.copy(verticalWriting = false))
        assertEquals(BookAppearanceOverride(verticalWriting = false), style)
        assertEquals(1, style.count)
        val newGlobal = global.copy(theme = ReaderTheme.Dark, fontSize = 37, autoFuriganaEnabled = true)
        assertEquals(newGlobal, resolveEffectiveReaderSettings(newGlobal, true, style))
        val onlySize = BookAppearanceOverride().edited(original, original.copy(fontSize = 24))
        assertNull(onlySize.verticalWriting)
        assertEquals(24, resolveEffectiveReaderSettings(newGlobal, null, onlySize).fontSize)
    }

    @Test fun bookFontAndFuriganaDoNotCaptureOtherGlobalPreferences() {
        val global = ReaderSettings(fontVariantSelections = mapOf("other" to "weight"))
        val custom = global.copy(
            selectedFont = "My Font", selectedFontFamilyId = "f", selectedFontVariantId = "bold",
            fontVariantSelections = global.fontVariantSelections + ("f" to "bold"),
            autoFuriganaEnabled = true, distinguishAutoFurigana = false, furiganaMode = FuriganaMode.Dimmed,
            theme = ReaderTheme.Dark, lineHeight = 2.0, horizontalPadding = 10,
            viewMode = ReaderViewMode.Continuous,
        )
        val style = BookAppearanceOverride().edited(global, custom)
        val changed = global.copy(fontVariantSelections = mapOf("new" to "regular"), keepScreenOnWhileReading = true)
        assertEquals(custom.copy(
            fontVariantSelections = mapOf("new" to "regular", "f" to "bold"), keepScreenOnWhileReading = true,
        ), resolveEffectiveReaderSettings(changed, null, style))
    }

    @Test fun missingFileAtomicReopenAndResetAreBookScoped() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        fun open() = BookAppearanceRepository(folder.root, dispatcher, backgroundScope).also { runCurrent() }
        val file = File(folder.root, "reader/book-appearance.json")
        val repo = open()
        assertTrue(repo.state.value!!.books.isEmpty())
        assertFalse(file.exists())
        repo.update("A") { it.copy(verticalWriting = false) }
        repo.update("B") { it.copy(fontSize = 29, showReaderToggle = false) }
        repeat(20) { size -> repo.update("A") { it.copy(fontSize = size + 10) } }
        runCurrent()
        assertFalse(file.readText().contains("theme"))
        assertEquals(repo.state.value, open().state.value)
        assertEquals(false, repo.state.value!!.books.getValue("A").verticalWriting)
        val global = ReaderSettings(verticalWriting = false, fontSize = 24)
        repo.clear("A")
        val now = repo.state.value!!.books
        assertFalse(now.containsKey("A"))
        assertEquals(global.copy(verticalWriting = true), resolveEffectiveReaderSettings(global, true, now["A"] ?: BookAppearanceOverride()))
        assertEquals(BookAppearanceOverride(fontSize = 29, showReaderToggle = false), now.getValue("B"))
        runCurrent()
        assertEquals(now, open().state.value!!.books)
        assertEquals(listOf(file), file.parentFile!!.listFiles()!!.toList())
    }

    @Test fun brokenJsonIsNotOverwritten() = runTest {
        val file = File(folder.root, "reader/book-appearance.json")
        file.parentFile!!.mkdirs()
        file.writeText("{invalid")
        val repo = BookAppearanceRepository(folder.root, StandardTestDispatcher(testScheduler), backgroundScope)
        runCurrent()
        assertTrue(repo.state.value!!.loadFailed)
        repo.update("A") { it.copy(fontSize = 29) }
        runCurrent()
        assertEquals("{invalid", file.readText())
    }
}
