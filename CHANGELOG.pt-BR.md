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

### ✨ Adicionado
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
