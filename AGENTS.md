# Regras do Agente e Documentação do Projeto (Leni)

**Regra Principal:** Mantenha este arquivo e o `CHANGELOG.md` / `CHANGELOG.pt-BR.md` sempre atualizados com o progresso do projeto. Antes de qualquer grande decisão arquitetural, leia obrigatoriamente `docs/PRODUCT_VISION.md`.

## Contexto Atual
Aplicativo nativo Android **Leni — Inteligência Metabólica (`app.leni.health`)**, projetado para operar **100% on-device**, sem necessidade de servidor externo em produção.
*(O protótipo legado em Node.js/Express + Prisma + `/static` permanece na raiz apenas como referência histórica.)*

## Stack Android (`/android`)
- **Linguagem & UI:** Kotlin 2.0+, Jetpack Compose, Material 3 (tema próprio Grafite `#21232A` + Âmbar `#F5A623` derivado de `MelaIco.jfif`), Navigation Compose com Deep Links (`metabolic://`).
- **Injeção de Dependência & Background:** Hilt (Dagger) + WorkManager (`GlucoseSyncWorker` com expurgo de 30 dias).
- **Persistência Local (`MetabolicDatabase` v5 - Room com `MIGRATION_4_5`):**
  - `GlucoseEntity` (com `isCalibration` isolado das métricas TIR/GMI), `MealEntity`, `InsulinEntity`, `ContextEventEntity` (com `alertPrompt` para rever avisos emitidos), `MetabolicProfileEntity` (idade, peso, `heightCm` e cálculo de IMC).
  - `TacoChunkEntity` + `TacoChunkFtsEntity` (Room FTS4 sobre `docs/knowledge_base.txt`, copiado em build pela task Gradle `syncTacoKnowledgeBase`).
  - `PreferencesManager` (DataStore): credenciais/toggles de LibreLinkUp, Nightscout, Health Connect, Gemini API Key/modelo, metas, padrões da calculadora, configurações do Android Auto e `UiCustomizationConfig` (visibilidade/ordem de menus da barra inferior, blocos da Home e ativação de módulos).
  - `SettingsBackupManager`: exportação/importação JSON (v2) para migração de aparelho.
- **Motores On-Device:**
  - `AnalyticsEngine.kt`: TIR, TBR/TAR, CV, GMI, IOB (4h), *Lag Time* e nuvem de predição.
  - `PatternEngine.kt`: Modo aprendizado nas primeiras 48h + detecção de picos, hipo pós-prandial, omissão/atraso de bolus e correlações com sono/exercício/HRV.
- **Integrações Nativas & APIs Gratuitas:**
  - `HealthConnectManager.kt` (`1.1.0-rc01`): `BloodGlucoseRecord` (paginado), `SleepSessionRecord`, `StepsRecord`, `HeartRateRecord`, `ExerciseSessionRecord`, `HeartRateVariabilityRmssdRecord`, `WeightRecord` e `HeightRecord` (com rationale e aliases Android 13/14+ diretamente na `MainActivity`).
  - `LibreDirectClient.kt` & `NightscoutDirectClient.kt`.
  - `BarcodeScannerSheet.kt` (`ModalBottomSheet` com `ProcessCameraProvider`, foco por toque, retículo quadrado animado, lanterna e zoom) + `OpenFoodFactsClient.kt` (busca por código de barras e nome com corretor ortográfico `FoodQueryCorrector` "Você quis dizer", fallback `world` + `br`, Nutri-Score e porções).
  - `OpenFdaClient.kt` (com dicionário PT-BR → EN para medicamentos brasileiros).
  - `GeminiDirectService.kt` (Multimodal + TACO FTS4 RAG).
  - `AgpPdfExporter.kt` (`PdfDocument` nativo com barra visual TBR/TIR/TAR, altura e IMC).
  - **Android Auto (`car/`):** `MetabolicCarAppService` (`PaneTemplate`, com controle de ativação via `PackageManager`) + `AlertNotifier` (`CarExtender` + resposta por voz via `CarVoiceReplyReceiver` + histórico em Últimos Eventos).
  - **Widget:** `GlucoseGlanceWidget` (Glance API).

## CI/CD & Changelog (`.github/workflows/build.yml`)
- Actions atualizadas para Node.js 24 (`actions/checkout@v5`, `actions/setup-java@v5`, `gradle/actions/setup-gradle@v5`, `actions/upload-artifact@v6`, `softprops/action-gh-release@v3`).
- Executa `testDebugUnitTest`, `assembleDebug`, `assembleRelease` (R8/ProGuard + `GITHUB_RUN_NUMBER` automático no `versionCode`/`versionName`).
- Gera notas categorizadas (`release_notes.md`) a partir dos commits desde a última tag e publica a Release no GitHub com os APKs anexados.
