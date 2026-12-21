package moe.antimony.hoshi.features.reader.furigana

import com.atilika.kuromoji.ipadic.Tokenizer
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class KuromojiTokenizer @Inject constructor() {
    private val tokenizer by lazy { Tokenizer() }

    fun readings(text: String): List<RubySpan> = tokenizer.tokenize(text).flatMap { token ->
        if (!token.isKnown || !text.startsWith(token.surface, token.position)) emptyList()
        else splitOkurigana(token.surface, token.reading, token.position)
    }
}
