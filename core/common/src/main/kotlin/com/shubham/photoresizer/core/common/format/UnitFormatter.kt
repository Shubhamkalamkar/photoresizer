package com.shubham.photoresizer.core.common.format

import com.shubham.photoresizer.core.common.model.KbUnitStandard
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Locale-aware formatter that always displays explicit units (B, KB, MB, px, %, mm).
 */
object UnitFormatter {
    fun formatBytes(
        bytes: Long,
        standard: KbUnitStandard = KbUnitStandard.DECIMAL_1000,
        locale: Locale = Locale.getDefault(),
    ): String {
        val safeBytes = bytes.coerceAtLeast(0L)
        val unit = standard.bytesPerKb.toDouble()
        val mb = unit * unit
        return when {
            safeBytes < standard.bytesPerKb -> String.format(locale, "%d B", safeBytes)
            safeBytes < mb -> {
                val value = safeBytes / unit
                if (value >= 100.0) {
                    String.format(locale, "%.0f KB", value)
                } else {
                    String.format(locale, "%.1f KB", value)
                }
            }
            else -> String.format(locale, "%.2f MB", safeBytes / mb)
        }
    }

    fun formatDimensions(
        widthPx: Int,
        heightPx: Int,
        locale: Locale = Locale.getDefault(),
    ): String = String.format(locale, "%d × %d px", widthPx.coerceAtLeast(0), heightPx.coerceAtLeast(0))

    fun formatSizeChangePercent(
        originalBytes: Long,
        outputBytes: Long,
        locale: Locale = Locale.getDefault(),
    ): String {
        if (originalBytes <= 0L) return String.format(locale, "0%%")
        val delta = ((originalBytes - outputBytes).toDouble() / originalBytes.toDouble()) * 100.0
        val rounded = abs(delta).roundToInt()
        return when {
            delta > 0.0 -> String.format(locale, "-%d%%", rounded)
            delta < 0.0 -> String.format(locale, "+%d%%", rounded)
            else -> String.format(locale, "0%%")
        }
    }

    fun kbToBytes(kb: Double, standard: KbUnitStandard = KbUnitStandard.DECIMAL_1000): Long =
        (kb.coerceAtLeast(0.0) * standard.bytesPerKb).toLong()

    fun mbToBytes(mb: Double, standard: KbUnitStandard = KbUnitStandard.DECIMAL_1000): Long =
        (mb.coerceAtLeast(0.0) * standard.bytesPerKb * standard.bytesPerKb).toLong()
}
