# Visão do Produto: Inteligência Metabólica

**"O usuário não deve trabalhar para alimentar o aplicativo. O aplicativo deve trabalhar para entender o usuário."**

## 1. Visão Central
O aplicativo não é um diário manual ou um contador de carboidratos passivo, mas uma "memória metabólica inteligente". Ele analisa glicemia, refeições, insulina, atividades e emoções para estudar padrões, prever tendências e explicar o que aconteceu, aprendendo continuamente com os dados.

## 2. Filosofia: Mínimo de Registro
- UX simples, limpa e humana (não hospitalar).
- Hierarquia: Dados Automáticos -> Inferência -> Pergunta Simples -> Registro Manual.
- Só perguntar o que falta para entender o contexto.
- App adaptativo (Progressive Profiling): molda as perguntas à forma como o usuário prefere interagir.

## 3. Entrada de Dados Facilitada
- **Texto e Voz:** O usuário fala "Comi X e Y", e a IA extrai e estima as porções.
- **Foto:** O usuário envia uma foto, a IA reconhece o prato e pede apenas uma validação simples de tamanho (pouco/médio/muito).
- **Emoções:** Registro independente ("Estou ansioso") sem obrigação de atrelar a glicose no momento. O app busca correlações de forma passiva, sugerindo "associações observadas" e não "causalidades cegas".

## 4. Arquitetura e Engenharia (Local-First)
- **Motores Separados:**
  - Data Engine (Armazenamento)
  - Nutrition Engine (Tabelas e Cálculos)
  - Analytics Engine (Métricas e TIR)
  - Pattern Engine (Descoberta de Padrões)
  - Prediction Engine (Previsões e Faixas de Confiança)
  - AI Assistant (Interpretação Natural e Conversa) -> A IA LLM não faz contas clínicas sozinhas.
- **Integrações Nativas de Sensores (CGM):** LibreLinkUp, Health Connect. Criar `CGMProvider` e `InsulinProvider` com isolamento de adapters.
- **Local-First:** Funciona offline sem depender de Cloud. Usa banco local (ex: SQLite). Backend Python no MVP, futuramente Flutter com SQLite/Drift e Supabase (opcional).

## 5. Simulação e Previsão
O sistema não foca em prescrever dosagem, mas em prever curvas:
- "Simular refeição": O usuário diz o que vai comer e o app gera uma faixa de pico provável baseada no histórico daquele organismo específico.

## 6. Fases de Evolução do Produto
- **Fase 1 (Base):** App Flutter, DB Local, Gráficos básicos, Registro emocional.
- **Fase 2 (Integrações):** Health Connect, Libre.
- **Fase 3 (Insulina):** Relação temporal com refeições.
- **Fase 4 (Inteligência):** Detecção de anomalias (Motor de Padrões).
- **Fase 5 (Previsão):** Curvas probabilísticas.
- **Fase 6 (IA):** Assistente e relatórios conversacionais.
- **Fase 7 (Cloud/Web):** Sync opcional e Dashboard.
