package com.shubham.photoresizer.core.data.preferences

import com.shubham.photoresizer.core.common.model.AppLanguage
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.model.KbUnitStandard
import com.shubham.photoresizer.core.common.model.ThemeMode

data class AppPreferences(
    val language: AppLanguage = AppLanguage.ENGLISH,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColorEnabled: Boolean = true,
    val defaultFormat: ImageFormat = ImageFormat.JPEG,
    val defaultQuality: Int = DEFAULT_QUALITY,
    val kbUnitStandard: KbUnitStandard = KbUnitStandard.DECIMAL_1000,
    val onboardingComplete: Boolean = false,
    val adsEnabled: Boolean = false,
) {
    companion object {
        const val DEFAULT_QUALITY = 85
    }
}
