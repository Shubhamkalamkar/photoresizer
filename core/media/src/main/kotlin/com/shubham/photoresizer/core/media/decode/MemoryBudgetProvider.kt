package com.shubham.photoresizer.core.media.decode

import android.app.ActivityManager
import android.content.Context

interface MemoryBudgetProvider {
    fun maxDecodedPixels(): Long
    fun isLowRamDevice(): Boolean
    fun memoryClassMb(): Int
}

class AndroidMemoryBudgetProvider(
    context: Context,
) : MemoryBudgetProvider {
    private val activityManager =
        context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

    override fun isLowRamDevice(): Boolean = activityManager?.isLowRamDevice ?: false

    override fun memoryClassMb(): Int = activityManager?.memoryClass ?: DEFAULT_MEMORY_CLASS_MB

    override fun maxDecodedPixels(): Long =
        DecodeSamplingCalculator.computeMaxDecodedPixels(
            memoryClassMb = memoryClassMb(),
            isLowRamDevice = isLowRamDevice(),
        )

    private companion object {
        const val DEFAULT_MEMORY_CLASS_MB = 128
    }
}
