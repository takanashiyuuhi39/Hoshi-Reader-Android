package moe.antimony.hoshi.features.reader.furigana

/** Only merge contiguous numeral and counter tokens. Never infer across whitespace or punctuation. */
internal object CounterReadingNormalizer {
    private val digits = "一二三四五六七八九"
    private val days = listOf("ふつか", "みっか", "よっか", "いつか", "むいか", "なのか", "ようか", "ここのか", "とおか")
    private val things = listOf("ひとつ", "ふたつ", "みっつ", "よっつ", "いつつ", "むっつ", "ななつ", "やっつ", "ここのつ")
    private val hours = mutableSetOf<String>()
    private val special = buildMap {
        val ordinary = listOf("", "いち", "に", "さん", "よん", "ご", "ろく", "なな", "はち", "きゅう")
        val clock = listOf("", "いち", "に", "さん", "よ", "ご", "ろく", "しち", "はち", "く")
        for (n in 1..29) {
            val ones = n % 10
            val stem = listOf("", "十", "二十")[n / 10] + if (ones == 0) "" else digits[ones - 1].toString()
            val tens = listOf("", "じゅう", "にじゅう")[n / 10]
            if (n <= 12) put(stem + "月", tens + (if (n == 4) "し" else clock[ones]) + "がつ")
            if (n <= 24) {
                hours.add(stem + "時")
                put(stem + "時", tens + clock[ones] + "じ")
            }
            val age = when {
                n == 20 -> "はたち"
                ones == 0 -> "じゅっさい"
                ones == 1 -> tens + "いっさい"
                ones == 8 -> tens + "はっさい"
                else -> tens + ordinary[ones] + "さい"
            }
            put(stem + "歳", age)
            put(stem + "才", age)
        }
        put("一人", "ひとり")
        put("二人", "ふたり")
        put("四人", "よにん")
        put("十四日", "じゅうよっか")
        put("二十日", "はつか")
        put("二十四日", "にじゅうよっか")
        put("何日", "なんにち")
        put("何人", "なんにん")
        put("何時", "なんじ")
        put("何月", "なんがつ")
        put("何歳", "なんさい")
        put("何才", "なんさい")
        for (i in days.indices) {
            put("二三四五六七八九十"[i] + "日", days[i])
            put(digits[i] + "つ", things[i])
        }
    }
    private val numbers = mapOf(
        '一' to "いち", '二' to "に", '三' to "さん", '四' to "よん", '五' to "ご", '六' to "ろく",
        '七' to "なな", '八' to "はち", '九' to "きゅう", '十' to "じゅう", '百' to "ひゃく", '千' to "せん", '何' to "なん",
    )
    private val counters = mapOf(
        "回" to "かい", "個" to "こ", "冊" to "さつ", "匹" to "ひき", "本" to "ほん", "杯" to "はい",
        "分" to "ふん", "階" to "かい", "歳" to "さい", "着" to "ちゃく", "発" to "はつ", "泊" to "はく", "軒" to "けん",
    )
    private val month = Regex("(?:[一二三四五六七八九]|十[一二]?|[1-9１-９]|1[012]|１[０１２])月")
    private val arabic = Regex("[0-9０-９]+")
    private val suffixReadings = mapOf("月" to "がつ", "時" to "じ", "歳" to "さい", "才" to "さい")
    private val numeric = Regex("[〇零一二三四五六七八九十百千万億兆何]+")
    private fun FuriganaToken.number() = numeric.matches(surface) &&
        (pos == "数詞" || pos == "名詞" && detail.startsWith("数") || surface == "何" && pos == "代名詞")
    private fun FuriganaToken.counter() = pos == "接尾辞" || pos == "助数詞" ||
        pos == "名詞" && (detail.startsWith("接尾") || "助数詞" in detail)

    private fun FuriganaToken.pronoun() = pos == "代名詞" || pos == "名詞" && detail.substringBefore(',') == "代名詞"

    private fun conversationalReading(token: FuriganaToken, following: FuriganaToken?): String? {
        if (token.pos == "名詞" && !token.detail.startsWith("固有名詞")) {
            if (token.surface == "明日" && token.reading?.hiragana() == "あす") return "あした"
            if (token.surface == "明後日" && token.reading?.hiragana() == "みょうごにち") return "あさって"
        }
        if (!token.pronoun()) return null
        if (token.surface == "私") return "わたし"
        if (token.surface != "何") return null
        val next = following?.takeIf { it.start == token.end } ?: return "なに"
        val kana = next.surface.hiragana()
        val sound = next.reading?.hiragana().orEmpty()
        fun String.startsWithTD() = isNotEmpty() && first() in "たちつてとだぢづでど"
        return when {
            kana == "だけ" -> "なに"
            next.counter() || kana == "の" || kana == "なら" -> "なん"
            kana.startsWithTD() || sound.startsWithTD() -> "なん"
            else -> "なに"
        }
    }

    // Inspect tokens after the entire 何時 stem, including the split 何 + 時 form.
    // Match complete particles so that 何時から stays a clock question.
    private fun timeReading(tokens: List<FuriganaToken>, next: Int): String {
        val suffix = tokens.getOrNull(next)?.takeIf { it.start == tokens[next - 1].end } ?: return "なんじ"
        return when (suffix.surface) {
            "か", "も", "しか", "の", "だって" -> "いつ"
            "だ" -> if (tokens.getOrNull(next + 1)?.let { it.start == suffix.end && it.surface == "って" } == true)
                "いつ" else "なんじ"
            else -> "なんじ"
        }
    }

    private fun afterMonth(tokens: List<FuriganaToken>, index: Int): Boolean {
        val previous = tokens.getOrNull(index - 1) ?: return false
        if (previous.end != tokens[index].start) return false
        if (month.matches(previous.surface)) return true
        val number = tokens.getOrNull(index - 2) ?: return false
        return previous.surface == "月" && number.end == previous.start && month.matches(number.surface + "月")
    }

    // Sudachi JoinNumericPlugin can mark a whole numeral OOV. Synthesize only after
    // counter matching, so 一人, 二十歳 and other contextual readings take precedence.
    private fun FuriganaToken.withNumberReading(): FuriganaToken {
        if (!reading.isNullOrBlank() && reading.trim() != "*") return this
        val kana = KanjiNumberReader.read(surface) ?: return this
        return copy(reading = kana)
    }

    fun normalize(tokens: List<FuriganaToken>): List<FuriganaToken> = buildList<FuriganaToken> {
        var i = 0
        while (i < tokens.size) {
            val token = tokens[i]
            val following = tokens.getOrNull(i + 1)
            val first = conversationalReading(token, following)?.let { token.copy(reading = it) } ?: token
            var next = i + 1
            var surface = first.surface
            // IPADIC can label 月 as an ordinary noun in 何月.
            if (first.surface == "何" && (first.number() || first.pronoun()) &&
                following != null && following.start == first.end && "何" + following.surface in special
            ) {
                surface += following.surface
                next++
            } else if (first.number()) {
                while (next < tokens.size && tokens[next].start == tokens[next - 1].end && tokens[next].number()) next++
                val suffix = tokens.getOrNull(next)
                if (suffix != null && suffix.start == tokens[next - 1].end &&
                    (suffix.counter() || first.surface == "何" && suffix.surface == "本" && suffix.pos == "接頭辞")
                ) {
                    next++
                    surface = tokens.subList(i, next).joinToString("") { it.surface }
                }
            }
            // Core keeps 何時頃 together while IPADIC gives standalone 頃 the reading コロ.
            if (surface == "何時") {
                val around = tokens.getOrNull(next)
                if (around != null && around.start == tokens[next - 1].end && around.surface == "頃") {
                    surface += around.surface
                    next++
                }
            }
            // Some dictionaries return digits and the suffix as a single token.
            val suffixReading = suffixReadings[first.surface.takeLast(1)]
            if (suffixReading != null && arabic.matches(first.surface.dropLast(1))) {
                add(first.copy(surface = first.surface.dropLast(1), reading = null))
                add(first.copy(surface = first.surface.takeLast(1), reading = suffixReading, start = first.end - 1))
                i++
                continue
            }
            val previous = lastOrNull()?.takeIf { it.end == first.start }
            val afterDigits = previous != null && arabic.matches(previous.surface)
            val afterHour = previous != null && (previous.surface in hours ||
                previous.surface == "時" && getOrNull(size - 2)?.let {
                    it.end == previous.start && arabic.matches(it.surface)
                } == true)
            // Mode C sometimes supplies a complete word. Preserve lexical readings such as 日本.
            val reading = when {
                afterDigits && surface in suffixReadings -> suffixReadings[surface]
                surface == "十分" -> if (afterHour) "じゅっぷん" else null
                surface == "一日" && afterMonth(tokens, i) -> "ついたち"
                surface == "一日" -> first.reading?.takeIf {
                    first.surface == surface && it.isNotBlank() && it != "*"
                } ?: "いちにち"
                surface == "何時頃" || surface == "何時ごろ" -> "なんじごろ"
                surface == "何時" -> timeReading(tokens, next)
                surface in special -> special[surface]
                next > i + 1 -> regular(surface)
                // Core can return a single lexical token even for 一回, 何本 or 三軒.
                first.pos == "名詞" && surface.length == 2 && surface.first() in "一三六八十百千何" ->
                    regular(surface)
                else -> null
            }
            if (reading != null) add(first.copy(surface = surface, reading = reading))
            else {
                add(first.withNumberReading())
                for (index in i + 1 until next) add(tokens[index].withNumberReading())
            }
            i = next
        }
    }

    private fun regular(surface: String): String? {
        val unit = surface.takeLast(1)
        val counter = counters[unit] ?: return null
        val number = surface.dropLast(1)
        val last = number.last()
        val base = numbers[last] ?: return null
        // Avoid applying 一人/二人 and other isolated exceptions to the tail of a larger number.
        val prefix = when {
            number.length == 1 -> ""
            number.length == 2 && last == '十' && number.first() in "二三四五六七八九" -> numbers.getValue(number.first())
            number.length == 3 && number.startsWith("二十") && last in digits -> "にじゅう"
            number.length == 2 && number.first() == '十' && last in digits -> "じゅう"
            else -> return null
        }
        val hRow = counter.first() in "はひふほ"
        val geminate = last in "一八十" || last in "六百" && (hRow || counter.startsWith("か") || counter.startsWith("け") || unit == "個")
        val n = if (geminate) base.dropLast(1) + "っ" else base
        val ending = when {
            (unit == "泊" || unit == "発") && last in "三千何" -> "ぱ" + counter.drop(1)
            unit == "分" && (geminate || last in "三四千何") -> "ぷん"
            hRow && geminate -> (counter.first() + 2) + counter.drop(1)
            hRow && last in "三千何" -> (counter.first() + 1) + counter.drop(1)
            unit == "階" && last in "三何" -> "がい"
            unit == "軒" && last in "三千何" -> "げん"
            else -> counter
        }
        return prefix + n + ending
    }
}
