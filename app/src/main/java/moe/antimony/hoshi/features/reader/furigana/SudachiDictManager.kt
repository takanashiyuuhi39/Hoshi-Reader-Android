package moe.antimony.hoshi.features.reader.furigana

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.concurrent.locks.ReentrantReadWriteLock
import java.util.zip.ZipFile
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class SudachiEdition(val asset: Long, val bytes: Long, val zipHash: String, val dicHash: String) {
    Small(643304010, 42483462, "91134373add92680278281b64bd92952faf2a685c8d05db7e727d0f9ffbd09f5",
        "c5e2bb9988cc88b05c37734d985eac59c9c4b35353187f068c605f3d3908716a"),
    Core(643308594, 76937904, "5cf5cb7f1ea943a988e2fb5d285a9a8b3538861faefa7a2604c2cd18c387f503",
        "e815659f6ad6f6118725103d47d317d660276ff3a15f668f8fc123ec3c4e6646"),
    ;

    // Official v20261015 release assets. Pin both compressed and installed bytes.
    val url get() = "https://api.github.com/repos/WorksApplications/SudachiDict/releases/assets/$asset"
}

internal enum class InstalledSudachi { Core, Small, Local }

internal data class SudachiState(
    val fingerprint: String? = null,
    val installed: Boolean = false,
    val kind: InstalledSudachi? = null,
) {
    fun has(edition: SudachiEdition) = kind?.name == edition.name
}

/** Blocking operations run on the repository's IO dispatcher. Publication never closes a dictionary in use. */
internal class SudachiDictManager(
    private val directory: File,
    private val open: (File) -> DictionaryTokenizer = ::SudachiTokenizer,
) : AutoCloseable {
    private val file = File(directory, "system.dic")
    private val metadata = File(directory, "system.kind")
    private val lock = ReentrantReadWriteLock()
    private var active: DictionaryTokenizer? = null
    private val current = MutableStateFlow(SudachiState())
    val state = current.asStateFlow()

    @Synchronized
    fun load() {
        directory.listFiles()?.filter { it.name.startsWith("stage-") }?.forEach { it.delete() }
        if (!file.isFile) return
        try {
            val hash = file.inputStream().use { it.digestTo(null) }
            val next = validate(file)
            val kind = readKind(hash) ?: identify(hash).also { saveKind(hash, it) }
            publish(next, hash, kind)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (active == null) current.value = SudachiState(installed = true)
        }
    }

    @Synchronized
    fun install(source: InputStream, edition: SudachiEdition? = null, progress: (Long) -> Unit = {}) {
        Files.createDirectories(directory.toPath())
        val archive = File.createTempFile("stage-", ".input", directory)
        val candidate = File(directory, archive.name + ".dic")
        try {
            val hash = source.digestTo(archive, progress)
            if (edition != null && (hash != edition.zipHash || archive.length() != edition.bytes)) {
                throw IOException("SudachiDict ZIP checksum mismatch")
            }
            val zipped = archive.inputStream().use { it.read() == 0x50 && it.read() == 0x4b }
            val dicHash = if (zipped) {
                ZipFile(archive).use { zip ->
                    val entry = zip.entries().asSequence().filter {
                        !it.isDirectory && it.name.endsWith(".dic", true) && !it.name.startsWith("__MACOSX/")
                    }.singleOrNull() ?: throw IOException("Expected one Sudachi system dictionary")
                    // Never resolve the entry's path against the filesystem.
                    zip.getInputStream(entry).use { it.digestTo(candidate, crc = entry.crc) }
                }
            } else {
                Files.move(archive.toPath(), candidate.toPath())
                hash
            }
            if (edition != null && dicHash != edition.dicHash) throw IOException("SudachiDict checksum mismatch")
            val next = validate(candidate)
            try {
                Files.move(candidate.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (failure: Throwable) {
                next.close()
                throw failure
            }
            val kind = identify(dicHash)
            saveKind(dicHash, kind)
            publish(next, dicHash, kind)
        } finally {
            archive.delete()
            candidate.delete()
        }
    }

    private fun identify(hash: String): InstalledSudachi = when (hash) {
        SudachiEdition.Core.dicHash -> InstalledSudachi.Core
        SudachiEdition.Small.dicHash -> InstalledSudachi.Small
        else -> InstalledSudachi.Local
    }

    // Keep the edition across future release pin changes. A stale record after an interrupted
    // replacement cannot describe a different dictionary, and older installs need no redownload.
    private fun readKind(hash: String): InstalledSudachi? = try {
        val record = metadata.readText()
        InstalledSudachi.entries.firstOrNull { record == "$hash:" + it.name }
    } catch (_: IOException) {
        null
    }

    private fun saveKind(hash: String, kind: InstalledSudachi) {
        try {
            metadata.writeText("$hash:" + kind.name)
        } catch (_: IOException) {
            // Optional metadata can be reconstructed from the committed dictionary.
            metadata.delete()
        }
    }

    private fun validate(path: File): DictionaryTokenizer {
        try {
            val next = open(path)
            try {
                check(next.tokenize("日本語").isNotEmpty())
                return next
            } catch (failure: Throwable) {
                next.close()
                throw failure
            }
        } catch (error: LinkageError) {
            throw IOException("Sudachi initialization failed", error)
        }
    }

    fun tokenizer(fingerprint: String) = JapaneseFuriganaTokenizer { text ->
        lock.read {
            check(current.value.fingerprint == fingerprint)
            try {
                checkNotNull(active).tokenize(text)
            } catch (error: LinkageError) {
                throw IOException("Sudachi tokenizer unavailable", error)
            }
        }
    }

    private fun publish(next: DictionaryTokenizer?, hash: String?, kind: InstalledSudachi? = null) = lock.write {
        val old = active
        active = next
        current.value = SudachiState(hash, file.isFile, kind)
        try {
            old?.close()
        } catch (_: IOException) {
            // If explicit unmapping is unavailable the unreachable mapping is released by GC.
        } catch (_: LinkageError) {
            // Some Android runtimes do not expose the JVM direct buffer cleaner.
        }
    }

    @Synchronized
    fun delete() {
        Files.deleteIfExists(file.toPath())
        metadata.delete()
        publish(null, null)
    }

    @Synchronized
    override fun close() { publish(null, null) }

    private fun InputStream.digestTo(target: File?, progress: (Long) -> Unit = {}, crc: Long? = null): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val checksum = java.util.zip.CRC32()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        target?.outputStream().use { out ->
            while (true) {
                val n = read(buffer)
                if (n < 0) break
                total += n
                if (total > 768L * 1024 * 1024) throw IOException("Dictionary too large")
                digest.update(buffer, 0, n)
                if (crc != null) checksum.update(buffer, 0, n)
                out?.write(buffer, 0, n)
                progress(total)
            }
        }
        if (crc != null && checksum.value != crc) throw IOException("SudachiDict CRC mismatch")
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
