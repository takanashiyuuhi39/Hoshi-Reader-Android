package moe.antimony.hoshi.features.reader.furigana

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class AutoFuriganaEngineTest {
    @get:org.junit.Rule val folder = org.junit.rules.TemporaryFolder()

    @Test fun selectionFallbackAndDictionaryCacheIsolation() {
        val manager = SudachiDictManager(folder.root) { TestDictionary() }
        val builtin = KuromojiTokenizer()
        fun engine(hash: String?) = AutoFuriganaEngine.create(builtin, manager, hash) { throw it }
        fun AutoFuriganaEngine.read(word: String) =
            requireNotNull(render("a", "<p>$word</p>".toByteArray(), false, false)).decodeToString()
        manager.install("a".byteInputStream())
        val auto = engine(manager.state.value.fingerprint)
        val forced = engine(null)
        org.junit.Assert.assertTrue(auto.read("茶").contains("<rt>さ</rt>"))
        org.junit.Assert.assertTrue(forced.read("茶").contains("<rt>ちゃ</rt>"))
        assertEquals(forced.read("山"), auto.read("山"))
        org.junit.Assert.assertNull(auto.render("a", "<p>山</p>".toByteArray(), false, true))
        manager.install("b".byteInputStream())
        val next = engine(manager.state.value.fingerprint)
        assertEquals(3, setOf(auto.version, forced.version, next.version).size)
        manager.delete()
        assertEquals(forced.read("茶"), next.read("茶"))
        assertEquals(forced.version, engine(manager.state.value.fingerprint).version)
    }

    @Test fun failedMeasurementDoesNotReturnUnannotatedLayout() {
        val engine = AutoFuriganaEngine(FuriganaHtmlInjector { error("unavailable") }) {}
        org.junit.Assert.assertNull(engine.render("a", "<p>茶</p>".encodeToByteArray(), false, true))
    }

    @Test fun retriesFailuresAndInvalidatesChangedContent() {
        var calls = 0
        val errors = mutableListOf<Exception>()
        val engine = AutoFuriganaEngine(FuriganaHtmlInjector {
            if (++calls == 1) error("dictionary unavailable")
            listOf(RubySpan(0, 1, "ちゃ"))
        }) { errors.add(it) }
        val original = "<p>茶</p>".encodeToByteArray()
        assertSame(original, engine.render("a", original, false, false))
        val result = requireNotNull(engine.render("a", original, false, true))
        assertEquals("""<p><ruby class="hoshi-auto-furigana">茶<rt>ちゃ</rt></ruby></p>""", result.decodeToString())
        assertSame(result, engine.render("a", original.copyOf(), false, false))
        engine.render("a", "<p>茶。</p>".encodeToByteArray(), false, false)
        assertEquals(3, calls)
        assertEquals("dictionary unavailable", errors.single().message)
    }
}
