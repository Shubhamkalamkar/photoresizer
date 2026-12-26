package com.shubham.photoresizer.core.media

import com.shubham.photoresizer.core.common.dispatchers.AppDispatchers
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.result.AppResult
import com.shubham.photoresizer.core.common.result.ProcessingError
import com.shubham.photoresizer.core.common.result.VerificationFailureReason
import com.shubham.photoresizer.core.media.decode.DecodeSamplingCalculator
import com.shubham.photoresizer.core.media.exif.ExifOrientation
import com.shubham.photoresizer.core.media.metadata.MediaUriSupport
import com.shubham.photoresizer.core.media.model.ImageOutputSpec
import com.shubham.photoresizer.core.media.model.OutputFileNameBuilder
import com.shubham.photoresizer.core.media.storage.StorageSpaceEvaluator
import com.shubham.photoresizer.core.media.verify.AndroidImageOutputVerifier
import com.shubham.photoresizer.core.media.verify.ImageMagicBytes
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CoreMediaTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun testDispatchers(dispatcher: CoroutineDispatcher): AppDispatchers =
        object : AppDispatchers {
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
            override val main: CoroutineDispatcher = dispatcher
        }

    @Test
    fun exifOrientation_mapsAllEightCodesAndSwapsDimensionsCorrectly() {
        assertEquals(ExifOrientation.NORMAL, ExifOrientation.fromExifCode(1))
        assertEquals(ExifOrientation.FLIP_HORIZONTAL, ExifOrientation.fromExifCode(2))
        assertEquals(ExifOrientation.ROTATE_180, ExifOrientation.fromExifCode(3))
        assertEquals(ExifOrientation.FLIP_VERTICAL, ExifOrientation.fromExifCode(4))
        assertEquals(ExifOrientation.TRANSPOSE, ExifOrientation.fromExifCode(5))
        assertEquals(ExifOrientation.ROTATE_90, ExifOrientation.fromExifCode(6))
        assertEquals(ExifOrientation.TRANSVERSE, ExifOrientation.fromExifCode(7))
        assertEquals(ExifOrientation.ROTATE_270, ExifOrientation.fromExifCode(8))
        assertEquals(ExifOrientation.NORMAL, ExifOrientation.fromExifCode(99))

        assertEquals(4000 to 3000, ExifOrientation.NORMAL.orientedDimensions(4000, 3000))
        assertEquals(4000 to 3000, ExifOrientation.ROTATE_180.orientedDimensions(4000, 3000))
        assertEquals(3000 to 4000, ExifOrientation.ROTATE_90.orientedDimensions(4000, 3000))
        assertEquals(3000 to 4000, ExifOrientation.ROTATE_270.orientedDimensions(4000, 3000))
        assertEquals(3000 to 4000, ExifOrientation.TRANSPOSE.orientedDimensions(4000, 3000))
        assertEquals(3000 to 4000, ExifOrientation.TRANSVERSE.orientedDimensions(4000, 3000))
    }

    @Test
    fun decodeSamplingCalculator_protectsLowRamDevicesForLargeCameraImages() {
        val lowRamBudget = DecodeSamplingCalculator.computeMaxDecodedPixels(memoryClassMb = 128, isLowRamDevice = true)
        val standardBudget = DecodeSamplingCalculator.computeMaxDecodedPixels(memoryClassMb = 256, isLowRamDevice = false)
        val highBudget = DecodeSamplingCalculator.computeMaxDecodedPixels(memoryClassMb = 512, isLowRamDevice = false)

        assertEquals(DecodeSamplingCalculator.LOW_RAM_MAX_PIXELS, lowRamBudget)
        assertEquals(DecodeSamplingCalculator.STANDARD_MAX_PIXELS, standardBudget)
        assertEquals(DecodeSamplingCalculator.HIGH_RAM_MAX_PIXELS, highBudget)

        // 108 MP (12000 x 9000) on low-RAM device must be downsampled sharply.
        val sample108MpLow = DecodeSamplingCalculator.calculateInSampleSize(
            rawWidth = 12_000,
            rawHeight = 9_000,
            requestedWidth = null,
            requestedHeight = null,
            maxDecodedPixels = lowRamBudget,
        )
        assertTrue(sample108MpLow >= 4)
        val estimatedBytes = DecodeSamplingCalculator.estimateDecodedBytesArgb8888(12_000, 9_000, sample108MpLow)
        assertTrue(estimatedBytes <= lowRamBudget * 4L)

        // 12 MP resized to 800 x 600 should pick power-of-2 sample that stays >= target.
        val sample12MpResize = DecodeSamplingCalculator.calculateInSampleSize(
            rawWidth = 4_000,
            rawHeight = 3_000,
            requestedWidth = 800,
            requestedHeight = 600,
            maxDecodedPixels = standardBudget,
        )
        assertEquals(4, sample12MpResize)
    }

    @Test
    fun decodeSamplingCalculator_previewSampleSize_boundsLargeImages() {
        val sample = DecodeSamplingCalculator.calculatePreviewSampleSize(
            rawWidth = 8_000,
            rawHeight = 6_000,
            maxEdgePx = 1_024,
            maxDecodedPixels = DecodeSamplingCalculator.LOW_RAM_MAX_PIXELS,
        )
        assertTrue(sample >= 2)
        assertTrue(8_000 / sample <= 2_048)
    }

    @Test
    fun imageMagicBytes_detectsJpegPngWebpAndRejectsSpoofs() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        val webp = byteArrayOf(
            0x52, 0x49, 0x46, 0x46,
            0x24, 0x00, 0x00, 0x00,
            0x57, 0x45, 0x42, 0x50,
        )
        val plainText = "<html>fake image</html>".toByteArray()

        assertEquals(ImageFormat.JPEG, ImageMagicBytes.detectFormat(jpeg))
        assertEquals(ImageFormat.PNG, ImageMagicBytes.detectFormat(png))
        assertEquals(ImageFormat.WEBP, ImageMagicBytes.detectFormat(webp))
        assertNull(ImageMagicBytes.detectFormat(plainText))
        assertNull(ImageMagicBytes.detectFormat(ByteArray(0)))
        assertNull(ImageMagicBytes.detectFormat(byteArrayOf(0xFF.toByte(), 0xD8.toByte())))
    }

    @Test
    fun outputVerifier_rejectsMissingEmptyInvalidHeaderAndMismatchedExtension() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val verifier = AndroidImageOutputVerifier(testDispatchers(dispatcher))
        val spec = ImageOutputSpec(expectedFormat = ImageFormat.JPEG)

        // Missing file
        val missing = verifier.verify("${tempFolder.root.absolutePath}/nope.jpg", spec)
        assertEquals(
            ProcessingError.VerificationFailed(VerificationFailureReason.FILE_MISSING),
            (missing as AppResult.Error).error,
        )

        // Zero-byte file
        val empty = tempFolder.newFile("empty.jpg")
        val emptyResult = verifier.verify(empty.absolutePath, spec)
        assertEquals(
            ProcessingError.VerificationFailed(VerificationFailureReason.EMPTY_OUTPUT),
            (emptyResult as AppResult.Error).error,
        )

        // Spoofed file (PNG magic bytes inside .jpg file)
        val spoofed = tempFolder.newFile("spoof.jpg").apply {
            writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0))
        }
        val spoofResult = verifier.verify(spoofed.absolutePath, spec)
        assertEquals(
            ProcessingError.VerificationFailed(VerificationFailureReason.INVALID_HEADER),
            (spoofResult as AppResult.Error).error,
        )

        // Wrong extension (valid JPEG header inside .png file)
        val wrongExt = tempFolder.newFile("wrong_ext.png").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0, 0, 0, 0, 0))
        }
        val extResult = verifier.verify(wrongExt.absolutePath, spec)
        assertEquals(
            ProcessingError.VerificationFailed(VerificationFailureReason.MIME_EXTENSION_MISMATCH),
            (extResult as AppResult.Error).error,
        )
    }

    @Test
    fun storageSpaceEvaluator_enforcesSafetyMargin() {
        assertTrue(StorageSpaceEvaluator.hasSufficientSpace(availableBytes = 50_000_000L, estimatedRequiredBytes = 5_000_000L))
        assertFalse(StorageSpaceEvaluator.hasSufficientSpace(availableBytes = 5_000_000L, estimatedRequiredBytes = 1_000_000L))
        assertFalse(StorageSpaceEvaluator.hasSufficientSpace(availableBytes = 0L, estimatedRequiredBytes = 100L))
    }

    @Test
    fun outputFileNameBuilder_sanitizesAndAppendsFormatExtension() {
        assertEquals(
            "passport_photo_50kb.jpg",
            OutputFileNameBuilder.buildFileName("passport photo.png", "50kb", ImageFormat.JPEG),
        )
        assertEquals(
            "scan.webp",
            OutputFileNameBuilder.buildFileName("scan.jpeg", "", ImageFormat.WEBP),
        )
    }

    @Test
    fun mediaUriSupport_omitsDocumentColumnsForPickerUrisAndRedactsDetails() {
        val pickerProjection = MediaUriSupport.openableProjection(
            isDocumentUri = false,
            displayNameColumn = "_display_name",
            sizeColumn = "_size",
            lastModifiedColumn = "last_modified",
        )
        assertEquals(listOf("_display_name", "_size"), pickerProjection.toList())

        val documentProjection = MediaUriSupport.openableProjection(
            isDocumentUri = true,
            displayNameColumn = "_display_name",
            sizeColumn = "_size",
            lastModifiedColumn = "last_modified",
        )
        assertEquals(listOf("_display_name", "_size", "last_modified"), documentProjection.toList())

        assertEquals("content://media", MediaUriSupport.redactedUriLabel("content", "media"))
        assertEquals("unknown://none", MediaUriSupport.redactedUriLabel(null, " "))

        assertTrue(MediaUriSupport.indicatesPermissionDenied("open failed: EACCES (Permission denied)"))
        assertFalse(MediaUriSupport.indicatesPermissionDenied("No such file or directory"))
        assertFalse(MediaUriSupport.indicatesPermissionDenied(null))
    }
}
