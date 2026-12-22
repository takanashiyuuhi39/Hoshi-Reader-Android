package moe.antimony.hoshi.features.reader.furigana

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class FuriganaHtmlInjectorTest {
    private fun ruby(base: String, reading: String) =
        """<ruby class="hoshi-auto-furigana">$base<rt>$reading</rt></ruby>"""

    @Test fun overridesPreservePublisherRubyWhitespaceAndAutomaticGaps() {
        val matcher = FuriganaOverrideMatcher(listOf(
            FuriganaOverrideRule("1", "甲", "こう", null, 1),
            FuriganaOverrideRule("2", "後にした", "あとにした", "a", 1),
            FuriganaOverrideRule("3", "乙", "", null, 1),
        ), "a")
        val injector = FuriganaHtmlInjector(matcher) {
            assertEquals("茶", it.trimEnd())
            listOf(RubySpan(0, 1, "ちゃ"))
        }
        val prefix = "<html><body>  &amp;\r\n<ruby><b>甲</b><rp>(</rp><rt>きのえ</rt></ruby>"
        val suffix = "&#160;<br/></body></html>"
        val input = prefix + "茶後にした甲乙茶" + suffix
        val expected = prefix + ruby("茶", "ちゃ") + ruby("後", "あと") + "にした" +
            ruby("甲", "こう") + "乙" + ruby("茶", "ちゃ") + suffix
        assertEquals(expected, injector.inject(input, true))
        assertEquals(expected, injector.inject(expected, true))
    }

    @Test fun correctionSurvivesEntitiesAndAutomaticChunkBoundaries() {
        val rules = listOf(FuriganaOverrideRule("1", "後にした", "あとにした", null, 1))
        val injector = FuriganaHtmlInjector(FuriganaOverrideMatcher(rules, "a")) { error("unexpected tokenization") }
        val prefix = "<p>&amp;" + "あ".repeat(2046)
        assertEquals(prefix + ruby("&#x5F8C;", "あと") + "にした</p>",
            injector.inject(prefix + "&#x5F8C;にした</p>", false))
    }

    @Test fun realDictionaryPreservesSourceAndOffsets() {
        val injector = FuriganaHtmlInjector(KuromojiTokenizer()::readings)
        val prefix = "<?xml version='1.0'?>\r\n<html xmlns='http://www.w3.org/1999/xhtml'><body>  𠮟&amp;\t"
        val suffix = "&#160;\r\n<br/><ruby>東京<rt>とうきょう</rt></ruby> </body></html>"
        val source = prefix + "お茶を食べる。取り戻す。見た目。食い込んだ。申し込み。言い出す。お祝い。" + suffix
        val expected = prefix + "お" + ruby("茶", "ちゃ") + "を" + ruby("食", "た") +
            "べる。" + ruby("取", "と") + "り" + ruby("戻", "もど") + "す。" +
            ruby("見", "み") + "た" + ruby("目", "め") + "。" +
            ruby("食", "く") + "い" + ruby("込", "こ") + "んだ。" +
            ruby("申", "もう") + "し" + ruby("込", "こ") + "み。" +
            ruby("言", "い") + "い" + ruby("出", "だ") + "す。お" + ruby("祝", "いわ") + "い。" + suffix
        assertEquals(expected, injector.inject(source, true))
        assertSame(expected, injector.inject(expected, true))
    }

    @Test fun ambiguousOrMissingAnchorsNeverProducePartialRuby() {
        for (stem in listOf("やまののかわ", "やまかわ")) {
            val injector = FuriganaHtmlInjector { splitOkurigana(it, "お" + stem + "で") }
            assertEquals("<p>お" + ruby("山の川", stem) + "で</p>", injector.inject("<p>お山の川で</p>", false))
        }
    }

    @Test fun katakanaAnchorsKeepTheirOriginalScript() {
        val injector = FuriganaHtmlInjector { splitOkurigana(it, "みため") }
        assertEquals("<p>" + ruby("見", "み") + "タ" + ruby("目", "め") + "</p>", injector.inject("<p>見タ目</p>", false))
    }

    @Test fun htmlFragmentsPreserveExistingMarkupAndSkipNonBodyText() {
        val protected = listOf("ruby", "rt", "rp", "script", "style", "noscript", "textarea",
            "code", "pre", "svg", "math", "template").joinToString("") { "<$it>茶</$it>" }
        val injector = FuriganaHtmlInjector { listOf(RubySpan(0, 1, "ちゃ")) }
        val before = "<title>茶</title><p data-title='茶'>"
        assertEquals(before + ruby("茶", "ちゃ") + "</p>" + protected,
            injector.inject(before + "茶</p>" + protected, false))
    }

    @Test fun cdataAndPublisherRubyDescendantsAreUntouched() {
        val source = "<html><body><x:ruby xmlns:x='http://www.w3.org/1999/xhtml'>茶</x:ruby><![CDATA[茶]]><ruby><b>茶</b><rt>ちゃ</rt></ruby></body></html>"
        assertSame(source, FuriganaHtmlInjector { error("Unexpected tokenization") }.inject(source, true))
    }
}
