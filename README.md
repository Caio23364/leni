<div align="center">
  <img src="android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Leni Logo" width="110" />
  <h1>Leni — Metabolic Intelligence</h1>
  <p><strong><code>app.leni.health</code> • 100% Local &amp; On-Device</strong></p>

  <p>
    <a href="README.md"><img src="https://img.shields.io/badge/🇺🇸_English-Active-F5A623?style=for-the-badge" alt="English" /></a>
    <a href="README.pt-BR.md"><img src="https://img.shields.io/badge/🇧🇷_Português_(BR)-Read-2A2D36?style=for-the-badge" alt="Português (BR)" /></a>
    <a href="CHANGELOG.md"><img src="https://img.shields.io/badge/📜_Changelog-View-0EA5E9?style=for-the-badge" alt="Changelog" /></a>
  </p>

  <p>
    <img src="https://img.shields.io/badge/Kotlin-2.0%2B-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <img src="https://img.shields.io/badge/Android%20Auto-CarAppService-3DDC84?style=for-the-badge&logo=androidauto&logoColor=white" alt="Android Auto" />
    <img src="https://img.shields.io/badge/Health%20Connect-Native-0EA5E9?style=for-the-badge&logo=android&logoColor=white" alt="Health Connect" />
    <a href="https://github.com/Caio23364/libre/actions/workflows/build.yml"><img src="https://github.com/Caio23364/libre/actions/workflows/build.yml/badge.svg" alt="Android CI/CD" /></a>
    <a href="https://github.com/Caio23364/libre/releases"><img src="https://img.shields.io/github/v/release/Caio23364/libre?style=for-the-badge&color=10B981" alt="Latest Release" /></a>
  </p>

  <blockquote>
    <em>"Inspired by Helen Free, the scientist who brought diabetes management outside hospitals, Leni turns your continuous sensor and nutrition data into daily clarity."</em>
  </blockquote>
</div>

---

## ✨ Overview

**Leni** is a high-performance native Android application (**Kotlin + Jetpack Compose + Material 3**) designed to run **100% on-device**, without relying on intermediary servers. It combines continuous glucose monitoring (CGM), physiological context, Brazilian & global nutrition databases (TACO + Open Food Facts), and multimodal AI into a calm, human-centered, and fully configurable experience.

---

## 🏗️ On-Device Architecture

```mermaid
flowchart LR
    subgraph Sources["📡 Data Sources"]
        L["LibreLinkUp API"]
        N["Nightscout REST"]
        HC["Health Connect\n(Glucose, Sleep, Exercise, HRV, Weight)"]
        CAM["ML Kit Barcode + CameraX\n(Open Food Facts)"]
    end

    subgraph Core["🧠 Local Core (Room + FTS4)"]
        DB[("MetabolicDatabase\n(Room v3 + FTS4 TACO)")]
        AE["AnalyticsEngine\n(TIR, CV, GMI, IOB, Lag)"]
        PE["PatternEngine\n(Insights & Correlations)"]
        AI["Gemini Direct + TACO RAG"]
    end

    subgraph Output["📱 Experience & Safety"]
        UI["Jetpack Compose\n(Home, Metrics, Guide, Chat, Settings)"]
        AA["Android Auto\n(PaneTemplate + CarExtender Voice)"]
        PDF["Clinical AGP Report (PDF)"]
        WG["Glance Home Widget"]
    end

    L & N & HC --> DB
    CAM --> AI
    DB --> AE & PE & AI
    AE & PE & AI --> UI & AA & PDF & WG
```

---

## 🚀 Key Features

| Module | Capabilities |
| :--- | :--- |
| **📊 Dashboard & Chart** | Current glucose, trend arrow, Insulin on Board (`IOB`), Lag Time warning, smooth curve with downsampling, target bands, and meal/insulin markers (`3h`, `6h`, `12h`, `24h`). |
| **🚗 Android Auto** | Dedicated `PaneTemplate` dashboard (`Refresh Now` & `+15g Carbs`) + `CarExtender` critical alerts with hands-free voice reply. |
| **📷 Nutrition & TACO FTS4** | Offline barcode scanner (**ML Kit + CameraX**) connected to **Open Food Facts**, **TACO** nutrition table indexed in **Room FTS4**, and meal photo analysis via **Gemini Multimodal**. |
| **🧮 Guide, Calculator & Labels** | Meal bolus calculator (with automatic IOB deduction, high-dose alert & explicit calculate button), insulins/CGM guides, and **OpenFDA** lookup supporting Brazilian drug names (PT-BR → EN). |
| **📄 Clinical AGP Report** | One-tap local **PDF** export following the international *Ambulatory Glucose Profile* standard with visual TBR/TIR/TAR bar and clinical targets. |
| **⚙️ 100% Configurable & Portable** | 4-tab scrollable settings (**Sensors**, **Targets & Calc**, **Android Auto**, **AI & System**), JSON backup/import for device migration, 48h initial learning mode, and EN/PT-BR localization. |

---

## 📦 Download, Changelog & CI/CD

On every push to `main`, [`.github/workflows/build.yml`](.github/workflows/build.yml) runs unit tests (`testDebugUnitTest`), builds auto-versioned **Debug** and **Release** APKs (`GITHUB_RUN_NUMBER` + **R8/ProGuard**), generates categorized release notes from commits, and publishes them to **[Releases](https://github.com/Caio23364/libre/releases)**.
Track all versions in **[CHANGELOG.md](CHANGELOG.md)** ([PT-BR](CHANGELOG.pt-BR.md)).

---

## 📂 Android Project Structure (`/android`)

```text
android/app/src/main/java/com/libre/metabolic/
├── car/          # Android Auto (MetabolicCarAppService, CarVoiceReplyReceiver)
├── data/         # Room + FTS4, DataStore, HealthConnectManager, Libre, Nightscout, OpenFoodFacts, OpenFDA, Gemini, AGP PDF
├── di/           # Hilt Modules (NetworkAndDbModule, RepositoryModule)
├── domain/       # Models, AnalyticsEngine, PatternEngine, MetabolicRepository
├── ui/           # Theme (Leni Graphite & Amber), Navigation, Components, Screens (Home, Metrics, Tools, AiChat, Settings)
├── widget/       # Glance Home Screen Widget
└── worker/       # GlucoseSyncWorker (WorkManager + 30d pruning) & AlertNotifier
```

---

## 📄 License

Distributed under the **ISC** license. Educational and metabolic tracking support only — always follow your healthcare team's medical prescription.
