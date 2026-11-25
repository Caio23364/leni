<div align="center">

<img src="android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Leni Logo" width="108" height="108" />

# Leni — Metabolic Intelligence

**Privacy-first, 100% on-device native Android companion for Continuous Glucose Monitoring (CGM), capillary self-monitoring, clinical analytics (TIR/TITR/GRI/GMI), insulin pharmacokinetics, and OpenAI-compatible AI.**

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

> Captured live on Android Pixel 7 (Android 14 · `app.leni.health` v5) using synthetic 7-day LibreView demo data (`118 mg/dL`):

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/home.png" alt="Home Dashboard & 24h Curve" width="220" /><br/>
      <b>Home Dashboard (24h · Light)</b><br/>
      <sub>Live glucose hero, quick logs, 24h CGM curve with basal/bolus tracks, meals, capillary ring, prediction cone &amp; timeline</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/home_dark.png" alt="Graphite & Amber Dark Mode (7d)" width="220" /><br/>
      <b>Dark Mode · Graphite &amp; Amber (7d)</b><br/>
      <sub>Native Material 3 dark palette displaying 7-day circadian overlay, multi-day insulin tracks &amp; meal markers</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/metrics.png" alt="Clinical Metrics, TITR, GRI & BMI" width="220" /><br/>
      <b>Clinical Metrics &amp; AGP PDF</b><br/>
      <sub>TBR/TIR/TAR bar, CV%, GMI, TITR (70–140), Klonoff GRI (Zone A), &gt;70% streak, BMI card &amp; one-tap AGP PDF</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/tools_food_search.png" alt="Food Search & Nutri-Score" width="220" /><br/>
      <b>Food &amp; Product Search</b><br/>
      <sub>Open Food Facts + TACO search with Nutri-Score badges, total vs. net carbs per 100g, and serving carbs</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/food_gi_portion.png" alt="Estimated Glycemic Index & Portion Picker" width="220" /><br/>
      <b>Glycemic Index &amp; Portions</b><br/>
      <sub>Estimated GI gauge (Low/Med/High), product photo, and interactive 0.5x–3x portion selector with Glycemic Load</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/barcode_scanner.png" alt="CameraX Barcode Scanner" width="220" /><br/>
      <b>CameraX Barcode Scanner</b><br/>
      <sub>EAN-13/UPC/QR bottom sheet with tap-to-focus reticle, flash toggle, pinch/slider zoom &amp; manual entry</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/insulins_consumption.png" alt="Insulin Catalog & Pen Longevity" width="220" /><br/>
      <b>Insulin Regimen &amp; Consumption</b><br/>
      <sub>18-formulation pharmacokinetic catalog, DIA fine-tuning, and per-pen longevity &amp; monthly usage estimates</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/assistant.png" alt="AI Copilot with TACO RAG & Multimodal" width="220" /><br/>
      <b>AI Metabolic Copilot</b><br/>
      <sub>OpenAI <code>/v1</code>-compatible assistant (OpenRouter, Gemini, Custom) with local TACO FTS4 RAG &amp; plate photo input</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/health_connect.png" alt="Health Connect & LibreView CSV/PDF Import" width="220" /><br/>
      <b>Health Connect (8/8) &amp; Imports</b><br/>
      <sub>Connected across all 8 Health Connect signals alongside Nightscout &amp; offline LibreView <code>.csv</code> / <code>.pdf</code> import</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/android_auto.png" alt="Android Auto & Safe Driving" width="220" /><br/>
      <b>Android Auto &amp; Safe Driving</b><br/>
      <sub>Car dashboard toggle, <code>CarExtender</code> voice replies, live IOB display, and configurable 15g quick-rescue carbs</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/customize.png" alt="Modular Customization" width="220" /><br/>
      <b>Modular Customization</b><br/>
      <sub>Enable or disable Android Auto, AI Copilot, Insights, Scanner, Search &amp; OpenFDA modules, or reorder bottom tabs</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/widget.png" alt="Jetpack Glance Home Widget" width="220" /><br/>
      <b>Jetpack Glance Widget</b><br/>
      <sub>Live Android home-screen widget showing glucose (118 mg/dL), trend arrow, and timestamp without opening the app</sub>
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

- **Real-Time CGM, Capillary & Offline Import:** Connects directly to LibreLinkUp (`BR`/Global auto-routing) or Nightscout, supports manual fingerstick calibrations (`isCalibration`), and imports offline LibreView `.csv` exports and AGP `.pdf` reports with conflict reconciliation.
- **Google Health Connect (`1.1.0-rc01`):** Bi-directional sync across 8 health record types (Blood Glucose, Sleep, Steps, Heart Rate, Exercise, HRV, Weight, Height) with in-app rationale and per-permission status chips.
- **Clinical Analytics & Native AGP PDF:** Time in Range (`TBR` / `TIR` / `TAR`), Tight Normoglycemia (**TITR** `70–140 mg/dL`), **Glycemia Risk Index (GRI)** Zones A–E, Glycemic Variability (`CV%`), GMI (`HbA1c`), >70% streaks, BMI calculation, Lag Time alerts, $\sqrt{t}$ uncertainty prediction cone, and local `PdfDocument` reports.
- **18-Formulation Insulin Catalog & Pen Longevity:** Configure basal, rapid/ultra-rapid, and premixed insulins with customizable DIA, visual decay curves on Home, IOB-aware bolus estimation, and pen/vial duration & monthly consumption forecasts.
- **Pattern Engine & Alert Replay:** 48-hour initial metabolic learning mode followed by heuristic detection for unexpected spikes, post-meal hypoglycemia, missed/delayed boluses, and sleep/HRV/exercise correlations — with **"View notice again"** prompt history in Recent Events.
- **Nutrition Calculator, Barcode Scanner & Drug Labels:**
  - CameraX + ML Kit barcode scanner (`ModalBottomSheet`) with tap-to-focus (`FocusMeteringAction`), animated amber focus reticle, torch, and zoom slider.
  - Natural food search via Open Food Facts (`BR` + `World` + local TACO table) with `FoodQueryCorrector` spell-correction chips, Nutri-Score, estimated Glycemic Index gauge, and interactive `0.5x–3x` portion & Glycemic Load selector.
  - Medication glycemic impact lookup via OpenFDA (with PT-BR → EN clinical dictionary).
- **OpenAI `/v1` AI Copilot (OpenRouter / Gemini / Custom + TACO FTS4 RAG):** Multimodal meal photo carb estimation, scheduled 4-hour proactive brief insights, and conversational assistant equipped with 6 function-calling tools (`record_meal`, `record_insulin`, `calibrate_glucose`, `record_context_event`, `search_taco`, `get_metabolic_summary`).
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
