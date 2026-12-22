package moe.antimony.hoshi.features.reader.furigana

/** Read the written units directly, without parsing the value into a fixed-size integer. */
internal object KanjiNumberReader {
    private val digits = mapOf(
        '〇' to "れい", '零' to "れい", '一' to "いち", '二' to "に", '三' to "さん",
        '四' to "よん", '五' to "ご", '六' to "ろく", '七' to "なな", '八' to "はち", '九' to "きゅう",
    )

    fun read(surface: String): String? {
        if (surface.isEmpty()) return null
        val result = StringBuilder()
        var i = 0
        while (i < surface.length) {
            val current = surface[i++]
            val next = surface.getOrNull(i)
            val digit = digits[current]
            // Consecutive digits (e.g. 二〇二六) are spoken individually. Only a digit
            // immediately before a unit can alter that unit's pronunciation.
            val unit = if (digit != null && next != null && next in "十百千") {
                i++
                next
            } else if (digit != null) {
                result.append(when {
                    next == '兆' && current == '一' -> "いっ"
                    next == '兆' && current == '八' -> "はっ"
                    else -> digit
                })
                continue
            } else current

            val prefix = if (current == '一') "" else digit.orEmpty()
            result.append(when (unit) {
                '十' -> prefix + if (surface.getOrNull(i) == '兆') "じゅっ" else "じゅう"
                '百' -> when (current) {
                    '三' -> "さんびゃく"
                    '六' -> "ろっぴゃく"
                    '八' -> "はっぴゃく"
                    else -> prefix + "ひゃく"
                }
                '千' -> when (current) {
                    '一' -> "いっせん"
                    '三' -> "さんぜん"
                    '八' -> "はっせん"
                    else -> prefix + "せん"
                }
                '万' -> "まん"
                '億' -> "おく"
                '兆' -> "ちょう"
                else -> return null
            })
        }
        return result.toString()
    }
}
