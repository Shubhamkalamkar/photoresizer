package com.shubham.photoresizer.core.data.history

import com.shubham.photoresizer.core.common.model.OperationType
import com.shubham.photoresizer.core.common.model.ProcessingStatus
import kotlinx.serialization.Serializable

/**
 * Metadata-only history record.
 * Never persists raw image bytes, thumbnails, or persistent source URIs.
 */
@Serializable
data class HistoryEntry(
    val id: String,
    val operationTypeKey: String,
    val statusKey: String,
    val inputLabel: String,
    val outputLabel: String? = null,
    val inputBytes: Long? = null,
    val outputBytes: Long? = null,
    val outputWidthPx: Int? = null,
    val outputHeightPx: Int? = null,
    val outputFormatKey: String? = null,
    val createdAtEpochMs: Long,
) {
    val operationType: OperationType
        get() = OperationType.fromStorageKey(operationTypeKey)

    val status: ProcessingStatus
        get() = ProcessingStatus.fromStorageKey(statusKey)
}

@Serializable
data class HistoryEnvelope(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val entries: List<HistoryEntry> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}
