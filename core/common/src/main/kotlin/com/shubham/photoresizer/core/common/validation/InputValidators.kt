package com.shubham.photoresizer.core.common.validation

import com.shubham.photoresizer.core.common.model.KbUnitStandard

object InputValidators {
    const val MIN_DIMENSION_PX = 16
    const val MAX_DIMENSION_PX = 12_000
    const val MAX_OUTPUT_PIXELS = 48_000_000L
    const val MIN_TARGET_BYTES = 2_000L
    const val MAX_TARGET_BYTES = 50_000_000L
    const val MIN_QUALITY = 1
    const val MAX_QUALITY = 100

    sealed interface ValidationOutcome {
        data object Valid : ValidationOutcome
        data class Invalid(val reason: ValidationReason) : ValidationOutcome
    }

    enum class ValidationReason {
        EMPTY_VALUE,
        NOT_A_NUMBER,
        TOO_SMALL,
        TOO_LARGE,
        EXCEEDS_MAX_PIXELS,
    }

    fun validateDimensions(widthRaw: String, heightRaw: String): Pair<ValidationOutcome, ValidationOutcome> {
        val wOutcome = validateSingleDimension(widthRaw)
        val hOutcome = validateSingleDimension(heightRaw)
        if (wOutcome is ValidationOutcome.Valid && hOutcome is ValidationOutcome.Valid) {
            val w = widthRaw.trim().toLong()
            val h = heightRaw.trim().toLong()
            if (w * h > MAX_OUTPUT_PIXELS) {
                val pixelError = ValidationOutcome.Invalid(ValidationReason.EXCEEDS_MAX_PIXELS)
                return pixelError to pixelError
            }
        }
        return wOutcome to hOutcome
    }

    fun validateSingleDimension(raw: String): ValidationOutcome {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ValidationOutcome.Invalid(ValidationReason.EMPTY_VALUE)
        val value = trimmed.toIntOrNull() ?: return ValidationOutcome.Invalid(ValidationReason.NOT_A_NUMBER)
        return when {
            value < MIN_DIMENSION_PX -> ValidationOutcome.Invalid(ValidationReason.TOO_SMALL)
            value > MAX_DIMENSION_PX -> ValidationOutcome.Invalid(ValidationReason.TOO_LARGE)
            else -> ValidationOutcome.Valid
        }
    }

    fun validateTargetSize(
        rawValue: String,
        isMegabytes: Boolean,
        standard: KbUnitStandard = KbUnitStandard.DECIMAL_1000,
    ): ValidationOutcome {
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) return ValidationOutcome.Invalid(ValidationReason.EMPTY_VALUE)
        val parsed = trimmed.toDoubleOrNull() ?: return ValidationOutcome.Invalid(ValidationReason.NOT_A_NUMBER)
        if (!parsed.isFinite() || parsed <= 0.0) return ValidationOutcome.Invalid(ValidationReason.TOO_SMALL)
        val factor = if (isMegabytes) standard.bytesPerKb.toDouble() * standard.bytesPerKb else standard.bytesPerKb.toDouble()
        val bytes = parsed * factor
        return when {
            bytes < MIN_TARGET_BYTES -> ValidationOutcome.Invalid(ValidationReason.TOO_SMALL)
            bytes > MAX_TARGET_BYTES -> ValidationOutcome.Invalid(ValidationReason.TOO_LARGE)
            else -> ValidationOutcome.Valid
        }
    }

    fun sanitizeOutputBaseName(rawName: String, fallback: String = "photo_utility"): String {
        val withoutExt = rawName.substringBeforeLast('.').ifBlank { rawName }
        val cleaned = withoutExt
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_', '.', '-')
            .take(64)
        return cleaned.ifBlank { fallback }
    }
}
