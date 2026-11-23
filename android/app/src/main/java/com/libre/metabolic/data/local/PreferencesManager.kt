package com.libre.metabolic.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "metabolic_prefs")

@Singleton
class PreferencesManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        private val HEALTH_CONNECT_ENABLED_KEY = booleanPreferencesKey("health_connect_enabled")
        private val SICK_DAY_EXPIRES_KEY = longPreferencesKey("sick_day_expires")
        private val LAST_GLUCOSE_VALUE_KEY = doublePreferencesKey("last_glucose_value")
        private val LAST_GLUCOSE_TREND_KEY = stringPreferencesKey("last_glucose_trend")
        private val LAST_GLUCOSE_TIME_KEY = stringPreferencesKey("last_glucose_time")
    }

    val geminiApiKeyFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[GEMINI_API_KEY] ?: ""
    }

    val healthConnectEnabledFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[HEALTH_CONNECT_ENABLED_KEY] ?: true
    }

    val sickDayExpiresFlow: Flow<Long> = context.dataStore.data.map { prefs ->
        prefs[SICK_DAY_EXPIRES_KEY] ?: 0L
    }

    val lastGlucoseSnapshotFlow: Flow<Triple<Double, String, String>> = context.dataStore.data.map { prefs ->
        Triple(
            prefs[LAST_GLUCOSE_VALUE_KEY] ?: 0.0,
            prefs[LAST_GLUCOSE_TREND_KEY] ?: "→",
            prefs[LAST_GLUCOSE_TIME_KEY] ?: "--:--"
        )
    }

    suspend fun getGeminiApiKey(): String = geminiApiKeyFlow.first()

    suspend fun setGeminiApiKey(key: String) {
        context.dataStore.edit { it[GEMINI_API_KEY] = key.trim() }
    }

    suspend fun setHealthConnectEnabled(enabled: Boolean) {
        context.dataStore.edit { it[HEALTH_CONNECT_ENABLED_KEY] = enabled }
    }

    suspend fun activateSickDay24h() {
        val expires = System.currentTimeMillis() + 24 * 60 * 60 * 1000L
        context.dataStore.edit { it[SICK_DAY_EXPIRES_KEY] = expires }
    }

    suspend fun saveLastGlucoseSnapshot(value: Double, trendArrow: String, formattedTime: String) {
        context.dataStore.edit { prefs ->
            prefs[LAST_GLUCOSE_VALUE_KEY] = value
            prefs[LAST_GLUCOSE_TREND_KEY] = trendArrow
            prefs[LAST_GLUCOSE_TIME_KEY] = formattedTime
        }
    }
}
