package moe.antimony.hoshi.dictionary

import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DictionaryRemoteDataSourceTest {
    private val remote = UrlDictionaryRemoteDataSource()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { start() }
    private val base = "http://127.0.0.1:" + server.address.port
    private val archive = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use {
            it.putNextEntry(ZipEntry("index.json"))
            it.write("""{"title":"Sample","revision":"1"}""".toByteArray())
        }
    }.toByteArray()

    @After fun close() = server.stop(0)

    private fun route(path: String, code: Int, location: String? = null, body: ByteArray = byteArrayOf()) {
        server.createContext(path) { exchange ->
            exchange.use {
                if (location != null) it.responseHeaders.add("Location", location)
                val status = if (it.requestHeaders.getFirst("User-Agent")?.contains("HoshiYomi") == true) code else 403
                it.sendResponseHeaders(status, body.size.toLong())
                it.responseBody.write(body)
            }
        }
    }

    @Test fun directAndFiveRedirectsPreserveZipHeaderWithoutAFileExtension() {
        route("/file.zip", 200, body = archive)
        route("/asset", 200, body = archive)
        for ((i, status) in listOf(301, 302, 303, 307, 308).withIndex()) {
            route("/hop$i", status, if (i == 4) "$base/asset" else "hop" + (i + 1))
        }
        for (path in listOf("/file.zip", "/hop0")) {
            remote.withDictionaryArchive(base + path, {}) { stream, index ->
                assertNull(index)
                assertArrayEquals(archive, stream.readBytes())
            }
        }
    }

    @Test fun indexResolvesRelativeDownloadAtFinalLocationWhileKeepingStableUpdateLink() {
        route("/index.json", 302, "/files/index")
        route("/files/index", 200, body = """{"title":"Sample","revision":"1","downloadUrl":"download"}""".toByteArray())
        route("/files/download", 200, body = archive)
        val url = "$base/index.json"
        val index = remote.fetchIndex(url)
        assertEquals("$base/files/download", index.downloadUrl)
        assertEquals(url, index.indexUrl)
        remote.withDictionaryArchive(url, {}) { input, parsed ->
            assertEquals(index, parsed)
            assertArrayEquals(archive, input.readBytes())
        }
    }

    @Test fun rejectsBadUrlsHtmlRedirectLoopsAndHttpErrors() {
        route("/loop", 307, "/loop")
        route("/unsafe", 302, "file:///secret")
        route("/bad", 200, body = """{"title":"X","revision":"1","downloadUrl":"ftp://invalid/file"}""".toByteArray())
        route("/html", 200, body = "<html>sign in</html>".toByteArray())
        route("/error", 503)
        for (url in listOf("", "file:///tmp", "ftp://example.org/a", "http://", "https://u:p@example.org")) {
            assertNull(dictionaryHttpUri(url))
            assertThrows(IOException::class.java) { remote.downloadArchive(url).close() }
        }
        for ((path, reason) in mapOf("/loop" to "5 redirects", "/unsafe" to "HTTP", "/bad" to "HTTP",
            "/html" to "Yomitan", "/error" to "HTTP 503")) {
            val error = assertThrows(IOException::class.java) {
                remote.withDictionaryArchive(base + path, {}) { _, _ -> error("Unexpected import") }
            }
            assertTrue(error.message.orEmpty(), error.message.orEmpty().contains(reason))
        }
    }
}
