<div align="center">

# ⚙️ Architecture, Integrations & Companion Modules

**Complete guide to every data source, local database table, scanner, AI tool, alert system, and companion surface in Leni (`app.leni.health`) — split into everyday explanations and detailed engineering/API breakdowns with health & standards references.**

<p>
  <a href="ARCHITECTURE_AND_MODULES.md"><img src="https://img.shields.io/badge/🇺🇸_English-Active-F5A623?style=for-the-badge" alt="English" /></a>
  <a href="ARCHITECTURE_AND_MODULES.pt-BR.md"><img src="https://img.shields.io/badge/🇧🇷_Português_(BR)-Ler-2A2D36?style=for-the-badge" alt="Português (BR)" /></a>
  <a href="ENGINES_AND_ANALYTICS.md"><img src="https://img.shields.io/badge/🧠_Engines_%26_Analytics-Read-2A2D36?style=for-the-badge" alt="Engines & Analytics" /></a>
  <a href="../README.md"><img src="https://img.shields.io/badge/📚_Docs_Hub-Index-2A2D36?style=for-the-badge" alt="Docs Hub" /></a>
  <a href="../../README.md"><img src="https://img.shields.io/badge/📖_README-Back-0EA5E9?style=for-the-badge" alt="README" /></a>
</p>

</div>

---

## 📑 Table of Contents

1. [100% On-Device Persistence (`Room v5`, `DataStore`, `Backup v2`)](#1-100-on-device-persistence-room-v5-datastore-backup-v2)
2. [Direct CGM Bridges (`LibreDirectClient` & `NightscoutDirectClient`)](#2-direct-cgm-bridges-libredirectclient--nightscoutdirectclient)
3. [Google Health Connect (`HealthConnectManager`)](#3-google-health-connect-healthconnectmanager)
4. [Offline LibreView CSV & Gemini PDF Importer](#4-offline-libreview-csv--gemini-pdf-importer)
5. [Barcode Scanner, Spell-Corrected Food Search & OpenFDA Labels](#5-barcode-scanner-spell-corrected-food-search--openfda-labels)
6. [Gemini AI Copilot, Photo Compression & TACO FTS4 RAG](#6-gemini-ai-copilot-photo-compression--taco-fts4-rag)
7. [Background Sync, Alerts, Android Auto & Glance Widget](#7-background-sync-alerts-android-auto--glance-widget)
8. [Modular UI Customization & Zero-Bloat Disabling](#8-modular-ui-customization--zero-bloat-disabling)
9. [Technical, Nutritional & Health References](#9-technical-nutritional--health-references)

---

## 1. 100% On-Device Persistence (`Room v5`, `DataStore`, `Backup v2`)

### 🟢 Layman's Explanation
All of your glucose readings, meals, insulin doses, sleep correlations, and alert history live **only inside your own phone** — there is no Leni cloud server collecting or selling your health data. When you switch phones, you can export your settings cleanly into a backup JSON file (excluding sensitive API keys) and import it on the new phone.

### 🔬 Detailed Technical Breakdown
Implemented in [`MetabolicDatabase.kt`](../../android/app/src/main/java/com/libre/metabolic/data/local/db/MetabolicDatabase.kt) (Room **v5**, `MIGRATION_4_5`) + [`PreferencesManager.kt`](../../android/app/src/main/java/com/libre/metabolic/data/local/PreferencesManager.kt) + [`SettingsBackupManager.kt`](../../android/app/src/main/java/com/libre/metabolic/data/local/SettingsBackupManager.kt):
- **Room Entities:**
  - `glucose_readings` (`GlucoseEntity`, PK `timestampEpochMs`, `value`, `trendArrow`, `isError`, `isCalibration` for capillary separation)
  - `meal_events` (`MealEntity`, indexed on `timestampEpochMs`, `carbsGrams`, `description`, `source`)
  - `insulin_events` (`InsulinEntity`, indexed on `timestampEpochMs`, `units`, `type`, `source`)
  - `context_events` (`ContextEventEntity`, stores user notes, answered insights, and `alertPrompt` for **"View notice again"** replay)
  - `metabolic_profiles` (`MetabolicProfileEntity`, singleton `id = 1`: `targetMin`, `targetMax`, `age`, `weight`, `heightCm`)
  - `taco_chunks` + `taco_chunks_fts` (`@Fts4`, SQLite Full-Text Search over `assets/knowledge_base.txt`)
- **Security Hardening:** `android:allowBackup="false"`, `android:usesCleartextTraffic="false"`, and `SettingsBackupManager` v2 intentionally excludes `geminiApiKey` from exported JSON backups.

---

## 2. Direct CGM Bridges (`LibreDirectClient` & `NightscoutDirectClient`)

### 🟢 Layman's Explanation
Instead of bouncing your Libre or Nightscout login through an external middleman server, your phone speaks **directly** over HTTPS to LibreLinkUp or your Nightscout URL. And if you prefer tracking manually by fingerstick only, turning off both switches immediately adapts the Hero Card to Capillary mode cleanly.

### 🔬 Detailed Technical Breakdown
Implemented in [`LibreDirectClient.kt`](../../android/app/src/main/java/com/libre/metabolic/data/remote/LibreDirectClient.kt) and [`NightscoutDirectClient.kt`](../../android/app/src/main/java/com/libre/metabolic/data/remote/NightscoutDirectClient.kt):
- **LibreLinkUp Session & Routing:**
  - Maps `BR`, `US`, `global`, and empty/unknown regions to `https://api.libreview.io` (handling server-driven regional `redirect` flags automatically); other explicit codes route to `https://api-<region>.libreview.io`.
  - Caches authenticated `LibreSession` in memory (`DEFAULT_SESSION_TTL_MS = 4h`) behind `sessionLock`, sends `SHA-256(userId)` in `Account-Id`, and parses timestamps across ISO-8601 + `Locale.US` (`"M/d/yyyy h:mm:ss a"`) preferring `FactoryTimestamp`.
- **Nightscout REST API:** Direct HTTPS `/api/v1/entries.json` fetch with optional API-secret header (`SHA-1`) and source failure isolation inside `MetabolicRepositoryImpl.syncLibre()` (so one offline source does not crash others).

---

## 3. Google Health Connect (`HealthConnectManager`)

### 🟢 Layman's Explanation
Health Connect is Android's central vault for health apps and smartwatches (Samsung Health, Fitbit, Google Fit, Pixel Watch, glucometers). Once you grant permission in Settings → Sensors, Leni reads **8 health signals** — Glucose, Sleep, Steps, Heart Rate, Exercise, HRV, Weight, and Height — to power correlations, BMI, and unified charts without manual re-entry.

### 🔬 Detailed Technical Breakdown
Implemented in [`HealthConnectManager.kt`](../../android/app/src/main/java/com/libre/metabolic/data/health/HealthConnectManager.kt) (`androidx.health.connect:connect-client:1.1.0-rc01`) and [`AndroidManifest.xml`](../../android/app/src/main/AndroidManifest.xml):
- **Manifest & OS Compatibility:**
  - Declares the 8 `READ_*` permissions (`READ_BLOOD_GLUCOSE`, `READ_SLEEP`, `READ_STEPS`, `READ_HEART_RATE`, `READ_EXERCISE`, `READ_HEART_RATE_VARIABILITY`, `READ_WEIGHT`, `READ_HEIGHT`), Play-compliant `<queries>` package/intent filters, dedicated `PermissionsRationaleActivity`, and Android 14+ `ViewPermissionUsageActivity` + Onboarding aliases.
  - Uses framework `HealthConnectClient.getSdkStatus(context)` on Android 14+ (`API >= 34`) and provider-package check on Android 13 (`com.google.android.apps.healthdata`), exposing actionable Play Store update intents or `MANAGE_HEALTH_PERMISSIONS` fallback.
- **Paginated Sync (`syncAllData`):** Fetches paginated `BloodGlucoseRecord`, `SleepSessionRecord` (duration), `StepsRecord` (sum), `HeartRateRecord` (mean BPM), `ExerciseSessionRecord` (minutes), `HeartRateVariabilityRmssdRecord` (mean ms), `WeightRecord` (latest kg), and `HeightRecord` (latest converted to cm) via `coroutineScope` async calls, showing `X/8` active permission chips in UI.

---

## 4. Offline LibreView CSV & Gemini PDF Importer

### 🟢 Layman's Explanation
Got years of history exported from LibreView? Upload a **`.csv`** file in Settings → Sensors and Leni parses every glucose scan, 15-min curve point, fingerstick strip, meal, insulin dose, and note **100% offline** in seconds — or upload an **AGP `.pdf`** report for Gemini multimodal extraction.

### 🔬 Detailed Technical Breakdown
Implemented in [`LibreViewImporter.kt`](../../android/app/src/main/java/com/libre/metabolic/data/local/LibreViewImporter.kt):
- **Streaming CSV Parser (`LibreViewCsvParser`):**
  - Supports both **English** and **Portuguese-BR** LibreView headers (`Historic Glucose`, `Scan Glucose`, `Strip Glucose`, `mmol/L` auto-converted to `mg/dL` by `× 18.0182`, comma or dot decimals).
  - Deduplicates timestamps in memory, tags Strip Glucose (`Record Type 2` / Strip column) as `isCalibration = true`, aggregates `Meal Insulin + Correction Insulin + User Change Insulin` when `Rapid-Acting Insulin` is blank, and validates headers (throwing `IllegalArgumentException` on malformed CSVs).
- **Retention:** `GlucoseSyncWorker` retains **365 days** locally so full imported histories remain available in Metrics and Charts.

---

## 5. Barcode Scanner, Spell-Corrected Food Search & OpenFDA Labels

### 🟢 Layman's Explanation
Counting carbs doesn't have to mean guessing:
- **Camera Scanner:** Point your phone camera at any food barcode, tap anywhere on screen to focus, zoom in, or toggle the flashlight — Leni fetches carbs per 100g, net carbs, serving carbs, and Nutri-Score (`A–E`).
- **Search by Name + "Did You Mean":** No barcode nearby? Just type what you ate (even with a typo like `"iorgute"`). Leni immediately suggests **`"iogurte"`** and shows matching products ready to populate your bolus calculator.
- **Medication Lookup (Bulas):** Search Brazilian or international medicine names (e.g., *prednisona*, *metformina*, *ozempic*) to see official FDA warnings about hypo/hyperglycemia or steroid-induced insulin resistance.

### 🔬 Detailed Technical Breakdown
Implemented across [`BarcodeScannerSheet.kt`](../../android/app/src/main/java/com/libre/metabolic/ui/components/BarcodeScannerSheet.kt), [`OpenFoodFactsClient.kt`](../../android/app/src/main/java/com/libre/metabolic/data/remote/OpenFoodFactsClient.kt), and [`OpenFdaClient.kt`](../../android/app/src/main/java/com/libre/metabolic/data/remote/OpenFdaClient.kt):
- **Barcode Scanner (`ModalBottomSheet`):** Uses CameraX `ProcessCameraProvider`, `PreviewView.ImplementationMode.COMPATIBLE`, `ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST`, tap-to-focus via `FocusMeteringAction`, delayed safe ML Kit `scanner.close()`, torch state, and `AtomicBoolean` single-scan lock.
- **Food Search & `FoodQueryCorrector`:**
  - Combines a curated PT-BR typo dictionary (`commonOverrides`) + Unicode NFD accent stripping + dynamic programming **Levenshtein distance** (`dist <= 1` for $\le 4$ chars, `<= 2` otherwise) over 100+ common Brazilian foods.
  - Queries `br.openfoodfacts.org/cgi/search.pl` and falls back to `world.openfoodfacts.org`, computing `netCarbsPer100g = max(0.0, carbs100g - fiber100g)`.
- **OpenFDA Client:** Maps common Portuguese brand/generic drug names (`ptToEnActiveIngredient`) to English INN equivalents, queries `api.fda.gov/drug/label.json`, truncates summaries cleanly at word boundaries (`360 chars`), and highlights hypoglycemia/corticosteroid glycemic warnings.

---

## 6. Universal OpenAI `/v1` AI Copilot, 4h Periodic Insights, Photo Compression & TACO FTS4 RAG

### 🟢 Layman's Explanation
Snap a photo of your plate or chat naturally with the AI Copilot (*"Just ate rice, beans and grilled chicken, and took 4 units"*) using **OpenRouter**, **Google Gemini**, or any **custom `/v1` OpenAI-compatible server**. Behind the scenes, Leni compresses your photo to save mobile data, pulls real Brazilian nutritional facts from the built-in **TACO table**, lets the AI **log** meals/insulin/readings directly into your local diary, and—once your initial **48-hour observation period** is complete—writes a **brief 2–3 sentence clinical pattern insight every 4 hours** into Recent Events!

### 🔬 Detailed Technical Breakdown
Implemented in [`GeminiDirectService.kt`](../../android/app/src/main/java/com/libre/metabolic/data/remote/GeminiDirectService.kt) and [`TacoKnowledgeBase.kt`](../../android/app/src/main/java/com/libre/metabolic/data/local/TacoKnowledgeBase.kt):
- **Universal OpenAI `/v1/chat/completions` Protocol (`AiProviderPreset`):** Supports selectable presets for **OpenRouter** (`https://openrouter.ai/api/v1`), **Google Gemini OpenAI** (`https://generativelanguage.googleapis.com/v1beta/openai`), and **Custom Base URLs**, sending `Authorization: Bearer <key>` headers, standard OpenAI `tools` JSON schemas, and automatic native Gemini inline PDF extraction fallback for LibreView `.pdf` imports when configured with Google's endpoint.
- **4-Hour Periodic Brief AI Insights (`runPeriodicAiInsightIfDue`):** Strictly gated by `AnalyticsEngine.isEligibleForFourHourAiInsight` (`>= 48h` initial reading span AND `>= 4h` elapsed since `lastAiInsightRunMs`), writing concise AI takeaways into `context_events` with full replayable `alertPrompt`.
- **On-Device TACO FTS4 RAG:** During Gradle build (`syncTacoKnowledgeBase`), `docs/knowledge_base.txt` is bundled into `assets/`. On first use (mutex-guarded), `TacoKnowledgeBase` chunks lines into `~450-char` entries inside Room `taco_chunks_fts` and runs `OR`-joined prefix queries (`token*`).
- **6 Native Function-Calling Tools** (up to `MAX_TOOL_ROUNDS = 4` turns per prompt):
  1. `record_meal` (`carbs_grams`, `description`)
  2. `record_insulin` (`units`, `type`: `"Rápida"` / `"Basal"` / `"Pré-mistura"`)
  3. `calibrate_glucose` (`value_mg_dl`)
  4. `record_context_event` (`event_type`, `description`)
  5. `search_taco` (`query` → hits local FTS4 DB directly)
  6. `get_metabolic_summary` (injects live TIR, TITR, GRI, CV, GMI, IOB, user insulin brands/clinical notes, monthly pen supply, BMI & Health Connect metrics)

---

## 7. 6-Minute Sensor Sync, Background Loop, Alerts, Android Auto & Glance Widget

### 🟢 Layman's Explanation
Even when the app is closed, Leni works quietly in the background:
- When a CGM sensor (**LibreLinkUp** or **Nightscout**) is connected, Leni pulls new readings every **6 minutes** automatically (alongside a 15-minute WorkManager safety fallback), refreshes your **Home Screen Widget**, and checks safety thresholds and the 4-hour AI insight timer.
- If blood sugar drops below your **Hypo Alert** threshold or rises above your **Severe Hyper Alert** threshold, you get an immediate high-priority notification — and on **Android Auto**, you can hear the alert safely and reply by voice (*"Had 15g carbs"* / *"Taken 2U"*) while keeping your hands on the wheel!

### 🔬 Detailed Technical Breakdown
Implemented in [`MetabolicApp.kt`](../../android/app/src/main/java/com/libre/metabolic/MetabolicApp.kt), [`GlucoseSyncWorker.kt`](../../android/app/src/main/java/com/libre/metabolic/worker/GlucoseSyncWorker.kt), [`HomeViewModel.kt`](../../android/app/src/main/java/com/libre/metabolic/ui/screens/home/HomeViewModel.kt), [`AlertNotifier.kt`](../../android/app/src/main/java/com/libre/metabolic/worker/AlertNotifier.kt), [`car/`](../../android/app/src/main/java/com/libre/metabolic/car/MetabolicCarAppService.kt), and [`GlucoseGlanceWidget.kt`](../../android/app/src/main/java/com/libre/metabolic/widget/GlucoseGlanceWidget.kt):
- **6-Minute Sensor Sync + 15-Min Periodic Safety Net:** `HomeViewModel` runs a `delay(6 * 60_000L)` foreground ticker while `libreEnabled || nightscoutEnabled` is true, paired with `GlucoseSyncWorker.scheduleNextSixMinuteSync` (`OneTimeWorkRequest` with 6-minute initial delay re-armed per run) and `PeriodicWorkRequestBuilder<GlucoseSyncWorker>(15, TimeUnit.MINUTES)` fallback. Retains 365 days of local readings and updates `GlucoseGlanceWidget().updateAll(context)`.
- **AlertNotifier & Cooldowns:**
  - Enforces Android 13+ `POST_NOTIFICATIONS` check and a **45-minute per-alert-type cooldown** (`HYPO_NOTIFICATION_ID`, `HYPER_NOTIFICATION_ID`, `SIGNAL_LOSS_NOTIFICATION_ID`) stored in `SharedPreferences` — with `bypassCooldown = true` on manual capillary entries below/above thresholds for instant safety alerts.
  - Attaches `NotificationCompat.CarExtender` / `MessagingStyle` + `RemoteInput` voice reply routed to `CarVoiceReplyReceiver`.
- **Android Auto Car App (`PaneTemplate`):** Registered as `MetabolicCarAppService` (`androidx.car.app.CarAppService`), dynamically enabled/disabled at runtime via Android `PackageManager.setComponentEnabledSetting`.

---

## 8. Modular UI Customization & Zero-Bloat Disabling

### 🟢 Layman's Explanation
Not everyone uses Android Auto, AI chat, barcode scanning, or medicine labels. Inside **Settings → Personalizar (Customize)**, you can turn off entire modules cleanly — Leni hides their buttons/tabs with smooth animations and even disables background services like Android Auto so the app stays lightweight and distraction-free. You can also reorder or hide bottom-bar tabs (except Home and Settings, which stay pinned for safety).

### 🔬 Detailed Technical Breakdown
Controlled by `UiCustomizationConfig` in [`PreferencesManager.kt`](../../android/app/src/main/java/com/libre/metabolic/data/local/PreferencesManager.kt) and reactive `StateFlow` collectors across ViewModels:
- Individual feature flags: `carConfig.moduleEnabled`, `aiCopilotModuleEnabled`, `patternInsightsModuleEnabled`, `barcodeScannerModuleEnabled`, `foodSearchModuleEnabled`, `openFdaModuleEnabled`.
- Navigation customization: ordered bottom-tab keys + visibility toggles (`Home` & `Settings` locked visible) + Home block visibility/reordering (`Hero Card`, `Insights`, `Glucose Curve`, `Recent Events`).

---

## 9. Technical, Nutritional & Health References

1. **Brazilian Food Composition Database (TACO — Table of Food Composition):**
   NEPA / UNICAMP. *Tabela Brasileira de Composição de Alimentos (TACO), 4ª Edição revisada e ampliada.* [nepa.unicamp.br](https://www.nepa.unicamp.br/taco/)
2. **Open Food Facts Open Nutrition API & Nutri-Score Methodology:**
   Open Food Facts Non-Profit Database. [world.openfoodfacts.org](https://world.openfoodfacts.org/) | Santé publique France (Nutri-Score).
3. **U.S. Food and Drug Administration (openFDA Drug Labeling API):**
   FDA Open Data Portal. *Drug Product Labeling API (`/drug/label.json`).* [open.fda.gov/apis/drug/label/](https://open.fda.gov/apis/drug/label/)
4. **Google Android Health Connect Platform & Clinical Record Types:**
   Android Developers. *Health Connect Guides (`androidx.health.connect`).* [developer.android.com/health-and-fitness/health-connect](https://developer.android.com/health-and-fitness/health-connect)
5. **American Diabetes Association (ADA) — Glycemic Thresholds & Self-Monitoring Care:**
   ADA *Standards of Care in Diabetes.* [diabetesjournals.org/care](https://diabetesjournals.org/care)
