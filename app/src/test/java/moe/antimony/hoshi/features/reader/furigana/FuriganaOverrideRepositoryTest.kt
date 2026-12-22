package moe.antimony.hoshi.features.reader.furigana

import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FuriganaOverrideRepositoryTest {
    @Test fun legacyDataAndDistinctOccurrencesSurviveBackupMergeAndDeletion() = runBlocking {
        val directory = folder.newFolder("furigana")
        File(directory, "overrides.json").writeText("""[
            {"id":"old","surface":"後","reading":"ご","bookId":"a","updatedAt":1},
            {"id":"all","surface":"後","reading":"のち","bookId":null,"updatedAt":2}
        ]""")
        val store = FuriganaOverrideRepository(folder.root, Dispatchers.IO, this)
        assertEquals(listOf(OverrideScope.Book, OverrideScope.Global), store.snapshot().map { it.scope })
        for (offset in listOf(0, 10)) store.save("後", "あと", "a", anchor = FuriganaAnchor("one", offset))
        store.save("後", "", "a", anchor = FuriganaAnchor("one", 0))
        assertEquals(4, store.snapshot().size)
        val out = ByteArrayOutputStream()
        store.exportJson { out }
        val other = FuriganaOverrideRepository(folder.newFolder("restored"), Dispatchers.IO, this)
        repeat(2) { other.importJson { out.toByteArray().inputStream() } }
        assertEquals(store.snapshot(), other.snapshot())
        val item = other.snapshot().single { it.textOffset == 0 }
        assertEquals("", item.reading)
        other.delete(item.id)
        assertEquals(3, other.snapshot().size)
    }

    @get:Rule val folder = TemporaryFolder()

    @Test fun updatesPersistAcrossRestartAndDoNotLeakAcrossBooks() = runBlocking {
        val store = FuriganaOverrideRepository(folder.root, Dispatchers.IO, this)
        store.save("甲", "コウ", null)
        val global = store.rules.value.single()
        assertEquals("こう", global.reading)
        val before = store.forBook("other").first().fingerprint
        store.save("甲", "きのえ", "book")
        store.save("甲", "", "book")
        assertEquals(2, store.rules.value.size)
        assertEquals(before, store.forBook("other").first().fingerprint)
        assertNotEquals(before, store.forBook("book").first().fingerprint)
        val reopened = FuriganaOverrideRepository(folder.root, Dispatchers.IO, this)
        assertEquals(store.rules.value, reopened.snapshot())
        reopened.save("後にした", "あとにした", null, global.id)
        assertEquals("後にした", reopened.rules.value.single { it.id == global.id }.surface)
        reopened.delete(global.id)
        assertEquals("", reopened.rules.value.single().reading)
        assertEquals(listOf("overrides.json"), File(folder.root, "furigana").list()?.toList())
    }

    @Test fun backupMergesByScopeAndInvalidImportLeavesExistingBytesUntouched() = runBlocking {
        val store = FuriganaOverrideRepository(folder.root, Dispatchers.IO, this)
        store.save("甲", "こう", null)
        val out = ByteArrayOutputStream()
        store.exportJson { out }
        store.save("甲", "か", null)
        store.save("甲", "", "a")
        store.importJson { out.toByteArray().inputStream() }
        assertEquals(setOf("こう", ""), store.rules.value.map { it.reading }.toSet())
        val file = File(folder.root, "furigana/overrides.json")
        val before = file.readText()
        for (bad in listOf("{", before.replace("こう", "<rt>"))) {
            val result = runCatching { store.importJson { bad.byteInputStream() } }
            assertTrue(result.isFailure)
            assertEquals(before, file.readText())
        }
    }
}
