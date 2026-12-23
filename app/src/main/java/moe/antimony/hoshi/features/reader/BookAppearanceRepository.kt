package moe.antimony.hoshi.features.reader

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import moe.antimony.hoshi.di.ApplicationScope
import moe.antimony.hoshi.di.FilesDir
import moe.antimony.hoshi.di.IoDispatcher

internal data class BookAppearanceState(
    val books: Map<String, BookAppearanceOverride> = emptyMap(),
    val loadFailed: Boolean = false,
    val saveFailed: Boolean = false,
)

@Singleton
internal class BookAppearanceRepository @Inject constructor(
    @FilesDir files: File,
    @IoDispatcher io: CoroutineDispatcher,
    @ApplicationScope scope: CoroutineScope,
) {
    private val file = File(files, "reader/book-appearance.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val current = MutableStateFlow<BookAppearanceState?>(null)
    val state = current.asStateFlow()

    // Immutable snapshots allow rapid slider changes to coalesce. The single writer
    // outlives a sheet or reader, and never writes the initial empty state on open.
    private val writes = Channel<BookAppearanceState>(Channel.CONFLATED)

    init {
        scope.launch(io) {
            current.value = try {
                BookAppearanceState(if (file.exists()) json.decodeFromString(file.readText()) else emptyMap())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep a damaged file recoverable. Never replace it with a partial book list.
                BookAppearanceState(loadFailed = true)
            }
            for (snapshot in writes) {
                try {
                    val directory = requireNotNull(file.parentFile)
                    directory.mkdirs()
                    val temp = File.createTempFile(".appearance-", ".tmp", directory)
                    try {
                        temp.writeText(json.encodeToString(snapshot.books))
                        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    } finally {
                        temp.delete()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    current.compareAndSet(snapshot, snapshot.copy(saveFailed = true))
                }
            }
        }
    }

    @Synchronized
    fun update(bookId: String, change: (BookAppearanceOverride) -> BookAppearanceOverride) {
        val previous = current.value ?: return
        if (previous.loadFailed) return
        val next = change(previous.books[bookId] ?: BookAppearanceOverride())
        val books = if (next == BookAppearanceOverride()) previous.books - bookId else previous.books + (bookId to next)
        val snapshot = BookAppearanceState(books)
        if (snapshot == previous) return
        current.value = snapshot
        writes.trySend(snapshot)
    }

    fun clear(bookId: String) = update(bookId) { BookAppearanceOverride() }
}
