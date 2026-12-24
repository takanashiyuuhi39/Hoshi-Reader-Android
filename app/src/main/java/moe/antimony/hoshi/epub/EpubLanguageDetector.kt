package moe.antimony.hoshi.epub

import org.jsoup.Jsoup
import java.util.Locale

internal enum class EpubTextLanguage(val skipFurigana: Boolean) {
    Japanese(false), Chinese(true), Other(true), Unknown(false),
}

private const val MaxSourceChars = 64 * 1024
private const val SampleSize = 2000

internal fun detectEpubLanguage(book: EpubBook): EpubTextLanguage {
    // Long spine entries are usually prose. Limit both file reads and HTML parsing,
    // including when opening an old book with only chapter counts in memory.
    val candidates = book.chapters.asSequence()
        .filter { it.linear && it.mediaType.isHtmlMediaType() && !it.frontMatter() }
        .distinctBy { it.href }
        .sortedByDescending { book.bookInfo.chapterInfo[it.href]?.chapterCount ?: it.html.length }
        .take(8)
    val samples = mutableListOf<String>()
    for (chapter in candidates) {
        val source = if (chapter.html.isNotEmpty()) chapter.html.take(MaxSourceChars) else {
            val root = book.rootDirectory ?: continue
            val file = root.canonicalFile.safeChildFile(chapter.href) ?: return EpubTextLanguage.Unknown
            file.bufferedReader().use { reader ->
                val buffer = CharArray(MaxSourceChars)
                var size = 0
                while (size < buffer.size) {
                    val n = reader.read(buffer, size, buffer.size - size)
                    if (n <= 0) break
                    size += n
                }
                String(buffer, 0, size)
            }
        }
        val body = Jsoup.parse(source).body()
        body.select("script, style, rt, rp, nav, noscript, template, [hidden]").remove()
        if (body.attr("epub:type").split(' ').any { it in frontMatterTypes }) continue
        val text = body.text().asSequence().filter { it.isLetter() }.take(SampleSize).joinToString("")
        if (text.length >= 24) samples += text
        if (samples.size == 4) break
    }

    // Round-robin sampling prevents a single long chapter dominating the result.
    var kana = 0
    var han = 0
    var total = 0
    sample@ for (i in 0 until (samples.maxOfOrNull { it.length } ?: 0)) {
        for (text in samples) {
            when (text.getOrNull(i) ?: continue) {
                in '\u3040'..'\u309f', in '\u30a0'..'\u30ff', in '\uff66'..'\uff9f' -> kana++
                in '\u4e00'..'\u9fff', in '\u3400'..'\u4dbf' -> han++
            }
            if (++total == SampleSize) break@sample
        }
    }
    val cjk = kana + han
    return when {
        cjk < 80 && total < 100 -> metadataLanguage(book.language)
        cjk * 2 >= total && kana * 20 < cjk -> EpubTextLanguage.Chinese
        cjk * 2 >= total && kana >= 10 -> EpubTextLanguage.Japanese
        kana == 0 && cjk * 2 < total -> EpubTextLanguage.Other
        else -> EpubTextLanguage.Unknown
    }
}

private val frontMatterTypes = setOf(
    "cover", "titlepage", "toc", "nav", "contents", "copyright", "copyright-page", "colophon",
    "封面", "目录", "目錄", "目次", "版权", "奥付",
)

private fun EpubChapter.frontMatter(): Boolean {
    if (isGuideToc || properties.orEmpty().split(' ').any { it in frontMatterTypes }) return true
    return listOf(id, href.substringAfterLast('/').substringBeforeLast('.')).any { name ->
        val key = name.lowercase().trimEnd { it.isDigit() || it == '-' || it == '_' }
        key in frontMatterTypes
    }
}

private fun metadataLanguage(value: String?): EpubTextLanguage {
    val primary = Locale.forLanguageTag(value.orEmpty().trim().replace('_', '-')).language
    return when (primary) {
        "ja", "jpn" -> EpubTextLanguage.Japanese
        "zh", "zho", "chi", "cmn", "yue" -> EpubTextLanguage.Chinese
        "", "und", "mul", "zxx", "mis" -> EpubTextLanguage.Unknown
        else -> if (primary in knownLanguages) EpubTextLanguage.Other else EpubTextLanguage.Unknown
    }
}

private val knownLanguages by lazy {
    buildSet {
        for (code in Locale.getISOLanguages()) {
            add(code)
            try {
                add(Locale.forLanguageTag(code).getISO3Language())
            } catch (_: java.util.MissingResourceException) {
                // Some Android locales have no three-letter equivalent.
            }
        }
    }
}
