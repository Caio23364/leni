# Visão do Produto: Leni — Inteligência Metabólica (`app.leni.health`)

> *"Inspirado em Helen Free, a cientista que levou o controle do diabetes para fora dos hospitais, o Leni transforma seus dados de sensores contínuos e nutrição em clareza diária."*

**"O usuário não deve trabalhar para alimentar o aplicativo. O aplicativo deve trabalhar para entender o usuário."**

## 1. Visão Central
O **Leni** não é um diário manual ou um contador de carboidratos passivo, mas uma "memória metabólica inteligente" 100% *on-device*. Ele analisa glicemia, refeições, insulina, sono, exercícios, variabilidade cardíaca (HRV) e contexto para estudar padrões, prever tendências e explicar o que aconteceu, aprendendo continuamente com os dados.

## 2. Filosofia: Mínimo de Registro & Aprendizado Gradual
- UX simples, limpa, serena e humana (paleta grafite e âmbar, sem aspecto hospitalar).
- **Janela Inicial de Observação (24–72h):** Nos primeiros dias de uso, o aplicativo foca apenas em observar os padrões do usuário antes de emitir insights ou inferências prematuras.
- Hierarquia: Dados Automáticos (LibreLinkUp / Nightscout / Health Connect) → Scanner / Foto → Inferência → Pergunta Simples → Registro Manual.
- Só perguntar o que falta para entender o contexto (*Progressive Profiling*).

## 3. Entrada de Dados Facilitada & Nutrição
- **Código de Barras Offline (ML Kit + CameraX + Open Food Facts):** Escaneamento instantâneo de produtos embalados no Brasil.
- **Tabela TACO Local (Room FTS4):** Busca instantânea *on-device* para alimentos brasileiros sem depender de rede.
- **Foto & Texto (Gemini Multimodal):** O usuário envia uma foto do prato ou descreve a refeição, e a IA estima porções cruzando com a Tabela TACO local.
- **Emoções & Contexto:** Registro independente sem obrigação de atrelar a glicose no momento, permitindo correlações passivas.

## 4. Arquitetura e Engenharia (100% On-Device)
- **Motores Separados no Android (Kotlin + Clean Architecture + Hilt):**
  - `MetabolicDatabase` (Room v5 + FTS4 + retenção de 365 dias)
  - `AnalyticsEngine` (TIR, TITR, TBR/TAR, GRI, CV, GMI, IOB configurável, consumo de canetas, *Lag Time* e nuvem de predição)
  - `PatternEngine` (Descoberta de padrões, aprendizado 48h e correlações com sono/treino/HRV)
  - `OpenFoodFactsClient` & `OpenFdaClient` (com busca por nome, corretor `"Você quis dizer"` e mapeamento de princípios ativos brasileiros)
  - `GeminiDirectService` (Interpretação conversacional, 6 tools e análise visual — a LLM nunca faz contas clínicas sozinha)
- **Integrações Nativas:** LibreLinkUp, Nightscout REST, Android Health Connect (`BloodGlucose`, `Sleep`, `Steps`, `HeartRate`, `Exercise`, `HRV`, `Weight`, `Height`) e **Android Auto** (`PaneTemplate` + alertas por voz `CarExtender`).

## 5. Evolução & Documentação
- Histórico detalhado de entregas e releases automáticas: [CHANGELOG.md](../CHANGELOG.md) | [CHANGELOG.pt-BR.md](../CHANGELOG.pt-BR.md).
- Guia principal do projeto: [README.md](../README.md) | [README.pt-BR.md](../README.pt-BR.md).
