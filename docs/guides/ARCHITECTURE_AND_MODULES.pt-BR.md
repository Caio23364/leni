<div align="center">

# ⚙️ Arquitetura, Integrações e Módulos Companheiros

**Guia completo de cada fonte de dados, tabela do banco local, scanner, ferramenta de IA, sistema de alertas e superfícies companheiras do Leni (`app.leni.health`) — dividido em explicação leiga acessível e detalhamento técnico completo com referências oficiais e de saúde.**

<p>
  <a href="ARCHITECTURE_AND_MODULES.md"><img src="https://img.shields.io/badge/🇺🇸_English-Read-2A2D36?style=for-the-badge" alt="English" /></a>
  <a href="ARCHITECTURE_AND_MODULES.pt-BR.md"><img src="https://img.shields.io/badge/🇧🇷_Português_(BR)-Ativo-F5A623?style=for-the-badge" alt="Português (BR)" /></a>
  <a href="ENGINES_AND_ANALYTICS.pt-BR.md"><img src="https://img.shields.io/badge/🧠_Motores_%26_Análises-Ler-2A2D36?style=for-the-badge" alt="Motores e Análises" /></a>
  <a href="../README.pt-BR.md"><img src="https://img.shields.io/badge/📚_Central_Docs-Índice-2A2D36?style=for-the-badge" alt="Central Docs" /></a>
  <a href="../../README.pt-BR.md"><img src="https://img.shields.io/badge/📖_README-Voltar-0EA5E9?style=for-the-badge" alt="README" /></a>
</p>

</div>

---

## 📑 Índice

1. [Persistência 100% On-Device (`Room v5`, `DataStore`, `Backup v2`)](#1-persistência-100-on-device-room-v5-datastore-backup-v2)
2. [Pontes Diretas de CGM (`LibreDirectClient` e `NightscoutDirectClient`)](#2-pontes-diretas-de-cgm-libredirectclient-e-nightscoutdirectclient)
3. [Google Health Connect (`HealthConnectManager`)](#3-google-health-connect-healthconnectmanager)
4. [Importador Offline LibreView (`.csv` e `.pdf` AGP)](#4-importador-offline-libreview-csv-e-pdf-agp)
5. [Leitor de Código de Barras, Busca de Alimentos com Corretor e Bulas OpenFDA](#5-leitor-de-código-de-barras-busca-de-alimentos-com-corretor-e-bulas-openfda)
6. [Copiloto IA Gemini, Compressão de Fotos e RAG TACO FTS4](#6-copiloto-ia-gemini-compressão-de-fotos-e-rag-taco-fts4)
7. [Sincronização em Segundo Plano, Alertas, Android Auto e Widget Glance](#7-sincronização-em-segundo-plano-alertas-android-auto-e-widget-glance)
8. [Customização Modular da UI](#8-customização-modular-da-ui)
9. [Referências Técnicas, Nutricionais e de Saúde](#9-referências-técnicas-nutricionais-e-de-saúde)

---

## 1. Persistência 100% On-Device (`Room v5`, `DataStore`, `Backup v2`)

### 🟢 Explicação Leiga
Todas as suas leituras de glicose, refeições, doses de insulina, correlações de sono e histórico de avisos ficam **exclusivamente dentro do seu próprio celular** — não existe servidor próprio do Leni armazenando seus dados clínicos. Ao trocar de aparelho, você pode exportar suas preferências em um arquivo JSON (sem expor chaves secretas de API) e importar no celular novo.

### 🔬 Explicação Detalhada (Técnica)
Implementado em [`MetabolicDatabase.kt`](../../android/app/src/main/java/com/libre/metabolic/data/local/db/MetabolicDatabase.kt) (Room **v5**, `MIGRATION_4_5`) + [`PreferencesManager.kt`](../../android/app/src/main/java/com/libre/metabolic/data/local/PreferencesManager.kt) + [`SettingsBackupManager.kt`](../../android/app/src/main/java/com/libre/metabolic/data/local/SettingsBackupManager.kt):
- **Tabelas Room:**
  - `glucose_readings` (`GlucoseEntity`, PK `timestampEpochMs`, `value`, `trendArrow`, `isError`, `isCalibration` para separar ponta de dedo do CGM)
  - `meal_events` (`MealEntity`, índice em `timestampEpochMs`, `carbsGrams`, `description`, `source`)
  - `insulin_events` (`InsulinEntity`, índice em `timestampEpochMs`, `units`, `type`, `source`)
  - `context_events` (`ContextEventEntity`, notas do usuário, respostas a insights e coluna `alertPrompt` para o botão **"Ver aviso novamente"**)
  - `metabolic_profiles` (`MetabolicProfileEntity`, singleton `id = 1`: `targetMin`, `targetMax`, `age`, `weight`, `heightCm`)
  - `taco_chunks` + `taco_chunks_fts` (`@Fts4`, índice textual SQLite sobre `assets/knowledge_base.txt`)
- **Blindagem de Privacidade:** `android:allowBackup="false"`, `android:usesCleartextTraffic="false"` e remoção proposital da `geminiApiKey` nas exportações JSON v2 do `SettingsBackupManager`.

---

## 2. Pontes Diretas de CGM (`LibreDirectClient` e `NightscoutDirectClient`)

### 🟢 Explicação Leiga
Em vez de enviar sua senha do Libre ou do Nightscout para um servidor intermediário, o seu celular conversa **diretamente** via HTTPS com a nuvem da Abbott (LibreLinkUp) ou com o endereço do seu Nightscout. E se você preferir usar apenas pontas de dedo capilares, ao desligar ambos os sensores remotos o Painel Principal se adapta na hora ao Modo Capilar.

### 🔬 Explicação Detalhada (Técnica)
Implementado em [`LibreDirectClient.kt`](../../android/app/src/main/java/com/libre/metabolic/data/remote/LibreDirectClient.kt) e [`NightscoutDirectClient.kt`](../../android/app/src/main/java/com/libre/metabolic/data/remote/NightscoutDirectClient.kt):
- **LibreLinkUp Direto:**
  - Mapeia `BR`, `US`, `global` e regiões vazias para `https://api.libreview.io` (seguindo redirects regionais da API automaticamente); códigos explícitos (`la`, `eu`, `eu2`, `de`, `fr`, `jp`, `ap`, `au`, `ae`, `ca`) usam `https://api-<região>.libreview.io`.
  - Mantém sessão `LibreSession` em cache por **4 horas** (`DEFAULT_SESSION_TTL_MS`) sob `sessionLock`, envia `SHA-256(userId)` em `Account-Id` e faz parsing de timestamps ISO-8601 + `Locale.US` (`"M/d/yyyy h:mm:ss a"`) priorizando `FactoryTimestamp`.
- **Nightscout REST API:** Consulta direta em `/api/v1/entries.json` via HTTPS com suporte a header de autenticação (`SHA-1` do API secret) e isolamento de falhas por fonte no `MetabolicRepositoryImpl.syncLibre()`.

---

## 3. Google Health Connect (`HealthConnectManager`)

### 🟢 Explicação Leiga
O Health Connect funciona como o "cofre central de saúde" do Android para integrar relógios e aplicativos (Samsung Health, Google Fit, Fitbit, Pixel Watch, glicosímetros). Depois que você concede acesso em **Configs → Sensores**, o Leni passa a ler **8 sinais de saúde** — Glicose, Sono, Passos, Frequência Cardíaca, Exercício, HRV, Peso e Altura — alimentando correlações, cálculo automático de IMC e histórico unificado.

### 🔬 Explicação Detalhada (Técnica)
Implementado em [`HealthConnectManager.kt`](../../android/app/src/main/java/com/libre/metabolic/data/health/HealthConnectManager.kt) (`androidx.health.connect:connect-client:1.1.0-rc01`) e [`AndroidManifest.xml`](../../android/app/src/main/AndroidManifest.xml):
- **Manifesto & Compatibilidade entre versões Android:**
  - Declara as 8 permissões de leitura (`READ_BLOOD_GLUCOSE`, `READ_SLEEP`, `READ_STEPS`, `READ_HEART_RATE`, `READ_EXERCISE`, `READ_HEART_RATE_VARIABILITY`, `READ_WEIGHT`, `READ_HEIGHT`), `<queries>` exigidos pelo Android 11+, `PermissionsRationaleActivity` dedicada e aliases de Android 14+ (`ViewPermissionUsageActivity`, `PreUOnboardingActivity`, `UAndAboveOnboardingActivity`).
  - Usa `HealthConnectClient.getSdkStatus(context)` nativo do framework no Android 14+ (`API >= 34`) e verificação por pacote (`com.google.android.apps.healthdata`) no Android 13, tratando atualização pendente na Play Store e fallback de `MANAGE_HEALTH_PERMISSIONS`.
- **Leitura Paginada (`syncAllData`):** Executa em paralelo (`coroutineScope`) leituras paginadas de glicemia e agregações de sono, passos, FC média, minutos de exercício, HRV média (RMSSD), último peso (kg) e última altura (convertida para cm), exibindo chips individuais `✓ Glicose` .. `✓ Altura` (`8/8 permissões ativas`).

---

## 4. Importador Offline LibreView (`.csv` e `.pdf` AGP)

### 🟢 Explicação Leiga
Tem meses ou anos de histórico exportado do LibreView? Importe o arquivo **`.csv`** em **Configs → Sensores** e o Leni carrega curvas antigas, scans, pontas de dedo, carboidratos, insulinas e observações **100% offline** em segundos — ou envie um relatório **`.pdf` AGP** para extração inteligente via Gemini.

### 🔬 Explicação Detalhada (Técnica)
Implementado em [`LibreViewImporter.kt`](../../android/app/src/main/java/com/libre/metabolic/data/local/LibreViewImporter.kt):
- **Parser CSV em Streaming (`LibreViewCsvParser`):**
  - Reconhece cabeçalhos em **Português-BR e Inglês**, converte automaticamente leituras em `mmol/L` para `mg/dL` (`× 18.0182`) e aceita vírgula ou ponto decimal.
  - Faz deduplicação por timestamp, marca glicemia de tira (`Record Type 2` / coluna Strip) com `isCalibration = true`, soma `Meal Insulin + Correction Insulin + User Change Insulin` quando a coluna rápida principal vier vazia e rejeita arquivos fora do formato com `IllegalArgumentException`.
- **Retenção Local:** O `GlucoseSyncWorker` mantém **365 dias** de histórico no Room DB para preservar relatórios anuais importados.

---

## 5. Leitor de Código de Barras, Busca de Alimentos com Corretor e Bulas OpenFDA

### 🟢 Explicação Leiga
Contar carboidratos fica muito mais simples em três cenários:
- **Scanner pela Câmera:** Aponte a câmera para o código de barras da embalagem; você pode **tocar na tela para focar**, dar zoom ou ligar a lanterna. O app preenche carboidratos por 100g, carboidratos líquidos, porção e Nutri-Score (`A–E`).
- **Busca por Nome + "Você quis dizer":** Sem embalagem por perto? Digite o nome do alimento mesmo com erro de digitação (como `"iorgute"`). O corretor on-device sugere **`"iogurte"`** na hora e lista os produtos encontrados para preencher a calculadora.
- **Consulta de Bulas (OpenFDA):** Pesquise medicamentos brasileiros ou internacionais (ex.: *prednisona*, *metformina*, *ozempic*) para checar avisos oficiais sobre hipoglicemia, hiperglicemia ou resistência à insulina por corticoides.

### 🔬 Explicação Detalhada (Técnica)
Implementado em [`BarcodeScannerSheet.kt`](../../android/app/src/main/java/com/libre/metabolic/ui/components/BarcodeScannerSheet.kt), [`OpenFoodFactsClient.kt`](../../android/app/src/main/java/com/libre/metabolic/data/remote/OpenFoodFactsClient.kt) e [`OpenFdaClient.kt`](../../android/app/src/main/java/com/libre/metabolic/data/remote/OpenFdaClient.kt):
- **Scanner (`ModalBottomSheet`):** CameraX `ProcessCameraProvider` + `PreviewView.ImplementationMode.COMPATIBLE` + `ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST`, foco por toque via `FocusMeteringAction` com quadrado animado, laser âmbar, `AtomicBoolean` anti-leitura duplicada e fechamento seguro do ML Kit sem crashes nativos ou remoção pelo R8.
- **Corretor `FoodQueryCorrector`:**
  - Combina dicionário de erros comuns em PT-BR (`commonOverrides`), remoção de acentos Unicode NFD e **distância de Levenshtein** (`dist <= 1` para termos até 4 letras; `<= 2` para termos maiores) contra vocabulário alimentar de mais de 100 palavras.
  - Pesquisa em `br.openfoodfacts.org/cgi/search.pl` com fallback em `world.openfoodfacts.org`, calculando carboidratos líquidos (`max(0.0, carbs100g - fiber100g)`).
- **Cliente OpenFDA:** Traduz nomes comuns PT-BR (`ptToEnActiveIngredient`) para princípios ativos em inglês, consulta `api.fda.gov/drug/label.json`, trunca textos em limite de palavra (`360 chars`) e sinaliza riscos metabólicos relevantes.

---

## 6. Copiloto IA Universal OpenAI `/v1`, Insights 4h, Fotos e RAG TACO FTS4

### 🟢 Explicação Leiga
Tire foto do seu prato ou converse naturalmente (*"Comi arroz, feijão e frango grelhado e apliquei 4U de rápida"*) usando **OpenRouter**, **Google Gemini (/v1)** ou qualquer **servidor `/v1` compatível com OpenAI**. Por baixo dos panos, o Leni comprime a imagem para economizar dados, consulta a **Tabela TACO brasileira** salva dentro do próprio app, permite que a IA **registre** refeições/insulinas/pontas de dedo direto no seu diário local e — após completar o **período inicial de 48h** — gera um **insight breve a cada 4 horas** em *Últimos Eventos*!

### 🔬 Explicação Detalhada (Técnica)
Implementado em [`GeminiDirectService.kt`](../../android/app/src/main/java/com/libre/metabolic/data/remote/GeminiDirectService.kt) e [`TacoKnowledgeBase.kt`](../../android/app/src/main/java/com/libre/metabolic/data/local/TacoKnowledgeBase.kt):
- **Protocolo Universal OpenAI `/v1/chat/completions` (`AiProviderPreset`):** Presets selecionáveis para **OpenRouter** (`https://openrouter.ai/api/v1`), **Google Gemini OpenAI** (`https://generativelanguage.googleapis.com/v1beta/openai`) e **Custom Base URL**, enviando `Authorization: Bearer <chave>`, schemas de `tools` no formato OpenAI e fallback nativo de PDF para relatórios LibreView quando apontado ao Gemini.
- **Insights Periódicos de 4h (`runPeriodicAiInsightIfDue`):** Validado por `AnalyticsEngine.isEligibleForFourHourAiInsight` (`>= 48h` de histórico inicial E `>= 4h` desde `lastAiInsightRunMs`), salvando o resumo breve em `context_events` com `alertPrompt` completo para revisão.
- **RAG Local TACO FTS4:** No build do Gradle (`syncTacoKnowledgeBase`), `docs/knowledge_base.txt` é empacotado em `assets/`. No primeiro uso (protegido por `Mutex`), é fatiado em blocos de `~450` caracteres no SQLite `taco_chunks_fts` para buscas instantâneas por prefixo (`token*`).
- **6 Ferramentas Nativas (*Function Calling*, até `MAX_TOOL_ROUNDS = 4`):**
  1. `record_meal` (`carbs_grams`, `description`)
  2. `record_insulin` (`units`, `type`: `"Rápida"` / `"Basal"` / `"Pré-mistura"`)
  3. `calibrate_glucose` (`value_mg_dl`)
  4. `record_context_event` (`event_type`, `description`)
  5. `search_taco` (`query` → consulta direta no FTS4 local)
  6. `get_metabolic_summary` (injeta TIR, TITR, GRI, CV, GMI, IOB, marcas/notas clínicas das insulinas do usuário, consumo mensal, IMC e Health Connect)

---

## 7. Sincronização de 6 Minutos, Segundo Plano, Alertas, Android Auto e Widget Glance

### 🟢 Explicação Leiga
Mesmo com o aplicativo fechado, o Leni segue cuidando da rotina:
- Quando você tem um sensor CGM (**LibreLinkUp** ou **Nightscout**) conectado, o Leni puxa leituras automaticamente a cada **6 minutos** (além da rede de segurança de 15 min em segundo plano), atualiza o **Widget da tela inicial** e verifica o intervalo de **4 horas** dos insights da IA.
- Se a glicemia cair abaixo do **Alerta Hipo** ou passar do **Alerta Hiper Severa**, você recebe notificação imediata — e conectado ao **Android Auto**, o alerta pode ser ouvido e respondido **por voz** (*"Comi 15g de carbo"* / *"Apliquei 2U"*) sem tirar as mãos do volante.

### 🔬 Explicação Detalhada (Técnica)
Implementado em [`MetabolicApp.kt`](../../android/app/src/main/java/com/libre/metabolic/MetabolicApp.kt), [`GlucoseSyncWorker.kt`](../../android/app/src/main/java/com/libre/metabolic/worker/GlucoseSyncWorker.kt), [`HomeViewModel.kt`](../../android/app/src/main/java/com/libre/metabolic/ui/screens/home/HomeViewModel.kt), [`AlertNotifier.kt`](../../android/app/src/main/java/com/libre/metabolic/worker/AlertNotifier.kt), [`MetabolicCarAppService.kt`](../../android/app/src/main/java/com/libre/metabolic/car/MetabolicCarAppService.kt) e [`GlucoseGlanceWidget.kt`](../../android/app/src/main/java/com/libre/metabolic/widget/GlucoseGlanceWidget.kt):
- **Sync de 6 Minutos + Backup Periódico de 15 Min:** O `HomeViewModel` mantém um ticker de `6 * 60_000L` em primeiro plano enquanto `libreEnabled || nightscoutEnabled` está ativo, em conjunto com a cadeia de 6 minutos no `GlucoseSyncWorker` (`OneTimeWorkRequest` rearmado a cada execução) e `PeriodicWorkRequestBuilder<GlucoseSyncWorker>(15, TimeUnit.MINUTES)`. Retenção de 365 dias e refresh em `GlucoseGlanceWidget().updateAll(context)`.
- **AlertNotifier & Cooldowns:**
  - Respeita `POST_NOTIFICATIONS` (Android 13+) e aplica **cooldown de 45 minutos por categoria** (`HYPO_NOTIFICATION_ID`, `HYPER_NOTIFICATION_ID`, `SIGNAL_LOSS_NOTIFICATION_ID`), com `bypassCooldown = true` em leituras capilares manuais críticas para aviso imediato.
  - Emite notificações compatíveis com `CarExtender` / `MessagingStyle` + `RemoteInput` despachadas para `CarVoiceReplyReceiver`.
- **Serviço Android Auto (`PaneTemplate`):** `MetabolicCarAppService` pode ser habilitado/desabilitado no sistema operacional via `PackageManager.setComponentEnabledSetting`.

---

## 8. Customização Modular da UI

### 🟢 Explicação Leiga
Nem todo mundo dirige com Android Auto, usa IA generativa ou consulta bulas todos os dias. Em **Configs → Personalizar**, você liga e desliga módulos inteiros com animações suaves — removendo poluição visual e mantendo apenas o que faz parte da sua rotina. Também é possível ocultar ou reordenar as abas da barra inferior (mantendo `Home` e `Configs` fixos por segurança).

### 🔬 Explicação Detalhada (Técnica)
Gerenciado via `UiCustomizationConfig` em [`PreferencesManager.kt`](../../android/app/src/main/java/com/libre/metabolic/data/local/PreferencesManager.kt):
- Toggles independentes: `carConfig.moduleEnabled`, `aiCopilotModuleEnabled`, `patternInsightsModuleEnabled`, `barcodeScannerModuleEnabled`, `foodSearchModuleEnabled`, `openFdaModuleEnabled`.
- Reordenação e visibilidade dos menus da barra inferior e dos cards da `HomeScreen` com recolhimento animado via `AnimatedVisibility` e `animateContentSize`.

---

## 9. Referências Técnicas, Nutricionais e de Saúde

1. **Tabela Brasileira de Composição de Alimentos (TACO — Base RAG Local):**
   NEPA / UNICAMP. *Tabela Brasileira de Composição de Alimentos (TACO), 4ª Edição revisada e ampliada.* [nepa.unicamp.br](https://www.nepa.unicamp.br/taco/)
2. **Open Food Facts & Nutri-Score:**
   Open Food Facts Non-Profit Database. [br.openfoodfacts.org](https://br.openfoodfacts.org/) | Santé publique France (Nutri-Score).
3. **U.S. Food and Drug Administration (openFDA Drug Labeling API):**
   FDA Open Data Portal. *Drug Product Labeling API (`/drug/label.json`).* [open.fda.gov/apis/drug/label/](https://open.fda.gov/apis/drug/label/)
4. **Google Android Health Connect (`androidx.health.connect`):**
   Android Developers. *Health Connect Documentation.* [developer.android.com/health-and-fitness/health-connect](https://developer.android.com/health-and-fitness/health-connect)
5. **American Diabetes Association (ADA) & Sociedade Brasileira de Diabetes (SBD):**
   ADA *Standards of Care in Diabetes* ([diabetesjournals.org/care](https://diabetesjournals.org/care)) | SBD *Diretrizes* ([diretriz.diabetes.org.br](https://diretriz.diabetes.org.br))
