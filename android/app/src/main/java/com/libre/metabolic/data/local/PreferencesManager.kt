package com.libre.metabolic.data.local

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.libre.metabolic.data.remote.FoodProductInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "metabolic_prefs")

data class CarConfig(
    val moduleEnabled: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val quickCarbGrams: Double = 15.0,
    val showIob: Boolean = true
)

data class GlucoseWidgetSnapshot(
    val value: Double = 0.0,
    val trendArrow: String = "→",
    val formattedTime: String = "--:--",
    val timestampEpochMs: Long = 0L,
    val lastSyncAtMs: Long = 0L
)

data class AlertAndCalcConfig(
    val alertsEnabled: Boolean = true,
    val hypoAlertThreshold: Double = 70.0,
    val hyperAlertThreshold: Double = 250.0,
    val defaultIcr: Double = 15.0,
    val defaultFsi: Double = 50.0,
    val defaultTargetGlucose: Double = 110.0
)

@Serializable
enum class AiProviderPreset(
    val id: String,
    val label: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val suggestedModels: List<String>,
    val requiresApiKey: Boolean = true,
    val supportsVision: Boolean = true
) {
    OPENROUTER(
        id = "openrouter",
        label = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "openrouter/free",
        suggestedModels = listOf(
            "openrouter/free",
            "google/gemma-4-31b-it:free",
            "nvidia/nemotron-3-ultra:free"
        )
    ),
    GEMINI(
        id = "gemini",
        label = "Google Gemini (OpenAI /v1)",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        defaultModel = "gemini-3.8-flash",
        suggestedModels = listOf("gemini-3.8-flash", "gemini-3.8-flash-lite")
    ),
    POLLINATIONS(
        id = "pollinations",
        label = "Pollinations.ai (Free / Keyless)",
        defaultBaseUrl = "https://text.pollinations.ai/openai/v1",
        defaultModel = "openai",
        suggestedModels = listOf("openai"),
        requiresApiKey = false,
        supportsVision = false
    ),
    CUSTOM(
        id = "custom",
        label = "Custom (/v1 OpenAI)",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        suggestedModels = emptyList()
    );

    companion object {
        fun fromId(raw: String?): AiProviderPreset =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: GEMINI
    }
}

@Serializable
data class SavedChatMessage(
    val id: String,
    val role: String,
    val content: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val executedTools: List<String> = emptyList()
)

@Serializable
data class ChatSessionRecord(
    val id: String,
    val title: String,
    val updatedAtMs: Long,
    val messages: List<SavedChatMessage>
)

@Serializable
data class LearnedMemoryEntry(
    val fact: String,
    val category: String = "geral",
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class InsulinRegimenConfig(
    val rapidName: String = "NovoRapid (Asparte)",
    val rapidOnsetMinutes: Int = 10,
    val rapidPeakMinutes: Int = 90,
    val rapidDurationMinutes: Int = 240,
    val rapidFraction: Double = 1.0,
    val rapidUnitsPerContainer: Double = 300.0,
    val rapidContainerType: String = "Caneta 3 mL (300U)",
    val rapidContainerOpenedAtMs: Long = 0L,
    val rapidClinicalNotes: String = "",
    val basalName: String = "Lantus / Basaglar (Glargina U100)",
    val basalDurationHours: Int = 24,
    val basalDailyScheduledUnits: Double = 0.0,
    val basalUnitsPerContainer: Double = 300.0,
    val basalContainerType: String = "Caneta 3 mL (300U)",
    val basalContainerOpenedAtMs: Long = 0L,
    val basalClinicalNotes: String = "",
    val isPremixed: Boolean = false
)

data class UiCustomizationConfig(
    val navOrder: List<String> = DEFAULT_NAV_ORDER,
    val hiddenNavRoutes: Set<String> = emptySet(),
    val homeSectionsOrder: List<String> = DEFAULT_HOME_SECTIONS,
    val hiddenHomeSections: Set<String> = emptySet(),
    val aiModuleEnabled: Boolean = true,
    val patternInsightsModuleEnabled: Boolean = true,
    val barcodeModuleEnabled: Boolean = true,
    val foodSearchModuleEnabled: Boolean = true,
    val openFdaModuleEnabled: Boolean = true,
    val carModuleEnabled: Boolean = true
) {
    companion object {
        val DEFAULT_NAV_ORDER = listOf("home", "metrics", "tools", "ai", "settings")
        val DEFAULT_HOME_SECTIONS = listOf("hero", "insights", "chart", "timeline")
    }
}

@Singleton
class PreferencesManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        private val OPENROUTER_API_KEY = stringPreferencesKey("openrouter_api_key")
        private val POLLINATIONS_API_KEY = stringPreferencesKey("pollinations_api_key")
        private val CUSTOM_API_KEY = stringPreferencesKey("custom_api_key")
        private val GEMINI_MODEL_KEY = stringPreferencesKey("gemini_model")
        private val AI_PROVIDER_PRESET_KEY = stringPreferencesKey("ai_provider_preset")
        private val AI_BASE_URL_KEY = stringPreferencesKey("ai_base_url")
        private val AI_AUTO_FALLBACK_KEY = booleanPreferencesKey("ai_auto_fallback")
        private val LAST_AI_INSIGHT_RUN_MS_KEY = longPreferencesKey("last_ai_insight_run_ms")

        private fun keyPrefForPreset(preset: AiProviderPreset): Preferences.Key<String> = when (preset) {
            AiProviderPreset.GEMINI -> GEMINI_API_KEY
            AiProviderPreset.OPENROUTER -> OPENROUTER_API_KEY
            AiProviderPreset.POLLINATIONS -> POLLINATIONS_API_KEY
            AiProviderPreset.CUSTOM -> CUSTOM_API_KEY
        }

        private val LIBRE_ENABLED_KEY = booleanPreferencesKey("libre_enabled")
        private val LIBRE_EMAIL_KEY = stringPreferencesKey("libre_email")
        private val LIBRE_PASSWORD_KEY = stringPreferencesKey("libre_password")
        private val LIBRE_REGION_KEY = stringPreferencesKey("libre_region")

        private val NIGHTSCOUT_ENABLED_KEY = booleanPreferencesKey("nightscout_enabled")
        private val NIGHTSCOUT_URL_KEY = stringPreferencesKey("nightscout_url")
        private val NIGHTSCOUT_SECRET_KEY = stringPreferencesKey("nightscout_secret")

        private val HEALTH_CONNECT_ENABLED_KEY = booleanPreferencesKey("health_connect_enabled")

        private val ALERTS_ENABLED_KEY = booleanPreferencesKey("alerts_enabled")
        private val HYPO_ALERT_THRESHOLD_KEY = doublePreferencesKey("hypo_alert_threshold")
        private val HYPER_ALERT_THRESHOLD_KEY = doublePreferencesKey("hyper_alert_threshold")
        private val DEFAULT_ICR_KEY = doublePreferencesKey("default_icr")
        private val DEFAULT_FSI_KEY = doublePreferencesKey("default_fsi")
        private val DEFAULT_TARGET_GLUCOSE_KEY = doublePreferencesKey("default_target_glucose")

        private val CAR_MODULE_ENABLED_KEY = booleanPreferencesKey("car_module_enabled")
        private val CAR_NOTIFICATIONS_ENABLED_KEY = booleanPreferencesKey("car_notifications_enabled")
        private val CAR_QUICK_CARB_GRAMS_KEY = doublePreferencesKey("car_quick_carb_grams")
        private val CAR_SHOW_IOB_KEY = booleanPreferencesKey("car_show_iob")

        private val NAV_ORDER_KEY = stringPreferencesKey("ui_nav_order")
        private val HIDDEN_NAV_ROUTES_KEY = stringPreferencesKey("ui_hidden_nav_routes")
        private val HOME_SECTIONS_ORDER_KEY = stringPreferencesKey("ui_home_sections_order")
        private val HIDDEN_HOME_SECTIONS_KEY = stringPreferencesKey("ui_hidden_home_sections")
        private val AI_MODULE_ENABLED_KEY = booleanPreferencesKey("module_ai_enabled")
        private val PATTERN_MODULE_ENABLED_KEY = booleanPreferencesKey("module_patterns_enabled")
        private val BARCODE_MODULE_ENABLED_KEY = booleanPreferencesKey("module_barcode_enabled")
        private val FOOD_SEARCH_MODULE_ENABLED_KEY = booleanPreferencesKey("module_food_search_enabled")
        private val OPENFDA_MODULE_ENABLED_KEY = booleanPreferencesKey("module_openfda_enabled")

        private val SICK_DAY_EXPIRES_KEY = longPreferencesKey("sick_day_expires")
        private val TTS_AUTO_READ_KEY = booleanPreferencesKey("tts_auto_read")
        private val TTS_MODEL_KEY = stringPreferencesKey("tts_model")
        private val TTS_VOICE_KEY = stringPreferencesKey("tts_voice")
        private val LIVE_MODEL_KEY = stringPreferencesKey("live_model")
        private val LAST_GLUCOSE_VALUE_KEY = doublePreferencesKey("last_glucose_value")
        private val LAST_GLUCOSE_TREND_KEY = stringPreferencesKey("last_glucose_trend")
        private val LAST_GLUCOSE_TIME_KEY = stringPreferencesKey("last_glucose_time")
        private val LAST_GLUCOSE_TIMESTAMP_MS_KEY = longPreferencesKey("last_glucose_timestamp_ms")
        private val LAST_SENSOR_SYNC_AT_MS_KEY = longPreferencesKey("last_sensor_sync_at_ms")
        private val LAST_GLUCOSE_PRUNE_MS_KEY = longPreferencesKey("last_glucose_prune_ms")
        private val LAST_SCANNED_FOOD_JSON_KEY = stringPreferencesKey("last_scanned_food_json")
        private val LAST_SCANNED_FOOD_MS_KEY = longPreferencesKey("last_scanned_food_ms")
        private val CHAT_SESSIONS_JSON_KEY = stringPreferencesKey("chat_sessions_json")
        private val AI_LEARNED_MEMORIES_JSON_KEY = stringPreferencesKey("ai_learned_memories_json")
        private val DISCLAIMER_ACCEPTED_KEY = booleanPreferencesKey("disclaimer_accepted")
        private val ONBOARDING_COMPLETED_KEY = booleanPreferencesKey("onboarding_completed")
        private val UPDATE_CHECK_ENABLED_KEY = booleanPreferencesKey("update_check_enabled")
        private val AUTO_WEEKLY_BACKUP_ENABLED_KEY = booleanPreferencesKey("auto_weekly_backup_enabled")
        private val BACKUP_RETENTION_COUNT_KEY = intPreferencesKey("backup_retention_count")
        private val LAST_BACKUP_MS_KEY = longPreferencesKey("last_backup_ms")
        private val LAST_BACKUP_SIZE_BYTES_KEY = longPreferencesKey("last_backup_size_bytes")
        private val LAST_DB_OPTIMIZATION_MS_KEY = longPreferencesKey("last_db_optimization_ms")
        private val LAST_DB_SAVED_BYTES_KEY = longPreferencesKey("last_db_saved_bytes")

        private val RAPID_INSULIN_NAME_KEY = stringPreferencesKey("insulin_rapid_name")
        private val RAPID_ONSET_MIN_KEY = intPreferencesKey("insulin_rapid_onset_min")
        private val RAPID_PEAK_MIN_KEY = intPreferencesKey("insulin_rapid_peak_min")
        private val RAPID_DURATION_MIN_KEY = intPreferencesKey("insulin_rapid_duration_min")
        private val RAPID_FRACTION_KEY = doublePreferencesKey("insulin_rapid_fraction")
        private val RAPID_CONTAINER_UNITS_KEY = doublePreferencesKey("insulin_rapid_container_units")
        private val RAPID_CONTAINER_TYPE_KEY = stringPreferencesKey("insulin_rapid_container_type")
        private val RAPID_CONTAINER_OPENED_MS_KEY = longPreferencesKey("insulin_rapid_opened_ms")
        private val RAPID_NOTES_KEY = stringPreferencesKey("insulin_rapid_notes")
        private val BASAL_INSULIN_NAME_KEY = stringPreferencesKey("insulin_basal_name")
        private val BASAL_DURATION_HOURS_KEY = intPreferencesKey("insulin_basal_duration_hours")
        private val BASAL_DAILY_UNITS_KEY = doublePreferencesKey("insulin_basal_daily_units")
        private val BASAL_CONTAINER_UNITS_KEY = doublePreferencesKey("insulin_basal_container_units")
        private val BASAL_CONTAINER_TYPE_KEY = stringPreferencesKey("insulin_basal_container_type")
        private val BASAL_CONTAINER_OPENED_MS_KEY = longPreferencesKey("insulin_basal_opened_ms")
        private val BASAL_NOTES_KEY = stringPreferencesKey("insulin_basal_notes")
        private val INSULIN_IS_PREMIXED_KEY = booleanPreferencesKey("insulin_is_premixed")

        private fun normalizeOrder(savedCsv: String?, defaults: List<String>): List<String> {
            if (savedCsv.isNullOrBlank()) return defaults
            val parsed = savedCsv.split(',').map { it.trim() }.filter { it in defaults }.distinct()
            val missing = defaults.filter { it !in parsed }
            return parsed + missing
        }

        private fun parseSet(savedCsv: String?): Set<String> {
            if (savedCsv.isNullOrBlank()) return emptySet()
            return savedCsv.split(',').map { it.trim() }.filter { it.isNotBlank() }.toSet()
        }

        private const val MAX_LEARNED_MEMORIES = 35
        private val ALLOWED_MEMORY_CATEGORIES = setOf(
            "padrao_metabolico",
            "habito",
            "preferencia",
            "geral"
        )

        fun normalizeMemoryCategory(raw: String?): String {
            val normalized = Normalizer.normalize(raw.orEmpty().trim().lowercase(), Normalizer.Form.NFD)
                .replace("\\p{InCombiningDiacriticalMarks}+".toRegex(), "")
                .replace("-", "_")
                .replace(" ", "_")
            return when {
                normalized in ALLOWED_MEMORY_CATEGORIES -> normalized
                normalized.contains("padrao") || normalized.contains("metabolic") || normalized.contains("glicem") -> "padrao_metabolico"
                normalized.contains("habit") || normalized.contains("rotina") -> "habito"
                normalized.contains("prefer") -> "preferencia"
                else -> "geral"
            }
        }

        private fun normalizeMemoryFactKey(fact: String): String {
            val noAccents = Normalizer.normalize(fact.trim().lowercase(), Normalizer.Form.NFD)
                .replace("\\p{InCombiningDiacriticalMarks}+".toRegex(), "")
            return noAccents
                .replace("\\s+".toRegex(), " ")
                .trimEnd('.', ';', ',', '!', '?')
        }
    }

    val disclaimerAcceptedFlow: Flow<Boolean> = context.dataStore.data.map { it[DISCLAIMER_ACCEPTED_KEY] ?: false }
    val onboardingCompletedFlow: Flow<Boolean> = context.dataStore.data.map { it[ONBOARDING_COMPLETED_KEY] ?: false }
    val geminiApiKeyFlow: Flow<String> = context.dataStore.data
        .map { prefs ->
            val preset = AiProviderPreset.fromId(prefs[AI_PROVIDER_PRESET_KEY])
            val specificEnc = prefs[keyPrefForPreset(preset)] ?: ""
            val fallbackEnc = if (preset == AiProviderPreset.OPENROUTER) prefs[GEMINI_API_KEY] ?: "" else ""
            specificEnc to fallbackEnc
        }
        .distinctUntilChanged()
        .map { (specificEnc, fallbackEnc) ->
            val specific = CryptoBox.decrypt(specificEnc)
            if (specific.isNotBlank() || fallbackEnc.isEmpty()) specific
            else CryptoBox.decrypt(fallbackEnc)
        }
    val providerApiKeysFlow: Flow<Map<AiProviderPreset, String>> = context.dataStore.data
        .map { prefs ->
            AiProviderPreset.entries.associateWith { preset ->
                prefs[keyPrefForPreset(preset)] ?: ""
            }
        }
        .distinctUntilChanged()
        .map { encryptedMap ->
            encryptedMap.mapValues { (_, enc) -> CryptoBox.decrypt(enc) }
        }
    val aiAutoFallbackFlow: Flow<Boolean> = context.dataStore.data.map {
        it[AI_AUTO_FALLBACK_KEY] ?: true
    }
    val geminiModelFlow: Flow<String> = context.dataStore.data.map {
        it[GEMINI_MODEL_KEY] ?: AiProviderPreset.GEMINI.defaultModel
    }
    val aiProviderPresetFlow: Flow<AiProviderPreset> = context.dataStore.data.map {
        AiProviderPreset.fromId(it[AI_PROVIDER_PRESET_KEY])
    }
    val aiBaseUrlFlow: Flow<String> = context.dataStore.data.map { prefs ->
        val preset = AiProviderPreset.fromId(prefs[AI_PROVIDER_PRESET_KEY])
        prefs[AI_BASE_URL_KEY]?.takeIf { u -> u.isNotBlank() } ?: preset.defaultBaseUrl
    }
    val lastAiInsightRunMsFlow: Flow<Long> = context.dataStore.data.map { it[LAST_AI_INSIGHT_RUN_MS_KEY] ?: 0L }

    val ttsAutoReadFlow: Flow<Boolean> = context.dataStore.data.map { it[TTS_AUTO_READ_KEY] ?: false }
    val ttsModelFlow: Flow<String> = context.dataStore.data.map { it[TTS_MODEL_KEY] ?: "gemini-3.8-flash-lite-tts" }
    val ttsVoiceFlow: Flow<String> = context.dataStore.data.map { it[TTS_VOICE_KEY] ?: "Kore" }
    val liveModelFlow: Flow<String> = context.dataStore.data.map { it[LIVE_MODEL_KEY] ?: "gemini-2.5-flash-native-audio-preview-12-2025" }

    val updateCheckEnabledFlow: Flow<Boolean> = context.dataStore.data.map {
        it[UPDATE_CHECK_ENABLED_KEY] ?: true
    }
    val autoWeeklyBackupEnabledFlow: Flow<Boolean> = context.dataStore.data.map {
        it[AUTO_WEEKLY_BACKUP_ENABLED_KEY] ?: true
    }
    val backupRetentionCountFlow: Flow<Int> = context.dataStore.data.map {
        (it[BACKUP_RETENTION_COUNT_KEY] ?: 4).coerceIn(1, 12)
    }
    val lastBackupMsFlow: Flow<Long> = context.dataStore.data.map {
        it[LAST_BACKUP_MS_KEY] ?: 0L
    }
    val lastBackupSizeBytesFlow: Flow<Long> = context.dataStore.data.map {
        it[LAST_BACKUP_SIZE_BYTES_KEY] ?: 0L
    }
    val lastDbOptimizationMsFlow: Flow<Long> = context.dataStore.data.map {
        it[LAST_DB_OPTIMIZATION_MS_KEY] ?: 0L
    }
    val lastDbSavedBytesFlow: Flow<Long> = context.dataStore.data.map {
        it[LAST_DB_SAVED_BYTES_KEY] ?: 0L
    }

    suspend fun setUpdateCheckEnabled(enabled: Boolean) {
        context.dataStore.edit { it[UPDATE_CHECK_ENABLED_KEY] = enabled }
    }

    suspend fun isWeeklyBackupEnabled(): Boolean = autoWeeklyBackupEnabledFlow.first()

    suspend fun setAutoWeeklyBackupEnabled(enabled: Boolean) {
        context.dataStore.edit { it[AUTO_WEEKLY_BACKUP_ENABLED_KEY] = enabled }
    }

    suspend fun getBackupRetentionCount(): Int = backupRetentionCountFlow.first()

    suspend fun setBackupRetentionCount(count: Int) {
        context.dataStore.edit { it[BACKUP_RETENTION_COUNT_KEY] = count.coerceIn(1, 12) }
    }

    suspend fun recordBackupRun(timestampMs: Long, sizeBytes: Long) {
        context.dataStore.edit {
            it[LAST_BACKUP_MS_KEY] = timestampMs
            it[LAST_BACKUP_SIZE_BYTES_KEY] = sizeBytes.coerceAtLeast(0L)
        }
    }

    suspend fun recordDbOptimizationRun(timestampMs: Long, savedBytes: Long) {
        context.dataStore.edit {
            it[LAST_DB_OPTIMIZATION_MS_KEY] = timestampMs
            it[LAST_DB_SAVED_BYTES_KEY] = savedBytes.coerceAtLeast(0L)
        }
    }

    suspend fun setTtsAutoRead(enabled: Boolean) {
        context.dataStore.edit { it[TTS_AUTO_READ_KEY] = enabled }
    }

    suspend fun setTtsModel(model: String) {
        context.dataStore.edit { it[TTS_MODEL_KEY] = model }
    }

    suspend fun setTtsVoice(voice: String) {
        context.dataStore.edit { it[TTS_VOICE_KEY] = voice }
    }

    suspend fun setLiveModel(model: String) {
        context.dataStore.edit { it[LIVE_MODEL_KEY] = model }
    }

    val libreEnabledFlow: Flow<Boolean> = context.dataStore.data.map { it[LIBRE_ENABLED_KEY] ?: true }
    val libreEmailFlow: Flow<String> = context.dataStore.data.map { it[LIBRE_EMAIL_KEY] ?: "" }
    val librePasswordFlow: Flow<String> = context.dataStore.data
        .map { it[LIBRE_PASSWORD_KEY] ?: "" }
        .distinctUntilChanged()
        .map { CryptoBox.decrypt(it) }
    val libreRegionFlow: Flow<String> = context.dataStore.data.map { it[LIBRE_REGION_KEY] ?: "la" }

    val nightscoutEnabledFlow: Flow<Boolean> = context.dataStore.data.map { it[NIGHTSCOUT_ENABLED_KEY] ?: false }
    val nightscoutUrlFlow: Flow<String> = context.dataStore.data.map { it[NIGHTSCOUT_URL_KEY] ?: "" }
    val nightscoutSecretFlow: Flow<String> = context.dataStore.data
        .map { it[NIGHTSCOUT_SECRET_KEY] ?: "" }
        .distinctUntilChanged()
        .map { CryptoBox.decrypt(it) }

    val healthConnectEnabledFlow: Flow<Boolean> = context.dataStore.data.map { it[HEALTH_CONNECT_ENABLED_KEY] ?: true }

    val carConfigFlow: Flow<CarConfig> = context.dataStore.data.map { prefs ->
        CarConfig(
            moduleEnabled = prefs[CAR_MODULE_ENABLED_KEY] ?: true,
            notificationsEnabled = prefs[CAR_NOTIFICATIONS_ENABLED_KEY] ?: true,
            quickCarbGrams = prefs[CAR_QUICK_CARB_GRAMS_KEY] ?: 15.0,
            showIob = prefs[CAR_SHOW_IOB_KEY] ?: true
        )
    }

    val uiCustomizationFlow: Flow<UiCustomizationConfig> = context.dataStore.data.map { prefs ->
        val rawHiddenNav = parseSet(prefs[HIDDEN_NAV_ROUTES_KEY]) - setOf("home", "settings")
        UiCustomizationConfig(
            navOrder = normalizeOrder(prefs[NAV_ORDER_KEY], UiCustomizationConfig.DEFAULT_NAV_ORDER),
            hiddenNavRoutes = rawHiddenNav,
            homeSectionsOrder = normalizeOrder(prefs[HOME_SECTIONS_ORDER_KEY], UiCustomizationConfig.DEFAULT_HOME_SECTIONS),
            hiddenHomeSections = parseSet(prefs[HIDDEN_HOME_SECTIONS_KEY]),
            aiModuleEnabled = prefs[AI_MODULE_ENABLED_KEY] ?: true,
            patternInsightsModuleEnabled = prefs[PATTERN_MODULE_ENABLED_KEY] ?: true,
            barcodeModuleEnabled = prefs[BARCODE_MODULE_ENABLED_KEY] ?: true,
            foodSearchModuleEnabled = prefs[FOOD_SEARCH_MODULE_ENABLED_KEY] ?: true,
            openFdaModuleEnabled = prefs[OPENFDA_MODULE_ENABLED_KEY] ?: true,
            carModuleEnabled = prefs[CAR_MODULE_ENABLED_KEY] ?: true
        )
    }

    val alertAndCalcConfigFlow: Flow<AlertAndCalcConfig> = context.dataStore.data.map { prefs ->
        AlertAndCalcConfig(
            alertsEnabled = prefs[ALERTS_ENABLED_KEY] ?: true,
            hypoAlertThreshold = prefs[HYPO_ALERT_THRESHOLD_KEY] ?: 70.0,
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

    val lastGlucoseWidgetSnapshotFlow: Flow<GlucoseWidgetSnapshot> = context.dataStore.data.map { prefs ->
        GlucoseWidgetSnapshot(
            value = prefs[LAST_GLUCOSE_VALUE_KEY] ?: 0.0,
            trendArrow = prefs[LAST_GLUCOSE_TREND_KEY] ?: "→",
            formattedTime = prefs[LAST_GLUCOSE_TIME_KEY] ?: "--:--",
            timestampEpochMs = prefs[LAST_GLUCOSE_TIMESTAMP_MS_KEY] ?: 0L,
            lastSyncAtMs = prefs[LAST_SENSOR_SYNC_AT_MS_KEY] ?: 0L
        )
    }.distinctUntilChanged()

    val insulinRegimenFlow: Flow<InsulinRegimenConfig> = context.dataStore.data.map { prefs ->
        InsulinRegimenConfig(
            rapidName = prefs[RAPID_INSULIN_NAME_KEY] ?: "NovoRapid (Asparte)",
            rapidOnsetMinutes = (prefs[RAPID_ONSET_MIN_KEY] ?: 10).coerceIn(1, 120),
            rapidPeakMinutes = (prefs[RAPID_PEAK_MIN_KEY] ?: 90).coerceIn(10, 240),
            rapidDurationMinutes = (prefs[RAPID_DURATION_MIN_KEY] ?: 240).coerceIn(60, 480),
            rapidFraction = (prefs[RAPID_FRACTION_KEY] ?: 1.0).coerceIn(0.1, 1.0),
            rapidUnitsPerContainer = (prefs[RAPID_CONTAINER_UNITS_KEY] ?: 300.0).coerceAtLeast(10.0),
            rapidContainerType = prefs[RAPID_CONTAINER_TYPE_KEY] ?: "Caneta 3 mL (300U)",
            rapidContainerOpenedAtMs = prefs[RAPID_CONTAINER_OPENED_MS_KEY] ?: 0L,
            rapidClinicalNotes = prefs[RAPID_NOTES_KEY] ?: "",
            basalName = prefs[BASAL_INSULIN_NAME_KEY] ?: "Lantus / Basaglar (Glargina U100)",
            basalDurationHours = (prefs[BASAL_DURATION_HOURS_KEY] ?: 24).coerceIn(6, 168),
            basalDailyScheduledUnits = (prefs[BASAL_DAILY_UNITS_KEY] ?: 0.0).coerceAtLeast(0.0),
            basalUnitsPerContainer = (prefs[BASAL_CONTAINER_UNITS_KEY] ?: 300.0).coerceAtLeast(10.0),
            basalContainerType = prefs[BASAL_CONTAINER_TYPE_KEY] ?: "Caneta 3 mL (300U)",
            basalContainerOpenedAtMs = prefs[BASAL_CONTAINER_OPENED_MS_KEY] ?: 0L,
            basalClinicalNotes = prefs[BASAL_NOTES_KEY] ?: "",
            isPremixed = prefs[INSULIN_IS_PREMIXED_KEY] ?: false
        )
    }

    suspend fun getInsulinRegimen(): InsulinRegimenConfig = insulinRegimenFlow.first()

    suspend fun setInsulinRegimen(config: InsulinRegimenConfig) {
        context.dataStore.edit {
            it[RAPID_INSULIN_NAME_KEY] = config.rapidName.trim().ifBlank { "Ultrarrápida" }
            it[RAPID_ONSET_MIN_KEY] = config.rapidOnsetMinutes.coerceIn(1, 120)
            it[RAPID_PEAK_MIN_KEY] = config.rapidPeakMinutes.coerceIn(10, 240)
            it[RAPID_DURATION_MIN_KEY] = config.rapidDurationMinutes.coerceIn(60, 480)
            it[RAPID_FRACTION_KEY] = config.rapidFraction.coerceIn(0.1, 1.0)
            it[RAPID_CONTAINER_UNITS_KEY] = config.rapidUnitsPerContainer.coerceAtLeast(10.0)
            it[RAPID_CONTAINER_TYPE_KEY] = config.rapidContainerType.trim().ifBlank { "Caneta 3 mL (300U)" }
            if (config.rapidContainerOpenedAtMs > 0L) {
                it[RAPID_CONTAINER_OPENED_MS_KEY] = config.rapidContainerOpenedAtMs
            }
            it[RAPID_NOTES_KEY] = config.rapidClinicalNotes.trim()
            it[BASAL_INSULIN_NAME_KEY] = config.basalName.trim().ifBlank { "Basal Longa" }
            it[BASAL_DURATION_HOURS_KEY] = config.basalDurationHours.coerceIn(6, 168)
            it[BASAL_DAILY_UNITS_KEY] = config.basalDailyScheduledUnits.coerceAtLeast(0.0)
            it[BASAL_CONTAINER_UNITS_KEY] = config.basalUnitsPerContainer.coerceAtLeast(10.0)
            it[BASAL_CONTAINER_TYPE_KEY] = config.basalContainerType.trim().ifBlank { "Caneta 3 mL (300U)" }
            if (config.basalContainerOpenedAtMs > 0L) {
                it[BASAL_CONTAINER_OPENED_MS_KEY] = config.basalContainerOpenedAtMs
            }
            it[BASAL_NOTES_KEY] = config.basalClinicalNotes.trim()
            it[INSULIN_IS_PREMIXED_KEY] = config.isPremixed
        }
    }

    suspend fun markRapidContainerOpenedNow(nowMs: Long = System.currentTimeMillis()) {
        context.dataStore.edit { it[RAPID_CONTAINER_OPENED_MS_KEY] = nowMs }
    }

    suspend fun markBasalContainerOpenedNow(nowMs: Long = System.currentTimeMillis()) {
        context.dataStore.edit { it[BASAL_CONTAINER_OPENED_MS_KEY] = nowMs }
    }

    suspend fun getGeminiApiKey(): String = geminiApiKeyFlow.first()
    suspend fun getGeminiModel(): String = geminiModelFlow.first()
    suspend fun getAiProviderPreset(): AiProviderPreset = aiProviderPresetFlow.first()
    suspend fun getAiBaseUrl(): String = aiBaseUrlFlow.first()
    suspend fun getLastAiInsightRunMs(): Long = lastAiInsightRunMsFlow.first()
    suspend fun setLastAiInsightRunMs(nowMs: Long = System.currentTimeMillis()) {
        context.dataStore.edit { it[LAST_AI_INSIGHT_RUN_MS_KEY] = nowMs }
    }
    suspend fun isLibreEnabled(): Boolean = libreEnabledFlow.first()
    suspend fun getLibreEmail(): String = libreEmailFlow.first()
    suspend fun getLibrePassword(): String = librePasswordFlow.first()
    suspend fun getLibreRegion(): String = libreRegionFlow.first()
    suspend fun isNightscoutEnabled(): Boolean = nightscoutEnabledFlow.first()
    suspend fun getNightscoutUrl(): String = nightscoutUrlFlow.first()
    suspend fun getNightscoutSecret(): String = nightscoutSecretFlow.first()

    suspend fun hasCgmCredentials(): Boolean {
        val prefs = context.dataStore.data.first()
        val libreOn = prefs[LIBRE_ENABLED_KEY] ?: true
        val libreEmail = prefs[LIBRE_EMAIL_KEY].orEmpty()
        val librePwdEnc = prefs[LIBRE_PASSWORD_KEY].orEmpty()
        val hasLibre = libreOn && libreEmail.isNotBlank() && librePwdEnc.isNotBlank()
        if (hasLibre) return true

        val nsOn = prefs[NIGHTSCOUT_ENABLED_KEY] ?: false
        val nsUrl = prefs[NIGHTSCOUT_URL_KEY].orEmpty()
        return nsOn && nsUrl.isNotBlank()
    }

    suspend fun hasAnySyncSourceEnabled(): Boolean {
        val prefs = context.dataStore.data.first()
        val libreOn = prefs[LIBRE_ENABLED_KEY] ?: true
        val hasLibre = libreOn && prefs[LIBRE_EMAIL_KEY].orEmpty().isNotBlank() && prefs[LIBRE_PASSWORD_KEY].orEmpty().isNotBlank()
        val nsOn = prefs[NIGHTSCOUT_ENABLED_KEY] ?: false
        val hasNs = nsOn && prefs[NIGHTSCOUT_URL_KEY].orEmpty().isNotBlank()
        val hcOn = prefs[HEALTH_CONNECT_ENABLED_KEY] ?: true
        return hasLibre || hasNs || hcOn
    }

    suspend fun getLastSensorSyncAtMs(): Long = context.dataStore.data.first()[LAST_SENSOR_SYNC_AT_MS_KEY] ?: 0L

    suspend fun markSensorSyncedNow(nowMs: Long = System.currentTimeMillis()) {
        context.dataStore.edit { it[LAST_SENSOR_SYNC_AT_MS_KEY] = nowMs }
    }

    suspend fun getLastGlucosePruneMs(): Long = context.dataStore.data.first()[LAST_GLUCOSE_PRUNE_MS_KEY] ?: 0L

    suspend fun markGlucosePrunedNow(nowMs: Long = System.currentTimeMillis()) {
        context.dataStore.edit { it[LAST_GLUCOSE_PRUNE_MS_KEY] = nowMs }
    }
    suspend fun getCarConfig(): CarConfig = carConfigFlow.first()
    suspend fun getAlertAndCalcConfig(): AlertAndCalcConfig = alertAndCalcConfigFlow.first()
    suspend fun getUiCustomization(): UiCustomizationConfig = uiCustomizationFlow.first()

    suspend fun setGeminiConfig(key: String, model: String) {
        val currentPreset = getAiProviderPreset()
        val currentUrl = getAiBaseUrl()
        setAiConfig(currentPreset.id, currentUrl, key, model)
    }

    suspend fun setAiAutoFallback(enabled: Boolean) {
        context.dataStore.edit { it[AI_AUTO_FALLBACK_KEY] = enabled }
    }

    suspend fun getApiKeyForPreset(preset: AiProviderPreset): String {
        val prefs = context.dataStore.data.first()
        return CryptoBox.decrypt(prefs[keyPrefForPreset(preset)] ?: "")
    }

    suspend fun setAiConfig(presetId: String, baseUrl: String, key: String, model: String) {
        val preset = AiProviderPreset.fromId(presetId)
        val cleanUrl = baseUrl.trim().trimEnd('/').ifBlank { preset.defaultBaseUrl }
        context.dataStore.edit {
            it[AI_PROVIDER_PRESET_KEY] = preset.id
            it[AI_BASE_URL_KEY] = cleanUrl
            it[keyPrefForPreset(preset)] = CryptoBox.encrypt(key.trim())
            it[GEMINI_MODEL_KEY] = model.trim().ifBlank { preset.defaultModel }
        }
    }

    suspend fun setLibreEnabled(enabled: Boolean) {
        context.dataStore.edit { it[LIBRE_ENABLED_KEY] = enabled }
    }

    suspend fun setLibreCredentials(email: String, password: String, region: String) {
        context.dataStore.edit {
            it[LIBRE_EMAIL_KEY] = email.trim()
            it[LIBRE_PASSWORD_KEY] = CryptoBox.encrypt(password)
            it[LIBRE_REGION_KEY] = region.trim().lowercase().ifBlank { "la" }
        }
    }

    suspend fun setNightscoutEnabled(enabled: Boolean) {
        context.dataStore.edit { it[NIGHTSCOUT_ENABLED_KEY] = enabled }
    }

    suspend fun setNightscoutCredentials(url: String, secret: String) {
        context.dataStore.edit {
            it[NIGHTSCOUT_URL_KEY] = url.trim()
            it[NIGHTSCOUT_SECRET_KEY] = CryptoBox.encrypt(secret.trim())
        }
    }

    suspend fun setHealthConnectEnabled(enabled: Boolean) {
        context.dataStore.edit { it[HEALTH_CONNECT_ENABLED_KEY] = enabled }
    }

    suspend fun setCarModuleEnabled(enabled: Boolean) {
        context.dataStore.edit { it[CAR_MODULE_ENABLED_KEY] = enabled }
        applyAndroidAutoComponentState(enabled)
    }

    private fun applyAndroidAutoComponentState(enabled: Boolean) {
        runCatching {
            val state = if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            val pm = context.packageManager
            pm.setComponentEnabledSetting(
                ComponentName(context, "com.libre.metabolic.car.MetabolicCarAppService"),
                state,
                PackageManager.DONT_KILL_APP
            )
            pm.setComponentEnabledSetting(
                ComponentName(context, "com.libre.metabolic.car.CarVoiceReplyReceiver"),
                state,
                PackageManager.DONT_KILL_APP
            )
        }
    }

    suspend fun setCarConfig(notificationsEnabled: Boolean, quickCarbGrams: Double, showIob: Boolean) {
        context.dataStore.edit {
            it[CAR_NOTIFICATIONS_ENABLED_KEY] = notificationsEnabled
            it[CAR_QUICK_CARB_GRAMS_KEY] = quickCarbGrams.coerceIn(5.0, 100.0)
            it[CAR_SHOW_IOB_KEY] = showIob
        }
    }

    suspend fun updateUiCustomization(config: UiCustomizationConfig) {
        val safeHiddenNav = config.hiddenNavRoutes - setOf("home", "settings")
        context.dataStore.edit {
            it[NAV_ORDER_KEY] = normalizeOrder(config.navOrder.joinToString(","), UiCustomizationConfig.DEFAULT_NAV_ORDER)
                .joinToString(",")
            it[HIDDEN_NAV_ROUTES_KEY] = safeHiddenNav.joinToString(",")
            it[HOME_SECTIONS_ORDER_KEY] = normalizeOrder(
                config.homeSectionsOrder.joinToString(","),
                UiCustomizationConfig.DEFAULT_HOME_SECTIONS
            ).joinToString(",")
            it[HIDDEN_HOME_SECTIONS_KEY] = config.hiddenHomeSections.joinToString(",")
            it[AI_MODULE_ENABLED_KEY] = config.aiModuleEnabled
            it[PATTERN_MODULE_ENABLED_KEY] = config.patternInsightsModuleEnabled
            it[BARCODE_MODULE_ENABLED_KEY] = config.barcodeModuleEnabled
            it[FOOD_SEARCH_MODULE_ENABLED_KEY] = config.foodSearchModuleEnabled
            it[OPENFDA_MODULE_ENABLED_KEY] = config.openFdaModuleEnabled
            it[CAR_MODULE_ENABLED_KEY] = config.carModuleEnabled
        }
        applyAndroidAutoComponentState(config.carModuleEnabled)
    }

    suspend fun resetUiCustomization() {
        updateUiCustomization(UiCustomizationConfig())
    }

    suspend fun setAlertAndCalcConfig(
        alertsEnabled: Boolean,
        hypoThreshold: Double,
        hyperThreshold: Double,
        defaultIcr: Double,
        defaultFsi: Double,
        defaultTargetGlucose: Double
    ) {
        context.dataStore.edit {
            it[ALERTS_ENABLED_KEY] = alertsEnabled
            it[HYPO_ALERT_THRESHOLD_KEY] = hypoThreshold.coerceIn(40.0, 120.0)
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

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.dataStore.edit { it[ONBOARDING_COMPLETED_KEY] = completed }
    }

    suspend fun saveLastGlucoseSnapshot(
        value: Double,
        trendArrow: String,
        formattedTime: String,
        timestampEpochMs: Long = System.currentTimeMillis()
    ) {
        context.dataStore.edit { prefs ->
            prefs[LAST_GLUCOSE_VALUE_KEY] = value
            prefs[LAST_GLUCOSE_TREND_KEY] = trendArrow
            prefs[LAST_GLUCOSE_TIME_KEY] = formattedTime
            prefs[LAST_GLUCOSE_TIMESTAMP_MS_KEY] = timestampEpochMs
        }
    }

    suspend fun saveLastScannedFoodProduct(product: FoodProductInfo) {
        context.dataStore.edit { prefs ->
            prefs[LAST_SCANNED_FOOD_JSON_KEY] = prefsJson.encodeToString(product)
            prefs[LAST_SCANNED_FOOD_MS_KEY] = System.currentTimeMillis()
        }
    }

    suspend fun getLastScannedFoodProduct(): Pair<FoodProductInfo, Long>? {
        val prefs = context.dataStore.data.first()
        val raw = prefs[LAST_SCANNED_FOOD_JSON_KEY] ?: return null
        val ts = prefs[LAST_SCANNED_FOOD_MS_KEY] ?: 0L
        return runCatching {
            prefsJson.decodeFromString<FoodProductInfo>(raw) to ts
        }.getOrNull()
    }

    private val prefsJson = Json { ignoreUnknownKeys = true }

    /**
     * Drains and clears legacy DataStore JSON chat sessions (pre-Room v6) once for migration into SQLite.
     */
    suspend fun consumeLegacyChatSessions(): List<ChatSessionRecord> {
        var migrated = emptyList<ChatSessionRecord>()
        context.dataStore.edit { prefs ->
            val raw = prefs[CHAT_SESSIONS_JSON_KEY]
            if (!raw.isNullOrBlank()) {
                migrated = runCatching { prefsJson.decodeFromString<List<ChatSessionRecord>>(raw) }
                    .getOrDefault(emptyList())
            }
            prefs.remove(CHAT_SESSIONS_JSON_KEY)
        }
        return migrated
    }

    private fun decodeLearnedMemories(raw: String?): List<LearnedMemoryEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        val structured = runCatching {
            prefsJson.decodeFromString<List<LearnedMemoryEntry>>(raw)
        }.getOrNull()
        if (structured != null) {
            return structured.mapNotNull { entry ->
                val cleanFact = entry.fact.trim()
                if (cleanFact.isBlank()) {
                    null
                } else {
                    entry.copy(
                        fact = cleanFact,
                        category = normalizeMemoryCategory(entry.category)
                    )
                }
            }
        }
        val legacy = runCatching {
            prefsJson.decodeFromString<List<String>>(raw)
        }.getOrDefault(emptyList())
        return legacy.mapNotNull { rawFact ->
            val cleanFact = rawFact.trim()
            if (cleanFact.isBlank()) {
                null
            } else {
                LearnedMemoryEntry(
                    fact = cleanFact,
                    category = "geral",
                    updatedAtMs = 0L
                )
            }
        }
    }

    private fun mergeEntryLists(
        existing: List<LearnedMemoryEntry>,
        incoming: List<LearnedMemoryEntry>
    ): List<LearnedMemoryEntry> {
        val byKey = LinkedHashMap<String, LearnedMemoryEntry>()
        for (entry in existing + incoming) {
            val cleanFact = entry.fact.trim()
            if (cleanFact.isBlank()) continue
            val key = normalizeMemoryFactKey(cleanFact)
            if (key.isBlank()) continue
            val normalized = LearnedMemoryEntry(
                fact = cleanFact,
                category = normalizeMemoryCategory(entry.category),
                updatedAtMs = entry.updatedAtMs
            )
            val prev = byKey[key]
            if (prev == null) {
                byKey[key] = normalized
            } else {
                val chosenCategory = if (normalized.category != "geral") normalized.category else prev.category
                val chosenTime = maxOf(prev.updatedAtMs, normalized.updatedAtMs)
                val chosenFact = if (normalized.updatedAtMs >= prev.updatedAtMs) normalized.fact else prev.fact
                byKey[key] = LearnedMemoryEntry(
                    fact = chosenFact,
                    category = chosenCategory,
                    updatedAtMs = chosenTime
                )
            }
        }
        return byKey.values
            .sortedByDescending { it.updatedAtMs }
            .take(MAX_LEARNED_MEMORIES)
    }

    val learnedMemoryEntriesFlow: Flow<List<LearnedMemoryEntry>> = context.dataStore.data.map { prefs ->
        decodeLearnedMemories(prefs[AI_LEARNED_MEMORIES_JSON_KEY])
    }

    val aiLearnedMemoriesFlow: Flow<List<String>> = learnedMemoryEntriesFlow.map { entries ->
        entries.map { it.fact }
    }

    suspend fun getAiLearnedMemories(): List<String> = aiLearnedMemoriesFlow.first()

    suspend fun getLearnedMemoryEntries(): List<LearnedMemoryEntry> = learnedMemoryEntriesFlow.first()

    suspend fun addLearnedMemory(fact: String, category: String = "geral") {
        val clean = fact.trim()
        if (clean.isBlank()) return
        mergeLearnedMemories(
            listOf(
                LearnedMemoryEntry(
                    fact = clean,
                    category = normalizeMemoryCategory(category),
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        )
    }

    suspend fun mergeLearnedMemories(entries: List<LearnedMemoryEntry>) {
        if (entries.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = decodeLearnedMemories(prefs[AI_LEARNED_MEMORIES_JSON_KEY])
            val merged = mergeEntryLists(current, entries)
            prefs[AI_LEARNED_MEMORIES_JSON_KEY] = prefsJson.encodeToString(merged)
        }
    }

    suspend fun addAiLearnedMemory(fact: String) {
        addLearnedMemory(fact = fact, category = "geral")
    }

    suspend fun removeAiLearnedMemory(fact: String) {
        val targetKey = normalizeMemoryFactKey(fact)
        context.dataStore.edit { prefs ->
            val current = decodeLearnedMemories(prefs[AI_LEARNED_MEMORIES_JSON_KEY])
            val updated = current.filterNot {
                it.fact == fact || normalizeMemoryFactKey(it.fact) == targetKey
            }
            prefs[AI_LEARNED_MEMORIES_JSON_KEY] = prefsJson.encodeToString(updated)
        }
    }

    suspend fun clearAiLearnedMemories() {
        context.dataStore.edit { prefs ->
            prefs.remove(AI_LEARNED_MEMORIES_JSON_KEY)
        }
    }

    suspend fun formatMemoriesForPrompt(): String {
        val entries = learnedMemoryEntriesFlow.first()
        if (entries.isEmpty()) return ""
        val categoryLabels = linkedMapOf(
            "padrao_metabolico" to "Padrões metabólicos",
            "habito" to "Hábitos e rotina",
            "preferencia" to "Preferências",
            "geral" to "Contexto geral"
        )
        val grouped = entries.groupBy { normalizeMemoryCategory(it.category) }
        return buildString {
            appendLine("Memória aprendida sobre este usuário (use com naturalidade):")
            categoryLabels.forEach { (cat, label) ->
                val items = grouped[cat].orEmpty()
                if (items.isNotEmpty()) {
                    appendLine("[$label]")
                    items.forEach { item ->
                        appendLine("- ${item.fact}")
                    }
                }
            }
        }.trimEnd()
    }
}
