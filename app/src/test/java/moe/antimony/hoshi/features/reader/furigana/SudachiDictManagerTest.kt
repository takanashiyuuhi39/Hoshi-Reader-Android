package moe.antimony.hoshi.features.reader.furigana

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

internal class TestDictionary : DictionaryTokenizer {
    var closed = false
    override fun close() { closed = true }
    override fun tokenize(text: String): List<FuriganaToken> {
        check(!closed && text != "山")
        return listOf(FuriganaToken(text, "サ", "名詞", "一般", 0))
    }
}

class SudachiDictManagerTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun stagedReplacementRejectsInvalidInputAndClosesPreviousMapping() {
        val opened = mutableListOf<TestDictionary>()
        val manager = SudachiDictManager(folder.root) {
            require(it.readText().startsWith("valid"))
            TestDictionary().also(opened::add)
        }
        val data = ByteArrayOutputStream()
        ZipOutputStream(data).use {
            it.putNextEntry(ZipEntry("nested/system.dic"))
            it.write("valid".toByteArray())
        }
        manager.install(data.toByteArray().inputStream())
        val first = manager.state.value
        assertEquals("valid", File(folder.root, "system.dic").readText())
        assertThrows(IllegalArgumentException::class.java) { manager.install("broken".byteInputStream()) }
        assertThrows(IOException::class.java) { manager.install("PKbroken".byteInputStream()) }
        assertThrows(IOException::class.java) { manager.install("valid".byteInputStream(), SudachiEdition.Core) }
        assertEquals(first, manager.state.value)
        assertEquals(false, opened.single().closed)
        assertEquals(setOf("system.dic", "system.kind"), folder.root.list()?.toSet())
        assertEquals(InstalledSudachi.Local, first.kind)
        manager.install("valid2".byteInputStream())
        assertEquals(true, opened.first().closed)
        manager.delete()
        assertEquals(true, opened.last().closed)
        assertEquals(SudachiState(), manager.state.value)
        assertEquals(0, folder.root.list()?.size)
    }

    @Test fun replacementWaitsForInFlightTokenization() {
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val closed = java.util.concurrent.CountDownLatch(1)
        val manager = SudachiDictManager(folder.root) {
            object : DictionaryTokenizer {
                override fun close() = closed.countDown()
                override fun tokenize(text: String): List<FuriganaToken> {
                    if (text == "茶") {
                        entered.countDown()
                        check(release.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    }
                    return listOf(FuriganaToken(text, "チャ", "名詞", "一般", 0))
                }
            }
        }
        manager.install("first".byteInputStream())
        val old = manager.tokenizer(requireNotNull(manager.state.value.fingerprint))
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val read = pool.submit<String> { old.tokenize("茶").single().surface }
            check(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            val replace = pool.submit { manager.install("second".byteInputStream()) }
            assertEquals(false, closed.await(100, java.util.concurrent.TimeUnit.MILLISECONDS))
            release.countDown()
            assertEquals("茶", read.get())
            replace.get()
            assertEquals(0L, closed.count)
            assertThrows(IllegalStateException::class.java) { old.tokenize("茶") }
        } finally {
            release.countDown()
            pool.shutdownNow()
            manager.close()
        }
    }

    @Test fun installKindSurvivesRestartAndStaleMetadataCannotDisableDownloads() {
        val manager = SudachiDictManager(folder.root) { TestDictionary() }
        manager.install("local".byteInputStream())
        val hash = manager.state.value.fingerprint
        val metadata = File(folder.root, "system.kind")
        assertEquals("$hash:Local", metadata.readText())
        for (edition in SudachiEdition.entries) {
            manager.close()
            // A previously supported official build whose checksum differs from the current pin.
            metadata.writeText("$hash:" + edition.name)
            manager.load()
            assertEquals(listOf(edition), SudachiEdition.entries.filter(manager.state.value::has))
        }
        manager.close()
        metadata.writeText("wrong:Core")
        manager.load()
        assertEquals(InstalledSudachi.Local, manager.state.value.kind)
        manager.delete()
        assertEquals(false, metadata.exists())
        assertEquals(false, SudachiEdition.entries.any(manager.state.value::has))
    }

    @Test fun corruptOnDiskFallsBackAndRemainsDeletable() {
        File(folder.root, "system.dic").writeText("broken")
        File(folder.root, "stage-partial").writeText("partial")
        val manager = SudachiDictManager(folder.root)
        manager.load()
        assertNull(manager.state.value.fingerprint)
        assertEquals(true, manager.state.value.installed)
        manager.delete()
        assertEquals(0, folder.root.list()?.size)
    }

    @Test fun officialDictionariesWhenAvailable() {
        val location = System.getenv("SUDACHI_TEST_DIR")
        assumeNotNull(location)
        SudachiDictManager(folder.root).use { manager ->
            for (edition in SudachiEdition.entries) {
                val zip = File(location, "sudachi-" + edition.name.lowercase() + ".zip")
                zip.inputStream().use { manager.install(it, edition) }
                assertEquals(true, manager.state.value.has(edition))
                manager.close()
                manager.load()
                assertEquals(true, manager.state.value.has(edition))
                assertEquals(listOf(edition), SudachiEdition.entries.filter(manager.state.value::has))
                assertEquals(RubySpan(0, 1, "わたし"), manager.tokenizer(edition.dicHash).readings("私は").first())
                val tokenizer = manager.tokenizer(edition.dicHash)
                CounterReadingNormalizerTest.verifyTokenizer(tokenizer)
                if (edition == SudachiEdition.Core) {
                    val first = tokenizer.tokenize("五千円").first()
                    assertEquals("五千", first.surface)
                    assertNull(first.reading)
                    KanjiNumberReaderTest.verifyAmounts(tokenizer)
                }
                // Windows prevents replacing an existing memory-mapped destination.
                manager.delete()
            }
        }
    }
}
