package moe.antimony.hoshi.features.reader.furigana

import org.jsoup.nodes.CDataNode
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser

internal class FuriganaHtmlInjector(private val readings: (String) -> List<RubySpan>) {
    // Locate text with the parser, but splice into the source. Reserializing can change
    // whitespace, XML declarations, self-closing tags, namespace prefixes and entities.
    fun inject(source: String, xhtml: Boolean): String {
        val parser = if (xhtml) Parser.xmlParser() else Parser.htmlParser()
        val doc = parser.setTrackPosition(true).parseInput(source, "")
        val body = doc.selectFirst("body") ?: return source
        val out = StringBuilder(source.length)
        var cursor = 0
        body.forEachNode { node ->
            if (node !is TextNode || node is CDataNode || !node.wholeText.any { it.isKanji() }) return@forEachNode
            if (protectedAncestor(node.parent())) return@forEachNode
            val range = node.sourceRange()
            if (!range.isTracked || range.startPos() < cursor) return@forEachNode
            val raw = source.substring(range.startPos(), range.endPos())
            // Never tokenize entity names or splice across an entity or markup boundary.
            if ('<' in raw) return@forEachNode
            for (part in textRuns.findAll(raw)) {
                if (part.value.none { it.isKanji() }) continue
                val offset = range.startPos() + part.range.first
                for (span in readings(part.value)) {
                    val start = offset + span.start
                    val end = offset + span.end
                    require(start >= cursor && end > start && span.end <= part.value.length)
                    out.append(source, cursor, start).append("<ruby class=\"hoshi-auto-furigana\">")
                        .append(source, start, end).append("<rt>").append(span.reading).append("</rt></ruby>")
                    cursor = end
                }
            }
        }
        return if (cursor == 0) source else out.append(source, cursor, source.length).toString()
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
    private val textRuns = Regex("""[^&;\r\n]{1,2048}""")
}
