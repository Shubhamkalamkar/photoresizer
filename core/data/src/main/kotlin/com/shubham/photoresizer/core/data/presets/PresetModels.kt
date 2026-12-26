package com.shubham.photoresizer.core.data.presets

import com.shubham.photoresizer.core.common.model.AppLanguage
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.model.PresetSourceType
import com.shubham.photoresizer.core.common.model.VerificationStatus
import kotlinx.serialization.Serializable

@Serializable
data class LocalizedText(
    val en: String,
    val hi: String,
    val mr: String,
) {
    fun forLanguage(language: AppLanguage): String =
        when (language) {
            AppLanguage.ENGLISH -> en
            AppLanguage.HINDI -> hi
            AppLanguage.MARATHI -> mr
        }
}

@Serializable
data class PresetCatalogEnvelope(
    val catalogSchemaVersion: Int,
    val catalogVersion: String,
    val generatedAt: String,
    val presets: List<PresetItem>,
)

/**
 * Versioned data-driven requirement preset.
 * Includes optional nullable fields (printWidthMm, printHeightMm, dpiHint, backgroundRequirement,
 * copiesPerSheet) so Release 1.1 Passport/ID print sheets plug in without breaking schema.
 */
@Serializable
data class PresetItem(
    val id: String,
    val labels: LocalizedText,
    val category: String,
    val region: String,
    val authorityName: String? = null,
    val widthPx: Int? = null,
    val heightPx: Int? = null,
    val aspectRatio: String? = null,
    val minBytes: Long? = null,
    val maxBytes: Long? = null,
    val allowedFormats: List<String>,
    val printWidthMm: Float? = null,
    val printHeightMm: Float? = null,
    val dpiHint: Int? = null,
    val backgroundRequirement: String? = null,
    val copiesPerSheet: Int? = null,
    val sourceType: PresetSourceType,
    val sourceUrl: String? = null,
    val verifiedAt: String? = null,
    val expiresAt: String? = null,
    val version: String,
    val disclaimerKey: String,
) {
    fun parsedAllowedFormats(): List<ImageFormat> =
        allowedFormats.mapNotNull { key ->
            ImageFormat.entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
        }
}

object PresetVerificationEvaluator {
    private val isoDateRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    /**
     * Evaluates runtime [VerificationStatus] against [todayIsoDate] (YYYY-MM-DD).
     * Automatically downgrades expired or incomplete official presets to OFFICIAL_NEEDS_REVERIFICATION
     * so stale or unverified claims are NEVER presented as officially accepted.
     */
    fun evaluateStatus(preset: PresetItem, todayIsoDate: String): VerificationStatus =
        when (preset.sourceType) {
            PresetSourceType.GENERIC_PLATFORM,
            PresetSourceType.SOCIAL,
            -> VerificationStatus.GENERIC_TEMPLATE
            PresetSourceType.USER_CUSTOM -> VerificationStatus.USER_CUSTOM
            PresetSourceType.OFFICIAL_VERIFIED -> {
                val hasValidUrl = preset.sourceUrl?.startsWith("https://") == true
                val verifiedAt = preset.verifiedAt?.takeIf { isoDateRegex.matches(it) }
                val expiresAt = preset.expiresAt?.takeIf { isoDateRegex.matches(it) }
                val isCurrent = hasValidUrl &&
                    verifiedAt != null &&
                    expiresAt != null &&
                    todayIsoDate <= expiresAt
                if (isCurrent) {
                    VerificationStatus.OFFICIAL_CURRENT
                } else {
                    VerificationStatus.OFFICIAL_NEEDS_REVERIFICATION
                }
            }
        }
}

object PresetCatalogValidator {
    private val isoDateRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun validate(catalog: PresetCatalogEnvelope): List<String> {
        val errors = mutableListOf<String>()
        if (catalog.catalogSchemaVersion <= 0) {
            errors += "catalogSchemaVersion must be positive"
        }
        if (catalog.catalogVersion.isBlank()) {
            errors += "catalogVersion must not be blank"
        }
        if (!isoDateRegex.matches(catalog.generatedAt)) {
            errors += "generatedAt must be ISO-8601 YYYY-MM-DD"
        }

        val seenIds = mutableSetOf<String>()
        for (preset in catalog.presets) {
            if (preset.id.isBlank()) {
                errors += "Preset id must not be blank"
            } else if (!seenIds.add(preset.id)) {
                errors += "Duplicate preset id: ${preset.id}"
            }
            if (preset.labels.en.isBlank() || preset.labels.hi.isBlank() || preset.labels.mr.isBlank()) {
                errors += "${preset.id}: en, hi, and mr labels are all required"
            }
            if (preset.parsedAllowedFormats().isEmpty()) {
                errors += "${preset.id}: must declare at least one valid allowedFormat"
            }
            if (preset.version.isBlank()) {
                errors += "${preset.id}: version must not be blank"
            }
            if (preset.minBytes != null && preset.maxBytes != null && preset.minBytes > preset.maxBytes) {
                errors += "${preset.id}: minBytes exceeds maxBytes"
            }

            if (preset.sourceType == PresetSourceType.OFFICIAL_VERIFIED) {
                if (preset.sourceUrl.isNullOrBlank() || !preset.sourceUrl.startsWith("https://")) {
                    errors += "${preset.id}: OFFICIAL_VERIFIED preset requires https:// sourceUrl"
                }
                val v = preset.verifiedAt
                val e = preset.expiresAt
                if (v == null || !isoDateRegex.matches(v)) {
                    errors += "${preset.id}: OFFICIAL_VERIFIED preset requires ISO verifiedAt date"
                }
                if (e == null || !isoDateRegex.matches(e)) {
                    errors += "${preset.id}: OFFICIAL_VERIFIED preset requires ISO expiresAt date"
                }
                if (v != null && e != null && isoDateRegex.matches(v) && isoDateRegex.matches(e) && e < v) {
                    errors += "${preset.id}: expiresAt must be on or after verifiedAt"
                }
            }
        }
        return errors
    }
}

enum class CheckState {
    PASS,
    FAIL,
    NOT_SPECIFIED,
}

data class RequirementCheckResult(
    val dimensionCheck: CheckState,
    val fileSizeCheck: CheckState,
    val formatCheck: CheckState,
) {
    val overallPass: Boolean
        get() = dimensionCheck != CheckState.FAIL &&
            fileSizeCheck != CheckState.FAIL &&
            formatCheck != CheckState.FAIL
}

object RequirementChecker {
    fun evaluate(
        widthPx: Int,
        heightPx: Int,
        byteSize: Long,
        format: ImageFormat?,
        requiredWidthPx: Int? = null,
        requiredHeightPx: Int? = null,
        minBytes: Long? = null,
        maxBytes: Long? = null,
        allowedFormats: List<ImageFormat> = emptyList(),
    ): RequirementCheckResult {
        val dimCheck = when {
            requiredWidthPx == null && requiredHeightPx == null -> CheckState.NOT_SPECIFIED
            (requiredWidthPx == null || widthPx == requiredWidthPx) &&
                (requiredHeightPx == null || heightPx == requiredHeightPx) -> CheckState.PASS
            else -> CheckState.FAIL
        }

        val sizeCheck = when {
            minBytes == null && maxBytes == null -> CheckState.NOT_SPECIFIED
            (minBytes == null || byteSize >= minBytes) &&
                (maxBytes == null || byteSize <= maxBytes) -> CheckState.PASS
            else -> CheckState.FAIL
        }

        val fmtCheck = when {
            allowedFormats.isEmpty() -> CheckState.NOT_SPECIFIED
            format != null && format in allowedFormats -> CheckState.PASS
            else -> CheckState.FAIL
        }

        return RequirementCheckResult(
            dimensionCheck = dimCheck,
            fileSizeCheck = sizeCheck,
            formatCheck = fmtCheck,
        )
    }

    fun evaluatePreset(
        widthPx: Int,
        heightPx: Int,
        byteSize: Long,
        format: ImageFormat?,
        preset: PresetItem,
    ): RequirementCheckResult =
        evaluate(
            widthPx = widthPx,
            heightPx = heightPx,
            byteSize = byteSize,
            format = format,
            requiredWidthPx = preset.widthPx,
            requiredHeightPx = preset.heightPx,
            minBytes = preset.minBytes,
            maxBytes = preset.maxBytes,
            allowedFormats = preset.parsedAllowedFormats(),
        )
}
