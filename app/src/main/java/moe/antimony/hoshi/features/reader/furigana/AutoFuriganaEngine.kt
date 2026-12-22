package moe.antimony.hoshi.features.reader.furigana

import java.security.MessageDigest
import java.util.concurrent.CancellationException

/** Shared by visible pages, turn previews and the idle-only page measurer for one book. */
internal class AutoFuriganaEngine(
    private val injector: FuriganaHtmlInjector,
    private val fingerprint: String? = null,
    private val fallback: AutoFuriganaEngine? = null,
    private val reportFailure: (Exception) -> Unit,
) {
    companion object {
        fun create(
            builtin: JapaneseFuriganaTokenizer,
            manager: SudachiDictManager?,
            fingerprint: String?,
            report: (Exception) -> Unit,
        ): AutoFuriganaEngine {
            val kuromoji = AutoFuriganaEngine(FuriganaHtmlInjector(builtin::readings), reportFailure = report)
            if (manager == null || fingerprint == null) return kuromoji
            val selected = manager.tokenizer(fingerprint)
            return AutoFuriganaEngine(FuriganaHtmlInjector(selected::readings), fingerprint, kuromoji, report)
        }
    }

    internal val version = ChapterFuriganaCache.version(fingerprint)
    private val cache = ChapterFuriganaCache()

    // A failed foreground request falls back to the book. A failed measurement must
    // never persist unannotated page boundaries under the annotated layout key.
    fun render(path: String, data: ByteArray, xhtml: Boolean, measurement: Boolean): ByteArray? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256").digest(data).toString(Charsets.ISO_8859_1)
            cache.get("$version:$path:$xhtml:$digest", measurement) {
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
            // Don't cache a Kuromoji fallback or its page boundaries as Sudachi output.
            if (fallback == null) reportFailure(error)
            if (measurement) null else fallback?.render(path, data, xhtml, false) ?: data
        }
    }
}
