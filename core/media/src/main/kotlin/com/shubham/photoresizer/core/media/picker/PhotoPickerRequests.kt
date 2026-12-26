package com.shubham.photoresizer.core.media.picker

import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Permission-free Android Photo Picker factories supporting both single-select (MVP)
 * and multi-select (Release 1.1 PDF & Batch Processing seams).
 */
object PhotoPickerRequests {
    fun singleImageRequest(): PickVisualMediaRequest =
        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

    fun singleImageContract(): ActivityResultContracts.PickVisualMedia =
        ActivityResultContracts.PickVisualMedia()

    fun multipleImagesContract(maxItems: Int = DEFAULT_MAX_MULTI_ITEMS): ActivityResultContracts.PickMultipleVisualMedia =
        ActivityResultContracts.PickMultipleVisualMedia(maxItems.coerceAtLeast(2))

    fun createDocumentContract(mimeType: String): ActivityResultContracts.CreateDocument =
        ActivityResultContracts.CreateDocument(mimeType)

    const val DEFAULT_MAX_MULTI_ITEMS = 30
}
