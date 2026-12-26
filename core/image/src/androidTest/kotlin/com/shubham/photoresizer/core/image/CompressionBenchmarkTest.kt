package com.shubham.photoresizer.core.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Debug
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shubham.photoresizer.core.common.dispatchers.DefaultAppDispatchers
import com.shubham.photoresizer.core.common.logging.NoOpAppLogger
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.result.AppResult
import com.shubham.photoresizer.core.data.recovery.FileActiveJobCheckpointStore
import com.shubham.photoresizer.core.data.storage.TempFileManager
import com.shubham.photoresizer.core.image.compress.CompressionMode
import com.shubham.photoresizer.core.image.compress.CompressionRequest
import com.shubham.photoresizer.core.image.compress.ImageCompressionEngine
import com.shubham.photoresizer.core.media.decode.AndroidMemoryBudgetProvider
import com.shubham.photoresizer.core.media.decode.SafeBitmapDecoder
import com.shubham.photoresizer.core.media.metadata.AndroidMediaMetadataReader
import com.shubham.photoresizer.core.media.storage.StatFsStorageSpaceChecker
import com.shubham.photoresizer.core.media.verify.AndroidImageOutputVerifier
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlin.random.Random

/**
 * Low-memory & large camera image compression benchmark suite.
 * Run on a physical device or low-RAM AVD (e.g., 2 GB RAM, API 24-29):
 *   ./gradlew :core:image:connectedDebugAndroidTest
 *
 * Captures: latency, native/Dalvik heap deltas, iteration count, measured bytes,
 * target accuracy, zero OOM crashes, and zero leftover temp bytes after cleanup.
 */
@RunWith(AndroidJUnit4::class)
class CompressionBenchmarkTest {

    private data class CorpusCase(
        val name: String,
        val file: File,
        val outputFormat: ImageFormat,
        val targetBytes: Long,
        val allowDimensionReduction: Boolean,
    )

    @Test
    fun benchmark_largeAndNoisyImages_withoutOomAndZeroTempLeak() = runTest {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val corpusDir = File(context.cacheDir, "bench_corpus").apply {
            deleteRecursively()
            mkdirs()
        }
        val workCache = File(context.cacheDir, "bench_work").apply {
            deleteRecursively()
            mkdirs()
        }
        val filesDir = File(context.filesDir, "bench_files").apply {
            deleteRecursively()
            mkdirs()
        }

        val dispatchers = DefaultAppDispatchers()
        val tempManager = TempFileManager(workCache, dispatchers, NoOpAppLogger)
        val checkpointStore = FileActiveJobCheckpointStore(filesDir, dispatchers, NoOpAppLogger)
        val metadataReader = AndroidMediaMetadataReader(context, dispatchers, NoOpAppLogger)
        val memoryBudget = AndroidMemoryBudgetProvider(context)
        val decoder = SafeBitmapDecoder(context, memoryBudget, dispatchers, NoOpAppLogger)
        val verifier = AndroidImageOutputVerifier(dispatchers)
        val engine = ImageCompressionEngine(
            safeBitmapDecoder = decoder,
            tempFileManager = tempManager,
            checkpointStore = checkpointStore,
            storageSpaceChecker = StatFsStorageSpaceChecker(),
            outputVerifier = verifier,
            dispatchers = dispatchers,
            logger = NoOpAppLogger,
        )

        Log.i(
            TAG,
            "Device memoryClass=${memoryBudget.memoryClassMb()}MB, isLowRam=${memoryBudget.isLowRamDevice()}, maxDecodedPixels=${memoryBudget.maxDecodedPixels()}",
        )

        val cases = listOf(
            CorpusCase("12MP_photo_50kb", createGradientJpeg(corpusDir, "12mp.jpg", 4000, 3000), ImageFormat.JPEG, 50_000L, true),
            CorpusCase("48MP_photo_100kb", createGradientJpeg(corpusDir, "48mp.jpg", 8000, 6000), ImageFormat.JPEG, 100_000L, true),
            CorpusCase("noisy_2400_50kb", createNoisyJpeg(corpusDir, "noisy.jpg", 2400, 1800), ImageFormat.JPEG, 50_000L, true),
            CorpusCase("4K_alpha_png_to_jpeg_100kb", createAlphaPng(corpusDir, "alpha4k.png", 3840, 2160), ImageFormat.JPEG, 100_000L, true),
            CorpusCase("exif_rotated_90_100kb", createExifRotatedJpeg(corpusDir, "exif90.jpg", 3000, 2000), ImageFormat.JPEG, 100_000L, false),
        )

        try {
            for (case in cases) {
                val uriString = Uri.fromFile(case.file).toString()
                val metaResult = metadataReader.read(uriString)
                assertTrue("Metadata read failed for ${case.name}", metaResult is AppResult.Success)
                val meta = (metaResult as AppResult.Success).value

                val runtime = Runtime.getRuntime()
                System.gc()
                val startHeap = runtime.totalMemory() - runtime.freeMemory()
                val startNative = Debug.getNativeHeapAllocatedSize()
                val startNs = System.nanoTime()

                val res = engine.executeCompression(
                    CompressionRequest(
                        sourceMetadata = meta,
                        outputFormat = case.outputFormat,
                        mode = CompressionMode.TargetSize(
                            targetBytes = case.targetBytes,
                            allowDimensionReduction = case.allowDimensionReduction,
                        ),
                    ),
                )

                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                val endHeap = runtime.totalMemory() - runtime.freeMemory()
                val endNative = Debug.getNativeHeapAllocatedSize()

                assertTrue("Compression failed for ${case.name}: $res", res is AppResult.Success)
                val ok = (res as AppResult.Success).value
                assertTrue("Verified receipt must be decodeValid", ok.output.receipt.decodeValid)
                assertTrue("Verified receipt must be headerValid", ok.output.receipt.headerValid)

                Log.i(
                    TAG,
                    "CASE=${case.name} outcome=${ok.outcome} bytes=${ok.output.receipt.actualBytes}/${case.targetBytes} " +
                        "dims=${ok.output.receipt.widthPx}x${ok.output.receipt.heightPx} q=${ok.qualityUsed} " +
                        "attempts=${ok.attemptsUsed} timeMs=$elapsedMs " +
                        "heapDeltaMB=${(endHeap - startHeap) / (1024 * 1024)} " +
                        "nativeDeltaMB=${(endNative - startNative) / (1024 * 1024)}",
                )

                engine.cleanupJob(ok.output.tempDirName)
                val leftoverBytes = tempManager.processingRoot.walkTopDown()
                    .filter { it.isFile }
                    .sumOf { it.length() }
                assertEquals("Temp directory must be empty after cleanup for ${case.name}", 0L, leftoverBytes)
            }
        } finally {
            corpusDir.deleteRecursively()
            workCache.deleteRecursively()
            filesDir.deleteRecursively()
        }
    }

    private fun createGradientJpeg(dir: File, name: String, width: Int, height: Int): File {
        val file = File(dir, name)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(Color.rgb(24, 90, 125), Color.rgb(235, 195, 140), Color.rgb(40, 120, 95)),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        FileOutputStream(file).use { stream ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, stream)
        }
        bmp.recycle()
        return file
    }

    private fun createNoisyJpeg(dir: File, name: String, width: Int, height: Int): File {
        val file = File(dir, name)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val rng = Random(42)
        val row = IntArray(width)
        for (y in 0 until height) {
            for (x in 0 until width) {
                row[x] = Color.rgb(rng.nextInt(256), rng.nextInt(256), rng.nextInt(256))
            }
            bmp.setPixels(row, 0, width, 0, y, width, 1)
        }
        FileOutputStream(file).use { stream -> bmp.compress(Bitmap.CompressFormat.JPEG, 90, stream) }
        bmp.recycle()
        return file
    }

    private fun createAlphaPng(dir: File, name: String, width: Int, height: Int): File {
        val file = File(dir, name)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT)
        val paint = Paint().apply { color = Color.argb(200, 15, 96, 120) }
        canvas.drawCircle(width / 2f, height / 2f, height / 3f, paint)
        FileOutputStream(file).use { stream -> bmp.compress(Bitmap.CompressFormat.PNG, 100, stream) }
        bmp.recycle()
        return file
    }

    private fun createExifRotatedJpeg(dir: File, name: String, width: Int, height: Int): File {
        val file = createGradientJpeg(dir, name, width, height)
        ExifInterface(file.absolutePath).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        return file
    }

    private companion object {
        const val TAG = "CompressionBenchmark"
    }
}
