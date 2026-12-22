package moe.antimony.hoshi.features.reader.furigana

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import moe.antimony.hoshi.R
import moe.antimony.hoshi.di.ApplicationScope
import moe.antimony.hoshi.di.FilesDir
import moe.antimony.hoshi.di.IoDispatcher
import moe.antimony.hoshi.ui.UiText
import moe.antimony.hoshi.ui.withErrorDetails

internal data class SudachiOperation(val busy: Boolean = false, val percent: Int? = null, val error: UiText? = null)

@Singleton
internal class SudachiRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:FilesDir files: File,
    @param:IoDispatcher private val io: CoroutineDispatcher,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    val manager = SudachiDictManager(File(files, "furigana"))
    private val status = MutableStateFlow(SudachiOperation())
    val operation = status.asStateFlow()

    init { start { manager.load() } }

    private fun start(block: () -> Unit) {
        val previous = status.value
        if (previous.busy || !status.compareAndSet(previous, SudachiOperation(busy = true))) return
        scope.launch(io) {
            try {
                block()
                status.value = SudachiOperation()
            } catch (cancelled: CancellationException) {
                status.value = SudachiOperation()
                throw cancelled
            } catch (error: Exception) {
                status.value = SudachiOperation(error = UiText.Resource(R.string.sudachi_failed).withErrorDetails(error))
            }
        }
    }

    fun importFile(uri: Uri) = start {
        require(uri.scheme == "content")
        val source = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open dictionary")
        source.use { manager.install(it) }
    }

    fun delete() = start { manager.delete() }

    fun download(edition: SudachiEdition) = start {
        if (manager.state.value.has(edition)) return@start
        val connection = URL(edition.url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("Accept", "application/octet-stream")
            connection.setRequestProperty("User-Agent", "Hoshi-Reader-Android")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${connection.responseCode}")
            connection.inputStream.use { source ->
                manager.install(source, edition) { count ->
                    status.value = SudachiOperation(busy = true, percent = (100 * count / edition.bytes).coerceAtMost(100).toInt())
                }
            }
        } finally {
            connection.disconnect()
        }
    }
}
