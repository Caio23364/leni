<div align="center">

<img src="android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" alt="Logo Leni" width="108" height="108" />

# Leni — Inteligência Metabólica

**Aplicativo Android nativo, focado em privacidade e 100% on-device para Monitoramento Contínuo de Glicose (CGM), ponta de dedo capilar, métricas clínicas e IA Gemini.**

<p>
  <a href="README.md"><img src="https://img.shields.io/badge/🇺🇸_English-Read-2A2D36?style=for-the-badge" alt="English" /></a>
  <a href="README.pt-BR.md"><img src="https://img.shields.io/badge/🇧🇷_Português_(BR)-Ativo-F5A623?style=for-the-badge" alt="Português (BR)" /></a>
  <a href="docs/README.pt-BR.md"><img src="https://img.shields.io/badge/📚_Central_Docs-Navegar-2A2D36?style=for-the-badge" alt="Central de Docs" /></a>
  <a href="CHANGELOG.pt-BR.md"><img src="https://img.shields.io/badge/📋_Changelog-Ver-0EA5E9?style=for-the-badge" alt="Changelog" /></a>
  <a href="LICENSE.pt-BR.md"><img src="https://img.shields.io/badge/📜_Licença-Gratuita_%26_Não_Comercial-10B981?style=for-the-badge" alt="Licença" /></a>
</p>

<p>
  <a href="https://github.com/Caio23364/libre/actions/workflows/build.yml"><img src="https://github.com/Caio23364/libre/actions/workflows/build.yml/badge.svg" alt="Android CI/CD" /></a>
  <a href="https://github.com/Caio23364/libre/releases"><img src="https://img.shields.io/github/v/release/Caio23364/libre?style=for-the-badge&color=10B981" alt="Última Release" /></a>
  <img src="https://img.shields.io/badge/Kotlin-2.0%2B-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Android-SDK_26%E2%86%9235-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android SDK" />
</p>

*Nomeado em homenagem a **Helen Free**, pioneira nos testes práticos de automonitoramento de glicose.*

</div>

---

## 📱 Tour Visual

> Capturado ao vivo no Android com dados sintéticos de demonstração (`app.leni.health`):

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/home.png" alt="Painel Inicial e Curva Glicêmica" width="230" /><br/>
      <b>Painel Inicial &amp; Curva Glicêmica</b><br/>
      <sub>Card principal, curva CGM/capilar, IOB (4h), modo aprendizado de 48h e nuvem de predição</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/metrics.png" alt="Métricas Clínicas e PDF AGP" width="230" /><br/>
      <b>Métricas Clínicas &amp; PDF AGP</b><br/>
      <sub>Barra TBR/TIR/TAR, CV%, GMI estimado, sequências, totais do dia e exportação de PDF AGP</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/tools_food_search.png" alt="Busca de Alimentos e Você Quis Dizer" width="230" /><br/>
      <b>Busca de Alimentos &amp; "Você quis dizer"</b><br/>
      <sub>Pesquisa natural com corretor ortográfico on-device, Nutri-Score e carboidratos líquidos</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/health_connect.png" alt="Health Connect e Sensores" width="230" /><br/>
      <b>Health Connect (8/8) &amp; Sensores</b><br/>
      <sub>Glicose, Sono, Passos, FC, Exercício, HRV, Peso, Altura + LibreLinkUp, Nightscout e CSV/PDF</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/customize.png" alt="Personalização Modular" width="230" /><br/>
      <b>Personalização Modular</b><br/>
      <sub>Ative/desative Android Auto, Copiloto IA, Insights, Scanner e Busca, ou reordene menus</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/widget.png" alt="Widget Jetpack Glance" width="230" /><br/>
      <b>Widget Jetpack Glance</b><br/>
      <sub>Glicemia atual, seta de tendência e horário direto na tela inicial do Android</sub>
    </td>
  </tr>
</table>

---

## 🧠 Arquitetura & Fluxo de Dados (100% On-Device)

O Leni opera sem servidor backend próprio: credenciais e histórico clínico permanecem exclusivamente no dispositivo, comunicando-se apenas com APIs configuradas pelo usuário (LibreLinkUp, Nightscout, Open Food Facts, OpenFDA ou Gemini com a chave do próprio usuário).

```mermaid
flowchart LR
    subgraph Sources["📡 Sensores & Entradas de Dados"]
        LLU["LibreLinkUp API<br/>(Cliente Direto)"]
        NS["Nightscout REST API<br/>(Dexcom / xDrip+ / Libre)"]
        HC["Google Health Connect<br/>(Glicose, Sono, Passos, FC,<br/>Treino, HRV, Peso, Altura)"]
        CAP["Ponta de Dedo Capilar,<br/>Refeições & Insulina"]
        CSV["Importador LibreView<br/>(.csv Offline + .pdf AGP)"]
        CAM["CameraX + ML Kit Barcode &<br/>Open Food Facts + OpenFDA"]
    end

    subgraph Storage["🗄️ Persistência Local (Somente no Aparelho)"]
        ROOM["Room DB v5<br/>(Retenção 365d + Replay de Avisos)"]
        FTS["Room FTS4 RAG<br/>(Tabela TACO Nutricional)"]
        DS["DataStore Preferences +<br/>Backup JSON v2"]
    end

    subgraph Engines["⚙️ Inteligência On-Device"]
        AE["AnalyticsEngine<br/>(TIR/TBR/TAR, CV, GMI, IOB 4h,<br/>Lag Time, Nuvem de Predição)"]
        PE["PatternEngine<br/>(Modo Aprendizado 48h, Picos, Hipo,<br/>Correlações Sono / HRV / Treino)"]
        COR["FoodQueryCorrector<br/>(Acentos + Levenshtein On-Device)"]
        AI["Cliente IA OpenAI /v1<br/>(OpenRouter / Gemini / Custom +<br/>Insights 4h pós-48h + RAG TACO)"]
    end

    subgraph Surfaces["📲 Interfaces & Companheiros"]
        UI["Jetpack Compose UI<br/>(Material 3 + Customização Modular)"]
        WID["Widget Jetpack Glance"]
        AUTO["Android Auto<br/>(PaneTemplate + Resposta por Voz)"]
        NOTIF["AlertNotifier<br/>(Hipo & Hiper Severa + Cooldown 45m)"]
        PDF["Exportador Nativo PDF AGP<br/>(Métricas + IMC + Resumo Clínico)"]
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

## 📚 Documentação Detalhada Multilíngue (Leigo + Técnico + Fontes de Saúde)

Quer entender **cada motor, equação, correlação fisiológica e integração** do Leni por dentro? Leia nossos guias bilíngues — cada seção é dividida entre **Explicação Leiga intuitiva**, **Detalhamento Técnico & Matemático completo** e **Fontes Médicas/Científicas oficiais** (ATTD, ADA, SBD, GMI de Bergenstal, OMS/WHO, TACO):

| Guia | Assuntos Cobertos | Idiomas |
| --- | --- | --- |
| **🧠 Métricas Clínicas, Motores e Análises** | TIR / TBR / TAR, **TITR (70–140 mg/dL)**, **GRI (Zonas A–E)**, CV%, GMI (`HbA1c`), IOB por insulina do usuário, Calculadora de Bolus, Consumo de Canetas/Ampolas, Lag Time, Nuvem de Predição (60 min), `PatternEngine`, IMC e PDF AGP | [🇧🇷 Português (BR)](docs/guides/ENGINES_AND_ANALYTICS.pt-BR.md) • [🇺🇸 English](docs/guides/ENGINES_AND_ANALYTICS.md) |
| **⚙️ Arquitetura, Integrações e Módulos** | Room DB v5 (365d), LibreLinkUp/Nightscout diretos, Google Health Connect (8/8 sinais), Importador Offline LibreView CSV/PDF, Scanner CameraX + Busca com `"Você quis dizer"` (Levenshtein), Bulas OpenFDA PT-BR→EN, Gemini 6 Tools + RAG TACO FTS4, Sync 15 min, Alertas e Android Auto | [🇧🇷 Português (BR)](docs/guides/ARCHITECTURE_AND_MODULES.pt-BR.md) • [🇺🇸 English](docs/guides/ARCHITECTURE_AND_MODULES.md) |
| **📚 Central de Docs & Tabelas de Referência** | Índice organizado de documentos, Visão do Produto, PDFs da Tabela TACO 4ª Ed. UNICAMP e tabelas complementares | [🇧🇷 Central Docs](docs/README.pt-BR.md) • [🇺🇸 Docs Hub](docs/README.md) |

---

## 🧪 Suíte de Testes Automatizados & CI/CD

Todo push na branch `main` executa o workflow [`.github/workflows/build.yml`](.github/workflows/build.yml) (actions em Node.js 24):
1. Roda a suíte de testes unitários (`./gradlew testDebugUnitTest`).
2. Compila os APKs `assembleDebug` e `assembleRelease` (com R8/ProGuard).
3. Gera notas de versão categorizadas (`release_notes.md`) e publica a Release com os APKs anexados no GitHub.

### Cobertura das Regras de Negócio Críticas

| Suíte de Testes | Domínio Testado | Principais Validações |
| --- | --- | --- |
| [`AnalyticsAndToolsTest.kt`](android/app/src/test/java/com/libre/metabolic/AnalyticsAndToolsTest.kt) | Métricas Clínicas, Calculadora de Bolus, Motor de Padrões, Corretor, Perfil | Cálculo de TIR / TBR / TAR / CV / GMI, decaimento linear de IOB em 4h e desconto/clamp no bolus, alerta de Lag Time (`> 2.0 mg/dL/min`), modo aprendizado de 48h, detecção de picos pós-prandiais e correlações com sono curto/HRV/exercício, `FoodQueryCorrector` (`"iorgute"` → `"iogurte"`), IMC no `MetabolicProfile`, configs `AlertAndCalcConfig` e `UiCustomizationConfig` |
| [`LibreViewCsvParserTest.kt`](android/app/src/test/java/com/libre/metabolic/LibreViewCsvParserTest.kt) | Importação Offline LibreView | Cabeçalhos PT-BR e EN, conversão `mmol/L` → `mg/dL` (`× 18.0182`), histórico CGM, scans, tiras capilares, carboidratos, agregação de insulina rápida/basal/correção, notas e erro `IllegalArgumentException` para CSV inválido |
| [`GlucoseTrendTest.kt`](android/app/src/test/java/com/libre/metabolic/GlucoseTrendTest.kt) | Tendência do Sensor | Mapeamento de códigos numéricos (`1..5`), strings e fallbacks para setas e rótulos de tendência |

Execute localmente (requer JDK 17 + Android SDK):
```bash
cd android
./gradlew testDebugUnitTest
```

---

## ✨ Principais Recursos

- **CGM em Tempo Real & Modo Capilar:** Conecta-se diretamente ao LibreLinkUp (com roteamento automático `BR`/Global) ou Nightscout e funciona normalmente com registros capilares manuais (`isCalibration`), desenhando curvas e métricas mesmo sem sensor conectado.
- **Google Health Connect (`1.1.0-rc01`):** Integração nativa para 8 tipos de dados (Glicose, Sono, Passos, Frequência Cardíaca, Exercício, HRV, Peso e Altura) com tela de justificativa de privacidade e chips individuais de permissão.
- **Métricas Clínicas & PDF AGP Nativo:** Tempo no Alvo (`TBR` / `TIR` / `TAR`), Variabilidade (`CV%`), GMI (`HbA1c` estimada), Insulina Ativa (`IOB` 4h), alerta de Lag Time, sequências >70%, IMC e relatórios locais via `PdfDocument`.
- **Motor de Padrões & Histórico de Avisos:** Modo aprendizado nas primeiras 48h e detecção heurística de picos inesperados, hipo pós-prandial, omissão/atraso de bolus e correlações com sono/HRV/treino — salvando o aviso original para consulta em **"Ver aviso novamente"** nos Últimos Eventos.
- **Calculadora Nutricional, Scanner & Bulas:**
  - Scanner de código de barras (`BarcodeScannerSheet` com CameraX + ML Kit) com foco por toque (`FocusMeteringAction`), retículo animado, lanterna e zoom.
  - Busca natural de alimentos via Open Food Facts (`BR` + `World` + TACO local) com chips **"Você quis dizer"** (`FoodQueryCorrector`).
  - Consulta de impacto glicêmico de medicamentos via OpenFDA (com dicionário clínico PT-BR → EN).
- **Copiloto IA Gemini (Direct + RAG TACO FTS4):** Estimativa multimodal de carboidratos por foto e chat com 6 ferramentas (`record_meal`, `record_insulin`, `calibrate_glucose`, `record_context_event`, `search_taco`, `get_metabolic_summary`).
- **Companheiros & Customização:** Widget Jetpack Glance, painel Android Auto (`PaneTemplate` + resposta por voz via `CarExtender`), alertas dedicados de hipoglicemia e hiperglicemia severa (`AlertNotifier`), gerenciamento modular de recursos/abas e backup JSON v2.

---

## 📂 Estrutura do Projeto

```text
├── .github/workflows/build.yml      # CI/CD automatizado (testDebugUnitTest, APKs Debug/Release, Releases)
├── LICENSE                          # Licença Gratuita & Não Comercial (EN)
├── LICENSE.pt-BR.md                 # Licença Gratuita & Não Comercial (PT-BR)
├── docs/
│   ├── README.pt-BR.md / README.md  # Índice Central da Documentação
│   ├── PRODUCT_VISION.md            # Visão de produto e decisões arquiteturais
│   ├── knowledge_base.txt           # Tabela TACO nutricional (sincronizada no build para FTS4)
│   ├── guides/                      # Guias multilíngues (Explicação Leiga + Técnica + Fontes)
│   │   ├── ENGINES_AND_ANALYTICS.pt-BR.md / .md
│   │   └── ARCHITECTURE_AND_MODULES.pt-BR.md / .md
│   ├── datasets/                    # PDFs nutricionais de referência (TACO 4ª Ed. e tabelas)
│   └── screenshots/                 # Capturas reais do app em sandbox Android
└── android/                         # Aplicativo nativo Kotlin + Jetpack Compose (app.leni.health)
    └── app/src/
        ├── main/java/com/libre/metabolic/
        │   ├── car/                 # Android Auto (MetabolicCarAppService & CarVoiceReplyReceiver)
        │   ├── data/                # Room v5 DB, Entities, DAOs, Preferences, Backup, LibreView CSV/PDF
        │   ├── engine/              # AnalyticsEngine & PatternEngine
        │   ├── network/             # LibreLinkUp, Nightscout, OpenFoodFacts, OpenFDA, Gemini Direct
        │   ├── notifications/       # AlertNotifier (Hipo & Hiper Severa + CarExtender)
        │   ├── sync/                # HealthConnectManager & WorkManager GlucoseSyncWorker
        │   ├── ui/                  # Telas Compose (Home, Métricas, Guia, Assistente IA, Configs, Scanner)
        │   └── widget/              # Widget Jetpack Glance
        └── test/java/com/libre/metabolic/
            ├── AnalyticsAndToolsTest.kt
            ├── GlucoseTrendTest.kt
            └── LibreViewCsvParserTest.kt
```

*(O protótipo legado em Node.js/Express permanece na raiz apenas como referência histórica.)*

---

## 📜 Licença Gratuita & Não Comercial

**O Leni é um software 100% gratuito**, protegido pela **[Licença Gratuita & Não Comercial do Leni (LFNCL v1.0)](LICENSE.pt-BR.md)** ([English Text](LICENSE)):
- ✅ **Permitido:** Uso pessoal, educacional, acadêmico e comunitário totalmente gratuito, estudo do código e modificações não comerciais (mantendo os créditos e a mesma licença).
- 🚫 **Estritamente Proibido:** Copiar, incorporar, distribuir, empacotar, hospedar como SaaS pago ou reutilizar qualquer parte do código-fonte, interface ou documentação em **softwares pagos, aplicativos comerciais ou produtos proprietários** sem autorização formal por escrito do autor.

---

## ⚠️ Aviso Médico

O Leni é uma ferramenta **exclusivamente educacional e informativa** para organização de dados glicêmicos, identificação de padrões e apoio nutricional. Não substitui avaliação médica profissional, dispositivos médicos certificados ou prescrição clínica de insulina. Confirme sempre decisões terapêuticas com glicemia capilar e orientação de sua equipe de saúde.
