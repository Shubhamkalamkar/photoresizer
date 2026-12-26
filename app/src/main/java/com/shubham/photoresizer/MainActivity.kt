package com.shubham.photoresizer

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shubham.photoresizer.core.common.model.AppLanguage
import com.shubham.photoresizer.core.common.model.ThemeMode
import com.shubham.photoresizer.core.data.preferences.AppPreferences
import com.shubham.photoresizer.core.data.preferences.PreferencesRepository
import com.shubham.photoresizer.core.designsystem.theme.PhotoUtilityTheme
import com.shubham.photoresizer.navigation.PhotoUtilityNavHost
import com.shubham.photoresizer.ui.BrandedSplashScreen
import org.koin.android.ext.android.inject

class MainActivity : AppCompatActivity() {
    private val preferencesRepository: PreferencesRepository by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Switch cleanly from the starting splash theme on API 24–30 before inflating UI.
        setTheme(R.style.Theme_PhotoResizer)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            val prefsOrNull: AppPreferences? by preferencesRepository.preferences
                .collectAsStateWithLifecycle(initialValue = null)

            val prefs = prefsOrNull
            val darkTheme = when (prefs?.themeMode ?: ThemeMode.SYSTEM) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            // Show branded launch splash once per cold start; skip replay on rotation/locale switch.
            var showSplash by rememberSaveable { mutableStateOf(true) }

            LaunchedEffect(showSplash, darkTheme) {
                if (showSplash) {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
                        navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
                    )
                } else {
                    val barStyle = if (darkTheme) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                    enableEdgeToEdge(
                        statusBarStyle = barStyle,
                        navigationBarStyle = barStyle,
                    )
                }
            }

            PhotoUtilityTheme(
                darkTheme = darkTheme,
                dynamicColor = prefs?.dynamicColorEnabled ?: false,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (prefs != null) {
                        PhotoUtilityNavHost(
                            startOnOnboarding = !prefs.onboardingComplete,
                            onApplyLocale = ::applyAppLanguage,
                        )
                    }

                    AnimatedVisibility(
                        visible = showSplash || prefs == null,
                        exit = fadeOut(animationSpec = tween(durationMillis = 320)) +
                            scaleOut(
                                animationSpec = tween(durationMillis = 320),
                                targetScale = 1.04f,
                            ),
                    ) {
                        BrandedSplashScreen(
                            isAppReady = prefs != null,
                            onFinished = { showSplash = false },
                        )
                    }
                }
            }
        }
    }

    private fun applyAppLanguage(language: AppLanguage) {
        val locales = LocaleListCompat.forLanguageTags(language.tag)
        AppCompatDelegate.setApplicationLocales(locales)
    }
}
