package com.shubham.photoresizer.core.data.storage

import com.shubham.photoresizer.core.common.dispatchers.AppDispatchers
import com.shubham.photoresizer.core.common.logging.AppLogger
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Owns app-private temporary working files and shareable export copies.
 * Working files live strictly under cacheDir/processing_tmp/<jobId>/.
 * Shareable files live strictly under cacheDir/shared_exports/.
 */
class TempFileManager(
    cacheRootDir: File,
    private val dispatchers: AppDispatchers,
    private val logger: AppLogger,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    val processingRoot: File = File(cacheRootDir, PROCESSING_DIR_NAME)
    val sharedExportsRoot: File = File(cacheRootDir, SHARED_EXPORTS_DIR_NAME)

    @Throws(IOException::class)
    suspend fun createJobDir(jobId: String): File = withContext(dispatchers.io) {
        val safeId = jobId.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "job_${clockMs()}" }
        val dir = File(processingRoot, safeId)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("Failed to create processing temp directory")
        }
        dir
    }

    suspend fun deleteJobDir(tempDirName: String): Boolean = withContext(dispatchers.io) {
        val safeName = File(tempDirName).name
        if (safeName.isBlank() || safeName == "." || safeName == "..") return@withContext false
        val target = File(processingRoot, safeName)
        if (!target.exists()) return@withContext true
        val deleted = target.deleteRecursively()
        if (!deleted) {
            logger.warn(TAG, "Failed to delete job temp directory")
        }
        deleted
    }

    /**
     * Sweeps orphaned processing directories (excluding an active job if any)
     * and expired shared export files older than [sharedExportTtlMs].
     */
    suspend fun cleanupStale(
        activeTempDirName: String? = null,
        sharedExportTtlMs: Long = DEFAULT_SHARED_TTL_MS,
    ): CleanupReport = withContext(dispatchers.io) {
        var removedJobDirs = 0
        var removedSharedFiles = 0
        val now = clockMs()

        processingRoot.listFiles()?.forEach { child ->
            if (activeTempDirName != null && child.name == activeTempDirName) {
                return@forEach
            }
            if (child.deleteRecursively()) {
                removedJobDirs++
            }
        }

        sharedExportsRoot.listFiles()?.forEach { child ->
            val ageMs = now - child.lastModified()
            if (ageMs >= sharedExportTtlMs && child.deleteRecursively()) {
                removedSharedFiles++
            }
        }

        if (removedJobDirs > 0 || removedSharedFiles > 0) {
            logger.info(
                TAG,
                "Cleaned $removedJobDirs stale temp dirs and $removedSharedFiles expired share files",
            )
        }
        CleanupReport(removedJobDirs = removedJobDirs, removedSharedFiles = removedSharedFiles)
    }

    data class CleanupReport(
        val removedJobDirs: Int,
        val removedSharedFiles: Int,
    )

    companion object {
        const val PROCESSING_DIR_NAME = "processing_tmp"
        const val SHARED_EXPORTS_DIR_NAME = "shared_exports"
        const val DEFAULT_SHARED_TTL_MS = 24L * 60L * 60L * 1000L
        private const val TAG = "TempFileManager"
    }
}
