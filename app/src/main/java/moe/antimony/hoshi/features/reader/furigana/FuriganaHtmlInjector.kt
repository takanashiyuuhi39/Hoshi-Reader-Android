package moe.antimony.hoshi.features.reader.furigana

import org.jsoup.nodes.CDataNode
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser

internal class FuriganaHtmlInjector(
    private val overrides: FuriganaOverrideMatcher?,
    private val readings: (String) -> List<RubySpan>,
) {
    constructor(readings: (String) -> List<RubySpan>) : this(null, readings)

    val overrideFingerprint get() = overrides?.fingerprint
    fun fingerprintFor(path: String) = overrides?.fingerprintFor(path)

    // Split only automatic gaps, never an override that straddles a tokenizer chunk.
    private fun automatic(text: String): List<RubySpan> = buildList {
        var from = 0
        while (from < text.length) {
            var end = minOf(text.length, from + 2048)
            if (end < text.length && text[end].isLowSurrogate()) end--
            val part = text.substring(from, end)
            if (part.any { it.isKanji() }) {
                for (span in readings(part)) add(span.copy(start = from + span.start, end = from + span.end))
            }
            from = end
        }
    }

    fun spans(text: String, path: String? = null, nodeOffset: Int = 0) =
        overrides?.readings(text, path, nodeOffset, ::automatic) ?: automatic(text)

    // Locate text with the parser, but splice into the source. Reserializing can change
    // whitespace, XML declarations, self-closing tags, namespace prefixes and entities.
    fun inject(source: String, xhtml: Boolean, path: String = ""): String {
        val parser = if (xhtml) Parser.xmlParser() else Parser.htmlParser()
        val doc = parser.setTrackPosition(true).parseInput(source, "")
        val body = doc.selectFirst("body") ?: return source
        val out = StringBuilder(source.length)
        var cursor = 0
        var chapterOffset = 0
        body.forEachNode { node ->
            if (node !is TextNode || node is CDataNode) return@forEachNode
            if (protectedAncestor(node.parent())) return@forEachNode
            val nodeOffset = chapterOffset
            if (overrides != null) chapterOffset += node.wholeText.furiganaLength()
            val range = node.sourceRange()
            if (!range.isTracked || range.startPos() < cursor) return@forEachNode
            val raw = source.substring(range.startPos(), range.endPos())
            // Never splice across a markup boundary.
            if ('<' in raw) return@forEachNode
            for (span in sourceSpans(raw, path, nodeOffset)) {
                val start = range.startPos() + span.start
                val end = range.startPos() + span.end
                require(start >= cursor && end > start && span.end <= raw.length)
                out.append(source, cursor, start).append("<ruby class=\"hoshi-auto-furigana\">")
                    .append(source, start, end).append("<rt>").append(span.reading).append("</rt></ruby>")
                cursor = end
            }
        }
        return if (cursor == 0) source else out.append(source, cursor, source.length).toString()
    }

    private fun sourceSpans(raw: String, path: String, nodeOffset: Int): List<RubySpan> {
        if (fingerprintFor(path) == null) return textRuns.findAll(raw).flatMap { part ->
            automatic(part.value).map { span ->
                RubySpan(part.range.first + span.start, part.range.first + span.end, span.reading)
            }
        }.toList()
        if ('&' !in raw) return spans(raw, path, nodeOffset)

        // Match WebView text, then splice at original boundaries, never inside an entity.
        val decoded = StringBuilder()
        val offsets = IntArray(raw.length + 1)
        var cursor = 0
        fun copyUntil(end: Int) {
            while (cursor < end) {
                decoded.append(raw[cursor++])
                offsets[decoded.length] = cursor
            }
        }
        for (entity in entityPattern.findAll(raw)) {
            copyUntil(entity.range.first)
            val value = Parser.unescapeEntities(entity.value, false)
            if (value == entity.value) continue
            decoded.append(value)
            cursor = entity.range.last + 1
            offsets[decoded.length] = cursor
        }
        copyUntil(raw.length)
        return spans(decoded.toString(), path, nodeOffset).mapNotNull {
            val start = offsets[it.start]
            val end = offsets[it.end]
            if ((it.start != 0 && start == 0) || end <= start) null else RubySpan(start, end, it.reading)
        }
    }

    private fun protectedAncestor(parent: Element?): Boolean {
        var current = parent
        while (current != null) {
            if (current.normalName().substringAfterLast(':') in protectedTags) return true
            current = current.parent()
        }
        return false
    }

    private val protectedTags = setOf(
        "ruby", "rt", "rp", "script", "style", "noscript", "template", "textarea",
        "code", "pre", "svg", "math", "iframe", "title",
    )
    private val entityPattern = Regex("""&(?:#[0-9]+|#[xX][0-9a-fA-F]+|[a-zA-Z][a-zA-Z0-9]*);""")
    private val textRuns = Regex("""[^&;\r\n]+""")
}
