package moe.antimony.hoshi.features.reader.furigana

import com.atilika.kuromoji.ipadic.Tokenizer
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class KuromojiTokenizer @Inject constructor() : JapaneseFuriganaTokenizer {
    private val tokenizer by lazy { Tokenizer() }

    override fun tokenize(text: String) = tokenizer.tokenize(text).map { token ->
        FuriganaToken(token.surface, if (token.isKnown) token.reading else null, token.partOfSpeechLevel1,
            token.partOfSpeechLevel2 + "," + token.partOfSpeechLevel3, token.position)
    }
}
