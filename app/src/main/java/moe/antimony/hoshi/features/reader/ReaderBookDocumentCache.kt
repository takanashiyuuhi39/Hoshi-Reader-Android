package moe.antimony.hoshi.features.reader

import coil3.disk.DiskCache
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import moe.antimony.hoshi.R
import moe.antimony.hoshi.di.CacheDir
import moe.antimony.hoshi.epub.EpubBook
import moe.antimony.hoshi.ui.ErrorDiagnosticEvents
import moe.antimony.hoshi.ui.UiText
import okio.Path.Companion.toOkioPath

/** Accessed on the WebView resource thread. HTML and its scoped stylesheet share one atomic entry. */
@Singleton
internal class ReaderBookDocumentCache @Inject constructor(@CacheDir cacheDir: File) {
    private val disk by lazy {
        DiskCache.Builder()
            .directory(cacheDir.resolve("reader-documents").toOkioPath())
            .maxSizeBytes(32L * 1024 * 1024)
            .build()
    }

    fun document(book: EpubBook, build: () -> ReaderBookDocument = { book.buildReaderBookDocument() }): ReaderBookDocument {
        val extraction = book.packedExtractionKey ?: return build()
        // Bump when the generated markup, stylesheet, or publisher sanitization changes.
        val key = "3\u0000$extraction\u0000${book.title}"
        try {
            disk.openSnapshot(key)?.use { entry ->
                val html = entry.data.toFile().readBytes()
                DataInputStream(entry.metadata.toFile().inputStream().buffered()).use { input ->
                    val size = input.readInt()
                    if (size != book.chapters.size + 1) {
                        throw IOException("Invalid chapter count")
                    }
                    val offsets = IntArray(size) { input.readInt() }
                    if (offsets.indices.any { offsets[it] !in 0..html.size || (it > 0 && offsets[it] <= offsets[it - 1]) }) {
                        throw IOException("Invalid chapter boundaries")
                    }
                    return ReaderBookDocument(html, input.readBytes(), offsets)
                }
            }
        } catch (error: IOException) {
            ErrorDiagnosticEvents.buffer.record(UiText.Resource(R.string.reader_open_failed), error)
        }
        val document = build()
        try {
            disk.openEditor(key)?.let { editor ->
                try {
                    editor.data.toFile().writeBytes(document.html)
                    DataOutputStream(editor.metadata.toFile().outputStream().buffered()).use { output ->
                        output.writeInt(document.boundaries.size)
                        document.boundaries.forEach(output::writeInt)
                        output.write(document.css)
                    }
                    editor.commit()
                } catch (error: IOException) {
                    editor.abort()
                    throw error
                }
            }
        } catch (error: IOException) {
            ErrorDiagnosticEvents.buffer.record(UiText.Resource(R.string.reader_open_failed), error)
        }
        return document
    }
}
