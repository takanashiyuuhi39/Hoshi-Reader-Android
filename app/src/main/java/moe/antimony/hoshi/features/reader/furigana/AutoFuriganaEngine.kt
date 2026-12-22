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
            overrides: FuriganaOverrideMatcher? = null,
            report: (Exception) -> Unit,
        ): AutoFuriganaEngine {
            val kuromoji = AutoFuriganaEngine(FuriganaHtmlInjector(overrides, builtin::readings), reportFailure = report)
            if (manager == null || fingerprint == null) return kuromoji
            val selected = manager.tokenizer(fingerprint)
            return AutoFuriganaEngine(FuriganaHtmlInjector(overrides, selected::readings), fingerprint, kuromoji, report)
        }
    }

    internal val version = ChapterFuriganaCache.version(fingerprint, injector.overrideFingerprint)

    fun versionFor(path: String) = ChapterFuriganaCache.version(fingerprint, injector.fingerprintFor(path))

    fun suggest(text: String): String = try {
        renderReading(text, injector.spans(text), preview = false).hiragana().filter { it in 'ぁ'..'ゖ' || it == 'ー' }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        fallback?.suggest(text) ?: throw error
    }

    private val cache = ChapterFuriganaCache()

    // A failed foreground request falls back to the book. A failed measurement must
    // never persist unannotated page boundaries under the annotated layout key.
    fun render(path: String, data: ByteArray, xhtml: Boolean, measurement: Boolean): ByteArray? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256").digest(data).toString(Charsets.ISO_8859_1)
            val chapterVersion = versionFor(path)
            cache.get("$chapterVersion:$path:$xhtml:$digest", measurement) {
                val source = data.decodeToString(throwOnInvalidSequence = true)
                val result = injector.inject(source, xhtml, path)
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
