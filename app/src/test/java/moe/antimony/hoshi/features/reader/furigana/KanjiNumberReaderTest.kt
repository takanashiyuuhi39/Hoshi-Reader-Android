package moe.antimony.hoshi.features.reader.furigana

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KanjiNumberReaderTest {
    private fun number(text: String, reading: String? = null) = FuriganaToken(text, reading, "名詞", "数詞,*", 0)

    @Test fun readsUnitsAndDigitSequencesWithoutIntegerConversion() {
        for ((text, expected) in mapOf(
            "十" to "じゅう", "百" to "ひゃく", "千" to "せん", "二十五" to "にじゅうご",
            "一万" to "いちまん", "二万五千" to "にまんごせん",
            "一兆二億三万四千五百六十七" to "いっちょうにおくさんまんよんせんごひゃくろくじゅうなな",
            "二〇二六" to "にれいにろく", "三三" to "さんさん", "〇" to "れい", "零" to "れい",
        )) {
            assertEquals(text, expected, KanjiNumberReader.read(text))
            assertEquals(text, expected, CounterReadingNormalizer.normalize(listOf(number(text))).single().reading)
        }
        for (text in listOf("", "5000", "2026", "５０００", "5千", "千円", "何", "一緒")) {
            assertNull(text, KanjiNumberReader.read(text))
            assertNull(CounterReadingNormalizer.normalize(listOf(number(text))).single().reading)
        }
    }

    @Test fun missingReadingsAreRepairedAfterCounterMatching() {
        for (missing in listOf(null, "", "  ", "*")) {
            verifyAmounts(JapaneseFuriganaTokenizer { text ->
                val n = text.removeSuffix("円")
                listOf(number(n, missing), FuriganaToken("円", "エン", "名詞", "普通名詞,助数詞可能", n.length))
            })
            val people = listOf(number("二", missing), FuriganaToken("人", "ニン", "接尾辞", "名詞的,助数詞", 1))
            assertEquals("ふたり", CounterReadingNormalizer.normalize(people).single().reading)
        }
        val known = number("七", "シチ")
        assertEquals(known, CounterReadingNormalizer.normalize(listOf(known)).single())
    }

    @Test fun rubyAndArabicDigitsAreUntouchedAndZeroIsEligible() {
        val tokenizer = JapaneseFuriganaTokenizer { listOf(number(it)) }
        val injector = FuriganaHtmlInjector(tokenizer::readings)
        val prefix = "<p>5000</p><p>2026</p><ruby>五千<rt>ごせん</rt></ruby>"
        assertEquals(prefix + """<p><ruby class="hoshi-auto-furigana">〇<rt>れい</rt></ruby></p>""",
            injector.inject(prefix + "<p>〇</p>", false))
    }

    companion object {
        internal fun verifyAmounts(tokenizer: JapaneseFuriganaTokenizer) {
            for ((amount, expected) in mapOf(
                "五千" to "ごせん", "三百" to "さんびゃく", "六百" to "ろっぴゃく", "八百" to "はっぴゃく",
                "三千" to "さんぜん", "八千" to "はっせん", "一万二千三百" to "いちまんにせんさんびゃく",
            )) {
                val end = amount.length
                assertEquals(amount + "円", listOf(RubySpan(0, end, expected), RubySpan(end, end + 1, "えん")),
                    tokenizer.readings(amount + "円"))
            }
        }
    }
}
