# Regras do Agente e Documentação do Projeto (Leni)

**Regra Principal:** Mantenha este arquivo e o `CHANGELOG.md` / `CHANGELOG.pt-BR.md` sempre atualizados com o progresso do projeto. Antes de qualquer grande decisão arquitetural, leia obrigatoriamente `docs/PRODUCT_VISION.md`.

## Contexto Atual
Aplicativo nativo Android **Leni — Inteligência Metabólica (`app.leni.health`)**, projetado para operar **100% on-device**, sem necessidade de servidor externo em produção.
*(O protótipo legado em Node.js/Express + Prisma + `/static` permanece na raiz apenas como referência histórica.)*

## Stack Android (`/android`)
- **Linguagem & UI:** Kotlin 2.0+, Jetpack Compose, Material 3 (tema próprio Grafite `#21232A` + Âmbar `#F5A623` derivado de `MelaIco.jfif`), Navigation Compose com Deep Links (`metabolic://`).
- **Injeção de Dependência & Background:** Hilt (Dagger) + WorkManager (`GlucoseSyncWorker` com watchdog periódico permanente de **15 minutos** + cadeia adaptativa de **6 minutos** quando há credenciais CGM válidas, deduplicação de 90s, expurgo diário de 365 dias e fast-exit de 4h para insights da IA; `SyncBootReceiver` para `BOOT_COMPLETED`/`MY_PACKAGE_REPLACED`; `DatabaseMaintenanceWorker` semanal a cada **7 dias** para otimização do SQLite e backup completo com rotação automática).
- **Persistência Local (`MetabolicDatabase` v8 - Room com `exportSchema = true`, `MIGRATION_2_3`..`MIGRATION_7_8` sem fallback destrutivo):**
  - `GlucoseEntity` (chave primária composta `(timestampEpochMs, isCalibration)` para isolar leituras capilares de leituras CGM no mesmo instante), `MealEntity`, `InsulinEntity`, `ContextEventEntity` (com `alertPrompt` para rever avisos emitidos e histórico de insights 4h da IA), `MetabolicProfileEntity` (idade, peso, `heightCm` e cálculo de IMC).
  - `InsightEntity` (`InsightDao` para persistência dos insights da IA e governança de feedback do usuário: **Aceitar/Ok**, **Negar**, **Vetar** permanente com gerenciamento em Personalizar e **Cancelar** com Desfazer).
  - `ChatSessionEntity` + `ChatMessageEntity` (`ChatDao` com suporte a múltiplas sessões de chat e persistência automática das transcrições do Modo Live + migração automática de sessões JSON legadas).
  - `TacoChunkEntity` + `TacoChunkFtsEntity` (Room FTS4 indexado em transação atômica sobre `docs/knowledge_base.txt`, copiado em build pela task Gradle `syncTacoKnowledgeBase`).
  - `PreferencesManager` (DataStore com `CryptoBox` AES-256-GCM via Android Keystore para `GEMINI_API_KEY`, `LIBRE_PASSWORD_KEY` e `NIGHTSCOUT_SECRET_KEY`): credenciais/toggles de LibreLinkUp, Nightscout, Health Connect, provedor IA compatível com **OpenAI `/v1/chat/completions`** (presets **OpenRouter**, **Google Gemini `/v1`** e **Custom Base URL** + `lastAiInsightRunMs`), memória de aprendizado contínuo estruturada (`LearnedMemoryEntry`), catálogo de 20 formulações de insulina (`InsulinCatalog` / `InsulinRegimenConfig` com Basais, Rápidas/Ultrarrápidas e Pré-misturadas/Bifásicas), metas, padrões da calculadora, Android Auto, retenção de backups e `UiCustomizationConfig`.
  - `SettingsBackupManager` & `DataBackupAndOptimizationManager`: exportação/importação JSON (v2) e backups completos comprimidos (`.json.gz` v3 com todos os dados coletados + configurações + memórias + insights) com otimização periódica do banco (`PRAGMA wal_checkpoint(TRUNCATE)`, FTS4 `optimize`, `ANALYZE`, `VACUUM`) e exclusão automática de backups antigos.
- **Motores On-Device:**
  - `AnalyticsEngine.kt`: TIR, TITR (70–140), TBR/TAR, GRI (Klonoff 2023 + Zonas A–E), CV (≤36%), GMI (Bergenstal 2018), IOB configurável (com `bolusDiaMinutes` e `rapidFraction` para pré-misturas), consumo de canetas/frascos, *Lag Time* (filtro de ruído sub-minuto) e nuvem de predição com difusão $\sqrt{t}$.
  - `PatternEngine.kt`: Modo aprendizado nas primeiras 48h + detecção de picos, hipo pós-prandial, omissão/atraso de bolus (incluindo pré-misturas) e correlações com sono (24h)/exercício/HRV.
- **Integrações Nativas & APIs Gratuitas:**
  - `HealthConnectManager.kt` (`1.1.0-rc01`): `BloodGlucoseRecord` (paginado), `SleepSessionRecord`, `StepsRecord`, `HeartRateRecord`, `ExerciseSessionRecord`, `HeartRateVariabilityRmssdRecord`, `WeightRecord` e `HeightRecord` (com rationale e aliases Android 13/14+ diretamente na `MainActivity`).
  - `LibreDirectClient.kt` & `NightscoutDirectClient.kt`.
  - `BarcodeScannerSheet.kt` (`ModalBottomSheet` com `ProcessCameraProvider`, foco por toque, retículo quadrado animado, lanterna e zoom) + `OpenFoodFactsClient.kt` (busca por código de barras e nome com corretor ortográfico `FoodQueryCorrector` "Você quis dizer", fallback `world` + `br`, Nutri-Score e porções).
  - `OpenFdaClient.kt` (com dicionário PT-BR → EN para medicamentos brasileiros).
  - `GeminiDirectService.kt` (Cliente universal **OpenAI `/v1/chat/completions`** com presets OpenRouter / Gemini `/v1` / Custom + Multimodal + Tools incluindo `create_insight` + RAG TACO FTS4 + PDF LibreView + extração/injeção de memória contínua e respeito a tópicos vetados) & `GeminiAudioService.kt` (Gemini Live WebSocket + TTS + roteamento de áudio/ciclo de vida seguro + memória contínua).
  - `VoiceInputBar.kt` (entrada de voz estilo WhatsApp com `SpeechRecognizer` nativo integrado ao `AiChatScreen` e `OnboardingScreen`).
  - `AgpPdfExporter.kt` (`PdfDocument` nativo com barra visual TBR/TIR/TAR, altura e IMC).
  - **Android Auto (`car/`):** `MetabolicCarAppService` (`PaneTemplate`, com controle de ativação via `PackageManager`) + `AlertNotifier` (`CarExtender` + resposta por voz via `CarVoiceReplyReceiver` + histórico em Últimos Eventos).
  - **Widget:** `GlucoseGlanceWidget` (Glance API com atualização automática após cada leitura/calibração via `updateAllIfPresent`, indicador de leitura antiga, botão de atualizar e rearmamento automático no receiver).
  - **Atualizações OTA:** `GithubUpdateChecker` (`Caio23364/leni`) com parser de release notes Markdown → seções limpas exibidas via `UpdateBannerCard` (Home) e `UpdateChangelogDialog` (Home e Configurações).

## CI/CD & Changelog (`.github/workflows/build.yml`)
- Actions atualizadas para Node.js 24 (`actions/checkout@v5`, `actions/setup-java@v5`, `gradle/actions/setup-gradle@v5`, `actions/upload-artifact@v6`, `softprops/action-gh-release@v3`).
- Executa `testDebugUnitTest`, `assembleDebug`, `assembleRelease` (R8/ProGuard + `GITHUB_RUN_NUMBER` automático no `versionCode`/`versionName`).
- Gera notas categorizadas (`release_notes.md`) a partir dos commits desde a última tag e publica a Release no GitHub com os APKs anexados.
