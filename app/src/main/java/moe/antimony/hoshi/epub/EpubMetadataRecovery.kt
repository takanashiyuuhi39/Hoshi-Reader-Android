package moe.antimony.hoshi.epub

import java.io.File
import java.net.URI
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Entities
import org.jsoup.parser.Parser

/**
 * Only used after a native XML entity error. Give rbook a temporary metadata tree
 * with the same relative paths. Never rewrite the ZIP, extracted chapters or CSS.
 */
internal fun stageEpubMetadata(root: File, scratch: File) {
    val source = root.canonicalFile
    val destination = scratch.canonicalFile
    val staged = mutableSetOf<String>()

    fun relative(base: String, href: String): String? {
        val uri = runCatching { URI(href.trim().replace(" ", "%20")) }.getOrNull() ?: return null
        val path = uri.path ?: return null
        if (uri.isAbsolute || uri.rawAuthority != null || path.isBlank() || path.startsWith('/')) return null
        val resolved = (File(base).parentFile?.resolve(path) ?: File(path)).normalize()
        if (resolved.isAbsolute || resolved.invariantSeparatorsPath.startsWith("../")) return null
        return resolved.invariantSeparatorsPath
    }

    fun stage(path: String): Document {
        val input = requireNotNull(source.safeChildFile(path)?.takeIf(File::isFile))
        val output = requireNotNull(destination.safeChildFile(path))
        // Jsoup's XML parser does not fetch external DTDs. XML output escapes
        // raw ampersands and preserves namespace prefixes and mixed-case names.
        val document = input.inputStream().use { Jsoup.parse(it, null, "", Parser.xmlParser()) }
        document.outputSettings().syntax(Document.OutputSettings.Syntax.xml)
            .charset(Charsets.UTF_8).escapeMode(Entities.EscapeMode.xhtml).prettyPrint(false)
        document.charset(Charsets.UTF_8)
        output.parentFile!!.mkdirs()
        output.writeText(document.outerHtml())
        return document
    }

    val container = stage("META-INF/container.xml")
    val opf = container.getElementsByTag("rootfile")
        .first { it.attr("media-type") == "application/oebps-package+xml" }
    val packagePath = requireNotNull(relative("", opf.attr("full-path")))
    val metadata = stage(packagePath)
    val ncxId = metadata.getElementsByTag("spine").first()?.attr("toc").orEmpty()
    for (item in metadata.getElementsByTag("item")) {
        val nav = item.attr("properties").split(' ', '\t', '\r', '\n').contains("nav")
        if (!nav && (ncxId.isEmpty() || item.id() != ncxId)) continue
        val path = relative(packagePath, item.attr("href")) ?: continue
        if (staged.add(path)) stage(path)
    }
}
