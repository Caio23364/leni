<div align="center">

<img src="android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Leni Logo" width="108" height="108" />

# Leni — Metabolic Intelligence

**Privacy-first, 100% on-device native Android companion for Continuous Glucose Monitoring (CGM), capillary self-monitoring, clinical metrics, and Gemini AI.**

<p>
  <a href="README.md"><img src="https://img.shields.io/badge/🇺🇸_English-Active-F5A623?style=for-the-badge" alt="English" /></a>
  <a href="README.pt-BR.md"><img src="https://img.shields.io/badge/🇧🇷_Português_(BR)-Ler-2A2D36?style=for-the-badge" alt="Português (BR)" /></a>
  <a href="docs/README.md"><img src="https://img.shields.io/badge/📚_Docs_Hub-Browse-2A2D36?style=for-the-badge" alt="Docs Hub" /></a>
  <a href="CHANGELOG.md"><img src="https://img.shields.io/badge/📋_Changelog-View-0EA5E9?style=for-the-badge" alt="Changelog" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/📜_License-Free_%26_Non--Commercial-10B981?style=for-the-badge" alt="License" /></a>
</p>

<p>
  <a href="https://github.com/Caio23364/libre/actions/workflows/build.yml"><img src="https://github.com/Caio23364/libre/actions/workflows/build.yml/badge.svg" alt="Android CI/CD" /></a>
  <a href="https://github.com/Caio23364/libre/releases"><img src="https://img.shields.io/github/v/release/Caio23364/libre?style=for-the-badge&color=10B981" alt="Latest Release" /></a>
  <img src="https://img.shields.io/badge/Kotlin-2.0%2B-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Android-SDK_26%E2%86%9235-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android SDK" />
</p>

*Named in honor of **Helen Free**, pioneer of dry-reagent urine & blood glucose self-monitoring.*

</div>

---

## 📱 Visual Tour

> Captured live on Android with synthetic demo data (`app.leni.health`):

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/home.png" alt="Home Dashboard & Glucose Curve" width="230" /><br/>
      <b>Home Dashboard & Curve</b><br/>
      <sub>Hero card, capillary &amp; CGM curve, IOB (4h decay), 48h learning mode, and prediction</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/metrics.png" alt="Clinical Metrics & AGP PDF" width="230" /><br/>
      <b>Clinical Metrics &amp; AGP PDF</b><br/>
      <sub>TBR/TIR/TAR bar, CV, estimated GMI, streaks, daily totals, and one-tap AGP PDF export</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/tools_food_search.png" alt="Food Search & Did You Mean" width="230" /><br/>
      <b>Food Search &amp; "Did You Mean"</b><br/>
      <sub>Natural product search with on-device spell correction, Nutri-Score, and net carbs</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/health_connect.png" alt="Health Connect & Sensors" width="230" /><br/>
      <b>Health Connect (8/8) &amp; Sensors</b><br/>
      <sub>Glucose, Sleep, Steps, HR, Exercise, HRV, Weight, Height + LibreLinkUp, Nightscout &amp; CSV/PDF</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/customize.png" alt="Modular Customization" width="230" /><br/>
      <b>Modular Customization</b><br/>
      <sub>Toggle Android Auto, AI Copilot, Insights, Barcode &amp; Search modules, or reorder bottom tabs</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/widget.png" alt="Jetpack Glance Widget" width="230" /><br/>
      <b>Jetpack Glance Widget</b><br/>
      <sub>Live home-screen glucose value, trend arrow, and timestamp without opening the app</sub>
    </td>
  </tr>
</table>

---

## 🧠 Architecture & Data Flow (100% On-Device)

Leni runs completely without a custom backend server: credentials and clinical data never leave the phone except when calling user-configured APIs (LibreLinkUp, Nightscout, Open Food Facts, OpenFDA, or Gemini with the user's own API key).

```mermaid
flowchart LR
    subgraph Sources["📡 Sensors & Data Inputs"]
        LLU["LibreLinkUp API<br/>(Direct Client)"]
        NS["Nightscout REST API<br/>(Dexcom / xDrip+ / Libre)"]
        HC["Google Health Connect<br/>(Glucose, Sleep, Steps, HR,<br/>Exercise, HRV, Weight, Height)"]
        CAP["Capillary Fingerstick,<br/>Meals & Insulin Logs"]
        CSV["LibreView Importer<br/>(.csv Offline + .pdf AGP)"]
        CAM["CameraX + ML Kit Barcode &<br/>Open Food Facts + OpenFDA"]
    end

    subgraph Storage["🗄️ Local Persistence (Device Only)"]
        ROOM["Room DB v5<br/>(365d Retention + Alert Prompt Replay)"]
        FTS["Room FTS4 RAG<br/>(TACO Nutritional Table)"]
        DS["DataStore Preferences +<br/>JSON Backup v2"]
    end

    subgraph Engines["⚙️ On-Device Intelligence"]
        AE["AnalyticsEngine<br/>(TIR/TBR/TAR, CV, GMI, IOB 4h,<br/>Lag Time, Prediction Cloud)"]
        PE["PatternEngine<br/>(48h Learning Mode, Peaks, Hypo,<br/>Sleep / HRV / Exercise Correlations)"]
        COR["FoodQueryCorrector<br/>(Accent + Levenshtein Spell Fix)"]
        AI["OpenAI /v1 AI Service<br/>(OpenRouter / Gemini / Custom +<br/>4h Insights after 48h + TACO RAG)"]
    end

    subgraph Surfaces["📲 User & Companion Surfaces"]
        UI["Jetpack Compose UI<br/>(Material 3 + Modular Customization)"]
        WID["Glance Home Widget"]
        AUTO["Android Auto<br/>(PaneTemplate + Voice Reply)"]
        NOTIF["AlertNotifier<br/>(Hypo & Severe Hyper + 45m Cooldown)"]
        PDF["Native AGP PDF Exporter<br/>(Metrics + BMI + Clinical Summary)"]
    end

    LLU & NS & HC & CAP & CSV --> ROOM
    CAM --> COR --> UI
    ROOM --> AE & PE
    FTS --> AI
    ROOM <--> AI
    DS --> UI & AE & PE & NOTIF
    AE & PE --> UI & WID & AUTO & NOTIF & PDF
```

---

## 📚 Deep-Dive Multilingual Documentation (Layman + Technical + Medical Sources)

Want to understand **every engine, equation, physiological correlation, and integration** inside Leni? Read our bilingual companion guides — each topic is separated into an **accessible everyday explanation**, a **detailed mathematical/engineering specification**, and **peer-reviewed clinical references** (ATTD, ADA, SBD, Bergenstal GMI, WHO, TACO):

| Guide | Topics Covered | Languages |
| --- | --- | --- |
| **🧠 Clinical Metrics, Engines & Analyses** | TIR / TBR / TAR, **TITR (70–140 mg/dL)**, **GRI (Zones A–E)**, CV%, GMI (`HbA1c`), Custom-DIA IOB, Bolus Calculator, Pen/Vial Consumption Estimator, CGM Lag Time, 60-min Prediction Cloud, `PatternEngine`, BMI & AGP PDF | [🇺🇸 English](docs/guides/ENGINES_AND_ANALYTICS.md) • [🇧🇷 Português (BR)](docs/guides/ENGINES_AND_ANALYTICS.pt-BR.md) |
| **⚙️ Architecture, Integrations & Modules** | Room DB v5 & 365d Retention, Direct LibreLinkUp/Nightscout, Google Health Connect (8/8 records), Offline LibreView CSV/PDF, CameraX Barcode + `"Did you mean"` Levenshtein Search, OpenFDA PT-BR→EN, Gemini 6 Tools + TACO FTS4 RAG, 15-min Worker, Alerts & Android Auto | [🇺🇸 English](docs/guides/ARCHITECTURE_AND_MODULES.md) • [🇧🇷 Português (BR)](docs/guides/ARCHITECTURE_AND_MODULES.pt-BR.md) |
| **📚 Docs Hub & Reference Tables** | Central docs index, Product Vision, TACO 4th Ed. UNICAMP PDFs & supplementary nutrition references | [🇺🇸 Docs Hub](docs/README.md) • [🇧🇷 Central Docs](docs/README.pt-BR.md) |

---

## 🧪 Automated Test Suite & CI/CD

Every commit pushed to `main` triggers [`.github/workflows/build.yml`](.github/workflows/build.yml) (Node.js 24 actions):
1. Runs unit tests (`./gradlew testDebugUnitTest`).
2. Compiles both `assembleDebug` and R8/ProGuard-minified `assembleRelease` APKs.
3. Generates categorized release notes (`release_notes.md`) and publishes the Release + APK artifacts on GitHub.

### Critical Business Logic Coverage

| Test Suite | Tested Domain | Key Assertions |
| --- | --- | --- |
| [`AnalyticsAndToolsTest.kt`](android/app/src/test/java/com/libre/metabolic/AnalyticsAndToolsTest.kt) | Clinical Metrics, Bolus Calculator, Pattern Engine, Spell Corrector, Profile | TIR / TBR / TAR / CV / GMI math, 4h linear IOB decay & bolus IOB deduction/clamping, Lag Time `> 2.0 mg/dL/min` warning, 48h learning mode, unexpected post-meal peaks & short-sleep/HRV/exercise correlations, `FoodQueryCorrector` ("iorgute" → "iogurte"), `MetabolicProfile` BMI, `AlertAndCalcConfig` & `UiCustomizationConfig` |
| [`LibreViewCsvParserTest.kt`](android/app/src/test/java/com/libre/metabolic/LibreViewCsvParserTest.kt) | Offline LibreView Import | PT-BR & EN CSV headers, `mmol/L` → `mg/dL` conversion (`× 18.0182`), CGM history, scan, capillary calibration, carbs, rapid/basal/correction insulin aggregation, notes, and invalid-file `IllegalArgumentException` handling |
| [`GlucoseTrendTest.kt`](android/app/src/test/java/com/libre/metabolic/GlucoseTrendTest.kt) | Sensor Trend Mapping | Mapping raw sensor integers (`1..5`), strings, and fallbacks to trend arrows and labels |

Run tests locally (requires JDK 17 + Android SDK):
```bash
cd android
./gradlew testDebugUnitTest
```

---

## ✨ Key Features

- **Real-Time CGM & Capillary Mode:** Connects directly to LibreLinkUp (`BR`/Global auto-routing) or Nightscout, and works seamlessly with manual fingerstick capillary logs (`isCalibration`) even when no CGM sensor is active.
- **Google Health Connect (`1.1.0-rc01`):** Bi-directional readiness across 8 health record types (Blood Glucose, Sleep, Steps, Heart Rate, Exercise, HRV, Weight, Height) with in-app rationale and per-permission diagnostic chips.
- **Clinical Analytics & Native AGP PDF:** Time in Range (`TBR` / `TIR` / `TAR`), Glycemic Variability (`CV%`), GMI (`HbA1c` estimate), 4-hour Active Insulin (`IOB`), Lag Time alerts, >70% streaks, BMI calculation, and local `PdfDocument` reports.
- **Pattern Engine & Alert Replay:** 48-hour initial metabolic learning mode followed by heuristic detection for unexpected spikes, post-meal hypoglycemia, missed/delayed boluses, and sleep/HRV/exercise correlations — with persistent **"View notice again"** prompt history in Recent Events.
- **Nutrition Calculator, Barcode Scanner & Bulas:**
  - CameraX + ML Kit barcode scanner (`ModalBottomSheet`) with tap-to-focus (`FocusMeteringAction`), animated focus reticle, torch, and zoom.
  - Natural food search via Open Food Facts (`BR` + `World` + local TACO table) with `FoodQueryCorrector` spell-correction chips.
  - Medication glycemic impact lookup via OpenFDA (with PT-BR → EN clinical dictionary).
- **Gemini AI Copilot (On-Device Direct + TACO FTS4 RAG):** Multimodal meal photo carb estimation and conversational assistant equipped with 6 function-calling tools (`record_meal`, `record_insulin`, `calibrate_glucose`, `record_context_event`, `search_taco`, `get_metabolic_summary`).
- **Companion Surfaces:** Jetpack Glance home-screen widget, Android Auto (`PaneTemplate` + `CarExtender` voice replies), configurable hypo/severe-hyper `AlertNotifier`, modular feature toggles & bottom-tab customization, and JSON settings backup v2.

---

## 📂 Project Structure

```text
├── .github/workflows/build.yml      # Automated CI/CD (testDebugUnitTest, Debug/Release APK, Releases)
├── LICENSE                          # Free & Non-Commercial Software License (EN)
├── LICENSE.pt-BR.md                 # Free & Non-Commercial Software License (PT-BR)
├── docs/
│   ├── README.md / README.pt-BR.md  # Organized Documentation Hub
│   ├── PRODUCT_VISION.md            # Product roadmap & architectural decisions
│   ├── knowledge_base.txt           # Active TACO dataset (synced into Android assets for FTS4)
│   ├── guides/                      # Deep-dive multilingual guides (Layman + Technical + Sources)
│   │   ├── ENGINES_AND_ANALYTICS.md / .pt-BR.md
│   │   └── ARCHITECTURE_AND_MODULES.md / .pt-BR.md
│   ├── datasets/                    # Reference nutrition source PDFs (TACO 4th Ed. & tables)
│   └── screenshots/                 # Live app screenshots captured on Android sandbox
└── android/                         # Native Kotlin + Jetpack Compose app (app.leni.health)
    └── app/src/
        ├── main/java/com/libre/metabolic/
        │   ├── car/                 # Android Auto CarAppService & CarVoiceReplyReceiver
        │   ├── data/                # Room v5 DB, Entities, DAOs, Preferences, Backup, LibreView CSV/PDF
        │   ├── engine/              # AnalyticsEngine & PatternEngine
        │   ├── network/             # LibreLinkUp, Nightscout, OpenFoodFacts, OpenFDA, Gemini Direct
        │   ├── notifications/       # AlertNotifier (hypo & severe hyper + CarExtender)
        │   ├── sync/                # HealthConnectManager & WorkManager GlucoseSyncWorker
        │   ├── ui/                  # Compose screens (Home, Metrics, Tools, AI Chat, Settings, Barcode)
        │   └── widget/              # Jetpack Glance home widget
        └── test/java/com/libre/metabolic/
            ├── AnalyticsAndToolsTest.kt
            ├── GlucoseTrendTest.kt
            └── LibreViewCsvParserTest.kt
```

*(The legacy Node.js/Express prototype remains in history/root purely for archival reference.)*

---

## 📜 Free & Non-Commercial License

**Leni is 100% free software** released under the **[Leni Free & Non-Commercial Software License (LFNCL v1.0)](LICENSE)** ([Versão PT-BR](LICENSE.pt-BR.md)):
- ✅ **Permitted:** Free personal, educational, academic, and non-commercial community use, study, and non-commercial derivatives (with attribution & Share-Alike).
- 🚫 **Strictly Prohibited:** Copying, bundling, reselling, monetizing, SaaS-hosting, or incorporating any portion of this code, UI, or documentation into **paid, proprietary, or commercial software** without prior written authorization from the author.

---

## ⚠️ Medical Disclaimer

Leni is an **educational and informational companion tool** designed to organize glycemic data, visualize patterns, and assist with nutritional tracking. It does **not** replace professional medical judgment, certified medical devices, or physician-prescribed insulin dosing. Always verify treatment decisions with a blood glucose meter and consult your healthcare team.
