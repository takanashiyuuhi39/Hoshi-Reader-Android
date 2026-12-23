package moe.antimony.hoshi.epub

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EpubWritingDirectionTest {
    @get:Rule val folder = TemporaryFolder()
    private val chapter = EpubChapter("one", "Text/one.xhtml", "application/xhtml+xml", "")

    @Test fun directionPatternsEscapeLiteralBracesOnAndroid() {
        // Inspect the actual Kotlin patterns, including multiline literals. The JVM
        // accepts a stray closing brace that fails during class initialization on ART.
        val owner = Class.forName("moe.antimony.hoshi.epub.EpubWritingDirectionKt")
        val patterns = owner.declaredFields.filter { it.type == Regex::class.java }
        assertTrue(patterns.isNotEmpty())
        for (field in patterns) {
            field.isAccessible = true
            val pattern = (field.get(null) as Regex).pattern
            var escaped = false
            var inClass = false
            for (char in pattern) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '[' -> inClass = true
                    char == ']' && inClass -> inClass = false
                    !inClass && char in "{}]" -> fail("Unescaped $char in " + field.name + ": " + pattern)
                }
            }
        }
    }

    @Test fun adjacentCssBlocksAndNestedMediaRulesKeepTheirBoundaries() {
        val css = "@media screen { p { color: red } body { writing-mode: vertical-rl } }"
        val source = chapter.copy(html = "<style>$css</style><body>文</body>")
        assertEquals(true, nativeWritingDirection("ltr", listOf(source)) { _, _ -> null })
    }

    @Test fun layoutProbeFailuresCannotBlockOpeningOrImport() {
        assertNull(optionalEpubDirection { throw ExceptionInInitializerError("bad platform regex") })
        assertNull(optionalEpubDirection { throw NoClassDefFoundError("failed initializer") })
        assertNull(optionalEpubDirection { throw IllegalArgumentException("invalid CSS") })
        assertNull(optionalEpubDirection {
            nativeWritingDirection(null, listOf(chapter)) { _, _ -> throw java.io.IOException("bad XHTML") }
        })
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            optionalEpubDirection { throw java.util.concurrent.CancellationException() }
        }
    }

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
