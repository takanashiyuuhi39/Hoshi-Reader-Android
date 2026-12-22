package moe.antimony.hoshi.features.reader

import android.webkit.WebResourceResponse
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import moe.antimony.hoshi.epub.EpubBook
import moe.antimony.hoshi.features.reader.furigana.AutoFuriganaEngine

internal data class ReaderWebResource(
    val mediaType: String,
    val encoding: String?,
    val data: ByteArray,
    val statusCode: Int = HttpURLConnection.HTTP_OK,
    val reasonPhrase: String = "OK",
    val headers: Map<String, String> = emptyMap(),
) {
    fun toWebResourceResponse(): WebResourceResponse =
        WebResourceResponse(
            mediaType,
            encoding,
            statusCode,
            reasonPhrase,
            headers,
            data.inputStream(),
        )

    companion object {
        fun notFound(): ReaderWebResource =
            ReaderWebResource(
                mediaType = "text/plain",
                encoding = "UTF-8",
                data = ByteArray(0),
                statusCode = HttpURLConnection.HTTP_NOT_FOUND,
                reasonPhrase = "Not Found",
            )
    }
}

internal class ReaderWebResourceBridge private constructor(
    private val book: EpubBook,
    private val fontFileForRequest: (String) -> File?,
    private val documentCache: ReaderBookDocumentCache?,
    private val autoFurigana: AutoFuriganaEngine?,
    private val measurement: Boolean,
) {
    constructor(book: EpubBook, fontFileForRequest: (String) -> File?) : this(book, fontFileForRequest, null, null, false)

    constructor(
        book: EpubBook,
        fontFileForRequest: (String) -> File?,
        autoFurigana: AutoFuriganaEngine?,
        measurement: Boolean,
    ) : this(book, fontFileForRequest, null, autoFurigana, measurement)

    constructor(
        book: EpubBook,
        fontManager: ReaderFontManager,
        documentCache: ReaderBookDocumentCache? = null,
        autoFurigana: AutoFuriganaEngine? = null,
    ) : this(book, fontManager::fontFileForRequest, documentCache, autoFurigana, false)

    // Updated by Compose after restore, read on WebView's resource workers.
    @Volatile var continuousFurigana: AutoFuriganaEngine? = null

    private val wholeBook by lazy { documentCache?.document(book) ?: book.buildReaderBookDocument() }

    private val chapterRequest = Regex("""https://appassets[.]androidplatform[.]net/reader-book/furigana[?]chapter=(0|[1-9][0-9]{0,9})&v=([a-zA-Z0-9-]{1,180})""")

    private fun chapterFurigana(url: String): ReaderWebResource {
        val match = chapterRequest.matchEntire(url) ?: return ReaderWebResource.notFound()
        val index = match.groupValues[1].toIntOrNull() ?: return ReaderWebResource.notFound()
        val path = book.chapters.getOrNull(index)?.href?.takeIf(book::canReadEntry)
            ?: return ReaderWebResource.notFound()
        val empty = ReaderWebResource("text/plain", "UTF-8", byteArrayOf(), 204, "No Content",
            mapOf("Cache-Control" to "no-store"))
        val engine = continuousFurigana ?: return empty
        if (match.groupValues[2] != engine.versionFor(path)) return ReaderWebResource.notFound()
        val body = wholeBook.chapterBody(index)
        val annotated = engine.render(path, body, xhtml = false, measurement = false) ?: return empty
        if (annotated.contentEquals(body)) return empty
        // The wrapper exists only for the shared injector. Never serve a navigable HTML document.
        return ReaderWebResource("text/plain", "UTF-8",
            annotated.copyOfRange("<body>".length, annotated.size - "</body>".length),
            headers = mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff"))
    }

    fun resourceForUrl(url: String) = resourceForUrl(url, "GET", false)

    fun resourceForUrl(url: String, method: String, mainFrame: Boolean): ReaderWebResource? {
        val uri = runCatching { URI(url).normalize() }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.rawAuthority != "appassets.androidplatform.net") return null
        val path = uri.path.orEmpty()
        return when {
            path == "/reader-book/furigana" && method == "GET" && !mainFrame -> chapterFurigana(url)
            path == "/reader-book/index.html" -> ReaderWebResource(
                mediaType = "text/html", encoding = "UTF-8", data = wholeBook.html,
                headers = mapOf(
                    "Cache-Control" to "no-store",
                    "Content-Security-Policy" to (
                        "script-src https://appassets.androidplatform.net/popup/reader-popup-host.js; " +
                            "frame-src https://appassets.androidplatform.net/popup/iframe.html; " +
                            "object-src 'none'; base-uri 'none'; form-action 'none'"
                    ),
                ),
            )
            path == "/reader-book/publisher.css" -> ReaderWebResource(
                mediaType = "text/css", encoding = "UTF-8", data = wholeBook.css,
                headers = mapOf("Cache-Control" to "no-store"),
            )
            path == "/reader-media/image-references.json" -> ReaderWebResource(
                mediaType = "application/json", encoding = "UTF-8",
                data = Json.encodeToString(book.imageReferenceCounts).toByteArray(Charsets.UTF_8),
            )
            path.startsWith("/fonts/") -> fontResource(path.removePrefix("/fonts/")) ?: ReaderWebResource.notFound()
            path.startsWith("/epub/") -> epubResource(path.removePrefix("/epub/")) ?: ReaderWebResource.notFound()
            else -> ReaderWebResource.notFound()
        }
    }

    fun imageResourceForUrl(url: String): ReaderWebResource? {
        val uri = runCatching { URI(url).normalize() }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.rawAuthority != "appassets.androidplatform.net") return null
        val path = uri.epubPath()?.takeIf(book::canReadEntry) ?: return null
        val mediaType = book.mediaType(path).substringBefore(';').trim()
        if (!mediaType.startsWith("image/", ignoreCase = true)) return null
        val data = book.readResource(path) ?: return null
        return ReaderWebResource(
            mediaType = mediaType,
            encoding = null,
            data = data,
        )
    }

    private fun fontResource(fileName: String): ReaderWebResource? {
        val fontFile = fontFileForRequest(fileName) ?: return null
        return ReaderWebResource(
            mediaType = fontFile.mediaType(),
            encoding = null,
            data = fontFile.readBytes(),
        )
    }

    private fun epubResource(path: String): ReaderWebResource? {
        if (!book.canReadEntry(path)) return null
        val mediaType = book.mediaType(path)
        val rawData = book.readResource(path) ?: return null
        val normalizedMediaType = mediaType.substringBefore(';').trim()
        val data = if (normalizedMediaType.isReaderHtmlMediaType()) {
            val source = rawData.normalizeLeadingXmlDeclaration()
            if (autoFurigana != null && book.chapters.any { it.href == path }) {
                autoFurigana.render(path, source, normalizedMediaType.equals("application/xhtml+xml", true), measurement)
                    ?: return ReaderWebResource.notFound()
            } else source
        } else {
            sanitizeReaderResource(mediaType, rawData)
        }
        val encoding = if (
            normalizedMediaType.equals("text/css", ignoreCase = true) ||
            normalizedMediaType.isReaderHtmlMediaType()
        ) {
            "UTF-8"
        } else {
            null
        }
        return ReaderWebResource(
            mediaType = mediaType,
            encoding = encoding,
            data = data,
        )
    }
}

private fun ByteArray.normalizeLeadingXmlDeclaration(): ByteArray {
    val html = toString(Charsets.UTF_8)
    if (html.startsWith("<?xml", ignoreCase = true)) return this
    val trimmed = html.trimStart()
    return if (trimmed.startsWith("<?xml", ignoreCase = true)) {
        trimmed.toByteArray(Charsets.UTF_8)
    } else {
        this
    }
}

private fun String.isReaderHtmlMediaType(): Boolean =
    equals("application/xhtml+xml", ignoreCase = true) ||
        equals("text/html", ignoreCase = true) ||
        endsWith("+html", ignoreCase = true)
