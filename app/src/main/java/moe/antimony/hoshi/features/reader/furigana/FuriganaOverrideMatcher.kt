package moe.antimony.hoshi.features.reader.furigana

import java.security.MessageDigest
import java.util.TreeMap

/** Immutable per-book snapshot. Ignore timestamps, shadowed rules and other books. */
internal class FuriganaOverrideMatcher(rules: List<FuriganaOverrideRule>, bookId: String?) {
    private val effective = rules.filter { it.bookId == null || it.bookId == bookId }
        .sortedWith(compareBy<FuriganaOverrideRule> { it.bookId == null }
            .thenByDescending { it.surface.length }.thenBy { it.surface })
        .distinctBy { it.surface }
        .map { it.normalized() }

    val fingerprint: String? = if (effective.isEmpty()) null else MessageDigest.getInstance("SHA-256").run {
        for (rule in effective) {
            update(if (rule.bookId == null) 0.toByte() else 1.toByte())
            update((rule.surface.length.toString() + ":" + rule.surface + ":" + rule.reading + ";").toByteArray())
        }
        digest().joinToString("") { "%02x".format(it) }
    }

    fun exact(text: String) = effective.firstOrNull { it.surface == text }

    fun readings(text: String, automatic: (String) -> List<RubySpan>): List<RubySpan> {
        if (effective.isEmpty()) return automatic(text)
        // Reserve higher-priority intervals first, even if a global match begins earlier.
        val matches = TreeMap<Int, FuriganaOverrideRule>()
        for (rule in effective) {
            var from = 0
            while (from < text.length) {
                val at = text.indexOf(rule.surface, from)
                if (at < 0) break
                val end = at + rule.surface.length
                val previous = matches.lowerEntry(end)
                if (previous == null || previous.key + previous.value.surface.length <= at) {
                    matches[at] = rule
                    from = end
                } else {
                    from = previous.key + previous.value.surface.length
                }
            }
        }
        if (matches.isEmpty()) return automatic(text)
        val spans = mutableListOf<RubySpan>()
        var cursor = 0
        fun gap(end: Int) {
            if (cursor >= end) return
            for (span in automatic(text.substring(cursor, end))) {
                spans += span.copy(start = cursor + span.start, end = cursor + span.end)
            }
        }
        for ((at, rule) in matches) {
            gap(at)
            spans += overrideSpans(rule.surface, rule.reading, at)
            cursor = at + rule.surface.length
        }
        gap(text.length)
        return spans
    }
}

internal fun overrideSpans(surface: String, reading: String, start: Int = 0): List<RubySpan> {
    val kana = reading.trim().hiragana()
    if (surface.isBlank() || kana.isEmpty() || !validOverrideReading(kana)) return emptyList()
    return splitOkurigana(surface, kana, start).ifEmpty {
        // Explicit readings may cover names spelled without kanji or irregular spellings.
        listOf(RubySpan(start, start + surface.length, kana))
    }
}

internal fun renderReading(text: String, spans: List<RubySpan>, preview: Boolean): String = buildString {
    var cursor = 0
    for (span in spans) {
        append(text, cursor, span.start)
        if (preview) append(text, span.start, span.end).append('(')
        append(span.reading)
        if (preview) append(')')
        cursor = span.end
    }
    append(text, cursor, text.length)
}
