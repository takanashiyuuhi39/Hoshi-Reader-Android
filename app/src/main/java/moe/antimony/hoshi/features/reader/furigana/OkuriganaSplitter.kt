package moe.antimony.hoshi.features.reader.furigana

internal data class RubySpan(val start: Int, val end: Int, val reading: String)

internal fun Char.isKanji(): Boolean = this in '\u4e00'..'\u9fff' || this in '\u3400'..'\u4dbf' || this == '々'

/** Offsets are UTF-16 positions within the original text node, never normalized text. */
internal fun splitOkurigana(surface: String, reading: String?, position: Int = 0): RubySpan? {
    if (reading.isNullOrBlank() || reading == "*" || surface.none { it.isKanji() }) return null
    val kana = reading.map { if (it in 'ァ'..'ヶ') it - 0x60 else it }.joinToString("")
    if (kana.any { it !in 'ぁ'..'ゖ' && it != 'ー' }) return null
    val start = surface.indexOfFirst { it !in 'ぁ'..'ゖ' }
    val end = surface.indexOfLast { it !in 'ぁ'..'ゖ' } + 1
    val readingEnd = kana.length - (surface.length - end)
    if (start >= readingEnd || !kana.startsWith(surface.take(start)) || !kana.endsWith(surface.substring(end))) return null
    // Internal kana belong to the stem (取り戻す → 取り戻 / とりもど).
    return RubySpan(position + start, position + end, kana.substring(start, readingEnd))
}
