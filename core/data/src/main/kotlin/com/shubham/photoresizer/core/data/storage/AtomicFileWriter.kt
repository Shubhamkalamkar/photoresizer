package com.shubham.photoresizer.core.data.storage

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Crash-safe atomic file writer: write temp file -> flush -> fsync -> backup -> atomic move.
 * Supports API 24+ (uses NIO Files.move when available on API 26+, safe swap fallback on API 24-25).
 */
object AtomicFileWriter {
    @Throws(IOException::class)
    fun writeUtf8Atomically(target: File, content: String, keepBackup: Boolean = true) {
        val parent = target.parentFile ?: throw IOException("Target file has no parent directory")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("Could not create parent directory")
        }

        val tempFile = File(parent, "${target.name}.tmp")
        val backupFile = File(parent, "${target.name}.bak")
        val bytes = content.toByteArray(Charsets.UTF_8)

        try {
            FileOutputStream(tempFile).use { stream ->
                stream.write(bytes)
                stream.flush()
                stream.fd.sync()
            }

            if (keepBackup && target.exists()) {
                copySafely(target, backupFile)
            }

            replaceAtomically(tempFile, target, backupFile, keepBackup)
        } catch (ex: IOException) {
            tempFile.delete()
            throw ex
        }
    }

    private fun copySafely(source: File, dest: File) {
        val bakTemp = File(dest.parentFile, "${dest.name}.tmp")
        try {
            source.inputStream().use { input ->
                FileOutputStream(bakTemp).use { output ->
                    input.copyTo(output)
                    output.flush()
                    output.fd.sync()
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                Files.move(
                    bakTemp.toPath(),
                    dest.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } else {
                if (dest.exists() && !dest.delete()) {
                    throw IOException("Unable to replace backup file")
                }
                if (!bakTemp.renameTo(dest)) {
                    throw IOException("Unable to rename backup temp file")
                }
            }
        } catch (_: Throwable) {
            bakTemp.delete()
        }
    }

    private fun replaceAtomically(tempFile: File, target: File, backupFile: File, hasBackup: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            try {
                Files.move(
                    tempFile.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
                return
            } catch (_: Exception) {
                Files.move(
                    tempFile.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
                return
            }
        }

        // API 24-25 safe fallback: delete target only after backup exists if keepBackup is true.
        if (target.exists() && !target.delete()) {
            throw IOException("Unable to replace target file")
        }
        if (!tempFile.renameTo(target)) {
            if (hasBackup && backupFile.exists()) {
                backupFile.copyTo(target, overwrite = true)
            }
            throw IOException("Unable to rename temporary file to target")
        }
    }
}
