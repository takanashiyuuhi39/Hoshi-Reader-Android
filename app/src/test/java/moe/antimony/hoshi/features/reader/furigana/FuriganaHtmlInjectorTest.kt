package moe.antimony.hoshi.features.reader.furigana

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class FuriganaHtmlInjectorTest {
    private fun ruby(base: String, reading: String) =
        """<ruby class="hoshi-auto-furigana">$base<rt>$reading</rt></ruby>"""

    @Test fun realDictionaryPreservesSourceAndOffsets() {
        val injector = FuriganaHtmlInjector(KuromojiTokenizer()::readings)
        val prefix = "<?xml version='1.0'?>\r\n<html xmlns='http://www.w3.org/1999/xhtml'><body>  𠮟&amp;\t"
        val suffix = "&#160;\r\n<br/><ruby>東京<rt>とうきょう</rt></ruby> </body></html>"
        val source = prefix + "お茶を食べる。取り戻す。" + suffix
        val expected = prefix + "お" + ruby("茶", "ちゃ") + "を" + ruby("食", "た") +
            "べる。" + ruby("取り戻", "とりもど") + "す。" + suffix
        assertEquals(expected, injector.inject(source, true))
        assertSame(expected, injector.inject(expected, true))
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
