package com.shubham.photoresizer.core.common.logging

/**
 * Privacy-safe logging contract.
 * Callers must NEVER pass image bytes, full file paths, URIs, or sensitive document filenames.
 */
interface AppLogger {
    fun debug(tag: String, message: String)
    fun info(tag: String, message: String)
    fun warn(tag: String, message: String, throwable: Throwable? = null)
    fun error(tag: String, message: String, throwable: Throwable? = null)
}

object NoOpAppLogger : AppLogger {
    override fun debug(tag: String, message: String) = Unit
    override fun info(tag: String, message: String) = Unit
    override fun warn(tag: String, message: String, throwable: Throwable?) = Unit
    override fun error(tag: String, message: String, throwable: Throwable?) = Unit
}

object LogRedactor {
    private val contentUriRegex = Regex("content://\\S+")
    private val fileUriRegex = Regex("file://\\S+")
    private val windowsPathRegex = Regex("[A-Za-z]:\\\\\\S+")
    private val unixAbsPathRegex = Regex("(?<=\\s|^)/(?:data|storage|sdcard|mnt|emulated)/\\S+")

    fun redact(message: String): String =
        message
            .replace(contentUriRegex, "<uri>")
            .replace(fileUriRegex, "<file-uri>")
            .replace(windowsPathRegex, "<path>")
            .replace(unixAbsPathRegex, "<path>")
}
