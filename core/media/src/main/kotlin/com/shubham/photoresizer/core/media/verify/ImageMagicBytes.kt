package com.shubham.photoresizer.core.media.verify

import com.shubham.photoresizer.core.common.model.ImageFormat
import java.io.File
import java.io.FileInputStream

/**
 * Inspects actual file header magic bytes so renamed/spoofed/corrupt files
 * cannot pass format verification.
 */
object ImageMagicBytes {
    const val HEADER_BYTES_REQUIRED = 12

    fun detectFormat(header: ByteArray, length: Int = header.size): ImageFormat? {
        if (length >= 3 &&
            header[0] == 0xFF.toByte() &&
            header[1] == 0xD8.toByte() &&
            header[2] == 0xFF.toByte()
        ) {
            return ImageFormat.JPEG
        }

        if (length >= 8 &&
            header[0] == 0x89.toByte() &&
            header[1] == 0x50.toByte() && // 'P'
            header[2] == 0x4E.toByte() && // 'N'
            header[3] == 0x47.toByte() && // 'G'
            header[4] == 0x0D.toByte() &&
            header[5] == 0x0A.toByte() &&
            header[6] == 0x1A.toByte() &&
            header[7] == 0x0A.toByte()
        ) {
            return ImageFormat.PNG
        }

        if (length >= 12 &&
            header[0] == 0x52.toByte() && // 'R'
            header[1] == 0x49.toByte() && // 'I'
            header[2] == 0x46.toByte() && // 'F'
            header[3] == 0x46.toByte() && // 'F'
            header[8] == 0x57.toByte() && // 'W'
            header[9] == 0x45.toByte() && // 'E'
            header[10] == 0x42.toByte() && // 'B'
            header[11] == 0x50.toByte()    // 'P'
        ) {
            return ImageFormat.WEBP
        }

        return null
    }

    fun detectFormat(file: File): ImageFormat? {
        if (!file.exists() || !file.isFile || file.length() == 0L) return null
        val buffer = ByteArray(HEADER_BYTES_REQUIRED)
        val read = runCatching {
            FileInputStream(file).use { stream -> stream.read(buffer) }
        }.getOrDefault(-1)
        return if (read > 0) detectFormat(buffer, read) else null
    }

    fun matchesExpectedFormat(file: File, expected: ImageFormat): Boolean =
        detectFormat(file) == expected
}
