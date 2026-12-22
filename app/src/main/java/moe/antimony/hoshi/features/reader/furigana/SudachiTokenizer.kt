package moe.antimony.hoshi.features.reader.furigana

import com.worksap.nlp.sudachi.Config
import com.worksap.nlp.sudachi.Dictionary
import com.worksap.nlp.sudachi.Tokenizer
import java.io.File

internal interface DictionaryTokenizer : JapaneseFuriganaTokenizer, AutoCloseable

internal class SudachiTokenizer(file: File) : DictionaryTokenizer {
    init {
        require(file.length() >= 272) { "Truncated Sudachi dictionary" }
    }

    private val dictionary = Dictionary.load(Config.defaultConfig().systemDictionary(file.toPath()))

    // Dictionary is shared. Each text run owns its mutable Mode C tokenizer.
    @Suppress("DEPRECATION")
    override fun tokenize(text: String): List<FuriganaToken> =
        dictionary.create().tokenize(Tokenizer.SplitMode.C, text).map { word ->
            val pos = word.partOfSpeech()
            FuriganaToken(text.substring(word.begin(), word.end()), word.readingForm().takeUnless { word.isOOV },
                pos[0], pos[1] + "," + pos[2], word.begin())
        }

    override fun close() = dictionary.close()
}
