package moe.antimony.hoshi.dictionary

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import javax.inject.Inject
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

internal interface DictionaryRemoteDataSource {
    fun fetchIndex(url: String): DictionaryIndex
    fun downloadArchive(url: String): InputStream
}

internal fun dictionaryHttpUri(value: String): URI? =
    runCatching { URI(value.trim()) }.getOrNull()?.takeIf {
        (it.scheme.equals("https", true) || it.scheme.equals("http", true)) &&
            !it.host.isNullOrBlank() && it.userInfo == null && (it.port == -1 || it.port in 1..65535)
    }

private fun httpUri(value: String): URI =
    dictionaryHttpUri(value) ?: throw IOException("Invalid HTTP(S) dictionary URL")

private fun URI.resolveHttp(value: String): URI {
    if (value.isBlank()) throw IOException("Missing dictionary URL")
    val resolved = runCatching { resolve(value.trim()) }.getOrNull() ?: throw IOException("Invalid dictionary URL")
    return httpUri(resolved.toString())
}

private val indexJson = Json { ignoreUnknownKeys = true }

internal class UrlDictionaryRemoteDataSource(
    private val json: Json,
) : DictionaryRemoteDataSource {
    @Inject
    constructor() : this(indexJson)

    override fun fetchIndex(url: String): DictionaryIndex =
        downloadArchive(url).use { it.readIndex(url, json) }

    override fun downloadArchive(url: String): InputStream {
        var target = httpUri(url)
        var redirects = 0
        while (true) {
            val connection = (target.toURL().openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "HoshiYomi/1.6 (Android; Yomitan dictionary client)")
            }
            try {
                when (val status = connection.responseCode) {
                    in 200..299 -> return HttpConnectionInputStream(connection)
                    301, 302, 303, 307, 308 -> {
                        if (redirects++ == 5) throw IOException("HTTP $status: more than 5 redirects")
                        val location = connection.getHeaderField("Location")
                            ?: throw IOException("HTTP $status: missing redirect Location")
                        target = target.resolveHttp(location)
                    }
                    else -> throw IOException("HTTP $status ${connection.responseMessage.orEmpty()}".trim())
                }
            } catch (error: Exception) {
                connection.disconnect()
                throw error
            }
            connection.disconnect()
        }
    }
}

private class HttpConnectionInputStream(
    private val connection: HttpURLConnection,
) : FilterInputStream(connection.inputStream) {
    val location: URI = connection.url.toURI()

    override fun close() {
        try {
            super.close()
        } finally {
            connection.disconnect()
        }
    }
}

private fun InputStream.readIndex(url: String, json: Json, base: URI = locationOr(url)): DictionaryIndex {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val size = read(buffer)
        if (size < 0) break
        if (output.size() + size > 2 * 1024 * 1024) throw IOException("Dictionary index exceeds 2 MiB")
        output.write(buffer, 0, size)
    }
    val index = try {
        json.decodeFromString<DictionaryIndex>(output.toByteArray().decodeToString().removePrefix("\uFEFF"))
    } catch (_: SerializationException) {
        throw IOException("Invalid Yomitan dictionary index or ZIP archive")
    }
    return index.copy(
        indexUrl = if (index.indexUrl.isBlank()) url else base.resolveHttp(index.indexUrl).toString(),
        downloadUrl = base.resolveHttp(index.downloadUrl).toString(),
    )
}

private fun InputStream.locationOr(url: String) = (this as? HttpConnectionInputStream)?.location ?: httpUri(url)

private fun BufferedInputStream.isZip(): Boolean {
    mark(4)
    val zip = read() == 0x50 && read() == 0x4b && read() == 3 && read() == 4
    reset()
    return zip
}

// Probe the actual response once. Signed URLs and redirect targets often have no filename.
internal fun <T> DictionaryRemoteDataSource.withDictionaryArchive(
    url: String,
    progress: (DictionaryUpdateProgress) -> Unit,
    consume: (InputStream, DictionaryIndex?) -> T,
): T {
    val host = httpUri(url).host
    progress(DictionaryUpdateProgress(DictionaryUpdateStage.Fetching, host))
    val index = downloadArchive(url).use { source ->
        val input = source.buffered()
        if (input.isZip()) {
            progress(DictionaryUpdateProgress(DictionaryUpdateStage.Downloading, host))
            return consume(input, null)
        }
        input.readIndex(url, indexJson, source.locationOr(url))
    }
    progress(DictionaryUpdateProgress(DictionaryUpdateStage.Downloading, index.title))
    return downloadArchive(index.downloadUrl).buffered().use { archive ->
        if (!archive.isZip()) throw IOException("Expected a Yomitan ZIP archive")
        consume(archive, index)
    }
}
