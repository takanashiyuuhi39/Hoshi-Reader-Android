package moe.antimony.hoshi.features.reader.furigana

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FuriganaOverrideMatcherTest {
    @Test fun oneOccurrenceBeatsBookAndGlobalWithoutShiftingEntityOrRubyOffsets() {
        val global = rule("後", "のち")
        val local = rule("後", "ご", "a")
        val single = rule("後", "あと", "a").copy(chapterPath = "one", textOffset = 4)
        val matcher = FuriganaOverrideMatcher(listOf(global, local, single), "a")
        val source = "<p>𠮟&amp;\n<ruby>後<rt>ご</rt></ruby>後 &#x5F8C;後</p>"
        fun ruby(base: String, reading: String) = """<ruby class="hoshi-auto-furigana">$base<rt>$reading</rt></ruby>"""
        val engine = AutoFuriganaEngine.create(JapaneseFuriganaTokenizer { emptyList() }, null, null, matcher) { throw it }
        fun html(path: String) = requireNotNull(engine.render(path, source.toByteArray(), false, false)).decodeToString()
        val prefix = "<p>𠮟&amp;\n<ruby>後<rt>ご</rt></ruby>" + ruby("後", "ご") + " "
        assertEquals(prefix + ruby("&#x5F8C;", "あと") + ruby("後", "ご") + "</p>", html("one"))
        assertEquals(prefix + ruby("&#x5F8C;", "ご") + ruby("後", "ご") + "</p>", html("two"))
        assertEquals("のち", FuriganaOverrideMatcher(listOf(global, local, single), "b").exact("後")?.reading)
        val without = FuriganaOverrideMatcher(listOf(local, global), "a")
        assertNotEquals(without.fingerprintFor("one"), matcher.fingerprintFor("one"))
        assertEquals(without.fingerprintFor("two"), matcher.fingerprintFor("two"))
        assertNotEquals(without.fingerprint, matcher.fingerprint)
    }

    @Test fun sameNodeSuppressionAtZeroLeavesOtherMatchesAndBookOverridesAlone() {
        val one = rule("後", "", "a").copy(chapterPath = "chapter", textOffset = 0)
        val matcher = FuriganaOverrideMatcher(listOf(one, rule("後", "ご", "a")), "a")
        assertEquals(listOf(RubySpan(1, 2, "ご")), matcher.readings("後後", "chapter") { emptyList() })
        assertEquals("", matcher.exact("後", FuriganaAnchor("chapter", 0))?.reading)
        assertEquals("ご", matcher.exact("後", FuriganaAnchor("chapter", 1))?.reading)
    }

    private fun rule(text: String, reading: String, book: String? = null) =
        FuriganaOverrideRule(book.orEmpty() + text, text, reading, book, 1)

    @Test fun alignsOkuriganaAndReservesSuppressedText() {
        val rules = listOf(rule("後", "ご"), rule("後にした", "アトニシタ"), rule("甲", "こう"), rule("乙", ""))
        val matcher = FuriganaOverrideMatcher(rules, "a")
        val text = "後にした甲乙甲"
        val spans = matcher.readings(text) { error("unexpected gap") }
        assertEquals("後(あと)にした甲(こう)乙甲(こう)", renderReading(text, spans, true))
        assertEquals("後(あと)にした", renderReading("後にした", overrideSpans("後にした", "アトニシタ"), true))
    }

    @Test fun bookBeatsGlobalEvenWithOverlappingLongerGlobalRule() {
        val list = listOf(rule("甲乙", "こうおつ"), rule("乙", "おつ"), rule("乙", "きのと", "a"))
        assertEquals(listOf(RubySpan(1, 2, "きのと")), FuriganaOverrideMatcher(list, "a").readings("甲乙") {
            assertEquals("甲", it)
            emptyList()
        })
        assertEquals(listOf(RubySpan(0, 2, "こうおつ")), FuriganaOverrideMatcher(list, "b").readings("甲乙") {
            error("global phrase should win")
        })
    }

    @Test fun fingerprintsSeparateEngineCacheOnlyWhenEffectiveRulesChange() {
        val global = rule("甲", "こう")
        val local = rule("甲", "きのえ", "a")
        fun engine(vararg rules: FuriganaOverrideRule) = AutoFuriganaEngine.create(
            KuromojiTokenizer(), null, null, FuriganaOverrideMatcher(rules.toList(), "a"),
        ) { throw it }
        val corrected = engine(global, local)
        assertEquals("きのえ", corrected.suggest("甲"))
        assertEquals(corrected.version, engine(local.copy(updatedAt = 4), global.copy(reading = "か")).version)
        assertEquals(engine().version, engine(rule("乙", "おつ", "b")).version)
        assertNotEquals(engine(global).version, corrected.version)
        assertNotEquals(engine(local.copy(reading = "")).version, corrected.version)
    }
}
