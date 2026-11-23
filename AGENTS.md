# Regras do Agente e Documentação do Projeto

**Regra Principal:** Mantenha este arquivo sempre atualizado com o progresso do projeto. Antes de qualquer grande decisão arquitetural, leia obrigatoriamente a visão completa do produto em `docs/PRODUCT_VISION.md`. Todas as interações devem considerar o conteúdo documentado aqui.

## Contexto
Aplicativo de inteligência metabólica para diabetes (MVP single-user).
**Backend (Atualizado)**: Node.js com Express, Prisma ORM (SQLite local) e TypeScript.

## Módulo 1: Setup Node.js e Prisma (Banco de Dados)
O backend foi migrado de Python/FastAPI para Node.js/Express.
- **`prisma/schema.prisma`**: Define os modelos (`GlucoseReading`, `MealEvent`, `InsulinEvent`, `MetabolicProfile`, `ContextEvent`).
- **`package.json`**: Gerencia dependências como `express`, `@prisma/client`, `@google/genai` e `libre-link-unofficial-api`.

## Módulo 2: Integração e Sincronização
- **`src/services/sync.ts`**: Utiliza a biblioteca `libre-link-unofficial-api` para logar na conta LibreLinkUp do usuário (usando `lluVersion: '4.17.0'` para evitar bloqueios). 
  - **Sincronização Histórica**: Agora puxa o método `client.history()` em vez de apenas a última leitura. Sincroniza todas as leituras faltantes comparando com os timestamps salvos, evitando buracos no gráfico quando a aplicação fica offline.
  - **Tratamento de Rate Limit (430/429)**: Resiliência contra bloqueios temporários da API.

## Módulo 3: Motor Analítico (Métricas de Previsibilidade)
- **`src/services/analytics.ts`**: Calcula métricas clínicas usando arrays nativos do JS.
  - **Tempo no Alvo (TIR)**, **Hipoglicemia**, **Hiperglicemia**, **CV**, **GMI**.
  - O cálculo do desvio padrão e média foi adaptado das funções antigas do pandas para TypeScript.

## Módulo 4: Motor de Padrões e Sugestões Heurísticas
- **`src/services/patterns.ts`**: Motor heurístico tipado responsável pela detecção de anomalias:
  - **Picos inesperados**: Subida rápida (>40 mg/dL) sem registro de refeição.
  - **Hipoglicemia Pós-Prandial**: Queda severa (<70 mg/dL) após 3 horas da aplicação de insulina.
  - **Omissão de Bolus** e **Bolus Atrasado**.

## Módulo 5: API REST (Express)
- **`src/index.ts`**: Contém as rotas principais:
  - `GET /api/dashboard`: Métricas clínicas.
  - `GET /api/chart-data`: Dados para a AGP e predições (Cone de variabilidade).
  - `GET /api/insights`: Perguntas contextuais vindas do `patterns.ts`.
  - `POST /api/events`: Registrar respostas e novos eventos manuais.
  - `POST /api/sync`: Dispara a varredura na API da Libre.
  - `POST /api/calibrate`: Permite o input de calibração manual de glicemia (para usuários sem CGM ou para correções de ponta de dedo).
  - `POST /api/chat`: Encaminha perguntas contextuais e anexos para a IA (Gemini).

## Módulo 6: Interface Web/Mobile Visual
- Implementado UI/UX "Mobile First" focada em serenidade sem aspecto hospitalar.
- Uso de **Vanilla HTML/CSS/JS** enriquecido com bibliotecas visuais:
  - **Material Icons** e **FontAwesome** para iconografia profissional.
  - **Animate.css** para transições fluidas, micro-interações e animações em cascata.
- **Histórico Visão Premium**: Adicionado lista estilo pílula Dark Mode nas métricas indicando variação.
- **Calibração Integrada**: Clique intuitivo no valor principal da glicose para adicionar medições manuais.
- A API serve o frontend nativamente mapeando a pasta `/static` via `express.static()`.

## Módulo 7: Inteligência Artificial (Copiloto)
- **`src/services/ai.ts`**: Integração com o SDK `@google/genai` (Atualizado para `gemini-3.6-flash`). Analisa as últimas 24h de glicemia e eventos para responder o usuário via chat com um System Prompt fisiológico personalizado.
