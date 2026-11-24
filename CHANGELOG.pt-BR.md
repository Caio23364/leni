# Changelog (Histórico de Versões)

<p>
  <a href="CHANGELOG.md"><img src="https://img.shields.io/badge/🇺🇸_English-Read-2A2D36?style=for-the-badge" alt="English" /></a>
  <a href="CHANGELOG.pt-BR.md"><img src="https://img.shields.io/badge/🇧🇷_Português_(BR)-Ativo-F5A623?style=for-the-badge" alt="Português (BR)" /></a>
  <a href="README.pt-BR.md"><img src="https://img.shields.io/badge/📖_README-Voltar-0EA5E9?style=for-the-badge" alt="README" /></a>
</p>

Todas as alterações relevantes do **Leni — Inteligência Metabólica (`app.leni.health`)** estão documentadas neste arquivo.
A cada push na branch `main`, o CI gera notas de versão categorizadas automaticamente e publica o APK em [GitHub Releases](https://github.com/Caio23364/libre/releases).

Formato baseado em [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) com [Conventional Commits](https://www.conventionalcommits.org/).

---

## [Não Lançado] / Releases Automáticas de CI

### ✨ Adicionado & 🐛 Corrigido (Mais Recente)
- **Licença Gratuita & Não Comercial e Organização de `docs/`:** Adicionada a licença [`LICENSE`](LICENSE) / [`LICENSE.pt-BR.md`](LICENSE.pt-BR.md) garantindo que o software é 100% gratuito e proibindo cópia ou uso em softwares pagos/comerciais; pasta `docs/` reorganizada em [`docs/guides/`](docs/guides/), [`docs/datasets/`](docs/datasets/), [`docs/screenshots/`](docs/screenshots/) e índice central em [`docs/README.pt-BR.md`](docs/README.pt-BR.md) / [`docs/README.md`](docs/README.md).
- **Novas Métricas Clínicas Baseadas em Evidência (`GRI` e `TITR`):** Adicionados **Glycemia Risk Index (`GRI` 0–100 + Zonas A–E)** conforme Klonoff et al. (*J Diabetes Sci Technol* 2023, `PMC10012056`) e **Tempo no Alvo Estrito (`TITR` 70–140 mg/dL)** (`PMC11885067`, `PMC11664192`, `PMC11489309`) no `AnalyticsEngine`, `MetricsScreen`, PDF AGP, contexto da IA Gemini, testes unitários e documentação bilíngue com referências Europe PMC.
- **Insulinas do Usuário, Duração no Gráfico, IA & Consumo Mensal de Canetas/Ampolas:** Adicionados presets e configuração personalizada de insulina Rápida e Basal (`NovoRapid`, `Fiasp`, `Humalog`, `Apidra`, `Regular`, `Lantus`, `Tresiba`, `Toujeo`, `Levemir`, `NPH`) em Guia → Insulinas (`InsulinRegimenConfig`), integração da duração (DIA) no `AnalyticsEngine.calculateActiveInsulin`, faixas visuais de ação no `GlucoseChart`, envio do perfil e consumo ao Copiloto IA e calculadora de duração por caneta/ampola + consumo mensal (`calculateInsulinConsumption`) com rastreador da caneta atual.
- **Multiplicador de Porções & Foto Momentânea do Produto:** Adicionado seletor de porções (`0.5x`, `1x`, `1.5x`, `2x`, `3x`, botões `-`/`+`, base `Porção` vs. `100g`) e carregamento momentâneo em memória da imagem do produto (`image_front_small_url` da Open Food Facts) na Calculadora de Insulina.
- **Correção de Fórmulas KaTeX na Documentação:** Conversão dos blocos `$$...$$` em `docs/ENGINES_AND_ANALYTICS.md` e `.pt-BR.md` para blocos ` ```math ` compatíveis com o parser do GitHub.
- **Documentação Técnica & Clínica Multilíngue (`docs/`):** Adicionados guias bilíngues completos anexados ao `README.md` / `README.pt-BR.md` — [`ENGINES_AND_ANALYTICS.pt-BR.md`](docs/ENGINES_AND_ANALYTICS.pt-BR.md) / [`.md`](docs/ENGINES_AND_ANALYTICS.md) e [`ARCHITECTURE_AND_MODULES.pt-BR.md`](docs/ARCHITECTURE_AND_MODULES.pt-BR.md) / [`.md`](docs/ARCHITECTURE_AND_MODULES.md) — explicando cada motor, fórmula, correlação e módulo em dois tópicos separados (**Explicação Leiga** + **Detalhamento Técnico/Matemático**) com referências médicas oficiais (ATTD, ADA, SBD, Bergenstal GMI, OMS/WHO e TACO/UNICAMP).
- **Documentação Visual & READMEs Enriquecidos (`README.md` / `README.pt-BR.md`):** Adicionada galeria real de screenshots capturadas no Android (Painel Inicial & Curva, Métricas Clínicas & PDF AGP, Busca de Alimentos + "Você quis dizer", Health Connect 8/8, Personalização Modular e Widget Jetpack Glance), diagrama Mermaid atualizado para o fluxo Room v5 e seção detalhada dos testes automatizados no CI/CD.
- **Ampliação da Suíte de Testes Unitários:** Novos cenários em `AnalyticsAndToolsTest` (desconto/clamp de IOB no bolus, alerta de Lag Time em variação rápida e correlações de sono curto/HRV/exercício no `PatternEngine`) e `LibreViewCsvParserTest` (agregação de insulina rápida/correção/alteração do usuário e rejeição de CSV inválido).
- **Busca de Produtos por Nome & "Você quis dizer":** Adicionada pesquisa por nome natural na Calculadora (`OpenFoodFactsClient.searchProductsByName` com fallback BR + World e referência TACO local) com corretor ortográfico on-device (`FoodQueryCorrector` com restauração de acentos e Levenshtein) exibindo chips clicáveis de **"Você quis dizer:"**.
- **Glicemia Capilar Completa Sem Sensor (Gráfico & Métricas):** Registros capilares (`isCalibration = true`) agora alimentam normalmente o Painel Principal, desenham o gráfico na Home (com suporte a 1 ponto isolado, marcadores circulares próprios e filtro `7d`), calculam métricas clínicas quando não há CGM conectado e aparecem em *Últimos Eventos*.
- **Alerta Dedicado de Hipoglicemia & Notificações Imediatas:** Adicionado campo configurável `Alerta Hipo` ao lado de `Alerta Hiper Severa` em Metas & Perfil, disparo imediato do `AlertNotifier` ao registrar ponta de dedo ou sincronizar, e banners visuais de hipo/hiper na Home.
- **Correção Completa do Google Health Connect:** Criada `PermissionsRationaleActivity` dedicada + `ViewPermissionUsageActivity` + aliases de Onboarding Android 13/14+ no `AndroidManifest.xml`, verificação nativa via framework no Android 14+, paginação de `BloodGlucoseRecord`, chips individuais de status por permissão e diagnóstico detalhado ao sincronizar.
- **Design Flexível ao Desligar Módulos:** Adicionado toggle do módulo de Busca de Alimentos por Nome, adaptação automática do Painel Principal para modo Capilar quando todos os sensores remotos estão desligados, animações suaves ao ocultar blocos e estado minimalista amigável.
- **GitHub Actions atualizado para Node.js 24:** Workflow `.github/workflows/build.yml` atualizado para `actions/checkout@v5`, `gradle/actions/setup-gradle@v5`, `actions/upload-artifact@v6` e `softprops/action-gh-release@v3`, eliminando todos os avisos de depreciação do Node.js 20.
- **Novo Leitor de Código de Barras & Correção de Crash:** `BarcodeScannerSheet` reconstruído como `ModalBottomSheet` com `ProcessCameraProvider` + `ImageAnalysis` (`STRATEGY_KEEP_ONLY_LATEST`), corrigindo crashes nativos do ML Kit/CameraX ao fechar e regras R8/ProGuard em release; adicionados controle de foco por toque (`FocusMeteringAction` + quadrado de foco animado), retículo âmbar com linha laser, lanterna, controle de zoom, chips de porção/Nutri-Score/calorias e fallback global + BR na Open Food Facts.
- **Rever Avisos nos Últimos Eventos:** Persistência do aviso/insight original (`alertPrompt` via `MIGRATION_4_5` no Room v5) e de alertas críticos do `AlertNotifier` na linha do tempo, com botão e chip **"Ver aviso novamente"** em cada card de `Últimos Eventos`.
- **Altura e IMC no Perfil Metabólico:** Inclusão de `heightCm` (com conversão automática de metros para cm e sincronização via `HeightRecord` do Health Connect) e cálculo automático de IMC com classificação em Configurações, Métricas Clínicas, contexto do Copiloto IA, relatório PDF AGP e backup JSON.
- **Correção Completa do Android Health Connect (`1.1.0-rc01`):** Remoção da permissão bloqueadora `READ_HEALTH_DATA_IN_BACKGROUND`, correção do alias `.ViewPermissionUsageActivity` para Android 14+, adição de `health_permissions` + `<queries>`, diálogo de privacidade no `MainActivity`, suporte a `MANAGE_HEALTH_PERMISSIONS` e diagnóstico de atualização na Play Store com contador de permissões ativas.
- **Ícone de Senha & Animações Suaves:** Adicionado botão de "olhinho" para visualizar/ocultar senhas e chaves (LibreLinkUp, Nightscout e Gemini) e minimização suave (`AnimatedVisibility` + `animateContentSize`) quando integrações ou alertas estão desativados.
- **Menu Personalizar & Gerenciador de Módulos:** Nova aba **Personalizar** em Configurações permitindo desligar módulos (Android Auto com desativação real via `PackageManager`, Copiloto IA, Motor de Insights, Scanner de Código de Barras e Bulas OpenFDA), além de esconder e reordenar abas da barra inferior e blocos da tela inicial.

### 🐛 Corrigido & ⚡ Performance
- **Scanner de Código de Barras & Localização:** Alterado `PreviewView` do `BarcodeScannerSheet` para modo `COMPATIBLE` com recorte arredondado e encerramento atrasado do ML Kit `scanner.close()` para evitar vazamento de `SurfaceView` e crashes ao fechar; traduzidos insights/opções do `PatternEngine` e avisos do `OpenFdaClient` com truncamento limpo por palavra (`...`).
- **PatternEngine & Confiabilidade do Sync:** Janela de insights expandida para 72h (destravando o modo aprendizado de 48h), otimização $O(N)$ na detecção de picos, correção do `GlucoseSyncWorker` para sincronizar todas as fontes habilitadas (LibreLinkUp, Nightscout e Health Connect), retenção local ampliada para 365 dias, isolamento de falhas por fonte e correção do bug da meia-noite e race condition do snapshot.
- **Metas Customizadas & Predição:** Aplicação de `targetMin`/`targetMax` configurados pelo usuário no `AnalyticsEngine` e `MetricsScreen`, validação dos limites e nuvem de predição com tendência suavizada.
- **Rede & Segurança:** Cache de sessão e correção de `Locale.US`/`FactoryTimestamp` no `LibreDirectClient`, compressão de fotos (1024px JPEG 75%) e API key via header `x-goog-api-key` no `GeminiDirectService`, `HttpLoggingInterceptor` e `ALLOW_ALL_HOSTS_VALIDATOR` restritos a `DEBUG`, `allowBackup=false`/`usesCleartextTraffic=false`, remoção da `geminiApiKey` do backup JSON e limpeza de dependências não utilizadas (Retrofit/Coil).
- **Performance de UI & Main Thread:** Remoção de alocações por frame no `Canvas` do `GlucoseChart`, filtro de marcadores pela janela temporal, exportação de PDF AGP, cópia de foto e importação de JSON movidos para `Dispatchers.IO`, cooldown de 45 min nos alertas (sem `runBlocking`), correção do vazamento de câmera (`unbind`) e `AtomicBoolean` no `BarcodeScannerSheet`, e consulta leve `getActiveInsulin()` em Ferramentas e Android Auto.
- **Polimento de UI/UX, Tema Claro Leni & Localização:** Substituição das cores roxas padrão do Material 3 pela paleta Leni Grafite & Âmbar nos modos claro e escuro, correção de sobreposição no título do Nightscout e labels apertados na aba Metas & Calc em `SettingsScreen`, roteamento automático da região `BR` no `LibreDirectClient` e cobertura completa PT-BR/EN via `strings.xml` em Home, Métricas, Guia, Assistente IA e Componentes.

### ✨ Adicionado
- **Importação LibreView `.csv` e `.pdf` (`LibreViewImporter`):** Adicionado card em Configurações → Sensores para importar arquivos do LibreView: parser `.csv` em streaming 100% offline (cabeçalhos PT-BR/EN, `mg/dL` e `mmol/L`, histórico CGM, scans, tiras de calibração, carboidratos, insulina rápida/basal e notas com deduplicação idempotente) e extração inteligente de relatórios `.pdf` AGP via Gemini (metas, métricas, resumo e registros diários).
- **Copiloto IA com Tools & Formatação Markdown:** Integração de 6 declarações de ferramentas no Gemini (`record_meal`, `record_insulin`, `calibrate_glucose`, `record_context_event`, `search_taco`, `get_metabolic_summary`), chips de ações executadas e renderização Markdown (`**negrito**`, `*itálico*`, `` `código` ``, títulos, listas e divisores) no `AiChatScreen`.
- **Identidade Leni (`app.leni.health`):** Rebrand oficial inspirado em **Helen Free**, ícone adaptativo (`#21232A` grafite + `#F5A623` âmbar dourado), tema Material 3 próprio (`dynamicColor = false`) e seção "Sobre o Leni".
- **Backup e Migração de Configurações:** Exportação e importação em JSON de todas as preferências, sensores, metas e padrões da calculadora (`SettingsBackupManager`).
- **Modo Aprendizado Inicial (48h):** O `PatternEngine` observa glicose, sono e refeições nas primeiras 24–72h antes de disparar insights heurísticos.
- **Medicamentos Brasileiros:** Mapeamento PT-BR → Inglês em `OpenFdaClient` (*metformina, prednisona, glibenclamida, empagliflozina, semaglutida, dipirona, losartana, glargina*, entre outros).
- **Relatório AGP Enriquecido (PDF):** Adicionada barra visual empilhada TBR/TIR/TAR e metas clínicas internacionais no `AgpPdfExporter`.
- **Integração com Android Auto:** Tela dedicada `MetabolicCarAppService` (`PaneTemplate` com Atualizar e `+15g Carbo`) e alertas críticos `CarExtender` com resposta por voz no volante (`CarVoiceReplyReceiver`).
- **Scanner Offline & Nutrição:** Leitor de código de barras via ML Kit + CameraX (`BarcodeScannerSheet`) conectado à Open Food Facts API e Tabela TACO indexada em Room FTS4.
- **Health Connect Expandido:** Leitura de `BloodGlucoseRecord`, `SleepSessionRecord`, `ExerciseSessionRecord`, `HeartRateVariabilityRmssdRecord` e `WeightRecord` (`1.1.0-beta02` com fallback para configurações do sistema).
- **Nightscout REST API:** Suporte via `NightscoutDirectClient` para Dexcom, xDrip+, Juggluco e Libre.
- **Calculadora de Insulina & Guias:** Nova aba `Guia` (`ToolsScreen` / `ToolsViewModel`) com desconto automático de IOB, alerta de dose elevada (`≥ 15U`), botão explícito "Calcular Dose" e guias de Insulinas, Sensores e Bulas.
- **Arquitetura 100% On-Device:** Motor analítico, detecção de padrões, banco Room v4 (com expurgo de 30 dias e calibrações isoladas via `isCalibration`) e Gemini Multimodal + TACO FTS4 rodando nativamente no Android.

### 🐛 Corrigido
- Corrigida referência circular no ícone adaptativo usando `@drawable/ic_launcher_foreground`.
- Adicionadas abas roláveis (`SecondaryScrollableTabRow`), tooltip interativo + legenda colorida + `contentDescription` no gráfico, *pull-to-refresh*, confirmação ao excluir eventos e auto-scroll no chat.
- Workflow CI atualizado para `actions/setup-java@v5`, versionamento automático do APK via `GITHUB_RUN_NUMBER` e notas de Release categorizadas automaticamente.

---

## [1.0.0] — Base Inicial Android Nativo & Backend Legado

### ✨ Adicionado
- Aplicativo Android nativo inicial em Kotlin 2.0+, Jetpack Compose, Material 3, Hilt, Room, DataStore, WorkManager e Glance Widget.
- Protótipo legado em Node.js/Express + Prisma + SQLite com sincronização LibreLinkUp e interface web em `/static`.
