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

### 🐛 Fixed & ⚡ Performance
- **PatternEngine & Sync Reliability:** Expanded insights query window to 72h (unlocking 48h learning mode), optimized unexpected peak detection to $O(N)$ sliding window, fixed `GlucoseSyncWorker` to sync all enabled sources (LibreLinkUp, Nightscout, Health Connect), isolated per-source failures, and resolved midnight `startOfDayMs` and snapshot race conditions.
- **Custom Glycemic Targets & Prediction:** Applied user-defined `targetMin`/`targetMax` across `AnalyticsEngine` and `MetricsScreen`, validated target bounds, and added clamped rate-of-change trend decay to the prediction cloud.
- **Network & Security Hardening:** Added in-memory LibreLinkUp session caching and `Locale.US`/`FactoryTimestamp` parsing, compressed Gemini meal photos (1024px JPEG 75%) and moved API key to `x-goog-api-key` header, restricted `HttpLoggingInterceptor` and Android Auto `ALLOW_ALL_HOSTS_VALIDATOR` to `DEBUG`, disabled `allowBackup`/`usesCleartextTraffic`, excluded `geminiApiKey` from JSON backup exports, and pruned unused Retrofit/Coil dependencies.
- **UI & Main-Thread Performance:** Eliminated per-frame allocations in `GlucoseChart` `Canvas`, filtered chart markers to the active time range, moved AGP PDF generation, photo copy, and backup import to `Dispatchers.IO`, added 45-min alert cooldowns (removing `runBlocking`), fixed CameraX `unbind()` leak and `AtomicBoolean` safety in `BarcodeScannerSheet`, and added lightweight `getActiveInsulin()` queries for Tools & Android Auto.
- **UI/UX Polish, Leni Light Theme & Localization:** Replaced Material 3 default purple container/indicator tokens with Leni Amber & Graphite palette across light/dark themes, fixed Nightscout switch-header text overlap and squeezed calculator labels in `SettingsScreen`, mapped `BR` / unknown LibreLinkUp regions to `api.libreview.io` auto-redirect, and completed PT-BR/EN `strings.xml` coverage across Home, Metrics, Tools, AI Chat, and Components.

### ✨ Added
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
