package moe.antimony.hoshi.features.reader

import java.io.File
import moe.antimony.hoshi.epub.EpubBook
import moe.antimony.hoshi.epub.EpubChapter
import moe.antimony.hoshi.epub.EpubResource
import moe.antimony.hoshi.features.reader.furigana.AutoFuriganaEngine
import moe.antimony.hoshi.features.reader.furigana.FuriganaHtmlInjector
import moe.antimony.hoshi.features.reader.furigana.FuriganaOverrideMatcher
import moe.antimony.hoshi.features.reader.furigana.FuriganaOverrideRule
import moe.antimony.hoshi.features.reader.furigana.RubySpan
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReaderWebResourceBridgeTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test fun visibleAndMeasuredSpineShareRubyWithoutChangingBookOrAuxiliaryHtml() {
        val source = "<html><body>茶</body></html>"
        val media = "application/xhtml+xml"
        val resource = EpubResource(media, source.encodeToByteArray())
        val book = EpubBook("fixture", chapters = listOf(EpubChapter("a", "a.xhtml", media, source)),
            resources = mapOf("a.xhtml" to resource, "other.xhtml" to resource))
        var calls = 0
        val engine = AutoFuriganaEngine(FuriganaHtmlInjector {
            calls++
            listOf(RubySpan(0, 1, "ちゃ"))
        }) { throw it }
        val visible = ReaderWebResourceBridge(book, { null }, engine, measurement = false)
        val pages = ReaderPageMeasurementResources(book, engine) { null }
        val base = "https://appassets.androidplatform.net/epub/"
        val html = visible.resourceForUrl(base + "a.xhtml")!!.data.decodeToString()
        assertTrue(html.contains("hoshi-auto-furigana"))
        assertEquals(html, pages.resourceForUrl(pages.url("/epub/a.xhtml"))!!.data.decodeToString())
        assertEquals(source, visible.resourceForUrl(base + "other.xhtml")!!.data.decodeToString())
        assertEquals(source, ReaderWebResourceBridge(book) { null }.resourceForUrl(base + "a.xhtml")!!.data.decodeToString())
        assertEquals(source, book.readResource("a.xhtml")!!.decodeToString())
        assertFalse(visible.resourceForUrl(READER_BOOK_URL)!!.data.decodeToString().contains("hoshi-auto-furigana"))
        assertEquals(1, calls)
    }

    @Test fun continuousRequestsUseCleanChapterLocalOffsetsAndRejectStaleOrUnsafeUrls() {
        val source = """<html><body><p id="x" onclick="bad()">𠮟&amp; <ruby>後<rt>ご</rt></ruby>後 後茶</p>
            <a href="next.xhtml">abc</a><img src="../cover.jpg"/></body></html>"""
        val chapter = EpubChapter("a", "text/a.xhtml", "application/xhtml+xml", source)
        val book = EpubBook("test", chapters = listOf(
            chapter.copy(href = "text/first.xhtml", html = "<p>別章</p>"), chapter,
            chapter.copy(href = "text/next.xhtml", html = "<p>abc</p>"),
            chapter.copy(href = "../bad.xhtml"),
        ))
        val bridge = ReaderWebResourceBridge(book) { null }
        val global = FuriganaOverrideRule("1", "後", "のち", null, 1)
        val local = global.copy(id = "2", bookId = "book", reading = "ご")
        val single = local.copy(id = "3", chapterPath = chapter.href, textOffset = 4, reading = "あと")
        val calls = mutableListOf<String>()
        fun engine(vararg rules: FuriganaOverrideRule) = AutoFuriganaEngine(
            FuriganaHtmlInjector(FuriganaOverrideMatcher(rules.toList(), "book")) { text ->
                calls.add(text)
                if (text == "茶") listOf(RubySpan(0, 1, "ちゃ")) else emptyList()
            },
        ) { throw it }
        val first = engine(global, local, single)
        val base = READER_BOOK_URL.substringBeforeLast('/') + "/furigana?chapter="
        val url = base + "1&v=" + first.versionFor(chapter.href)
        fun request(value: String) = requireNotNull(bridge.resourceForUrl(value))
        assertEquals(204, request(url).statusCode)
        bridge.continuousFurigana = first
        assertFalse(request(READER_BOOK_URL).data.decodeToString().contains("hoshi-auto-furigana"))
        assertEquals(404, bridge.resourceForUrl(url, "POST", false)?.statusCode)
        assertEquals(404, bridge.resourceForUrl(url, "GET", mainFrame = true)?.statusCode)
        for (bad in listOf("-1", "4", "3", "01", "9999999999", "../1", "%31")) {
            assertEquals(404, request(base + bad + "&v=" + first.versionFor("")).statusCode)
        }
        assertTrue(calls.isEmpty())
        val html = request(url).data.decodeToString()
        assertTrue(html.contains("""<ruby>後<rt>ご</rt></ruby><ruby class="hoshi-auto-furigana">後<rt>ご</rt></ruby>"""))
        assertTrue(html.contains("後<rt>あと</rt>"))
        assertTrue(html.contains("茶<rt>ちゃ</rt>"))
        assertTrue(html.contains("hoshi-chapter-1-x"))
        assertTrue(html.contains("https://appassets.androidplatform.net/epub/cover.jpg"))
        assertTrue(html.contains("https://appassets.androidplatform.net/epub/text/next.xhtml"))
        assertTrue(html.contains("loading=\"lazy\""))
        assertFalse(html.contains("onclick"))
        assertFalse(calls.any { "別章" in it })
        assertEquals(204, request(base + "2&v=" + first.versionFor("text/next.xhtml")).statusCode)
        val second = engine(global, local)
        assertEquals(first.versionFor("text/next.xhtml"), second.versionFor("text/next.xhtml"))
        bridge.continuousFurigana = second
        assertEquals(404, request(url).statusCode)
        bridge.continuousFurigana = engine(global)
        val updated = base + "1&v=" + bridge.continuousFurigana!!.versionFor(chapter.href)
        assertTrue(request(updated).data.decodeToString().contains("後<rt>のち</rt>"))
    }

    @Test fun servesBookWideImageReferencesWithoutChangingChapterMarkup() {
        val html = "<html><body><img src='images/divider.jpg'/><img src='images/art.jpg'/></body></html>"
        val book = EpubBook("fixture", chapters = listOf(
            EpubChapter("a", "chapter.xhtml", "application/xhtml+xml", html),
            EpubChapter("b", "other.xhtml", "application/xhtml+xml", "<img src='images/divider.jpg'/><img src='images/divider.jpg'/>"),
        ), resources = mapOf("chapter.xhtml" to EpubResource("application/xhtml+xml", html.toByteArray())))
        val bridge = ReaderWebResourceBridge(book, fontFileForRequest = { null })
        val references = bridge.resourceForUrl("https://appassets.androidplatform.net/reader-media/image-references.json")!!
        assertEquals("application/json", references.mediaType)
        assertEquals("{\"images/divider.jpg\":3,\"images/art.jpg\":1}", references.data.decodeToString())
        assertEquals(html, bridge.resourceForUrl("https://appassets.androidplatform.net/epub/chapter.xhtml")!!.data.decodeToString())
        assertNull(bridge.resourceForUrl("https://other.example/reader-media/image-references.json"))
    }

    @Test
    fun servesSanitizedEpubCssWithUtf8EncodingOnlyForAppAssetsHost() {
        val bridge = ReaderWebResourceBridge(
            book = bookWithResource(
                path = "styles/main.css",
                mediaType = "text/css",
                bytes = "-epub-line-break: strict;".toByteArray(),
            ),
            fontFileForRequest = { null },
        )

        val resource = bridge.resourceForUrl("https://appassets.androidplatform.net/epub/styles/main.css")

        assertEquals("text/css", resource?.mediaType)
        assertEquals("UTF-8", resource?.encoding)
        assertTrue(resource!!.data.decodeToString().contains("line-break: strict;"))
        assertNull(bridge.resourceForUrl("https://example.com/epub/styles/main.css"))
    }

    @Test
    fun servesDecodedFontRequestsThroughFontProvider() {
        val fontFile = temporaryFolder.newFile("Klee One.ttf")
        fontFile.writeBytes(byteArrayOf(1, 2, 3))
        val bridge = ReaderWebResourceBridge(
            book = bookWithResource("chapter.xhtml", "application/xhtml+xml", ByteArray(0)),
            fontFileForRequest = { fileName -> if (fileName == "Klee One.ttf") fontFile else null },
        )

        val resource = bridge.resourceForUrl("https://appassets.androidplatform.net/fonts/Klee%20One.ttf")

        assertEquals("font/ttf", resource?.mediaType)
        assertEquals(null, resource?.encoding)
        assertEquals(listOf(1.toByte(), 2.toByte(), 3.toByte()), resource?.data?.toList())
    }

    @Test
    fun servesValidEpubXhtmlWithoutRewritingPublisherMarkup() {
        val xhtml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml">
            <head><meta name="viewport" content="width=320"></meta></head>
            <body><p>Reader text</p></body>
            </html>
        """.trimIndent()
        val bridge = ReaderWebResourceBridge(
            book = bookWithResource(
                path = "chapter.xhtml",
                mediaType = "application/xhtml+xml",
                bytes = xhtml.toByteArray(),
            ),
            fontFileForRequest = { null },
        )

        val resource = bridge.resourceForUrl("https://appassets.androidplatform.net/epub/chapter.xhtml")
        val html = resource!!.data.decodeToString()

        assertEquals("application/xhtml+xml", resource.mediaType)
        assertEquals("UTF-8", resource.encoding)
        assertEquals(xhtml, html)
    }

    @Test
    fun keepsXmlDeclarationAtDocumentStartForAndroidXhtmlParsing() {
        val bridge = ReaderWebResourceBridge(
            book = bookWithResource(
                path = "chapter.xhtml",
                mediaType = "application/xhtml+xml",
                bytes = """

                      <?xml version="1.0" encoding="UTF-8"?>
                      <html xmlns="http://www.w3.org/1999/xhtml">
                      <head><title>Reader</title></head>
                      <body><p>Reader text</p></body>
                      </html>
                """.trimIndent().toByteArray(),
            ),
            fontFileForRequest = { null },
        )

        val resource = bridge.resourceForUrl("https://appassets.androidplatform.net/epub/chapter.xhtml")
        val html = resource!!.data.decodeToString()

        assertTrue(html.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"))
        assertTrue(html.contains("<body><p>Reader text</p></body>"))
    }

    @Test
    fun returnsNotFoundForMissingLocalResources() {
        val bridge = ReaderWebResourceBridge(
            book = bookWithResource("chapter.xhtml", "application/xhtml+xml", ByteArray(0)),
            fontFileForRequest = { null },
        )

        val missingEpub = bridge.resourceForUrl("https://appassets.androidplatform.net/epub/missing.css")
        val missingFont = bridge.resourceForUrl("https://appassets.androidplatform.net/fonts/Missing.ttf")

        assertNotNull(missingEpub)
        assertNotNull(missingFont)
        assertEquals(404, missingEpub!!.statusCode)
        assertEquals("Not Found", missingEpub.reasonPhrase)
        assertEquals(404, missingFont!!.statusCode)
        assertEquals("Not Found", missingFont.reasonPhrase)
        assertNull(bridge.resourceForUrl("not a url"))
    }

    @Test
    fun resolvesOnlyLocalEpubImageResourcesForFullscreenViewer() {
        val bridge = ReaderWebResourceBridge(
            book = EpubBook(
                title = "Book",
                chapters = emptyList(),
                resources = mapOf(
                    "OPS/images/cover.jpg" to EpubResource("image/jpeg", byteArrayOf(1, 2, 3)),
                    "OPS/chapter.xhtml" to EpubResource("application/xhtml+xml", "<p>Text</p>".toByteArray()),
                ),
            ),
            fontFileForRequest = { null },
        )

        val image = bridge.imageResourceForUrl("https://appassets.androidplatform.net/epub/OPS/images/cover.jpg")

        assertEquals("image/jpeg", image?.mediaType)
        assertEquals(null, image?.encoding)
        assertEquals(listOf(1.toByte(), 2.toByte(), 3.toByte()), image?.data?.toList())
        assertNull(bridge.imageResourceForUrl("https://appassets.androidplatform.net/epub/OPS/chapter.xhtml"))
        assertNull(bridge.imageResourceForUrl("https://example.com/epub/OPS/images/cover.jpg"))
        assertNull(bridge.imageResourceForUrl("not a url"))
    }

    @Test
    fun normalizesRelativeSegmentsInEpubResourceRequests() {
        val bridge = ReaderWebResourceBridge(
            book = EpubBook(
                title = "Book",
                chapters = emptyList(),
                resources = mapOf(
                    "item/image/cover.jpg" to EpubResource("image/jpeg", byteArrayOf(4, 5, 6)),
                    "item/stylesheet.css" to EpubResource("text/css", "body {}".toByteArray()),
                ),
            ),
            fontFileForRequest = { null },
        )

        val image = bridge.resourceForUrl("https://appassets.androidplatform.net/epub/item/xhtml/../image/cover.jpg")
        val css = bridge.resourceForUrl("https://appassets.androidplatform.net/epub/item/xhtml/../stylesheet.css")
        val fullscreenImage = bridge.imageResourceForUrl("https://appassets.androidplatform.net/epub/item/xhtml/../image/cover.jpg")

        assertEquals("image/jpeg", image?.mediaType)
        assertEquals(listOf(4.toByte(), 5.toByte(), 6.toByte()), image?.data?.toList())
        assertEquals("text/css", css?.mediaType)
        assertEquals("image/jpeg", fullscreenImage?.mediaType)
    }

    private fun bookWithResource(
        path: String,
        mediaType: String,
        bytes: ByteArray,
    ): EpubBook =
        EpubBook(
            title = "Book",
            chapters = emptyList(),
            resources = mapOf(path to EpubResource(mediaType = mediaType, bytes = bytes)),
        )
}
