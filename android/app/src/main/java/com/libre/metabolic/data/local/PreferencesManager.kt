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

data class CarConfig(
    val notificationsEnabled: Boolean = true,
    val quickCarbGrams: Double = 15.0,
    val showIob: Boolean = true
)

data class AlertAndCalcConfig(
    val alertsEnabled: Boolean = true,
    val hyperAlertThreshold: Double = 250.0,
    val defaultIcr: Double = 15.0,
    val defaultFsi: Double = 50.0,
    val defaultTargetGlucose: Double = 110.0
)

@Singleton
class PreferencesManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        private val GEMINI_MODEL_KEY = stringPreferencesKey("gemini_model")

        private val LIBRE_ENABLED_KEY = booleanPreferencesKey("libre_enabled")
        private val LIBRE_EMAIL_KEY = stringPreferencesKey("libre_email")
        private val LIBRE_PASSWORD_KEY = stringPreferencesKey("libre_password")
        private val LIBRE_REGION_KEY = stringPreferencesKey("libre_region")

        private val NIGHTSCOUT_ENABLED_KEY = booleanPreferencesKey("nightscout_enabled")
        private val NIGHTSCOUT_URL_KEY = stringPreferencesKey("nightscout_url")
        private val NIGHTSCOUT_SECRET_KEY = stringPreferencesKey("nightscout_secret")

        private val HEALTH_CONNECT_ENABLED_KEY = booleanPreferencesKey("health_connect_enabled")

        private val ALERTS_ENABLED_KEY = booleanPreferencesKey("alerts_enabled")
        private val HYPER_ALERT_THRESHOLD_KEY = doublePreferencesKey("hyper_alert_threshold")
        private val DEFAULT_ICR_KEY = doublePreferencesKey("default_icr")
        private val DEFAULT_FSI_KEY = doublePreferencesKey("default_fsi")
        private val DEFAULT_TARGET_GLUCOSE_KEY = doublePreferencesKey("default_target_glucose")

        private val CAR_NOTIFICATIONS_ENABLED_KEY = booleanPreferencesKey("car_notifications_enabled")
        private val CAR_QUICK_CARB_GRAMS_KEY = doublePreferencesKey("car_quick_carb_grams")
        private val CAR_SHOW_IOB_KEY = booleanPreferencesKey("car_show_iob")

        private val SICK_DAY_EXPIRES_KEY = longPreferencesKey("sick_day_expires")
        private val LAST_GLUCOSE_VALUE_KEY = doublePreferencesKey("last_glucose_value")
        private val LAST_GLUCOSE_TREND_KEY = stringPreferencesKey("last_glucose_trend")
        private val LAST_GLUCOSE_TIME_KEY = stringPreferencesKey("last_glucose_time")
        private val DISCLAIMER_ACCEPTED_KEY = booleanPreferencesKey("disclaimer_accepted")
    }

    val disclaimerAcceptedFlow: Flow<Boolean> = context.dataStore.data.map { it[DISCLAIMER_ACCEPTED_KEY] ?: false }
    val geminiApiKeyFlow: Flow<String> = context.dataStore.data.map { it[GEMINI_API_KEY] ?: "" }
    val geminiModelFlow: Flow<String> = context.dataStore.data.map { it[GEMINI_MODEL_KEY] ?: "gemini-2.5-flash" }

    val libreEnabledFlow: Flow<Boolean> = context.dataStore.data.map { it[LIBRE_ENABLED_KEY] ?: true }
    val libreEmailFlow: Flow<String> = context.dataStore.data.map { it[LIBRE_EMAIL_KEY] ?: "" }
    val librePasswordFlow: Flow<String> = context.dataStore.data.map { it[LIBRE_PASSWORD_KEY] ?: "" }
    val libreRegionFlow: Flow<String> = context.dataStore.data.map { it[LIBRE_REGION_KEY] ?: "la" }

    val nightscoutEnabledFlow: Flow<Boolean> = context.dataStore.data.map { it[NIGHTSCOUT_ENABLED_KEY] ?: false }
    val nightscoutUrlFlow: Flow<String> = context.dataStore.data.map { it[NIGHTSCOUT_URL_KEY] ?: "" }
    val nightscoutSecretFlow: Flow<String> = context.dataStore.data.map { it[NIGHTSCOUT_SECRET_KEY] ?: "" }

    val healthConnectEnabledFlow: Flow<Boolean> = context.dataStore.data.map { it[HEALTH_CONNECT_ENABLED_KEY] ?: true }

    val carConfigFlow: Flow<CarConfig> = context.dataStore.data.map { prefs ->
        CarConfig(
            notificationsEnabled = prefs[CAR_NOTIFICATIONS_ENABLED_KEY] ?: true,
            quickCarbGrams = prefs[CAR_QUICK_CARB_GRAMS_KEY] ?: 15.0,
            showIob = prefs[CAR_SHOW_IOB_KEY] ?: true
        )
    }

    val alertAndCalcConfigFlow: Flow<AlertAndCalcConfig> = context.dataStore.data.map { prefs ->
        AlertAndCalcConfig(
            alertsEnabled = prefs[ALERTS_ENABLED_KEY] ?: true,
            hyperAlertThreshold = prefs[HYPER_ALERT_THRESHOLD_KEY] ?: 250.0,
            defaultIcr = prefs[DEFAULT_ICR_KEY] ?: 15.0,
            defaultFsi = prefs[DEFAULT_FSI_KEY] ?: 50.0,
            defaultTargetGlucose = prefs[DEFAULT_TARGET_GLUCOSE_KEY] ?: 110.0
        )
    }

    val sickDayExpiresFlow: Flow<Long> = context.dataStore.data.map { it[SICK_DAY_EXPIRES_KEY] ?: 0L }

    val lastGlucoseSnapshotFlow: Flow<Triple<Double, String, String>> = context.dataStore.data.map { prefs ->
        Triple(
            prefs[LAST_GLUCOSE_VALUE_KEY] ?: 0.0,
            prefs[LAST_GLUCOSE_TREND_KEY] ?: "→",
            prefs[LAST_GLUCOSE_TIME_KEY] ?: "--:--"
        )
    }

    suspend fun getGeminiApiKey(): String = geminiApiKeyFlow.first()
    suspend fun getGeminiModel(): String = geminiModelFlow.first()
    suspend fun isLibreEnabled(): Boolean = libreEnabledFlow.first()
    suspend fun getLibreEmail(): String = libreEmailFlow.first()
    suspend fun getLibrePassword(): String = librePasswordFlow.first()
    suspend fun getLibreRegion(): String = libreRegionFlow.first()
    suspend fun isNightscoutEnabled(): Boolean = nightscoutEnabledFlow.first()
    suspend fun getNightscoutUrl(): String = nightscoutUrlFlow.first()
    suspend fun getNightscoutSecret(): String = nightscoutSecretFlow.first()
    suspend fun getCarConfig(): CarConfig = carConfigFlow.first()
    suspend fun getAlertAndCalcConfig(): AlertAndCalcConfig = alertAndCalcConfigFlow.first()

    suspend fun setGeminiConfig(key: String, model: String) {
        context.dataStore.edit {
            it[GEMINI_API_KEY] = key.trim()
            it[GEMINI_MODEL_KEY] = model.trim().ifBlank { "gemini-2.5-flash" }
        }
    }

    suspend fun setLibreEnabled(enabled: Boolean) {
        context.dataStore.edit { it[LIBRE_ENABLED_KEY] = enabled }
    }

    suspend fun setLibreCredentials(email: String, password: String, region: String) {
        context.dataStore.edit {
            it[LIBRE_EMAIL_KEY] = email.trim()
            it[LIBRE_PASSWORD_KEY] = password
            it[LIBRE_REGION_KEY] = region.trim().lowercase().ifBlank { "la" }
        }
    }

    suspend fun setNightscoutEnabled(enabled: Boolean) {
        context.dataStore.edit { it[NIGHTSCOUT_ENABLED_KEY] = enabled }
    }

    suspend fun setNightscoutCredentials(url: String, secret: String) {
        context.dataStore.edit {
            it[NIGHTSCOUT_URL_KEY] = url.trim()
            it[NIGHTSCOUT_SECRET_KEY] = secret.trim()
        }
    }

    suspend fun setHealthConnectEnabled(enabled: Boolean) {
        context.dataStore.edit { it[HEALTH_CONNECT_ENABLED_KEY] = enabled }
    }

    suspend fun setCarConfig(notificationsEnabled: Boolean, quickCarbGrams: Double, showIob: Boolean) {
        context.dataStore.edit {
            it[CAR_NOTIFICATIONS_ENABLED_KEY] = notificationsEnabled
            it[CAR_QUICK_CARB_GRAMS_KEY] = quickCarbGrams.coerceIn(5.0, 100.0)
            it[CAR_SHOW_IOB_KEY] = showIob
        }
    }

    suspend fun setAlertAndCalcConfig(
        alertsEnabled: Boolean,
        hyperThreshold: Double,
        defaultIcr: Double,
        defaultFsi: Double,
        defaultTargetGlucose: Double
    ) {
        context.dataStore.edit {
            it[ALERTS_ENABLED_KEY] = alertsEnabled
            it[HYPER_ALERT_THRESHOLD_KEY] = hyperThreshold.coerceIn(140.0, 400.0)
            it[DEFAULT_ICR_KEY] = defaultIcr.coerceAtLeast(1.0)
            it[DEFAULT_FSI_KEY] = defaultFsi.coerceAtLeast(1.0)
            it[DEFAULT_TARGET_GLUCOSE_KEY] = defaultTargetGlucose.coerceIn(70.0, 180.0)
        }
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
