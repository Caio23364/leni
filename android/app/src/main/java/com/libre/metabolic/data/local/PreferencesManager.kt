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
        private val LIBRE_EMAIL_KEY = stringPreferencesKey("libre_email")
        private val LIBRE_PASSWORD_KEY = stringPreferencesKey("libre_password")
        private val LIBRE_REGION_KEY = stringPreferencesKey("libre_region")
        private val NIGHTSCOUT_URL_KEY = stringPreferencesKey("nightscout_url")
        private val NIGHTSCOUT_SECRET_KEY = stringPreferencesKey("nightscout_secret")
        private val HEALTH_CONNECT_ENABLED_KEY = booleanPreferencesKey("health_connect_enabled")
        private val SICK_DAY_EXPIRES_KEY = longPreferencesKey("sick_day_expires")
        private val LAST_GLUCOSE_VALUE_KEY = doublePreferencesKey("last_glucose_value")
        private val LAST_GLUCOSE_TREND_KEY = stringPreferencesKey("last_glucose_trend")
        private val LAST_GLUCOSE_TIME_KEY = stringPreferencesKey("last_glucose_time")
        private val DISCLAIMER_ACCEPTED_KEY = booleanPreferencesKey("disclaimer_accepted")
    }

    val disclaimerAcceptedFlow: Flow<Boolean> = context.dataStore.data.map { it[DISCLAIMER_ACCEPTED_KEY] ?: false }

    val geminiApiKeyFlow: Flow<String> = context.dataStore.data.map { it[GEMINI_API_KEY] ?: "" }
    val libreEmailFlow: Flow<String> = context.dataStore.data.map { it[LIBRE_EMAIL_KEY] ?: "" }
    val librePasswordFlow: Flow<String> = context.dataStore.data.map { it[LIBRE_PASSWORD_KEY] ?: "" }
    val libreRegionFlow: Flow<String> = context.dataStore.data.map { it[LIBRE_REGION_KEY] ?: "la" }
    val nightscoutUrlFlow: Flow<String> = context.dataStore.data.map { it[NIGHTSCOUT_URL_KEY] ?: "" }
    val nightscoutSecretFlow: Flow<String> = context.dataStore.data.map { it[NIGHTSCOUT_SECRET_KEY] ?: "" }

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
    suspend fun getLibreEmail(): String = libreEmailFlow.first()
    suspend fun getLibrePassword(): String = librePasswordFlow.first()
    suspend fun getLibreRegion(): String = libreRegionFlow.first()
    suspend fun getNightscoutUrl(): String = nightscoutUrlFlow.first()
    suspend fun getNightscoutSecret(): String = nightscoutSecretFlow.first()

    suspend fun setNightscoutCredentials(url: String, secret: String) {
        context.dataStore.edit {
            it[NIGHTSCOUT_URL_KEY] = url.trim()
            it[NIGHTSCOUT_SECRET_KEY] = secret.trim()
        }
    }

    suspend fun setGeminiApiKey(key: String) {
        context.dataStore.edit { it[GEMINI_API_KEY] = key.trim() }
    }

    suspend fun setLibreCredentials(email: String, password: String, region: String) {
        context.dataStore.edit {
            it[LIBRE_EMAIL_KEY] = email.trim()
            it[LIBRE_PASSWORD_KEY] = password
            it[LIBRE_REGION_KEY] = region.trim().lowercase().ifBlank { "la" }
        }
    }

    suspend fun setHealthConnectEnabled(enabled: Boolean) {
        context.dataStore.edit { it[HEALTH_CONNECT_ENABLED_KEY] = enabled }
    }

    suspend fun activateSickDay24h() {
        val expires = System.currentTimeMillis() + 24 * 60 * 60 * 1000L
        context.dataStore.edit { it[SICK_DAY_EXPIRES_KEY] = expires }
    }

    suspend fun clearSickDay() {
        context.dataStore.edit { it[SICK_DAY_EXPIRES_KEY] = 0L }
    }

    suspend fun acceptDisclaimer() {
        context.dataStore.edit { it[DISCLAIMER_ACCEPTED_KEY] = true }
    }

    suspend fun saveLastGlucoseSnapshot(value: Double, trendArrow: String, formattedTime: String) {
        context.dataStore.edit { prefs ->
            prefs[LAST_GLUCOSE_VALUE_KEY] = value
            prefs[LAST_GLUCOSE_TREND_KEY] = trendArrow
            prefs[LAST_GLUCOSE_TIME_KEY] = formattedTime
        }
    }
}
