package com.shubham.photoresizer.core.media.storage

import android.os.StatFs
import com.shubham.photoresizer.core.common.result.AppResult
import com.shubham.photoresizer.core.common.result.MediaError
import java.io.File

object StorageSpaceEvaluator {
    const val DEFAULT_SAFETY_MARGIN_BYTES = 10L * 1024L * 1024L // 10 MB reserve

    fun hasSufficientSpace(
        availableBytes: Long,
        estimatedRequiredBytes: Long,
        safetyMarginBytes: Long = DEFAULT_SAFETY_MARGIN_BYTES,
    ): Boolean {
        if (availableBytes <= 0L) return false
        val needed = estimatedRequiredBytes.coerceAtLeast(0L) + safetyMarginBytes.coerceAtLeast(0L)
        return availableBytes >= needed
    }
}

interface StorageSpaceChecker {
    fun ensureAvailable(targetDir: File, estimatedRequiredBytes: Long): AppResult<Unit, MediaError>
}

class StatFsStorageSpaceChecker : StorageSpaceChecker {
    override fun ensureAvailable(targetDir: File, estimatedRequiredBytes: Long): AppResult<Unit, MediaError> {
        val probeDir = if (targetDir.exists()) targetDir else targetDir.parentFile ?: targetDir
        return runCatching {
            if (!probeDir.exists()) {
                probeDir.mkdirs()
            }
            val stats = StatFs(probeDir.absolutePath)
            val available = stats.availableBytes
            if (StorageSpaceEvaluator.hasSufficientSpace(available, estimatedRequiredBytes)) {
                AppResult.Success(Unit)
            } else {
                AppResult.Error(MediaError.InsufficientStorage())
            }
        }.getOrElse { ex ->
            AppResult.Error(MediaError.IoFailure(ex))
        }
    }
}
