package dev.bookkeeper.android.core.storage

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages immutable local copies of downloaded book files in app-private storage,
 * keyed by content SHA-256 (matching bookkeeper-server's content addressing).
 */
@Singleton
class BookFileStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val booksDir: File
        get() = File(context.filesDir, "books").apply { if (!exists()) mkdirs() }

    fun fileFor(sha256: String, format: String): File {
        val ext = format.lowercase().removePrefix(".")
        val safeSha = sha256.lowercase().filter { it.isLetterOrDigit() }
        return File(booksDir, "$safeSha.$ext")
    }

    fun partialFileFor(sha256: String, format: String): File {
        val target = fileFor(sha256, format)
        return File(target.parentFile, "${target.name}.part")
    }

    fun exists(sha256: String, format: String): Boolean {
        val file = fileFor(sha256, format)
        return file.exists() && file.length() > 0L
    }

    fun commitPartial(sha256: String, format: String): File {
        val partial = partialFileFor(sha256, format)
        val target = fileFor(sha256, format)
        if (target.exists()) target.delete()
        check(partial.renameTo(target)) { "Failed to commit downloaded file ${target.name}" }
        return target
    }

    fun delete(sha256: String, format: String): Boolean {
        partialFileFor(sha256, format).delete()
        return fileFor(sha256, format).delete()
    }

    fun totalDownloadedBytes(): Long =
        booksDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") }
            ?.sumOf { it.length() }
            ?: 0L

    fun clearAll() {
        booksDir.listFiles()?.forEach { it.delete() }
    }
}
