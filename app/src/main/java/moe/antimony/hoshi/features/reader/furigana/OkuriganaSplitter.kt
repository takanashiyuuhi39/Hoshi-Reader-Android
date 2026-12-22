package moe.antimony.hoshi.features.reader.furigana

internal data class RubySpan(val start: Int, val end: Int, val reading: String)

internal fun Char.isKanji(): Boolean = this in '\u4e00'..'\u9fff' || this in '\u3400'..'\u4dbf' || this == '々' || this == '〇'

internal fun String.hiragana(): String = buildString(length) {
    for (c in this@hiragana) append(if (c in 'ァ'..'ヶ') c - 0x60 else c)
}

private val kanaRun = Regex("[ぁ-ゖー]+")

/** Surface offsets stay in UTF-16. Katakana folding changes neither offsets nor the book text. */
internal fun splitOkurigana(surface: String, reading: String?, position: Int = 0): List<RubySpan> {
    if (reading.isNullOrBlank() || reading == "*") return emptyList()
    val start = surface.indexOfFirst { it.isKanji() }
    if (start < 0) return emptyList()
    val end = surface.indexOfLast { it.isKanji() } + 1
    val kana = reading.hiragana()
    if (!kanaRun.matches(kana)) return emptyList()
    val normalized = surface.hiragana()
    val readingEnd = kana.length - (surface.length - end)
    if (start >= readingEnd || !kana.startsWith(normalized.take(start)) ||
        !kana.endsWith(normalized.substring(end))
    ) return emptyList()

    val stem = normalized.substring(start, end)
    val pronunciation = kana.substring(start, readingEnd)
    fun wholeStem() = listOf(RubySpan(position + start, position + end, pronunciation))
    if (stem.all { it.isKanji() }) return wholeStem()
    if (stem.any { !it.isKanji() && it !in 'ぁ'..'ゖ' && it != 'ー' }) return wholeStem()

    // Each anchor separates two nonempty kanji runs. Placing it as early as possible
    // leaves the most room for later anchors; the reverse pass gives the latest
    // legal positions. Any difference proves there are two complete alignments.
    val anchors = kanaRun.findAll(stem).toList()
    val earliest = IntArray(anchors.size)
    var left = 0
    for ((i, anchor) in anchors.withIndex()) {
        val at = pronunciation.indexOf(anchor.value, left + 1)
        if (at < 0) return wholeStem()
        earliest[i] = at
        left = at + anchor.value.length
    }
    if (left >= pronunciation.length) return wholeStem()
    var right = pronunciation.length
    for (i in anchors.indices.reversed()) {
        val value = anchors[i].value
        val at = pronunciation.lastIndexOf(value, right - value.length - 1)
        if (at != earliest[i]) return wholeStem()
        right = at
    }

    val base = position + start
    return buildList {
        var surfaceStart = 0
        var readingStart = 0
        for ((i, anchor) in anchors.withIndex()) {
            add(RubySpan(base + surfaceStart, base + anchor.range.first, pronunciation.substring(readingStart, earliest[i])))
            surfaceStart = anchor.range.last + 1
            readingStart = earliest[i] + anchor.value.length
        }
        add(RubySpan(base + surfaceStart, position + end, pronunciation.substring(readingStart)))
    }
}
