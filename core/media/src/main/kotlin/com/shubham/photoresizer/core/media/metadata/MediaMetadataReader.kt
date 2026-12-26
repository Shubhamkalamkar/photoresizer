package com.shubham.photoresizer.core.media.metadata

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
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
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.InputStream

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
            var stage = "parse_uri"
            var uriLabel = "unknown://none"
            try {
                val uri = Uri.parse(uriString)
                uriLabel = MediaUriSupport.redactedUriLabel(uri.scheme, uri.authority)

                stage = "query_columns"
                val (displayName, queriedSize, lastModified) = queryOpenableColumns(uri, uriLabel)
                val resolverMime = runCatching { resolver.getType(uri) }.getOrNull()

                // Prefer a single AssetFileDescriptor when seekable at offset 0 so Photo Picker
                // URIs are not opened 5 separate times.
                stage = "open_afd"
                val afd = tryOpenAssetFileDescriptor(uri, uriLabel)
                var descriptorLength = AssetFileDescriptor.UNKNOWN_LENGTH
                val seekableResult = afd?.use { descriptor ->
                    descriptorLength = descriptor.length
                    val canSeekSingleFd = descriptor.startOffset == 0L && runCatching {
                        FileInputStream(descriptor.fileDescriptor).channel.position(0L)
                        true
                    }.getOrDefault(false)

                    if (canSeekSingleFd) {
                        logger.debug(TAG, "Inspecting $uriLabel via single seekable fd")
                        readFromSeekableDescriptor(
                            descriptor = descriptor,
                            uriString = uriString,
                            displayName = displayName,
                            queriedSize = queriedSize,
                            lastModified = lastModified,
                            resolverMime = resolverMime,
                            uriLabel = uriLabel,
                        )
                    } else {
                        logger.debug(TAG, "AFD not seekable at offset 0 for $uriLabel; using stream fallback")
                        null
                    }
                }
                val result = seekableResult ?: run {
                    if (afd == null) {
                        logger.debug(TAG, "AFD null for $uriLabel; attempting openInputStream fallback")
                    }
                    readViaStreams(
                        uri = uri,
                        uriString = uriString,
                        displayName = displayName,
                        queriedSize = queriedSize,
                        lastModified = lastModified,
                        resolverMime = resolverMime,
                        descriptorLength = descriptorLength,
                        uriLabel = uriLabel,
                    )
                }

                if (result is AppResult.Success) {
                    val m = result.value
                    logger.debug(
                        TAG,
                        "Metadata OK for $uriLabel fmt=${m.detectedFormat?.name ?: "unknown"} " +
                            "raw=${m.rawWidthPx}x${m.rawHeightPx} bytes=${m.byteSize}",
                    )
                }
                result
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (security: SecurityException) {
                logger.warn(TAG, "URI read permission denied at stage=$stage for $uriLabel", security)
                AppResult.Error(MediaError.PermissionRevoked(security))
            } catch (missing: FileNotFoundException) {
                val permissionDenied = MediaUriSupport.indicatesPermissionDenied(missing.message)
                logger.warn(
                    TAG,
                    "URI target open failed (FileNotFoundException, permDenied=$permissionDenied) at stage=$stage for $uriLabel",
                    missing,
                )
                if (permissionDenied) {
                    AppResult.Error(MediaError.PermissionRevoked(missing))
                } else {
                    AppResult.Error(MediaError.IoFailure(missing))
                }
            } catch (oom: OutOfMemoryError) {
                logger.error(TAG, "OOM during metadata inspection at stage=$stage for $uriLabel", oom)
                AppResult.Error(MediaError.CorruptedFile(oom))
            } catch (ex: Throwable) {
                logger.warn(TAG, "Failed reading image metadata (${ex::class.java.simpleName}) at stage=$stage for $uriLabel", ex)
                AppResult.Error(MediaError.IoFailure(ex))
            }
        }

    private fun tryOpenAssetFileDescriptor(uri: Uri, uriLabel: String): AssetFileDescriptor? =
        try {
            resolver.openAssetFileDescriptor(uri, "r")
        } catch (unsupported: UnsupportedOperationException) {
            logger.warn(TAG, "openAssetFileDescriptor unsupported for $uriLabel; trying openInputStream", unsupported)
            null
        }

    private fun readFromSeekableDescriptor(
        descriptor: AssetFileDescriptor,
        uriString: String,
        displayName: String?,
        queriedSize: Long,
        lastModified: Long?,
        resolverMime: String?,
        uriLabel: String,
    ): AppResult<ImageMetadata, MediaError> {
        val fis = FileInputStream(descriptor.fileDescriptor)
        val channel = fis.channel

        channel.position(0L)
        val headerBytes = ByteArray(ImageMagicBytes.HEADER_BYTES_REQUIRED)
        val bytesRead = fis.read(headerBytes)
        if (bytesRead <= 0) {
            logger.warn(TAG, "Header read returned $bytesRead bytes for $uriLabel")
            return AppResult.Error(MediaError.EmptyFile())
        }
        val headerFormat = ImageMagicBytes.detectFormat(headerBytes, bytesRead)

        channel.position(0L)
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(fis, null, boundsOptions)

        val rawWidth = boundsOptions.outWidth
        val rawHeight = boundsOptions.outHeight
        if (rawWidth <= 0 || rawHeight <= 0) {
            val mime = boundsOptions.outMimeType ?: resolverMime
            logger.warn(TAG, "Bounds decode failed for $uriLabel mime=${mime ?: "unknown"} header=${headerFormat?.name ?: "none"}")
            return if (headerFormat == null && mime != null && !mime.startsWith("image/")) {
                AppResult.Error(MediaError.UnsupportedFormat(mime))
            } else {
                AppResult.Error(MediaError.CorruptedFile())
            }
        }

        val effectiveMime = boundsOptions.outMimeType ?: resolverMime ?: headerFormat?.mimeType ?: "image/*"
        val detectedFormat = headerFormat ?: ImageFormat.fromMimeType(effectiveMime)

        val orientation = runCatching {
            channel.position(0L)
            readExifOrientationFromStream(fis)
        }.getOrDefault(ExifOrientation.NORMAL)
        val (orientedW, orientedH) = orientation.orientedDimensions(rawWidth, rawHeight)

        val channelSize = runCatching { channel.size() }.getOrDefault(-1L)
        val statSize = runCatching { descriptor.parcelFileDescriptor.statSize }.getOrDefault(-1L)
        val actualByteSize = when {
            queriedSize > 0L -> queriedSize
            descriptor.length >= 0L -> descriptor.length
            statSize >= 0L -> statSize
            channelSize >= 0L -> channelSize
            else -> runCatching {
                channel.position(0L)
                countStreamBytes(fis)
            }.getOrDefault(-1L)
        }
        if (actualByteSize == 0L) {
            return AppResult.Error(MediaError.EmptyFile())
        }

        val hasAlpha = if (detectedFormat == ImageFormat.JPEG) {
            false
        } else {
            runCatching {
                channel.position(0L)
                probeHasAlphaFromStream(fis, rawWidth, rawHeight)
            }.getOrDefault(false)
        }

        return AppResult.Success(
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
    }

    private fun readViaStreams(
        uri: Uri,
        uriString: String,
        displayName: String?,
        queriedSize: Long,
        lastModified: Long?,
        resolverMime: String?,
        descriptorLength: Long,
        uriLabel: String,
    ): AppResult<ImageMetadata, MediaError> {
        val headerBytes = ByteArray(ImageMagicBytes.HEADER_BYTES_REQUIRED)
        val bytesRead = resolver.openInputStream(uri)?.use { stream ->
            stream.read(headerBytes)
        } ?: run {
            logger.warn(TAG, "openInputStream returned null at stage=header for $uriLabel")
            return AppResult.Error(MediaError.PermissionRevoked())
        }

        if (bytesRead <= 0) {
            return AppResult.Error(MediaError.EmptyFile())
        }
        val headerFormat = ImageMagicBytes.detectFormat(headerBytes, bytesRead)

        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        } ?: run {
            logger.warn(TAG, "openInputStream returned null at stage=bounds for $uriLabel")
            return AppResult.Error(MediaError.PermissionRevoked())
        }

        val rawWidth = boundsOptions.outWidth
        val rawHeight = boundsOptions.outHeight
        if (rawWidth <= 0 || rawHeight <= 0) {
            val mime = boundsOptions.outMimeType ?: resolverMime
            return if (headerFormat == null && mime != null && !mime.startsWith("image/")) {
                AppResult.Error(MediaError.UnsupportedFormat(mime))
            } else {
                AppResult.Error(MediaError.CorruptedFile())
            }
        }

        val effectiveMime = boundsOptions.outMimeType ?: resolverMime ?: headerFormat?.mimeType ?: "image/*"
        val detectedFormat = headerFormat ?: ImageFormat.fromMimeType(effectiveMime)
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use(::readExifOrientationFromStream) ?: ExifOrientation.NORMAL
        }.getOrDefault(ExifOrientation.NORMAL)
        val (orientedW, orientedH) = orientation.orientedDimensions(rawWidth, rawHeight)

        val actualByteSize = when {
            queriedSize > 0L -> queriedSize
            descriptorLength >= 0L -> descriptorLength
            else -> runCatching {
                resolver.openInputStream(uri)?.use(::countStreamBytes) ?: -1L
            }.getOrDefault(-1L)
        }
        if (actualByteSize == 0L) {
            return AppResult.Error(MediaError.EmptyFile())
        }

        val hasAlpha = if (detectedFormat == ImageFormat.JPEG) {
            false
        } else {
            runCatching {
                resolver.openInputStream(uri)?.use { stream ->
                    probeHasAlphaFromStream(stream, rawWidth, rawHeight)
                } ?: false
            }.getOrDefault(false)
        }

        return AppResult.Success(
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
    }

    private fun queryOpenableColumns(uri: Uri, uriLabel: String): Triple<String?, Long, Long?> {
        var name: String? = null
        var size = -1L
        var lastModified: Long? = null
        val isDocumentUri = runCatching { DocumentsContract.isDocumentUri(appContext, uri) }.getOrDefault(false)
        val projection = MediaUriSupport.openableProjection(
            isDocumentUri = isDocumentUri,
            displayNameColumn = OpenableColumns.DISPLAY_NAME,
            sizeColumn = OpenableColumns.SIZE,
            lastModifiedColumn = DocumentsContract.Document.COLUMN_LAST_MODIFIED,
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
                    if (isDocumentUri) {
                        val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                        if (modIdx >= 0 && !cursor.isNull(modIdx)) {
                            lastModified = cursor.getLong(modIdx)
                        }
                    }
                }
            }
        }.onFailure { ex ->
            logger.warn(TAG, "Column query failed (${ex::class.java.simpleName}) for $uriLabel", ex)
        }
        return Triple(name, size, lastModified)
    }

    private fun readExifOrientationFromStream(stream: InputStream): ExifOrientation {
        val exif = ExifInterface(stream)
        val code = exif.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
        return ExifOrientation.fromExifCode(code)
    }

    private fun countStreamBytes(stream: InputStream): Long {
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
        }
        return total
    }

    private fun probeHasAlphaFromStream(stream: InputStream, rawWidth: Int, rawHeight: Int): Boolean {
        val sampleSize = DecodeSamplingCalculator.calculatePreviewSampleSize(
            rawWidth = rawWidth,
            rawHeight = rawHeight,
            maxEdgePx = 256,
        )
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeStream(stream, null, opts) ?: return false
        try {
            if (!bitmap.hasAlpha()) return false
            val w = bitmap.width
            val h = bitmap.height
            val stepX = (w / 32).coerceAtLeast(1)
            val stepY = (h / 32).coerceAtLeast(1)
            var y = 0
            while (y < h) {
                var x = 0
                while (x < w) {
                    val alpha = (bitmap.getPixel(x, y) ushr 24) and 0xFF
                    if (alpha < 250) return true
                    x += stepX
                }
                y += stepY
            }
            return false
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        const val TAG = "MediaMetadataReader"
    }
}
