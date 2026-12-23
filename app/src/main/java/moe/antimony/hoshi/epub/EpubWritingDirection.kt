package moe.antimony.hoshi.epub

import java.io.File
import java.io.IOException
import org.jsoup.Jsoup

private val comments = Regex("""(?s)/\*.*?\*/""")
// ICU rejects an unescaped closing brace even though the JVM accepts it.
private val rules = Regex("""(?:^|(?<=[{}]))([^{}]+)\{([^{}]*)\}""")
private val imports = Regex("""(?i)@import\s+(?:url\(\s*)?["']?([^'"\s);]+)""")
private val writingMode = Regex(
    """(?i)(?:^|;)\s*(?:-webkit-|-epub-)?writing-mode\s*:\s*(vertical-rl|horizontal-tb)\s*(?:!important\s*)?(?=;|$)""",
)

// Probe only the heads of representative spine documents, even on a cached open.
// Never evaluate arbitrary publisher selectors or follow URLs outside the manifest.
internal fun nativeWritingDirection(
    progression: String?,
    chapters: List<EpubChapter>,
    read: (String, Int) -> String?,
): Boolean? {
    val direction = progression?.trim()?.lowercase()
    if (direction == "rtl") return true
    val fallback = false.takeIf { direction == "ltr" }
    val styles = mutableMapOf<String, String>()
    fun load(path: String, limit: Int): String? = try {
        read(path, limit)
    } catch (_: IOException) {
        null
    }

    for (chapter in chapters) {
        val html = chapter.html.take(16384).takeIf { it.isNotBlank() } ?: load(chapter.href, 16384) ?: continue
        if (!html.contains("writing-mode", true) && !html.contains("stylesheet", true) &&
            !html.contains("@import", true)
        ) continue
        val document = Jsoup.parse(html)
        val roots = listOfNotNull(document.selectFirst("html"), document.body())
        val selectors = mutableSetOf(":root", "*", "html", "body", "html body")
        for (root in roots) {
            val inline = writingMode.findAll(root.attr("style")).lastOrNull()
            if (inline != null) return inline.groupValues[1].equals("vertical-rl", true)
            for (suffix in root.classNames().map { ".$it" } + listOfNotNull(root.id().takeIf { it.isNotEmpty() }?.let { "#$it" })) {
                selectors += suffix
                selectors += root.tagName() + suffix
            }
        }
        val visited = mutableSetOf<String>()
        fun sheet(base: String, href: String): String? {
            if (href.isBlank() || href.startsWith('/') || ':' in href || '\\' in href) return null
            val file = File(base).resolveSibling(href.substringBefore('?').substringBefore('#')).normalize()
            if (file.isAbsolute || file.invariantSeparatorsPath.startsWith("../")) return null
            val path = file.invariantSeparatorsPath
            if (!visited.add(path) || visited.size > 12) return null
            val css = styles.getOrPut(path) { load(path, 65536).orEmpty().replace(comments, "") }
            return css + imports.findAll(css).joinToString("") { sheet(path, it.groupValues[1]).orEmpty() }
        }
        for (element in document.select("style, link[href]")) {
            val css = if (element.tagName() == "style") {
                val text = element.data().replace(comments, "")
                text + imports.findAll(text).joinToString("") { sheet(chapter.href, it.groupValues[1]).orEmpty() }
            } else {
                if (!element.attr("rel").equals("stylesheet", true)) continue
                sheet(chapter.href, element.attr("href")) ?: continue
            }
            for (rule in rules.findAll(css)) {
                if (rule.groupValues[1].substringAfterLast(';').split(',').none { it.trim() in selectors }) continue
                val mode = writingMode.findAll(rule.groupValues[2]).lastOrNull() ?: continue
                return mode.groupValues[1].equals("vertical-rl", true)
            }
        }
    }
    return fallback
}
