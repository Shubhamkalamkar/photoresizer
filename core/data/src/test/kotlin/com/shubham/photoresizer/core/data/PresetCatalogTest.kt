package com.shubham.photoresizer.core.data

import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.model.PresetSourceType
import com.shubham.photoresizer.core.common.model.VerificationStatus
import com.shubham.photoresizer.core.data.presets.CheckState
import com.shubham.photoresizer.core.data.presets.LocalizedText
import com.shubham.photoresizer.core.data.presets.PresetCatalogEnvelope
import com.shubham.photoresizer.core.data.presets.PresetCatalogValidator
import com.shubham.photoresizer.core.data.presets.PresetItem
import com.shubham.photoresizer.core.data.presets.PresetVerificationEvaluator
import com.shubham.photoresizer.core.data.presets.RequirementChecker
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PresetCatalogTest {

    @Test
    fun bundledPresetsJson_passesStrictCatalogValidatorAndClaimsNoUnverifiedOfficialStatus() {
        val candidates = listOf(
            File("src/main/assets/presets.json"),
            File("core/data/src/main/assets/presets.json"),
        )
        val assetFile = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate presets.json for validation")

        val json = Json { ignoreUnknownKeys = true }
        val catalog = json.decodeFromString(PresetCatalogEnvelope.serializer(), assetFile.readText(Charsets.UTF_8))

        val errors = PresetCatalogValidator.validate(catalog)
        assertTrue("Preset catalog validation failed: $errors", errors.isEmpty())
        assertTrue(catalog.presets.isNotEmpty())
    }

    @Test
    fun validator_rejectsUnverifiedOrExpiredOfficialPresets() {
        val badOfficial = PresetItem(
            id = "bad_official",
            labels = LocalizedText("Bad", "गलत", "चुकीचे"),
            category = "FORMS",
            region = "IN",
            allowedFormats = listOf("JPEG"),
            sourceType = PresetSourceType.OFFICIAL_VERIFIED,
            sourceUrl = "http://insecure.example.com",
            verifiedAt = "2026-06-01",
            expiresAt = "2026-01-01",
            version = "1.0",
            disclaimerKey = "disc",
        )
        val envelope = PresetCatalogEnvelope(1, "1.0", "2026-12-26", listOf(badOfficial))
        val errors = PresetCatalogValidator.validate(envelope)
        assertTrue(errors.any { it.contains("https://") })
        assertTrue(errors.any { it.contains("expiresAt") })
    }

    @Test
    fun verificationEvaluator_downgradesExpiredOfficialPresetToNeedsReverification() {
        val preset = PresetItem(
            id = "valid_official",
            labels = LocalizedText("Exam", "परीक्षा", "परीक्षा"),
            category = "FORMS",
            region = "IN",
            allowedFormats = listOf("JPEG"),
            sourceType = PresetSourceType.OFFICIAL_VERIFIED,
            sourceUrl = "https://example.gov.in/specs",
            verifiedAt = "2026-01-01",
            expiresAt = "2026-06-30",
            version = "1.0",
            disclaimerKey = "disc",
        )

        assertEquals(
            VerificationStatus.OFFICIAL_CURRENT,
            PresetVerificationEvaluator.evaluateStatus(preset, todayIsoDate = "2026-05-15"),
        )
        assertEquals(
            VerificationStatus.OFFICIAL_NEEDS_REVERIFICATION,
            PresetVerificationEvaluator.evaluateStatus(preset, todayIsoDate = "2026-12-26"),
        )
    }

    @Test
    fun requirementChecker_reportsPassFailAndNotSpecifiedAccurately() {
        val pass = RequirementChecker.evaluate(
            widthPx = 200,
            heightPx = 230,
            byteSize = 48_000L,
            format = ImageFormat.JPEG,
            requiredWidthPx = 200,
            requiredHeightPx = 230,
            maxBytes = 50_000L,
            allowedFormats = listOf(ImageFormat.JPEG),
        )
        assertTrue(pass.overallPass)
        assertEquals(CheckState.PASS, pass.dimensionCheck)
        assertEquals(CheckState.PASS, pass.fileSizeCheck)
        assertEquals(CheckState.PASS, pass.formatCheck)

        val fail = RequirementChecker.evaluate(
            widthPx = 400,
            heightPx = 400,
            byteSize = 80_000L,
            format = ImageFormat.PNG,
            requiredWidthPx = 200,
            requiredHeightPx = 230,
            maxBytes = 50_000L,
            allowedFormats = listOf(ImageFormat.JPEG),
        )
        assertFalse(fail.overallPass)
        assertEquals(CheckState.FAIL, fail.dimensionCheck)
        assertEquals(CheckState.FAIL, fail.fileSizeCheck)
        assertEquals(CheckState.FAIL, fail.formatCheck)

        val partial = RequirementChecker.evaluate(
            widthPx = 1080,
            heightPx = 1080,
            byteSize = 500_000L,
            format = ImageFormat.WEBP,
            maxBytes = null,
            allowedFormats = listOf(ImageFormat.JPEG, ImageFormat.WEBP),
        )
        assertTrue(partial.overallPass)
        assertEquals(CheckState.NOT_SPECIFIED, partial.dimensionCheck)
        assertEquals(CheckState.NOT_SPECIFIED, partial.fileSizeCheck)
        assertEquals(CheckState.PASS, partial.formatCheck)
    }
}
