package com.shubham.photoresizer.core.common.model

import com.shubham.photoresizer.core.common.result.AppResult
import com.shubham.photoresizer.core.common.result.ProcessingError
import kotlinx.serialization.Serializable

@Serializable
enum class ImageFormat(
    val extension: String,
    val mimeType: String,
    val displayName: String,
    val supportsLossyQuality: Boolean,
    val supportsTransparency: Boolean,
) {
    JPEG(
        extension = "jpg",
        mimeType = "image/jpeg",
        displayName = "JPEG",
        supportsLossyQuality = true,
        supportsTransparency = false,
    ),
    PNG(
        extension = "png",
        mimeType = "image/png",
        displayName = "PNG",
        supportsLossyQuality = false,
        supportsTransparency = true,
    ),
    WEBP(
        extension = "webp",
        mimeType = "image/webp",
        displayName = "WebP",
        supportsLossyQuality = true,
        supportsTransparency = true,
    );

    companion object {
        fun fromMimeType(mimeType: String?): ImageFormat? =
            when (mimeType?.lowercase()) {
                "image/jpeg", "image/jpg" -> JPEG
                "image/png" -> PNG
                "image/webp" -> WEBP
                else -> null
            }

        fun fromStorageKey(key: String?): ImageFormat =
            entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: JPEG
    }
}

/**
 * Forward-compatible operation identifiers for history and checkpoints.
 * Stored as strings so future releases (PDF, Passport, Batch) never break older readers.
 */
enum class OperationType(val storageKey: String) {
    COMPRESS("COMPRESS"),
    RESIZE("RESIZE"),
    CONVERT("CONVERT"),
    EDIT("EDIT"),
    IMAGE_TO_PDF("IMAGE_TO_PDF"),
    PASSPORT_SHEET("PASSPORT_SHEET"),
    SIGNATURE_PREP("SIGNATURE_PREP"),
    BATCH("BATCH"),
    UNKNOWN("UNKNOWN");

    companion object {
        fun fromStorageKey(raw: String?): OperationType =
            entries.firstOrNull { it.storageKey.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

enum class ProcessingStatus(val storageKey: String) {
    QUEUED("QUEUED"),
    PROCESSING("PROCESSING"),
    COMPLETED("COMPLETED"),
    FAILED("FAILED"),
    CANCELLED("CANCELLED"),
    INTERRUPTED("INTERRUPTED"),
    SKIPPED("SKIPPED"),
    UNKNOWN("UNKNOWN");

    companion object {
        fun fromStorageKey(raw: String?): ProcessingStatus =
            entries.firstOrNull { it.storageKey.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

enum class KbUnitStandard(val bytesPerKb: Int, val storageKey: String) {
    /**
     * Recommended conservative default: keeping output <= N * 1,000 bytes
     * guarantees compliance with both 1,000-byte and 1,024-byte portal validators.
     */
    DECIMAL_1000(1_000, "DECIMAL_1000"),
    BINARY_1024(1_024, "BINARY_1024");

    companion object {
        fun fromStorageKey(raw: String?): KbUnitStandard =
            entries.firstOrNull { it.storageKey.equals(raw, ignoreCase = true) } ?: DECIMAL_1000
    }
}

enum class ThemeMode(val storageKey: String) {
    SYSTEM("SYSTEM"),
    LIGHT("LIGHT"),
    DARK("DARK");

    companion object {
        fun fromStorageKey(raw: String?): ThemeMode =
            entries.firstOrNull { it.storageKey.equals(raw, ignoreCase = true) } ?: SYSTEM
    }
}

enum class AppLanguage(val tag: String, val nativeLabel: String) {
    ENGLISH("en", "English"),
    HINDI("hi", "हिन्दी"),
    MARATHI("mr", "मराठी");

    companion object {
        fun fromTag(tag: String?): AppLanguage =
            when {
                tag == null -> ENGLISH
                tag.startsWith("hi", ignoreCase = true) -> HINDI
                tag.startsWith("mr", ignoreCase = true) -> MARATHI
                else -> ENGLISH
            }
    }
}

enum class PresetSourceType {
    GENERIC_PLATFORM,
    SOCIAL,
    OFFICIAL_VERIFIED,
    USER_CUSTOM,
}

enum class VerificationStatus {
    OFFICIAL_CURRENT,
    OFFICIAL_NEEDS_REVERIFICATION,
    GENERIC_TEMPLATE,
    USER_CUSTOM,
}

@Serializable
data class VerificationReceipt(
    val verifiedAtEpochMs: Long,
    val actualBytes: Long,
    val widthPx: Int,
    val heightPx: Int,
    val mimeType: String,
    val headerValid: Boolean,
    val decodeValid: Boolean,
    val targetSatisfied: Boolean,
)

/**
 * Pluggable verification seam: ImageOutputVerifier in MVP, PdfOutputVerifier in Release 1.1.
 */
interface OutputVerifier<in Spec> {
    suspend fun verify(filePath: String, spec: Spec): AppResult<VerificationReceipt, ProcessingError>
}

enum class ToolId {
    COMPRESS,
    RESIZE,
    CONVERT,
    EDIT,
    PRESETS,
    HISTORY,
    SETTINGS,
    IMAGE_TO_PDF,
    PASSPORT_SHEET,
    SIGNATURE_PREP,
    BATCH,
}

enum class ToolSection {
    PRIMARY,
    CORE,
    UTILITY,
    COMING_IN_R1_1,
}

data class ToolDescriptor(
    val id: ToolId,
    val section: ToolSection,
    val isAvailableInBuild: Boolean,
    val order: Int,
)

/**
 * Extensible registry allowing Release 1.1 modules (PDF, Passport/ID, Batch)
 * to plug into Home without modifying core navigation contracts.
 */
class OperationRegistry(tools: List<ToolDescriptor> = defaultMvpTools()) {
    private val sortedTools: List<ToolDescriptor> = tools.sortedBy { it.order }

    fun availableBySection(section: ToolSection): List<ToolDescriptor> =
        sortedTools.filter { it.section == section && it.isAvailableInBuild }

    fun allTools(): List<ToolDescriptor> = sortedTools

    companion object {
        fun defaultMvpTools(): List<ToolDescriptor> = listOf(
            ToolDescriptor(ToolId.COMPRESS, ToolSection.PRIMARY, isAvailableInBuild = true, order = 10),
            ToolDescriptor(ToolId.RESIZE, ToolSection.CORE, isAvailableInBuild = true, order = 20),
            ToolDescriptor(ToolId.CONVERT, ToolSection.CORE, isAvailableInBuild = true, order = 30),
            ToolDescriptor(ToolId.EDIT, ToolSection.CORE, isAvailableInBuild = true, order = 40),
            ToolDescriptor(ToolId.PRESETS, ToolSection.UTILITY, isAvailableInBuild = true, order = 50),
            ToolDescriptor(ToolId.HISTORY, ToolSection.UTILITY, isAvailableInBuild = true, order = 60),
            ToolDescriptor(ToolId.SETTINGS, ToolSection.UTILITY, isAvailableInBuild = true, order = 70),
        )
    }
}
