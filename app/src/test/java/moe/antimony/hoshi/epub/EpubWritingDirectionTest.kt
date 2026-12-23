package moe.antimony.hoshi.epub

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EpubWritingDirectionTest {
    @get:Rule val folder = TemporaryFolder()
    private val chapter = EpubChapter("one", "Text/one.xhtml", "application/xhtml+xml", "")

    @Test fun packageSpinePreservesTheUnspecifiedCase() {
        val meta = folder.newFolder("META-INF")
        File(meta, "container.xml").writeText("""<container><rootfiles><rootfile full-path="book.opf"/></rootfiles></container>""")
        for ((value, expected) in listOf("rtl" to true, "ltr" to false, "default" to null, "" to null)) {
            val attribute = if (value.isEmpty()) "" else "page-progression-direction='$value'"
            File(folder.root, "book.opf").writeText("""<package xmlns="http://www.idpf.org/2007/opf"><spine $attribute/></package>""")
            val (_, progression) = folder.root.readPackageHints()
            assertEquals(expected, nativeWritingDirection(progression, listOf(chapter)) { _, _ -> null })
        }
    }

    @Test fun linkedClassAndImportsWorkOnCachedAndFreshOpens() {
        val html = """<html class="vrtl"><head><link rel="stylesheet" href="../css/base.css"/></head><body>文</body></html>"""
        val resources = mapOf(
            chapter.href to html,
            "css/base.css" to """@import "jp.css";""",
            "css/jp.css" to """@import "base.css"; .vrtl { -epub-writing-mode: vertical-rl !important; }""",
        )
        for (source in listOf("", html)) {
            val result = nativeWritingDirection("ltr", listOf(chapter.copy(html = source))) { path, _ -> resources[path] }
            assertEquals(true, result)
        }
    }

    @Test fun ignoreCommentsUnusedClassesAndOutOfBookStyles() {
        val html = """<link rel="stylesheet" href="../../outside.css">
            <style>/* body { writing-mode: vertical-rl } */ .unused { writing-mode: vertical-rl }</style>"""
        assertNull(nativeWritingDirection(null, listOf(chapter.copy(html = html))) { _, _ -> error("outside book") })
        for ((style, expected) in listOf("horizontal-tb" to false, "vertical-rl" to true)) {
            val inline = chapter.copy(html = """<body style="-webkit-writing-mode: $style">文</body>""")
            assertEquals(expected, nativeWritingDirection(null, listOf(inline)) { _, _ -> null })
        }
    }
}
