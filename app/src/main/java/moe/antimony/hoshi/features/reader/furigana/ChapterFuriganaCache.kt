package moe.antimony.hoshi.features.reader.furigana

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException

/** Per open book. Never hold the lock during parsing, tokenization or a join. */
internal class ChapterFuriganaCache(private val maxBytes: Int = 4 * 1024 * 1024) {
    companion object {
        // Shared by generated chapters and persisted page boundaries.
        private const val ALGORITHM_VERSION = "furigana-v7"
        fun version(fingerprint: String?, overrides: String? = null): String {
            val base = if (fingerprint == null) "$ALGORITHM_VERSION-kuromoji" else "$ALGORITHM_VERSION-sudachi-$fingerprint"
            return if (overrides == null) base else "$base-overrides-$overrides"
        }
    }

    private val recent = LinkedHashMap<String, ByteArray>(8, 0.75f, true)
    private val pending = mutableMapOf<String, CompletableFuture<ByteArray>>()
    private var size = 0
    // A sequential whole-book measurement must not evict the visible chapter or its previews.
    private var measured: Pair<String, ByteArray>? = null

    fun get(key: String, measurement: Boolean, generate: () -> ByteArray): ByteArray {
        val task = CompletableFuture<ByteArray>()
        val existing = synchronized(this) {
            recent[key]?.let { return it }
            measured?.takeIf { it.first == key }?.let {
                if (!measurement) remember(key, it.second)
                return it.second
            }
            pending.getOrPut(key) { task }
        }
        if (task !== existing) {
            val result = try {
                existing.get()
            } catch (error: ExecutionException) {
                throw error.cause ?: error
            }
            if (!measurement) synchronized(this) { remember(key, result) }
            return result
        }
        try {
            val result = generate()
            synchronized(this) {
                if (!measurement) remember(key, result)
                else if (result.size <= maxBytes) measured = key to result
            }
            task.complete(result)
            return result
        } catch (error: Throwable) {
            task.completeExceptionally(error)
            throw error
        } finally {
            synchronized(this) { pending.remove(key) }
        }
    }

    private fun remember(key: String, result: ByteArray) {
        if (result.size > maxBytes || recent.containsKey(key)) return
        recent[key] = result
        size += result.size
        while (size > maxBytes || recent.size > 8) size -= recent.remove(recent.keys.first())!!.size
    }
}
