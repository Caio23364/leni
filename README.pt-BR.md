<div align="center">
  <img src="android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Leni Logo" width="110" />
  <h1>Leni — Inteligência Metabólica</h1>
  <p><strong><code>app.leni.health</code> • 100% Local &amp; On-Device</strong></p>

  <p>
    <a href="README.md"><img src="https://img.shields.io/badge/🇺🇸_English-Read-2A2D36?style=for-the-badge" alt="English" /></a>
    <a href="README.pt-BR.md"><img src="https://img.shields.io/badge/🇧🇷_Português_(BR)-Ativo-F5A623?style=for-the-badge" alt="Português (BR)" /></a>
    <a href="CHANGELOG.pt-BR.md"><img src="https://img.shields.io/badge/📜_Changelog-Ver-0EA5E9?style=for-the-badge" alt="Changelog" /></a>
  </p>

  <p>
    <img src="https://img.shields.io/badge/Kotlin-2.0%2B-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
    <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
    <img src="https://img.shields.io/badge/Android%20Auto-CarAppService-3DDC84?style=for-the-badge&logo=androidauto&logoColor=white" alt="Android Auto" />
    <img src="https://img.shields.io/badge/Health%20Connect-Native-0EA5E9?style=for-the-badge&logo=android&logoColor=white" alt="Health Connect" />
    <a href="https://github.com/Caio23364/libre/actions/workflows/build.yml"><img src="https://github.com/Caio23364/libre/actions/workflows/build.yml/badge.svg" alt="Android CI/CD" /></a>
    <a href="https://github.com/Caio23364/libre/releases"><img src="https://img.shields.io/github/v/release/Caio23364/libre?style=for-the-badge&color=10B981" alt="Última Release" /></a>
  </p>

  <blockquote>
    <em>"Inspirado em Helen Free, a cientista que levou o controle do diabetes para fora dos hospitais, o Leni transforma seus dados de sensores contínuos e nutrição em clareza diária."</em>
  </blockquote>
</div>

---

## ✨ Visão Geral

O **Leni** é um aplicativo Android nativo de alta performance (**Kotlin + Jetpack Compose + Material 3**) projetado para operar **100% no dispositivo (*on-device*)**, sem depender de servidores intermediários. Ele combina leituras contínuas de glicose (CGM), dados fisiológicos, nutrição brasileira (Tabela TACO + Open Food Facts) e Inteligência Artificial multimodal em uma experiência serena, humana e configurável.

---

## 🏗️ Arquitetura On-Device

```mermaid
flowchart LR
    subgraph Fontes["📡 Fontes de Dados"]
        L["LibreLinkUp API"]
        N["Nightscout REST"]
        HC["Health Connect\n(Glicose, Sono, Treino, HRV, Peso)"]
        CAM["ML Kit Barcode + CameraX\n(Open Food Facts)"]
    end

    subgraph Core["🧠 Núcleo Local (Room + FTS4)"]
        DB[("MetabolicDatabase\n(Room v3 + FTS4 TACO)")]
        AE["AnalyticsEngine\n(TIR, CV, GMI, IOB, Lag)"]
        PE["PatternEngine\n(Insights & Correlações)"]
        AI["Gemini Direct + TACO RAG"]
    end

    subgraph Saida["📱 Experiência & Segurança"]
        UI["Jetpack Compose\n(Home, Métricas, Guia, Chat, Configs)"]
        AA["Android Auto\n(PaneTemplate + Voz CarExtender)"]
        PDF["Relatório Clínico AGP (PDF)"]
        WG["Glance Home Widget"]
    end

    L & N & HC --> DB
    CAM --> AI
    DB --> AE & PE & AI
    AE & PE & AI --> UI & AA & PDF & WG
```

---

## 🚀 Principais Funcionalidades

| Módulo | Recursos |
| :--- | :--- |
| **📊 Dashboard & Gráfico** | Valor atual, seta de tendência, Insulina Ativa (`IOB`), *Lag Time*, curva suave com *downsampling*, faixas-alvo e marcadores de refeição/insulina (`3h`, `6h`, `12h`, `24h`). |
| **🚗 Android Auto** | Tela dedicada `PaneTemplate` no painel do carro (`Atualizar Agora` e `+15g Carbo`) + alertas críticos `CarExtender` com resposta por voz no volante. |
| **📷 Nutrição & TACO FTS4** | Leitor de código de barras offline (**ML Kit + CameraX**) conectado à **Open Food Facts**, tabela **TACO** indexada em **Room FTS4** e análise de fotos de pratos via **Gemini Multimodal**. |
| **🧮 Guia, Calculadora & Bulas** | Calculadora de bolus para refeições (com desconto automático de IOB, alerta de dose alta e botão Calcular Dose), guias de insulinas/sensores e **OpenFDA** com suporte a nomes de medicamentos brasileiros (PT-BR → EN). |
| **📄 Relatório Clínico AGP** | Exportação local em **PDF** no padrão internacional *Ambulatory Glucose Profile* com barra visual TBR/TIR/TAR e metas clínicas. |
| **⚙️ 100% Configurável & Portável** | Abas roláveis (**Sensores**, **Metas & Calc**, **Android Auto**, **IA & Sistema**), backup/importação em JSON para migração de aparelho, modo aprendizado inicial de 48h e tradução PT-BR/EN. |

---

## 📦 Download, Changelog & CI/CD

A cada push na branch `main`, o workflow [`.github/workflows/build.yml`](.github/workflows/build.yml) executa os testes unitários (`testDebugUnitTest`), compila os APKs de **Debug** e **Release** com versionamento automático (`GITHUB_RUN_NUMBER` + **R8/ProGuard**), gera notas de versão categorizadas a partir dos commits e publica em **[Releases](https://github.com/Caio23364/libre/releases)**.
Acompanhe todas as versões em **[CHANGELOG.pt-BR.md](CHANGELOG.pt-BR.md)** ([EN](CHANGELOG.md)).

---

## 📂 Estrutura do Projeto Android (`/android`)

```text
android/app/src/main/java/com/libre/metabolic/
├── car/          # Android Auto (MetabolicCarAppService, CarVoiceReplyReceiver)
├── data/         # Room + FTS4, DataStore, HealthConnectManager, Libre, Nightscout, OpenFoodFacts, OpenFDA, Gemini, AGP PDF
├── di/           # Módulos Hilt (NetworkAndDbModule, RepositoryModule)
├── domain/       # Modelos, AnalyticsEngine, PatternEngine, MetabolicRepository
├── ui/           # Theme (Leni Graphite & Amber), Navigation, Components, Screens (Home, Metrics, Tools, AiChat, Settings)
├── widget/       # Glance Home Screen Widget
└── worker/       # GlucoseSyncWorker (WorkManager + 30d pruning) & AlertNotifier
```

---

## 📄 Licença

Distribuído sob a licença **ISC**. Uso exclusivamente educacional e de apoio ao monitoramento metabólico — siga sempre a orientação da sua equipe médica.
