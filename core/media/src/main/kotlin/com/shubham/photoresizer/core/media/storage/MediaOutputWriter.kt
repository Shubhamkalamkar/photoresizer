package com.shubham.photoresizer.core.media.storage

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.shubham.photoresizer.core.common.dispatchers.AppDispatchers
import com.shubham.photoresizer.core.common.logging.AppLogger
import com.shubham.photoresizer.core.common.model.OutputVerifier
import com.shubham.photoresizer.core.common.result.AppResult
import com.shubham.photoresizer.core.common.result.MediaError
import com.shubham.photoresizer.core.data.storage.TempFileManager
import com.shubham.photoresizer.core.media.R
import com.shubham.photoresizer.core.media.model.ImageOutputSpec
import com.shubham.photoresizer.core.media.model.SaveDestination
import com.shubham.photoresizer.core.media.model.SavedOutputResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext

/**
 * Handles atomic verified saving via MediaStore (API 29+) or SAF (API 24-36)
 * and safe read-only sharing via FileProvider scoped strictly to cacheDir/shared_exports/.
 * Never requests broad storage permissions.
 */
class MediaOutputWriter(
    context: Context,
    private val tempFileManager: TempFileManager,
    private val outputVerifier: OutputVerifier<ImageOutputSpec>,
    private val storageSpaceChecker: StorageSpaceChecker,
    private val dispatchers: AppDispatchers,
    private val logger: AppLogger,
) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val fileProviderAuthority = "${appContext.packageName}.fileprovider"

    suspend fun saveVerifiedOutput(
        sourceTempFile: File,
        displayName: String,
        spec: ImageOutputSpec,
        destination: SaveDestination,
    ): AppResult<SavedOutputResult, MediaError> = withContext(dispatchers.io) {
        coroutineContext.ensureActive()

        val verification = outputVerifier.verify(sourceTempFile.absolutePath, spec)
        val receipt = when (verification) {
            is AppResult.Success -> verification.value
            is AppResult.Error -> return@withContext AppResult.Error(MediaError.CorruptedFile(verification.error.cause))
        }

        val spaceCheck = storageSpaceChecker.ensureAvailable(
            targetDir = sourceTempFile.parentFile ?: appContext.cacheDir,
            estimatedRequiredBytes = receipt.actualBytes,
        )
        if (spaceCheck is AppResult.Error) return@withContext spaceCheck

        when (destination) {
            is SaveDestination.MediaStoreGallery -> saveToMediaStore(sourceTempFile, displayName, spec, receipt, destination)
            is SaveDestination.SafDocument -> saveToSafUri(sourceTempFile, displayName, receipt, destination)
            is SaveDestination.SafTreeFolder -> AppResult.Error(MediaError.UnsupportedFormat("saf_tree_batch_phase_8"))
        }
    }

    /**
     * Copies a verified output into cacheDir/shared_exports/ and builds an Android Sharesheet intent.
     */
    suspend fun createShareIntent(
        sourceTempFile: File,
        displayName: String,
        spec: ImageOutputSpec,
    ): AppResult<Intent, MediaError> = withContext(dispatchers.io) {
        try {
            val verification = outputVerifier.verify(sourceTempFile.absolutePath, spec)
            if (verification is AppResult.Error) {
                return@withContext AppResult.Error(MediaError.CorruptedFile(verification.error.cause))
            }

            val exportsDir = tempFileManager.sharedExportsRoot
            if (!exportsDir.exists() && !exportsDir.mkdirs()) {
                return@withContext AppResult.Error(MediaError.IoFailure())
            }

            val safeName = File(displayName).name.ifBlank { "shared.${spec.expectedFormat.extension}" }
            val shareFile = File(exportsDir, safeName)
            sourceTempFile.inputStream().use { input ->
                FileOutputStream(shareFile).use { output ->
                    input.copyTo(output)
                    output.flush()
                    output.fd.sync()
                }
            }

            val contentUri = FileProvider.getUriForFile(appContext, fileProviderAuthority, shareFile)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = spec.expectedFormat.mimeType
                putExtra(Intent.EXTRA_STREAM, contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(
                sendIntent,
                appContext.getString(R.string.media_share_chooser_title),
            ).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            AppResult.Success(chooser)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (ex: Throwable) {
            logger.warn(TAG, "Failed preparing share intent", ex)
            AppResult.Error(MediaError.IoFailure(ex))
        }
    }

    private suspend fun saveToMediaStore(
        sourceTempFile: File,
        displayName: String,
        spec: ImageOutputSpec,
        receipt: com.shubham.photoresizer.core.common.model.VerificationReceipt,
        destination: SaveDestination.MediaStoreGallery,
    ): AppResult<SavedOutputResult, MediaError> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // On Android 7-9, default to SAF so the app needs zero storage permissions.
            return AppResult.Error(MediaError.UnsupportedFormat("use_saf_below_api_29"))
        }

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, spec.expectedFormat.mimeType)
            put(
                MediaStore.Images.Media.RELATIVE_PATH,
                "${Environment.DIRECTORY_PICTURES}/${destination.relativeSubdir}",
            )
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        var insertedUri: Uri? = null
        try {
            insertedUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return AppResult.Error(MediaError.IoFailure())

            coroutineContext.ensureActive()

            resolver.openOutputStream(insertedUri)?.use { output ->
                sourceTempFile.inputStream().use { input ->
                    input.copyTo(output)
                }
                output.flush()
            } ?: throw IllegalStateException("MediaStore output stream was null")

            coroutineContext.ensureActive()

            // Verify written MediaStore entry is non-empty before publishing IS_PENDING = 0.
            val writtenBytes = resolver.openAssetFileDescriptor(insertedUri, "r")?.use { it.length } ?: -1L
            if (writtenBytes == 0L) {
                throw IllegalStateException("Written MediaStore entry is zero bytes")
            }

            val publishValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(insertedUri, publishValues, null, null)

            return AppResult.Success(
                SavedOutputResult(
                    destinationUriString = insertedUri.toString(),
                    displayName = displayName,
                    receipt = receipt,
                ),
            )
        } catch (cancel: CancellationException) {
            val uriToDelete = insertedUri
            withContext(NonCancellable) {
                if (uriToDelete != null) {
                    runCatching { resolver.delete(uriToDelete, null, null) }
                }
            }
            throw cancel
        } catch (ex: Throwable) {
            val uriToDelete = insertedUri
            withContext(NonCancellable) {
                if (uriToDelete != null) {
                    runCatching { resolver.delete(uriToDelete, null, null) }
                }
            }
            logger.warn(TAG, "Failed saving output to MediaStore", ex)
            return AppResult.Error(MediaError.IoFailure(ex))
        }
    }

    private suspend fun saveToSafUri(
        sourceTempFile: File,
        displayName: String,
        receipt: com.shubham.photoresizer.core.common.model.VerificationReceipt,
        destination: SaveDestination.SafDocument,
    ): AppResult<SavedOutputResult, MediaError> {
        return try {
            val uri = Uri.parse(destination.documentUriString)
            resolver.openOutputStream(uri, "wt")?.use { output ->
                sourceTempFile.inputStream().use { input ->
                    input.copyTo(output)
                }
                output.flush()
            } ?: return AppResult.Error(MediaError.PermissionRevoked())

            coroutineContext.ensureActive()

            AppResult.Success(
                SavedOutputResult(
                    destinationUriString = uri.toString(),
                    displayName = displayName,
                    receipt = receipt,
                ),
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (security: SecurityException) {
            AppResult.Error(MediaError.PermissionRevoked(security))
        } catch (ex: Throwable) {
            logger.warn(TAG, "Failed saving output via SAF", ex)
            AppResult.Error(MediaError.IoFailure(ex))
        }
    }

    fun supportsDirectMediaStoreSave(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    private companion object {
        const val TAG = "MediaOutputWriter"
    }
}
