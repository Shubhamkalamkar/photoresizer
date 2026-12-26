package com.shubham.photoresizer.core.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.shubham.photoresizer.core.common.model.AppLanguage
import com.shubham.photoresizer.core.common.model.ImageFormat
import com.shubham.photoresizer.core.common.model.KbUnitStandard
import com.shubham.photoresizer.core.common.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.photoUtilityDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "photo_utility_preferences",
)

interface PreferencesRepository {
    val preferences: Flow<AppPreferences>
    suspend fun setLanguage(language: AppLanguage)
    suspend fun setThemeMode(themeMode: ThemeMode)
    suspend fun setDynamicColorEnabled(enabled: Boolean)
    suspend fun setDefaultFormat(format: ImageFormat)
    suspend fun setDefaultQuality(quality: Int)
    suspend fun setKbUnitStandard(standard: KbUnitStandard)
    suspend fun setOnboardingComplete(complete: Boolean)
}

class DataStorePreferencesRepository(
    context: Context,
) : PreferencesRepository {
    private val dataStore = context.applicationContext.photoUtilityDataStore

    override val preferences: Flow<AppPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            AppPreferences(
                language = AppLanguage.fromTag(prefs[KEY_LANGUAGE]),
                themeMode = ThemeMode.fromStorageKey(prefs[KEY_THEME_MODE]),
                dynamicColorEnabled = prefs[KEY_DYNAMIC_COLOR] ?: true,
                defaultFormat = ImageFormat.fromStorageKey(prefs[KEY_DEFAULT_FORMAT]),
                defaultQuality = (prefs[KEY_DEFAULT_QUALITY] ?: AppPreferences.DEFAULT_QUALITY).coerceIn(1, 100),
                kbUnitStandard = KbUnitStandard.fromStorageKey(prefs[KEY_KB_UNIT_STANDARD]),
                onboardingComplete = prefs[KEY_ONBOARDING_COMPLETE] ?: false,
                adsEnabled = false,
            )
        }

    override suspend fun setLanguage(language: AppLanguage) {
        dataStore.edit { it[KEY_LANGUAGE] = language.tag }
    }

    override suspend fun setThemeMode(themeMode: ThemeMode) {
        dataStore.edit { it[KEY_THEME_MODE] = themeMode.storageKey }
    }

    override suspend fun setDynamicColorEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_DYNAMIC_COLOR] = enabled }
    }

    override suspend fun setDefaultFormat(format: ImageFormat) {
        dataStore.edit { it[KEY_DEFAULT_FORMAT] = format.name }
    }

    override suspend fun setDefaultQuality(quality: Int) {
        dataStore.edit { it[KEY_DEFAULT_QUALITY] = quality.coerceIn(1, 100) }
    }

    override suspend fun setKbUnitStandard(standard: KbUnitStandard) {
        dataStore.edit { it[KEY_KB_UNIT_STANDARD] = standard.storageKey }
    }

    override suspend fun setOnboardingComplete(complete: Boolean) {
        dataStore.edit { it[KEY_ONBOARDING_COMPLETE] = complete }
    }

    private companion object {
        val KEY_LANGUAGE = stringPreferencesKey("language_tag")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color_enabled")
        val KEY_DEFAULT_FORMAT = stringPreferencesKey("default_format")
        val KEY_DEFAULT_QUALITY = intPreferencesKey("default_quality")
        val KEY_KB_UNIT_STANDARD = stringPreferencesKey("kb_unit_standard")
        val KEY_ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
    }
}
