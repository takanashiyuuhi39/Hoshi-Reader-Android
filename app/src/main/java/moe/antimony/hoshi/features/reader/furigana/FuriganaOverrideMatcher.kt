package moe.antimony.hoshi.features.reader.furigana

import java.security.MessageDigest
import java.util.TreeMap

/** Immutable per-book snapshot. Ignore timestamps, shadowed rules and other books. */
internal class FuriganaOverrideMatcher(rules: List<FuriganaOverrideRule>, bookId: String?) {
    private val effective = rules.filter { it.bookId == null || it.bookId == bookId }
        .sortedWith(compareBy<FuriganaOverrideRule> { it.scope }
            .thenByDescending { it.surface.length }.thenBy { it.surface }
            .thenBy { it.chapterPath }.thenBy { it.textOffset })
        .distinctBy { it.surface to it.anchor }
        .map { it.normalized() }

    val fingerprint = digest(effective)
    private val shared = effective.filter { it.anchor == null }
    private val sharedHash = digest(shared)
    private val chapterHashes = effective.mapNotNull { it.chapterPath }.distinct().associateWith { path ->
        digest(effective.filter { it.chapterPath == path || it.chapterPath == null })
    }

    fun fingerprintFor(path: String) = chapterHashes[path] ?: sharedHash

    private fun digest(rules: List<FuriganaOverrideRule>): String? = if (rules.isEmpty()) null else MessageDigest.getInstance("SHA-256").run {
        for (rule in rules) {
            update(rule.scope.ordinal.toByte())
            rule.anchor?.let {
                update((it.chapterPath.length.toString() + ":" + it.chapterPath + ":" + it.textOffset + ";").toByteArray())
            }
            update((rule.surface.length.toString() + ":" + rule.surface + ":" + rule.reading + ";").toByteArray())
        }
        digest().joinToString("") { "%02x".format(it) }
    }

    fun exact(text: String, anchor: FuriganaAnchor? = null) = effective.firstOrNull {
        it.surface == text && (it.anchor == null || it.anchor == anchor)
    }

    fun readings(
        text: String, path: String? = null, nodeOffset: Int = 0, automatic: (String) -> List<RubySpan>,
    ): List<RubySpan> {
        if (effective.isEmpty()) return automatic(text)
        // Reserve higher-priority intervals first, even if a global match begins earlier.
        val matches = TreeMap<Int, FuriganaOverrideRule>()
        for (rule in effective) {
            val anchor = rule.anchor
            if (anchor != null && anchor.chapterPath != path) continue
            var from = 0
            if (anchor != null) {
                val relative = anchor.textOffset - nodeOffset
                if (relative !in text.indices) continue
                var count = 0
                while (from < text.length && count < relative) {
                    if (!text[from++].isFormattingSpace()) count++
                }
                while (from < text.length && text[from].isFormattingSpace()) from++
                if (!text.startsWith(rule.surface, from)) continue
            }
            while (from < text.length) {
                val at = if (anchor != null) from else text.indexOf(rule.surface, from)
                if (at < 0) break
                val end = at + rule.surface.length
                val previous = matches.lowerEntry(end)
                if (previous == null || previous.key + previous.value.surface.length <= at) {
                    matches[at] = rule
                    from = end
                } else {
                    from = previous.key + previous.value.surface.length
                }
                if (anchor != null) break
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

// Same UTF-16 metric as selection.js. Ignore HTML formatting whitespace and all ruby readings.
private fun Char.isFormattingSpace() = this in " \t\r\n\u000C"
internal fun String.furiganaLength() = count { !it.isFormattingSpace() }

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
