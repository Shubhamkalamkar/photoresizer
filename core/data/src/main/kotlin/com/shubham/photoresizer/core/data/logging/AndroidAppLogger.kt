package com.shubham.photoresizer.core.data.logging

import android.util.Log
import com.shubham.photoresizer.core.common.logging.AppLogger
import com.shubham.photoresizer.core.common.logging.LogRedactor

class AndroidAppLogger(private val enableDebugLogs: Boolean) : AppLogger {
    override fun debug(tag: String, message: String) {
        if (enableDebugLogs) {
            Log.d(tag, LogRedactor.redact(message))
        }
    }

    override fun info(tag: String, message: String) {
        Log.i(tag, LogRedactor.redact(message))
    }

    override fun warn(tag: String, message: String, throwable: Throwable?) {
        if (throwable != null) {
            Log.w(tag, LogRedactor.redact(message), throwable)
        } else {
            Log.w(tag, LogRedactor.redact(message))
        }
    }

    override fun error(tag: String, message: String, throwable: Throwable?) {
        if (throwable != null) {
            Log.e(tag, LogRedactor.redact(message), throwable)
        } else {
            Log.e(tag, LogRedactor.redact(message))
        }
    }
}
