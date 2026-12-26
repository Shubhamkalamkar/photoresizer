package com.shubham.photoresizer

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shubham.photoresizer.core.common.model.AppLanguage
import com.shubham.photoresizer.core.common.model.ThemeMode
import com.shubham.photoresizer.core.data.preferences.AppPreferences
import com.shubham.photoresizer.core.data.preferences.PreferencesRepository
import com.shubham.photoresizer.core.designsystem.theme.PhotoUtilityTheme
import com.shubham.photoresizer.navigation.PhotoUtilityNavHost
import org.koin.android.ext.android.inject

class MainActivity : AppCompatActivity() {
    private val preferencesRepository: PreferencesRepository by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefsOrNull: AppPreferences? by preferencesRepository.preferences
                .collectAsStateWithLifecycle(initialValue = null)

            val prefs = prefsOrNull
            val darkTheme = when (prefs?.themeMode ?: ThemeMode.SYSTEM) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            PhotoUtilityTheme(
                darkTheme = darkTheme,
                dynamicColor = prefs?.dynamicColorEnabled ?: false,
            ) {
                if (prefs == null) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                } else {
                    PhotoUtilityNavHost(
                        startOnOnboarding = !prefs.onboardingComplete,
                        onApplyLocale = ::applyAppLanguage,
                    )
                }
            }
        }
    }

    private fun applyAppLanguage(language: AppLanguage) {
        val locales = LocaleListCompat.forLanguageTags(language.tag)
        AppCompatDelegate.setApplicationLocales(locales)
    }
}
