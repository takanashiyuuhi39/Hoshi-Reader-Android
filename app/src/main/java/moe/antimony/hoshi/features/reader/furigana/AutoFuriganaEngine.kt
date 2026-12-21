package moe.antimony.hoshi.features.reader.furigana

import java.security.MessageDigest
import java.util.concurrent.CancellationException

/** Shared by visible pages, turn previews and the idle-only page measurer for one book. */
internal class AutoFuriganaEngine(
    private val injector: FuriganaHtmlInjector,
    private val reportFailure: (Exception) -> Unit,
) {
    private val cache = ChapterFuriganaCache()

    // A failed foreground request falls back to the book. A failed measurement must
    // never persist unannotated page boundaries under the annotated layout key.
    fun render(path: String, data: ByteArray, xhtml: Boolean, measurement: Boolean): ByteArray? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256").digest(data).toString(Charsets.ISO_8859_1)
            cache.get("${ChapterFuriganaCache.ALGORITHM_VERSION}:$path:$xhtml:$digest", measurement) {
                val source = data.decodeToString(throwOnInvalidSequence = true)
                val result = injector.inject(source, xhtml)
                if (result === source) data else result.encodeToByteArray()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            if (measurement) null else data
        } catch (error: Exception) {
            reportFailure(error)
            if (measurement) null else data
        }
    }
}
