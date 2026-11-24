# Changelog

<p>
  <a href="CHANGELOG.md"><img src="https://img.shields.io/badge/🇺🇸_English-Active-F5A623?style=for-the-badge" alt="English" /></a>
  <a href="CHANGELOG.pt-BR.md"><img src="https://img.shields.io/badge/🇧🇷_Português_(BR)-Read-2A2D36?style=for-the-badge" alt="Português (BR)" /></a>
  <a href="README.md"><img src="https://img.shields.io/badge/📖_README-Back-0EA5E9?style=for-the-badge" alt="README" /></a>
</p>

All notable changes to **Leni — Metabolic Intelligence (`app.leni.health`)** are documented in this file.
Every push to `main` automatically generates categorized release notes and publishes the APK on [GitHub Releases](https://github.com/Caio23364/libre/releases).

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), using [Conventional Commits](https://www.conventionalcommits.org/).

---

## [Unreleased] / Automated CI Releases

### ✨ Added & 🐛 Fixed (Latest)
- **Free & Non-Commercial License & Organized Documentation Structure:** Added [`LICENSE`](LICENSE) / [`LICENSE.pt-BR.md`](LICENSE.pt-BR.md) explicitly declaring the software 100% free and prohibiting paid/commercial reuse; reorganized `docs/` into structured [`docs/guides/`](docs/guides/), [`docs/datasets/`](docs/datasets/), [`docs/screenshots/`](docs/screenshots/), and a central [`docs/README.md`](docs/README.md) / [`docs/README.pt-BR.md`](docs/README.pt-BR.md) hub.
- **Science-Backed Clinical Metrics (`GRI` & `TITR`):** Added **Glycemia Risk Index (`GRI` 0–100 + Risk Zones A–E)** per Klonoff et al. (*J Diabetes Sci Technol* 2023, `PMC10012056`) and **Time in Tight Range (`TITR` 70–140 mg/dL)** (`PMC11885067`, `PMC11664192`, `PMC11489309`) across `AnalyticsEngine`, `MetricsScreen`, `AgpPdfExporter`, Gemini AI context, unit tests, and bilingual documentation with peer-reviewed Europe PMC references.
- **User Insulin Therapy, Chart Kinetics, AI Context & Monthly Pen Consumption:** Added customizable Rapid/Basal insulin presets (`NovoRapid`, `Fiasp`, `Humalog`, `Apidra`, `Regular`, `Lantus`, `Tresiba`, `Toujeo`, `Levemir`, `NPH`) in Tools → Insulins (`InsulinRegimenConfig`), wired custom DIA into `AnalyticsEngine.calculateActiveInsulin`, rendered rapid & basal insulin duration ribbons on `GlucoseChart`, injected insulin kinetics & pen supply into Gemini AI (`MetabolicRepositoryImpl`), and added `AnalyticsEngine.calculateInsulinConsumption` with pen/vial lifespan, monthly container estimates, and active pen remaining units tracker.
- **Product Portions & Ephemeral Photo Preview:** Added servings multiplier (`0.5x`, `1x`, `1.5x`, `2x`, `3x` / `-` `+` stepper / Per Serving vs. Per 100g chips) and momentary in-memory product thumbnail loading (`selectedProductImage` from Open Food Facts `image_front_small_url`) inside Tools → Calculator.
- **Fixed KaTeX Math Rendering in Docs:** Converted inline consecutive `$$...$$` expressions in `docs/ENGINES_AND_ANALYTICS.md` and `.pt-BR.md` into GitHub-compliant ` ```math ` blocks.
- **Multilingual Technical & Clinical Documentation (`docs/`):** Added comprehensive bilingual deep-dive guides attached to `README.md` / `README.pt-BR.md` — [`ENGINES_AND_ANALYTICS.md`](docs/ENGINES_AND_ANALYTICS.md) / [`.pt-BR.md`](docs/ENGINES_AND_ANALYTICS.pt-BR.md) and [`ARCHITECTURE_AND_MODULES.md`](docs/ARCHITECTURE_AND_MODULES.md) / [`.pt-BR.md`](docs/ARCHITECTURE_AND_MODULES.pt-BR.md) — explaining every engine, formula, correlation, and integration in two dedicated tracks (**Layman's Explanation** + **Detailed Technical/Math Breakdown**) backed by ATTD, ADA, SBD, Bergenstal GMI, WHO, and NEPA/UNICAMP TACO references.
- **Visual Documentation & Enriched READMEs (`README.md` / `README.pt-BR.md`):** Added a live Android screenshot gallery (Home dashboard & curve, Clinical Metrics & AGP PDF, Food Search + "Did You Mean", Health Connect 8/8, Modular Customization, and Jetpack Glance Widget), updated the Mermaid on-device architecture diagram to reflect Room v5 and all modules, and documented the automated CI/CD unit test suite.
- **Expanded Unit Test Coverage:** Added test cases in `AnalyticsAndToolsTest` (bolus IOB deduction/clamping, Lag Time high rate-of-change detection, and `PatternEngine` short-sleep/HRV/exercise correlation) and `LibreViewCsvParserTest` (meal/correction/user-change insulin aggregation and unrecognized CSV rejection).
- **Product Search by Name & "Did You Mean":** Added natural text food/product search in Tools → Calculator (`OpenFoodFactsClient.searchProductsByName` with BR + World fallback and local TACO snippet), powered by `FoodQueryCorrector` (accent restoration + Levenshtein spell-correction) surfacing clickable **"Did you mean"** chips.
- **Capillary-Only Mode & Charting:** Fingerstick capillary entries (`isCalibration = true`) now work seamlessly without a CGM sensor — powering Hero Card status, 1-point or multi-point curves on `GlucoseChart` (with `7d` time filter & distinct hollow-ring markers), clinical metrics fallback, and Recent Events history/deletion.
- **Dedicated Hypoglycemia Alert & Immediate Notifications:** Added configurable `hypoAlertThreshold` alongside `hyperAlertThreshold` in Settings → Targets & Profile, immediate `AlertNotifier` triggers on capillary logging/manual sync, and live in-app hypo/hyper banners on Home.
- **Health Connect Architecture Fix:** Added dedicated `PermissionsRationaleActivity` + `ViewPermissionUsageActivity` + Android 13/14+ Onboarding aliases in `AndroidManifest.xml`, framework `getSdkStatus` handling on Android 14+, paginated `BloodGlucoseRecord` reads, per-permission status chips in Settings, and rich sync feedback.
- **Flexible Modular Design:** Added `foodSearchModuleEnabled` toggle, Hero Card adaptation to capillary mode when all remote sensors are disabled, smooth `AnimatedVisibility` collapse across Home/Tools/Settings, and graceful empty states when blocks are hidden.
- **GitHub Actions Node.js 24 Upgrade:** Upgraded `.github/workflows/build.yml` to `actions/checkout@v5`, `gradle/actions/setup-gradle@v5`, `actions/upload-artifact@v6`, and `softprops/action-gh-release@v3` to eliminate Node.js 20 deprecation warnings.
- **Redesigned Barcode Scanner & Crash Fixes:** Rebuilt `BarcodeScannerSheet` as a `ModalBottomSheet` using explicit `ProcessCameraProvider` + `ImageAnalysis` (`STRATEGY_KEEP_ONLY_LATEST`), fixing native ML Kit / CameraX close crashes and R8/ProGuard stripping; added tap-to-focus (`FocusMeteringAction` + animated focus square), amber framing reticle with scanning laser, flashlight toggle, zoom slider, Nutri-Score/serving/calorie chips, and `world` + `br` Open Food Facts fallback.
- **Alert & Notice Replay in Recent Events:** Persisted original insight/alert prompts (`alertPrompt` in Room v5 `MIGRATION_4_5`) and critical `AlertNotifier` notifications into the timeline, adding a **"View notice again"** action chip and detail dialog on `TimelineEventCard`.
- **Height & BMI in Metabolic Profile:** Added `heightCm` (with auto meters → cm normalization and Health Connect `HeightRecord` sync) and live BMI calculation/classification across Settings, Clinical Metrics (`MetricsScreen`), AI Copilot context, AGP PDF reports, and JSON backups.
- **Health Connect Integration Fix (`1.1.0-rc01`):** Removed undeclared Play policy blocker `READ_HEALTH_DATA_IN_BACKGROUND`, fixed Android 14+ `.ViewPermissionUsageActivity` alias, added `health_permissions` metadata + `<queries>` intents, added privacy rationale dialog in `MainActivity`, and handled `SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED` / Android 14 `MANAGE_HEALTH_PERMISSIONS` with live permission count badges.
- **Settings UX Polish & Smooth Animations:** Added password visibility toggle ("eye" icon) to LibreLinkUp, Nightscout, and Gemini API fields, plus smooth `AnimatedVisibility` + `animateContentSize` collapse when sensor/alert/module switches are turned off.
- **Customization & Module Manager Tab:** Added a new **Customize** tab in Settings allowing users to toggle modules on/off (Android Auto via `PackageManager` component state, AI Copilot, Pattern Insights, Barcode Scanner, OpenFDA Labels), reorder or hide bottom navigation tabs, and reorder or hide Home screen sections.

### 🐛 Fixed & ⚡ Performance
- **Barcode Scanner & Localization Polish:** Switched `BarcodeScannerSheet` CameraX `PreviewView` to `COMPATIBLE` mode with rounded clipping and delayed ML Kit `scanner.close()` cleanup to prevent SurfaceView bleed and native close crashes; localized `PatternEngine` insights/options and `OpenFdaClient` warnings with clean word-boundary `...` truncation.
- **PatternEngine & Sync Reliability:** Expanded insights query window to 72h (unlocking 48h learning mode), optimized unexpected peak detection to $O(N)$ sliding window, fixed `GlucoseSyncWorker` to sync all enabled sources (LibreLinkUp, Nightscout, Health Connect), expanded local retention to 365 days, isolated per-source failures, and resolved midnight `startOfDayMs` and snapshot race conditions.
- **Custom Glycemic Targets & Prediction:** Applied user-defined `targetMin`/`targetMax` across `AnalyticsEngine` and `MetricsScreen`, validated target bounds, and added clamped rate-of-change trend decay to the prediction cloud.
- **Network & Security Hardening:** Added in-memory LibreLinkUp session caching and `Locale.US`/`FactoryTimestamp` parsing, compressed Gemini meal photos (1024px JPEG 75%) and moved API key to `x-goog-api-key` header, restricted `HttpLoggingInterceptor` and Android Auto `ALLOW_ALL_HOSTS_VALIDATOR` to `DEBUG`, disabled `allowBackup`/`usesCleartextTraffic`, excluded `geminiApiKey` from JSON backup exports, and pruned unused Retrofit/Coil dependencies.
- **UI & Main-Thread Performance:** Eliminated per-frame allocations in `GlucoseChart` `Canvas`, filtered chart markers to the active time range, moved AGP PDF generation, photo copy, and backup import to `Dispatchers.IO`, added 45-min alert cooldowns (removing `runBlocking`), fixed CameraX `unbind()` leak and `AtomicBoolean` safety in `BarcodeScannerSheet`, and added lightweight `getActiveInsulin()` queries for Tools & Android Auto.
- **UI/UX Polish, Leni Light Theme & Localization:** Replaced Material 3 default purple container/indicator tokens with Leni Amber & Graphite palette across light/dark themes, fixed Nightscout switch-header text overlap and squeezed calculator labels in `SettingsScreen`, mapped `BR` / unknown LibreLinkUp regions to `api.libreview.io` auto-redirect, and completed PT-BR/EN `strings.xml` coverage across Home, Metrics, Tools, AI Chat, and Components.

### ✨ Added
- **LibreView CSV & PDF Import (`LibreViewImporter`):** Added Settings → Sensors file import for LibreView exports: 100% offline streaming `.csv` parser (PT-BR/EN headers, `mg/dL` & `mmol/L`, CGM history, scans, strip calibrations, carbs, rapid/basal insulin, and notes with idempotent deduplication) plus Gemini multimodal `.pdf` extraction (targets, AGP metrics summary, and daily log events).
- **AI Copilot Function Calling & Markdown:** Equipped Gemini Chat with 6 native function-calling tools (`record_meal`, `record_insulin`, `calibrate_glucose`, `record_context_event`, `search_taco`, `get_metabolic_summary`), action confirmation chips, and styled Markdown rendering (`**bold**`, `*italic*`, `` `code` ``, headings, bullets, dividers) in `AiChatScreen`.
- **Leni Brand Identity (`app.leni.health`):** Official rebranding inspired by **Helen Free**, custom adaptive launcher icon (`#21232A` graphite + `#F5A623` amber gold), enforced Leni dark/light Material 3 theme (`dynamicColor = false`), and "About Leni" section.
- **Settings Backup & Migration:** Export and import all app preferences, sensor configs, calculator defaults, and targets as JSON (`SettingsBackupManager`).
- **48h Initial Learning Mode:** `PatternEngine` observes glucose, sleep, and meals during the first 24–72h before surfacing heuristic alerts.
- **Brazilian Medications Support:** PT-BR → English active-ingredient mapping in `OpenFdaClient` (e.g., *metformina, prednisona, glibenclamida, empagliflozina, semaglutida, dipirona, losartana, glargina*).
- **Enriched Clinical AGP PDF:** Added visual stacked TBR/TIR/TAR bar and clinical targets to `AgpPdfExporter`.
- **Android Auto Integration:** Dedicated `MetabolicCarAppService` (`PaneTemplate` with Refresh & Quick Carb action) and `CarExtender` voice-reply alerts (`CarVoiceReplyReceiver`).
- **Offline Barcode & Nutrition:** ML Kit + CameraX barcode scanner (`BarcodeScannerSheet`) integrated with Open Food Facts API and Room FTS4 TACO table.
- **Expanded Health Connect:** Reads `BloodGlucoseRecord`, `SleepSessionRecord`, `ExerciseSessionRecord`, `HeartRateVariabilityRmssdRecord`, and `WeightRecord` (`1.1.0-beta02` with Settings fallback).
- **Nightscout REST API:** Added `NightscoutDirectClient` for Dexcom, xDrip+, Juggluco, and Libre compatibility.
- **Meal Insulin Calculator & Guides:** Added `ToolsScreen` / `ToolsViewModel` with automatic IOB deduction, high-dose warning (`≥ 15U`), explicit "Calculate Dose" button, and Insulins/Sensors/Labels tabs.
- **100% On-Device Architecture:** Migrated analytics, pattern detection, Room v4 persistence (with 30-day pruning and isolated `isCalibration` readings), and direct Gemini multimodal + TACO FTS4 RAG onto Android.

### 🐛 Fixed
- Fixed circular adaptive icon reference using `@drawable/ic_launcher_foreground`.
- Fixed scrollable tab rows (`SecondaryScrollableTabRow`), interactive chart tap tooltip + color-coded legend + TalkBack `contentDescription`, pull-to-refresh, delete confirmation dialog, and chat auto-scroll.
- Upgraded CI workflow to `actions/setup-java@v5`, auto-versioning APKs with `GITHUB_RUN_NUMBER`, and automated categorized GitHub Release notes.

---

## [1.0.0] — Initial Native Android & Legacy Backend Baseline

### ✨ Added
- Initial native Android application built with Kotlin 2.0+, Jetpack Compose, Material 3, Hilt, Room, DataStore, WorkManager, and Glance Widget.
- Legacy Node.js/Express + Prisma + SQLite prototype with LibreLinkUp sync and web UI in `/static`.
