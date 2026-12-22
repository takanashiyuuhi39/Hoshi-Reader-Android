package moe.antimony.hoshi.features.reader.furigana

internal data class FuriganaToken(
    val surface: String,
    val reading: String?,
    val pos: String,
    val detail: String,
    val start: Int,
) {
    val end get() = start + surface.length
}

internal fun interface JapaneseFuriganaTokenizer {
    fun tokenize(text: String): List<FuriganaToken>

    fun readings(text: String): List<RubySpan> =
        CounterReadingNormalizer.normalize(tokenize(text)).flatMap { token ->
            if (!text.startsWith(token.surface, token.start)) emptyList()
            else {
                // UniDic tags pronouns directly. IPADIC uses 名詞 / 代名詞.
                val pronoun = token.pos == "代名詞" ||
                    (token.pos == "名詞" && token.detail.substringBefore(',') == "代名詞")
                val reading = if (token.surface == "私" && pronoun) "わたし" else token.reading
                splitOkurigana(token.surface, reading, token.start)
            }
        }
}
