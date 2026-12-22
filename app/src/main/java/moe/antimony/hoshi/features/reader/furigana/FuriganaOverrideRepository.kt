package moe.antimony.hoshi.features.reader.furigana

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import moe.antimony.hoshi.di.ApplicationScope
import moe.antimony.hoshi.di.FilesDir
import moe.antimony.hoshi.di.IoDispatcher

internal data class FuriganaAnchor(val chapterPath: String, val textOffset: Int)

internal enum class OverrideScope { Occurrence, Book, Global }

@Serializable
internal data class FuriganaOverrideRule(
    val id: String,
    val surface: String,
    val reading: String,
    val bookId: String?,
    val updatedAt: Long,
    val chapterPath: String? = null,
    val textOffset: Int? = null,
) {
    val anchor get() = if (chapterPath != null && textOffset != null) FuriganaAnchor(chapterPath, textOffset) else null
    val key get() = Triple(surface, bookId, anchor)
    val scope get() = when {
        chapterPath != null -> OverrideScope.Occurrence
        bookId != null -> OverrideScope.Book
        else -> OverrideScope.Global
    }

    fun normalized(): FuriganaOverrideRule {
        require(id.isNotBlank() && (bookId == null || bookId.isNotBlank()) && surface.isNotBlank())
        require((chapterPath == null && textOffset == null) ||
            (bookId != null && !chapterPath.isNullOrBlank() && textOffset != null && textOffset >= 0))
        val kana = reading.trim().hiragana()
        require(validOverrideReading(kana))
        return copy(reading = kana)
    }
}

internal fun validOverrideReading(value: String) = value.all { it in 'ぁ'..'ゖ' || it == 'ー' }

@Singleton
internal class FuriganaOverrideRepository @Inject constructor(
    @FilesDir files: File,
    @param:IoDispatcher private val io: CoroutineDispatcher,
    @ApplicationScope scope: CoroutineScope,
) {
    private val directory = File(files, "furigana")
    private val file = File(directory, "overrides.json")
    private val mutex = Mutex()
    private var loaded = false
    private val current = MutableStateFlow<List<FuriganaOverrideRule>>(emptyList())
    val rules = current.asStateFlow()
    private val failure = MutableStateFlow<Exception?>(null)
    val loadError = failure.asStateFlow()

    init {
        scope.launch(io) {
            try {
                snapshot()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Keep automatic readings available without overwriting a damaged file.
                failure.value = error
            }
        }
    }

    fun forBook(bookId: String) = rules.map { FuriganaOverrideMatcher(it, bookId) }.flowOn(io)

    private suspend fun <T> access(block: (List<FuriganaOverrideRule>) -> T): T = withContext(io) {
        mutex.withLock {
            if (!loaded) {
                if (file.exists()) current.value = decode(file.readText())
                loaded = true
                failure.value = null
            }
            block(current.value)
        }
    }

    suspend fun snapshot() = access { it }

    suspend fun save(
        surface: String, reading: String, bookId: String?, editingId: String? = null, anchor: FuriganaAnchor? = null,
    ) = access { old ->
        val key = Triple(surface, bookId, anchor)
        val existing = old.find { it.key == key }
        val id = editingId ?: existing?.id ?: UUID.randomUUID().toString()
        val rule = FuriganaOverrideRule(id, surface, reading, bookId, System.currentTimeMillis(),
            anchor?.chapterPath, anchor?.textOffset).normalized()
        commit(old.filterNot { it.id == id || it == existing } + rule)
    }

    suspend fun delete(id: String) = access { old -> commit(old.filterNot { it.id == id }) }

    suspend fun exportJson(open: () -> OutputStream) = access { all ->
        val json = Json.encodeToString(all)
        open().bufferedWriter().use { it.write(json) }
    }

    suspend fun importJson(open: () -> InputStream) = withContext(io) {
        val incoming = open().bufferedReader().use { reader ->
            val data = StringBuilder()
            val buffer = CharArray(8192)
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                require(data.length + count <= 8 * 1024 * 1024) { "Backup too large" }
                data.append(buffer, 0, count)
            }
            decode(data.toString())
        }
        access { old ->
            val merged = old.associateByTo(linkedMapOf()) { it.key }
            val ids = old.mapTo(mutableSetOf()) { it.id }
            for (rule in incoming) {
                val key = rule.key
                val id = merged[key]?.id ?: if (ids.add(rule.id)) rule.id else UUID.randomUUID().toString()
                merged[key] = rule.copy(id = id)
            }
            commit(merged.values.toList())
        }
    }

    private fun decode(json: String): List<FuriganaOverrideRule> {
        val all = Json.decodeFromString<List<FuriganaOverrideRule>>(json).map { it.normalized() }
        require(all.distinctBy { it.id }.size == all.size && all.distinctBy { it.key }.size == all.size)
        return all
    }

    private fun commit(next: List<FuriganaOverrideRule>) {
        Files.createDirectories(directory.toPath())
        val temp = File.createTempFile("overrides-", ".tmp", directory)
        try {
            temp.writeText(Json.encodeToString(next))
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            current.value = next
        } finally {
            temp.delete()
        }
    }
}
