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
            else splitOkurigana(token.surface, token.reading, token.start)
        }
}
