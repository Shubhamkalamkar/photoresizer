package com.shubham.photoresizer.core.common

import com.shubham.photoresizer.core.common.format.UnitFormatter
import com.shubham.photoresizer.core.common.logging.LogRedactor
import com.shubham.photoresizer.core.common.model.KbUnitStandard
import com.shubham.photoresizer.core.common.model.OperationRegistry
import com.shubham.photoresizer.core.common.model.OperationType
import com.shubham.photoresizer.core.common.model.ProcessingStatus
import com.shubham.photoresizer.core.common.model.ToolId
import com.shubham.photoresizer.core.common.model.ToolSection
import com.shubham.photoresizer.core.common.validation.InputValidators
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class CoreCommonTest {

    @Test
    fun formatBytes_usesExplicitUnitsAndDecimalDefault() {
        assertEquals("512 B", UnitFormatter.formatBytes(512, KbUnitStandard.DECIMAL_1000, Locale.US))
        assertEquals("50.0 KB", UnitFormatter.formatBytes(50_000, KbUnitStandard.DECIMAL_1000, Locale.US))
        assertEquals("200 KB", UnitFormatter.formatBytes(200_000, KbUnitStandard.DECIMAL_1000, Locale.US))
        assertEquals("1.50 MB", UnitFormatter.formatBytes(1_500_000, KbUnitStandard.DECIMAL_1000, Locale.US))
    }

    @Test
    fun formatBytes_supportsBinaryStandard() {
        assertEquals("1.0 KB", UnitFormatter.formatBytes(1_024, KbUnitStandard.BINARY_1024, Locale.US))
        assertEquals("1.00 MB", UnitFormatter.formatBytes(1_048_576, KbUnitStandard.BINARY_1024, Locale.US))
    }

    @Test
    fun formatDimensions_andPercentDelta_areExplicit() {
        assertEquals("1200 × 800 px", UnitFormatter.formatDimensions(1200, 800, Locale.US))
        assertEquals("-60%", UnitFormatter.formatSizeChangePercent(100_000, 40_000, Locale.US))
        assertEquals("+20%", UnitFormatter.formatSizeChangePercent(100_000, 120_000, Locale.US))
        assertEquals("0%", UnitFormatter.formatSizeChangePercent(0, 100, Locale.US))
    }

    @Test
    fun validateDimensions_rejectsInvalidAndHugePixelCounts() {
        val (wOk, hOk) = InputValidators.validateDimensions("1200", "1600")
        assertTrue(wOk is InputValidators.ValidationOutcome.Valid)
        assertTrue(hOk is InputValidators.ValidationOutcome.Valid)

        val (wSmall, hValid) = InputValidators.validateDimensions("10", "500")
        assertEquals(
            InputValidators.ValidationOutcome.Invalid(InputValidators.ValidationReason.TOO_SMALL),
            wSmall,
        )
        assertTrue(hValid is InputValidators.ValidationOutcome.Valid)

        val (wHuge, hHuge) = InputValidators.validateDimensions("10000", "10000")
        assertEquals(
            InputValidators.ValidationOutcome.Invalid(InputValidators.ValidationReason.EXCEEDS_MAX_PIXELS),
            wHuge,
        )
        assertEquals(
            InputValidators.ValidationOutcome.Invalid(InputValidators.ValidationReason.EXCEEDS_MAX_PIXELS),
            hHuge,
        )
    }

    @Test
    fun validateTargetSize_enforcesRangeAndParsesUnits() {
        assertTrue(InputValidators.validateTargetSize("50", isMegabytes = false) is InputValidators.ValidationOutcome.Valid)
        assertTrue(InputValidators.validateTargetSize("1.5", isMegabytes = true) is InputValidators.ValidationOutcome.Valid)
        assertEquals(
            InputValidators.ValidationOutcome.Invalid(InputValidators.ValidationReason.TOO_SMALL),
            InputValidators.validateTargetSize("1", isMegabytes = false),
        )
        assertEquals(
            InputValidators.ValidationOutcome.Invalid(InputValidators.ValidationReason.NOT_A_NUMBER),
            InputValidators.validateTargetSize("abc", isMegabytes = false),
        )
    }

    @Test
    fun sanitizeOutputBaseName_stripsInvalidCharsAndExtension() {
        assertEquals("my_photo_01", InputValidators.sanitizeOutputBaseName("my photo (01).jpg"))
        assertEquals("photo_utility", InputValidators.sanitizeOutputBaseName("..."))
    }

    @Test
    fun forwardCompatibleEnums_handleUnknownKeysGracefully() {
        assertEquals(OperationType.UNKNOWN, OperationType.fromStorageKey("FUTURE_TOOL_V9"))
        assertEquals(ProcessingStatus.UNKNOWN, ProcessingStatus.fromStorageKey("SOMETHING_NEW"))
        assertEquals(OperationType.COMPRESS, OperationType.fromStorageKey("compress"))
    }

    @Test
    fun operationRegistry_registersDefaultMvpToolsInOrder() {
        val registry = OperationRegistry()
        assertEquals(listOf(ToolId.COMPRESS), registry.availableBySection(ToolSection.PRIMARY).map { it.id })
        assertEquals(
            listOf(ToolId.RESIZE, ToolId.CONVERT, ToolId.EDIT),
            registry.availableBySection(ToolSection.CORE).map { it.id },
        )
        assertEquals(
            listOf(ToolId.PRESETS, ToolId.HISTORY, ToolId.SETTINGS),
            registry.availableBySection(ToolSection.UTILITY).map { it.id },
        )
    }

    @Test
    fun logRedactor_removesUrisAndAbsolutePaths() {
        val raw = "Failed reading content://media/external/images/42 and /storage/emulated/0/DCIM/id.jpg"
        val redacted = LogRedactor.redact(raw)
        assertFalse(redacted.contains("content://"))
        assertFalse(redacted.contains("/storage/"))
        assertTrue(redacted.contains("<uri>"))
        assertTrue(redacted.contains("<path>"))
    }
}
