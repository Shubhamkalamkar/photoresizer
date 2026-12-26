package com.shubham.photoresizer.core.media.metadata

/**
 * Pure-Kotlin helpers for safe ContentResolver querying, redacted URI logging,
 * and open-failure classification across Android Photo Picker and SAF providers.
 */
object MediaUriSupport {
    /**
     * Android Photo Picker enforces a strict column allowlist and logs warnings
     * (e.g. `Unexpected Picker column: last_modified`) when document columns are queried.
     * Include [lastModifiedColumn] only for document provider URIs.
     */
    fun openableProjection(
        isDocumentUri: Boolean,
        displayNameColumn: String,
        sizeColumn: String,
        lastModifiedColumn: String,
    ): Array<String> =
        if (isDocumentUri) {
            arrayOf(displayNameColumn, sizeColumn, lastModifiedColumn)
        } else {
            arrayOf(displayNameColumn, sizeColumn)
        }

    /**
     * Returns only scheme + authority so diagnostics never expose paths, IDs, filenames, or queries.
     */
    fun redactedUriLabel(scheme: String?, authority: String?): String {
        val safeScheme = scheme?.trim()?.ifEmpty { null } ?: "unknown"
        val safeAuthority = authority?.trim()?.ifEmpty { null } ?: "none"
        return "$safeScheme://$safeAuthority"
    }

    /**
     * Checks whether a FileNotFoundException message indicates permission denial (e.g. EACCES)
     * rather than a missing or unavailable file.
     */
    fun indicatesPermissionDenied(message: String?): Boolean {
        val text = message?.lowercase() ?: return false
        return text.contains("permission denied") || text.contains("eacces")
    }
}
