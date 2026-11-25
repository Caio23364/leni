package com.libre.metabolic.data.local

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.libre.metabolic.data.local.db.MetabolicProfileEntity
import com.libre.metabolic.data.local.db.ProfileDao
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class LeniSettingsBackup(
    val version: Int = 2,
    val geminiApiKey: String = "",
    val geminiModel: String = AiProviderPreset.GEMINI.defaultModel,
    val aiProviderPreset: String = "gemini",
    val aiBaseUrl: String = AiProviderPreset.GEMINI.defaultBaseUrl,
    val libreEnabled: Boolean = true,
    val libreEmail: String = "",
    val libreRegion: String = "la",
    val nightscoutEnabled: Boolean = false,
    val nightscoutUrl: String = "",
    val healthConnectEnabled: Boolean = true,
    val alertsEnabled: Boolean = true,
    val hypoAlertThreshold: Double = 70.0,
    val hyperAlertThreshold: Double = 250.0,
    val defaultIcr: Double = 15.0,
    val defaultFsi: Double = 50.0,
    val defaultTargetGlucose: Double = 110.0,
    val carModuleEnabled: Boolean = true,
    val carNotificationsEnabled: Boolean = true,
    val carQuickCarbGrams: Double = 15.0,
    val carShowIob: Boolean = true,
    val targetMin: Double = 70.0,
    val targetMax: Double = 180.0,
    val age: Int? = null,
    val weight: Double? = null,
    val heightCm: Double? = null,
    val navOrder: List<String> = UiCustomizationConfig.DEFAULT_NAV_ORDER,
    val hiddenNavRoutes: List<String> = emptyList(),
    val homeSectionsOrder: List<String> = UiCustomizationConfig.DEFAULT_HOME_SECTIONS,
    val hiddenHomeSections: List<String> = emptyList(),
    val aiModuleEnabled: Boolean = true,
    val patternInsightsModuleEnabled: Boolean = true,
    val barcodeModuleEnabled: Boolean = true,
    val foodSearchModuleEnabled: Boolean = true,
    val openFdaModuleEnabled: Boolean = true,
    val insulinRegimen: InsulinRegimenConfig = InsulinRegimenConfig()
)

@Singleton
class SettingsBackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesManager: PreferencesManager,
    private val profileDao: ProfileDao,
    private val json: Json
) {
    suspend fun exportAndShare(): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val alertCalc = preferencesManager.getAlertAndCalcConfig()
            val car = preferencesManager.getCarConfig()
            val uiCustom = preferencesManager.getUiCustomization()
            val profile = profileDao.getProfile() ?: MetabolicProfileEntity()

            val backup = LeniSettingsBackup(
                geminiApiKey = "",
                geminiModel = preferencesManager.getGeminiModel(),
                aiProviderPreset = preferencesManager.getAiProviderPreset().id,
                aiBaseUrl = preferencesManager.getAiBaseUrl(),
                libreEnabled = preferencesManager.isLibreEnabled(),
                libreEmail = preferencesManager.getLibreEmail(),
                libreRegion = preferencesManager.getLibreRegion(),
                nightscoutEnabled = preferencesManager.isNightscoutEnabled(),
                nightscoutUrl = preferencesManager.getNightscoutUrl(),
                healthConnectEnabled = preferencesManager.healthConnectEnabledFlow.first(),
                alertsEnabled = alertCalc.alertsEnabled,
                hypoAlertThreshold = alertCalc.hypoAlertThreshold,
                hyperAlertThreshold = alertCalc.hyperAlertThreshold,
                defaultIcr = alertCalc.defaultIcr,
                defaultFsi = alertCalc.defaultFsi,
                defaultTargetGlucose = alertCalc.defaultTargetGlucose,
                carModuleEnabled = car.moduleEnabled,
                carNotificationsEnabled = car.notificationsEnabled,
                carQuickCarbGrams = car.quickCarbGrams,
                carShowIob = car.showIob,
                targetMin = profile.targetMin,
                targetMax = profile.targetMax,
                age = profile.age,
                weight = profile.weight,
                heightCm = profile.heightCm,
                navOrder = uiCustom.navOrder,
                hiddenNavRoutes = uiCustom.hiddenNavRoutes.toList(),
                homeSectionsOrder = uiCustom.homeSectionsOrder,
                hiddenHomeSections = uiCustom.hiddenHomeSections.toList(),
                aiModuleEnabled = uiCustom.aiModuleEnabled,
                patternInsightsModuleEnabled = uiCustom.patternInsightsModuleEnabled,
                barcodeModuleEnabled = uiCustom.barcodeModuleEnabled,
                foodSearchModuleEnabled = uiCustom.foodSearchModuleEnabled,
                openFdaModuleEnabled = uiCustom.openFdaModuleEnabled,
                insulinRegimen = preferencesManager.getInsulinRegimen()
            )

            val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
            val file = File(reportsDir, "leni_settings_backup.json")
            file.writeText(json.encodeToString(backup))

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            withContext(Dispatchers.Main) {
                context.startActivity(Intent.createChooser(intent, "Exportar Configurações do Leni").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
            file
        }
    }

    suspend fun importFromJson(rawJson: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val b = json.decodeFromString<LeniSettingsBackup>(rawJson)
            val apiKey = if (b.geminiApiKey.isNotBlank()) b.geminiApiKey else preferencesManager.getGeminiApiKey()
            preferencesManager.setAiConfig(b.aiProviderPreset, b.aiBaseUrl, apiKey, b.geminiModel)
            preferencesManager.setLibreEnabled(b.libreEnabled)
            preferencesManager.setLibreCredentials(b.libreEmail, preferencesManager.getLibrePassword(), b.libreRegion)
            preferencesManager.setNightscoutEnabled(b.nightscoutEnabled)
            preferencesManager.setNightscoutCredentials(b.nightscoutUrl, preferencesManager.getNightscoutSecret())
            preferencesManager.setHealthConnectEnabled(b.healthConnectEnabled)
            preferencesManager.setAlertAndCalcConfig(
                b.alertsEnabled,
                b.hypoAlertThreshold,
                b.hyperAlertThreshold,
                b.defaultIcr,
                b.defaultFsi,
                b.defaultTargetGlucose
            )
            preferencesManager.setCarConfig(b.carNotificationsEnabled, b.carQuickCarbGrams, b.carShowIob)
            preferencesManager.setInsulinRegimen(b.insulinRegimen)
            preferencesManager.updateUiCustomization(
                UiCustomizationConfig(
                    navOrder = b.navOrder,
                    hiddenNavRoutes = b.hiddenNavRoutes.toSet(),
                    homeSectionsOrder = b.homeSectionsOrder,
                    hiddenHomeSections = b.hiddenHomeSections.toSet(),
                    aiModuleEnabled = b.aiModuleEnabled,
                    patternInsightsModuleEnabled = b.patternInsightsModuleEnabled,
                    barcodeModuleEnabled = b.barcodeModuleEnabled,
                    foodSearchModuleEnabled = b.foodSearchModuleEnabled,
                    openFdaModuleEnabled = b.openFdaModuleEnabled,
                    carModuleEnabled = b.carModuleEnabled
                )
            )
            val safeTargetMin = b.targetMin.takeIf { it.isFinite() }?.coerceIn(50.0, 140.0) ?: 70.0
            val safeTargetMax = b.targetMax.takeIf { it.isFinite() }?.coerceIn(safeTargetMin + 20.0, 300.0)
                ?: maxOf(180.0, safeTargetMin + 20.0)
            profileDao.upsert(
                MetabolicProfileEntity(
                    id = 1,
                    targetMin = safeTargetMin,
                    targetMax = safeTargetMax,
                    age = b.age?.takeIf { it in 1..120 },
                    weight = b.weight?.takeIf { it.isFinite() && it in 5.0..400.0 },
                    heightCm = b.heightCm?.takeIf { it.isFinite() && it in 40.0..260.0 }
                )
            )
        }
    }
}
