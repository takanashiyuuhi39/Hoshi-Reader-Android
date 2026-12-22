package moe.antimony.hoshi.features.reader.furigana

import org.junit.Assert.assertEquals
import org.junit.Test

class CounterReadingNormalizerTest {
    private fun number(text: String, start: Int = 0) = FuriganaToken(text, null, "名詞", "数", start)
    private fun counter(text: String, start: Int) = FuriganaToken(text, null, "名詞", "接尾,助数詞", start)

    @Test fun soundChangesAndSpecialReadings() {
        for ((text, expected) in examples) {
            val tokens = text.dropLast(1).mapIndexed { i, ch -> number(ch.toString(), i + 4) } +
                counter(text.takeLast(1), text.length + 3)
            val token = CounterReadingNormalizer.normalize(tokens).single()
            assertEquals(text, 4, token.start)
            assertEquals(text, token.surface)
            assertEquals(text, expected, token.reading)
        }
    }

    @Test fun calendarDayRequiresAnAdjacentMonth() {
        val day = listOf(number("一", 2), counter("日", 3))
        val month = listOf(number("五"), counter("月", 1))
        fun last(tokens: List<FuriganaToken>) = CounterReadingNormalizer.normalize(tokens).last().reading
        assertEquals("ついたち", last(month + day))
        assertEquals("ついたち", last(listOf(number("五月")) + day))
        assertEquals("いちにち", last(day))
        assertEquals("いちにち", last(listOf(number("月")) + day))
        assertEquals("イチニチ", last(listOf(FuriganaToken("一日", "イチニチ", "名詞", "一般", 0))))
    }

    @Test fun respectsBoundariesAndCounterTags() {
        for (tokens in listOf(
            listOf(number("六"), counter("本", 2)),
            listOf(number("三"), counter("本", 1).copy(detail = "一般")),
            listOf(number("十"), number("一", 1), counter("人", 2)),
        )) {
            val normalized = CounterReadingNormalizer.normalize(tokens)
            // Missing numeral readings are filled, but unrelated tokens must not be merged.
            assertEquals(tokens, normalized.map { it.copy(reading = null) })
            assertEquals(null, normalized.last().reading)
        }
    }

    @Test fun onlyStandalonePronounsUseConversationalWatashi() {
        fun spans(surface: String, pos: String, detail: String, reading: String) =
            JapaneseFuriganaTokenizer { listOf(FuriganaToken(surface, reading, pos, detail, 1)) }.readings("「$surface」")
        assertEquals(listOf(RubySpan(1, 2, "わたし")), spans("私", "代名詞", "*", "ワタクシ"))
        assertEquals(listOf(RubySpan(1, 2, "わたし")), spans("私", "名詞", "代名詞,一般", "ワタクシ"))
        assertEquals(listOf(RubySpan(1, 2, "し")), spans("私", "名詞", "一般", "シ"))
        assertEquals(listOf(RubySpan(1, 3, "しりつ")), spans("私立", "名詞", "一般", "シリツ"))
        assertEquals(listOf(RubySpan(1, 4, "しせいかつ")), spans("私生活", "名詞", "一般", "シセイカツ"))
    }

    @Test fun arabicDigitsRemainOutsideRubyEvenInASingleToken() {
        val tokenizer = JapaneseFuriganaTokenizer { listOf(number(it)) }
        assertEquals(listOf(RubySpan(2, 3, "さい")), tokenizer.readings("２０歳"))
        assertEquals(listOf(RubySpan(1, 2, "がつ")), tokenizer.readings("7月"))
        assertEquals(listOf(RubySpan(1, 2, "じ")), tokenizer.readings("4時"))
    }

    @Test fun onlyContiguousPronounsSwitchWithTheirImmediateContext() {
        val what = FuriganaToken("何", "ナン", "代名詞", "*", 0)
        fun first(next: FuriganaToken) = CounterReadingNormalizer.normalize(listOf(what, next)).first().reading
        val verb = FuriganaToken("食べる", "タベル", "動詞", "*", 1)
        assertEquals("なん", first(verb))
        assertEquals("なに", first(verb.copy(start = 2)))
        assertEquals("なに", first(verb.copy(surface = "に", reading = "ニ")))
        assertEquals("なん", first(verb.copy(surface = "なら", reading = null)))
        for (surface in listOf("何気ない", "何卒", "幾何", "何事", "何者", "明日香")) {
            val compound = what.copy(surface = surface)
            assertEquals(compound, CounterReadingNormalizer.normalize(listOf(compound)).single())
        }
        val name = what.copy(surface = "明日", pos = "名詞", detail = "固有名詞,人名", reading = "アス")
        assertEquals(name, CounterReadingNormalizer.normalize(listOf(name)).single())
    }

    @Test fun timeSuffixMustBeContiguousAndCanSpanSeveralTokens() {
        val stem = listOf(number("何"), counter("時", 1))
        fun part(text: String, offset: Int) = FuriganaToken(text, null, "助詞", "*", offset)
        fun reading(vararg suffix: FuriganaToken) = CounterReadingNormalizer.normalize(stem + suffix).first().reading
        assertEquals("いつ", reading(part("だ", 2), part("って", 3)))
        assertEquals("なんじ", reading(part("だ", 2), part("って", 4)))
        assertEquals("なんじ", reading(part("か", 3)))
        assertEquals("なんじ", reading(part("から", 2)))
        assertEquals("いつ", reading(part("しか", 2)))
    }

    @Test fun actualIpadic() = verifyTokenizer(KuromojiTokenizer())

    companion object {
        private val examples = mapOf(
            "一回" to "いっかい", "一人" to "ひとり", "二人" to "ふたり", "六本" to "ろっぽん",
            "三匹" to "さんびき", "八冊" to "はっさつ", "十回" to "じゅっかい", "二十歳" to "はたち",
            "三日" to "みっか", "一日" to "いちにち", "二十日" to "はつか", "三分" to "さんぷん",
            "一杯" to "いっぱい", "千本" to "せんぼん", "百個" to "ひゃっこ", "何本" to "なんぼん",
            "一つ" to "ひとつ", "九つ" to "ここのつ", "三階" to "さんがい", "一発" to "いっぱつ",
            "一泊" to "いっぱく", "一着" to "いっちゃく", "三軒" to "さんげん",
        )

        internal fun verifyTokenizer(tokenizer: JapaneseFuriganaTokenizer) {
            val timePrefixes = mapOf(
                "何時か" to "いつか", "何時も" to "いつも", "何時しか" to "いつしか",
                "何時の間にか" to "いつの", "何時の日か" to "いつの", "何時だって" to "いつだって",
                "今何時" to "いまなんじ", "何時ですか" to "なんじですか", "何時半" to "なんじはん",
                "何時頃" to "なんじごろ", "何時？" to "なんじ", "何時から" to "なんじから",
            )
            for ((text, expected) in timePrefixes) {
                val reading = renderReading(text, tokenizer.readings(text), false)
                assertEquals("$text $reading " + tokenizer.tokenize(text), expected, reading.take(expected.length))
            }
            for (text in listOf("何をしていた", "何か言わなくては", "何も言わず", "何が", "何に", "何？",
                "何する", "何へ", "何や", "何ほど", "何だけ", "何", "何 だ", "何、と")) {
                assertEquals(text, RubySpan(0, 1, "なに"), tokenizer.readings(text).first())
            }
            for ((text, expected) in mapOf(
                "明日" to "あした", "明日は" to "あしたは", "明日から" to "あしたから",
                "明後日" to "あさって", "明日香" to "あすか", "何時も" to "いつも",
                "何だ" to "なんだ", "何で" to "なんで", "何の" to "なんの", "何と" to "なんと",
                "何なら" to "なんなら", "何て" to "なんて", "何でも" to "なんでも", "何だろう" to "なんだろう",
                "何という" to "なんという", "何人" to "なんにん", "何日" to "なんにち", "何時" to "なんじ",
                "何月" to "なんがつ", "何歳" to "なんさい", "何才" to "なんさい", "何事" to "なにごと",
                "何者" to "なにもの", "十四日" to "じゅうよっか", "二十四日" to "にじゅうよっか",
                "何年" to "なんねん", "何円" to "なんえん", "何枚" to "なんまい", "何度" to "なんど",
                "一月" to "いちがつ", "四月" to "しがつ", "七月" to "しちがつ", "九月" to "くがつ",
                "十一月" to "じゅういちがつ", "十二月" to "じゅうにがつ", "五月一日" to "ごがつついたち",
                "四時" to "よじ", "七時" to "しちじ", "九時" to "くじ", "十四時" to "じゅうよじ",
                "十七時" to "じゅうしちじ", "十九時" to "じゅうくじ", "二十四時" to "にじゅうよじ",
                "三時十分" to "さんじじゅっぷん", "一分" to "いっぷん", "三分" to "さんぷん",
                "四分" to "よんぷん", "六分" to "ろっぷん", "八分" to "はっぷん", "二十才" to "はたち",
                "一歳" to "いっさい", "一才" to "いっさい", "八歳" to "はっさい", "十歳" to "じゅっさい",
                "十一歳" to "じゅういっさい", "二十一歳" to "にじゅういっさい", "二十八才" to "にじゅうはっさい",
            )) {
                assertEquals("$text " + tokenizer.tokenize(text), expected,
                    renderReading(text, tokenizer.readings(text), false))
            }
            for (text in listOf("一ヶ月", "ひと月", "毎月", "先月", "今月", "来月", "満月", "十分")) {
                val tokens = tokenizer.tokenize(text)
                val normalized = CounterReadingNormalizer.normalize(tokens)
                assertEquals(text, tokens.map { it.surface }, normalized.map { it.surface })
                tokens.forEachIndexed { index, token ->
                    if (token.reading != null) assertEquals(text, token.reading, normalized[index].reading)
                }
            }
            for ((text, expected) in mapOf("20歳" to "さい", "２０歳" to "さい", "7月" to "がつ", "4時" to "じ")) {
                assertEquals("$text " + tokenizer.tokenize(text),
                    listOf(RubySpan(text.lastIndex, text.length, expected)), tokenizer.readings(text))
            }
            for ((text, expected) in examples + ("五月一日" to "ついたち")) {
                val start = if (text == "五月一日") 2 else 0
                val actual = tokenizer.readings(text).lastOrNull()
                assertEquals("$text " + tokenizer.tokenize(text),
                    RubySpan(start, text.removeSuffix("つ").length, if (text.endsWith("つ")) expected.dropLast(1) else expected), actual)
            }
        }
    }
}
