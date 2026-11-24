# Regras do Agente e Documentação do Projeto (Leni)

**Regra Principal:** Mantenha este arquivo e o `CHANGELOG.md` / `CHANGELOG.pt-BR.md` sempre atualizados com o progresso do projeto. Antes de qualquer grande decisão arquitetural, leia obrigatoriamente `docs/PRODUCT_VISION.md`.

## Contexto Atual
Aplicativo nativo Android **Leni — Inteligência Metabólica (`app.leni.health`)**, projetado para operar **100% on-device**, sem necessidade de servidor externo em produção.
*(O protótipo legado em Node.js/Express + Prisma + `/static` permanece na raiz apenas como referência histórica.)*

## Stack Android (`/android`)
- **Linguagem & UI:** Kotlin 2.0+, Jetpack Compose, Material 3 (tema próprio Grafite `#21232A` + Âmbar `#F5A623` derivado de `MelaIco.jfif`), Navigation Compose com Deep Links (`metabolic://`).
- **Injeção de Dependência & Background:** Hilt (Dagger) + WorkManager (`GlucoseSyncWorker` com expurgo de 30 dias).
- **Persistência Local (`MetabolicDatabase` v4 - Room):**
  - `GlucoseEntity` (com `isCalibration` isolado das métricas TIR/GMI), `MealEntity`, `InsulinEntity`, `ContextEventEntity`, `MetabolicProfileEntity`.
  - `TacoChunkEntity` + `TacoChunkFtsEntity` (Room FTS4 sobre `docs/knowledge_base.txt`, copiado em build pela task Gradle `syncTacoKnowledgeBase`).
  - `PreferencesManager` (DataStore): credenciais/toggles de LibreLinkUp, Nightscout, Health Connect, Gemini API Key/modelo, metas, padrões da calculadora e configurações do Android Auto.
  - `SettingsBackupManager`: exportação/importação JSON para migração de aparelho.
- **Motores On-Device:**
  - `AnalyticsEngine.kt`: TIR, TBR/TAR, CV, GMI, IOB (4h), *Lag Time* e nuvem de predição.
  - `PatternEngine.kt`: Modo aprendizado nas primeiras 48h + detecção de picos, hipo pós-prandial, omissão/atraso de bolus e correlações com sono/exercício/HRV.
- **Integrações Nativas & APIs Gratuitas:**
  - `HealthConnectManager.kt` (`1.1.0-beta02`): `BloodGlucoseRecord`, `SleepSessionRecord`, `ExerciseSessionRecord`, `HeartRateVariabilityRmssdRecord`, `WeightRecord`.
  - `LibreDirectClient.kt` & `NightscoutDirectClient.kt`.
  - `BarcodeScannerSheet.kt` (ML Kit + CameraX) + `OpenFoodFactsClient.kt`.
  - `OpenFdaClient.kt` (com dicionário PT-BR → EN para medicamentos brasileiros).
  - `GeminiDirectService.kt` (Multimodal + TACO FTS4 RAG).
  - `AgpPdfExporter.kt` (`PdfDocument` nativo com barra visual TBR/TIR/TAR).
  - **Android Auto (`car/`):** `MetabolicCarAppService` (`PaneTemplate`) + `AlertNotifier` (`CarExtender` + resposta por voz via `CarVoiceReplyReceiver`).
  - **Widget:** `GlucoseGlanceWidget` (Glance API).

## CI/CD & Changelog (`.github/workflows/build.yml`)
- Executa `testDebugUnitTest`, `assembleDebug`, `assembleRelease` (R8/ProGuard + `GITHUB_RUN_NUMBER` automático no `versionCode`/`versionName`).
- Gera notas categorizadas (`release_notes.md`) a partir dos commits desde a última tag e publica a Release no GitHub com os APKs anexados.
