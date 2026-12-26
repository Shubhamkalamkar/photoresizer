package com.shubham.photoresizer.core.common.result

sealed interface AppResult<out T, out E : AppError> {
    data class Success<out T>(val value: T) : AppResult<T, Nothing>
    data class Error<out E : AppError>(val error: E) : AppResult<Nothing, E>
}

inline fun <T, E : AppError, R> AppResult<T, E>.map(transform: (T) -> R): AppResult<R, E> =
    when (this) {
        is AppResult.Success -> AppResult.Success(transform(value))
        is AppResult.Error -> this
    }

sealed interface AppError {
    val code: String
    val cause: Throwable?
}

sealed interface MediaError : AppError {
    data class Cancelled(override val cause: Throwable? = null) : MediaError {
        override val code: String = "media_cancelled"
    }

    data class PermissionRevoked(override val cause: Throwable? = null) : MediaError {
        override val code: String = "media_permission_revoked"
    }

    data class UnsupportedFormat(val mimeType: String? = null, override val cause: Throwable? = null) : MediaError {
        override val code: String = "media_unsupported_format"
    }

    data class CorruptedFile(override val cause: Throwable? = null) : MediaError {
        override val code: String = "media_corrupted_file"
    }

    data class EmptyFile(override val cause: Throwable? = null) : MediaError {
        override val code: String = "media_empty_file"
    }

    data class InsufficientStorage(override val cause: Throwable? = null) : MediaError {
        override val code: String = "media_insufficient_storage"
    }

    data class IoFailure(override val cause: Throwable? = null) : MediaError {
        override val code: String = "media_io_failure"
    }
}

sealed interface ProcessingError : AppError {
    data class OutOfMemory(override val cause: Throwable? = null) : ProcessingError {
        override val code: String = "processing_out_of_memory"
    }

    data class InvalidDimensions(override val cause: Throwable? = null) : ProcessingError {
        override val code: String = "processing_invalid_dimensions"
    }

    data class ExceedsPixelLimit(val maxPixels: Long, override val cause: Throwable? = null) : ProcessingError {
        override val code: String = "processing_exceeds_pixel_limit"
    }

    data class Cancelled(override val cause: Throwable? = null) : ProcessingError {
        override val code: String = "processing_cancelled"
    }

    data class InsufficientStorage(override val cause: Throwable? = null) : ProcessingError {
        override val code: String = "processing_insufficient_storage"
    }

    data class EncodeFailed(override val cause: Throwable? = null) : ProcessingError {
        override val code: String = "processing_encode_failed"
    }

    data class VerificationFailed(val reason: VerificationFailureReason, override val cause: Throwable? = null) :
        ProcessingError {
        override val code: String = "processing_verification_failed_${reason.name.lowercase()}"
    }
}

enum class VerificationFailureReason {
    FILE_MISSING,
    EMPTY_OUTPUT,
    INVALID_HEADER,
    MIME_EXTENSION_MISMATCH,
    BOUNDS_DECODE_FAILED,
    DIMENSION_MISMATCH,
    INTEGRITY_DECODE_FAILED,
    TARGET_SIZE_EXCEEDED,
}

sealed interface StorageError : AppError {
    data class ReadFailed(override val cause: Throwable? = null) : StorageError {
        override val code: String = "storage_read_failed"
    }

    data class WriteFailed(override val cause: Throwable? = null) : StorageError {
        override val code: String = "storage_write_failed"
    }

    data class CorruptedData(override val cause: Throwable? = null) : StorageError {
        override val code: String = "storage_corrupted_data"
    }
}
