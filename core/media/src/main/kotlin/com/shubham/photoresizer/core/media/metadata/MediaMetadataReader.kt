package com.shubham.photoresizer.core.media.metadata

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.shubham.photoresizer.core.common.dispatchers.AppDispatchers
import com.shubham.photoresizer.core.common.logging.AppLogger
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.result.AppResult
import com.shubham.photoresizer.core.common.result.MediaError
import com.shubham.photoresizer.core.media.R
import com.shubham.photoresizer.core.media.decode.DecodeSamplingCalculator
import com.shubham.photoresizer.core.media.exif.ExifOrientation
import com.shubham.photoresizer.core.media.model.ImageMetadata
import com.shubham.photoresizer.core.media.verify.ImageMagicBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

interface MediaMetadataReader {
    suspend fun read(uriString: String): AppResult<ImageMetadata, MediaError>
}

class AndroidMediaMetadataReader(
    context: Context,
    private val dispatchers: AppDispatchers,
    private val logger: AppLogger,
) : MediaMetadataReader {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    override suspend fun read(uriString: String): AppResult<ImageMetadata, MediaError> =
        withContext(dispatchers.io) {
            try {
                val uri = Uri.parse(uriString)
                val (displayName, queriedSize, lastModified) = queryOpenableColumns(uri)
                val resolverMime = runCatching { resolver.getType(uri) }.getOrNull()

                // Verify stream is readable and inspect header magic bytes first.
                val headerBytes = ByteArray(ImageMagicBytes.HEADER_BYTES_REQUIRED)
                val bytesRead = resolver.openInputStream(uri)?.use { stream ->
                    stream.read(headerBytes)
                } ?: return@withContext AppResult.Error(MediaError.PermissionRevoked())

                if (bytesRead <= 0) {
                    return@withContext AppResult.Error(MediaError.EmptyFile())
                }

                val headerFormat = ImageMagicBytes.detectFormat(headerBytes, bytesRead)

                // Read image bounds without decoding full pixel buffer.
                val boundsOptions = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, boundsOptions)
                } ?: return@withContext AppResult.Error(MediaError.PermissionRevoked())

                val rawWidth = boundsOptions.outWidth
                val rawHeight = boundsOptions.outHeight
                if (rawWidth <= 0 || rawHeight <= 0) {
                    val mime = boundsOptions.outMimeType ?: resolverMime
                    return@withContext if (headerFormat == null && mime != null && !mime.startsWith("image/")) {
                        AppResult.Error(MediaError.UnsupportedFormat(mime))
                    } else {
                        AppResult.Error(MediaError.CorruptedFile())
                    }
                }

                val effectiveMime = boundsOptions.outMimeType ?: resolverMime ?: headerFormat?.mimeType ?: "image/*"
                val detectedFormat = headerFormat ?: ImageFormat.fromMimeType(effectiveMime)
                val orientation = readExifOrientation(uri)
                val (orientedW, orientedH) = orientation.orientedDimensions(rawWidth, rawHeight)
                val actualByteSize = resolveByteSize(uri, queriedSize)
                if (actualByteSize == 0L) {
                    return@withContext AppResult.Error(MediaError.EmptyFile())
                }

                val hasAlpha = if (detectedFormat == ImageFormat.JPEG) {
                    false
                } else {
                    probeHasAlpha(uri, rawWidth, rawHeight)
                }

                AppResult.Success(
                    ImageMetadata(
                        uriString = uriString,
                        displayName = displayName ?: appContext.getString(R.string.media_default_display_name),
                        mimeType = effectiveMime,
                        detectedFormat = detectedFormat,
                        byteSize = actualByteSize.coerceAtLeast(0L),
                        rawWidthPx = rawWidth,
                        rawHeightPx = rawHeight,
                        orientedWidthPx = orientedW,
                        orientedHeightPx = orientedH,
                        exifOrientation = orientation,
                        hasAlpha = hasAlpha,
                        lastModifiedEpochMs = lastModified,
                    ),
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (security: SecurityException) {
                logger.warn(TAG, "URI read permission revoked", security)
                AppResult.Error(MediaError.PermissionRevoked(security))
            } catch (missing: FileNotFoundException) {
                logger.warn(TAG, "URI target not found", missing)
                AppResult.Error(MediaError.PermissionRevoked(missing))
            } catch (oom: OutOfMemoryError) {
                logger.error(TAG, "OOM during metadata inspection", oom)
                AppResult.Error(MediaError.CorruptedFile(oom))
            } catch (ex: Throwable) {
                logger.warn(TAG, "Failed reading image metadata", ex)
                AppResult.Error(MediaError.IoFailure(ex))
            }
        }

    private fun queryOpenableColumns(uri: Uri): Triple<String?, Long, Long?> {
        var name: String? = null
        var size = -1L
        var lastModified: Long? = null
        val projection = arrayOf(
            OpenableColumns.DISPLAY_NAME,
            OpenableColumns.SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        runCatching {
            resolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        name = cursor.getString(nameIdx)
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (modIdx >= 0 && !cursor.isNull(modIdx)) {
                        lastModified = cursor.getLong(modIdx)
                    }
                }
            }
        }
        return Triple(name, size, lastModified)
    }

    private fun resolveByteSize(uri: Uri, queriedSize: Long): Long {
        if (queriedSize > 0L) return queriedSize
        runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                if (afd.length >= 0L) return afd.length
            }
        }
        // Fallback: count stream bytes safely without buffering into RAM.
        return runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    total += read
                }
                total
            } ?: -1L
        }.getOrDefault(-1L)
    }

    private fun readExifOrientation(uri: Uri): ExifOrientation =
        runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val code = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
                ExifOrientation.fromExifCode(code)
            } ?: ExifOrientation.NORMAL
        }.getOrDefault(ExifOrientation.NORMAL)

    private fun probeHasAlpha(uri: Uri, rawWidth: Int, rawHeight: Int): Boolean =
        runCatching {
            val sampleSize = DecodeSamplingCalculator.calculatePreviewSampleSize(
                rawWidth = rawWidth,
                rawHeight = rawHeight,
                maxEdgePx = 256,
            )
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            }
            val bitmap = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            } ?: return@runCatching false
            try {
                if (!bitmap.hasAlpha()) return@runCatching false
                val w = bitmap.width
                val h = bitmap.height
                val stepX = (w / 32).coerceAtLeast(1)
                val stepY = (h / 32).coerceAtLeast(1)
                var y = 0
                while (y < h) {
                    var x = 0
                    while (x < w) {
                        val alpha = (bitmap.getPixel(x, y) ushr 24) and 0xFF
                        if (alpha < 250) return@runCatching true
                        x += stepX
                    }
                    y += stepY
                }
                false
            } finally {
                bitmap.recycle()
            }
        }.getOrDefault(false)

    private companion object {
        const val TAG = "MediaMetadataReader"
    }
}
