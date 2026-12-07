package com.xaarlox.keytlin.data.backup

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Reads and writes backup files chosen by the user through the system file picker
 * (Storage Access Framework): the app needs no storage permission and sees only that one file
 */
class BackupFileStore(
    private val contentResolver: ContentResolver,
    private val ioDispatcher: CoroutineDispatcher
) {

    /** @throws IOException if the file cannot be written */
    suspend fun write(uri: Uri, bytes: ByteArray) = withContext(ioDispatcher) {
        // "wt" — truncate: overwriting a bigger old file must not leave its tail behind
        val output = contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("Cannot open the file for writing")
        output.use { it.write(bytes) }
    }

    /** @throws IOException if the file cannot be read or is larger than [MAX_BACKUP_BYTES] */
    suspend fun read(uri: Uri): ByteArray = withContext(ioDispatcher) {
        val input = contentResolver.openInputStream(uri)
            ?: throw IOException("Cannot open the file for reading")
        input.use { readLimited(it) }
    }

    private fun readLimited(input: InputStream): ByteArray {
        val result = ByteArrayOutputStream()
        val chunk = ByteArray(8 * 1024)
        while (true) {
            val read = input.read(chunk)
            if (read < 0) break
            if (result.size() + read > MAX_BACKUP_BYTES) {
                throw IOException("The file is too large to be a Keytlin backup")
            }
            result.write(chunk, 0, read)
        }
        return result.toByteArray()
    }

    companion object {
        /** A vault is at most a few MB (server limit 2 MB); anything much bigger is not a backup */
        const val MAX_BACKUP_BYTES = 20 * 1024 * 1024

        /** Suggested name in the "Save as" picker, e.g. keytlin-backup-2026-12-07.ktln */
        fun suggestedFileName(now: Date = Date()): String =
            "keytlin-backup-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now)}.ktln"
    }
}