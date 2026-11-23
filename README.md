# 💧 Leni — Inteligência Metabólica (`app.leni.health`)

> *"Inspirado em Helen Free, a cientista que levou o controle do diabetes para fora dos hospitais, o Leni transforma seus dados de sensores contínuos e nutrição em clareza diária."*

Aplicativo Android nativo (**Kotlin + Jetpack Compose + Material 3**) 100% *on-device* para monitoramento glicêmico, análise de padrões, cálculo nutricional (Tabela TACO + Open Food Facts + ML Kit Barcode), integração com Android Health Connect, LibreLinkUp, Nightscout, OpenFDA, exportação clínica AGP em PDF e suporte ao **Android Auto**.

---

## 🌟 Principais Funcionalidades

- **Sincronização Contínua de CGM**: Integração automatizada com Freestyle Libre (via LibreLinkUp) e suporte arquitetural para Health Connect via padrão Adapter (`CGMProvider`).
- **Motor Analítico Clínico**: Cálculo automatizado de métricas de padrão ambulatorial (AGP):
  - **TIR** (Tempo no Alvo - *Time in Range*)
  - **TAR / TBR** (Hiperglicemia e Hipoglicemia)
  - **CV** (Coeficiente de Variação) e **GMI** (Indicador de Gerenciamento de Glicose)
- **Motor Heurístico de Padrões**: Detecção inteligente de anomalias metabólicas em tempo real:
  - Picos glicêmicos sem registro de refeição
  - Hipoglicemias reativas ou pós-prandiais
  - Omissão ou atraso de bolus insulínico
- **Copiloto Metabólico com IA (Gemini)**:
  - Interpretação conversacional com contexto clínico fisiológico das últimas 24h
  - Suporte a RAG com tabelas nutricionais (ex: TACO) e diretrizes clínicas
  - Registro contextual por texto, voz ou foto
- **Calibração e Registro Flexível**: Permite registrar e calibrar leituras de ponta de dedo ou dados manuais.
- **Interface Mobile-First Serena**: UI em Dark Mode refinado, com microinterações fluidas e gráficos intuitivos servidos diretamente pela aplicação.

---

## 🏗️ Arquitetura e Tecnologias

- **Backend**: [Node.js](https://nodejs.org/) + [Express](https://expressjs.com/) com [TypeScript](https://www.typescriptlang.org/)
- **ORM & Banco de Dados**: [Prisma ORM](https://www.prisma.io/) com SQLite (*Local-First*, seguro e offline-ready)
- **Inteligência Artificial**: Google Gemini API via SDK oficial [`@google/genai`](https://www.npmjs.com/package/@google/genai)
- **Integração de CGM**: [`libre-link-unofficial-api`](https://www.npmjs.com/package/libre-link-unofficial-api)
- **Frontend**: HTML5, Modern CSS, Vanilla JS, Material Icons e animações com Animate.css

---

## 🚀 Como Começar

### Pré-requisitos
- [Node.js](https://nodejs.org/) (versão 18+ recomendada)
- Chave de API do Google Gemini ([Google AI Studio](https://aistudio.google.com/))
- *(Opcional)* Credenciais do LibreLinkUp (caso utilize sensor FreeStyle Libre)

### 1. Clonar o Repositório
```bash
git clone https://github.com/Caio23364/libre.git
cd libre
```

### 2. Instalar Dependências
```bash
npm install
```

### 3. Configurar Variáveis de Ambiente
Crie um arquivo `.env` na raiz do projeto com as seguintes variáveis:

```env
PORT=3000
DATABASE_URL="file:./dev.db"

# API do Google Gemini
GEMINI_API_KEY="sua_chave_gemini_aqui"

# (Opcional) Credenciais LibreLinkUp
LIBRE_EMAIL="seu_email@exemplo.com"
LIBRE_PASSWORD="sua_senha"
```

### 4. Inicializar o Banco de Dados (Prisma)
Gere os clientes do Prisma e sincronize as tabelas no SQLite local:

```bash
npx prisma generate
npx prisma db push
```

### 5. Executar o Projeto
Para rodar em ambiente de desenvolvimento com hot-reload:
```bash
npm run dev
```

Ou para inicialização padrão:
```bash
npm start
```

Acesse a interface no navegador em: **`http://localhost:3000`**

---

## 📂 Estrutura do Projeto

```
libre/
├── docs/                 # Diretrizes de produto, bases de conhecimento e tabelas nutricionais
├── prisma/
│   └── schema.prisma     # Modelos de dados (Glicemia, Refeições, Insulina, Perfis)
├── scripts/              # Scripts de indexação e processamento documental
├── src/
│   ├── services/
│   │   ├── ai.ts         # Integração com Gemini e System Prompts fisiológicos
│   │   ├── analytics.ts  # Cálculo de métricas clínicas (TIR, CV, GMI)
│   │   ├── patterns.ts   # Motor heurístico de anomalias e desvios
│   │   ├── rag.ts        # Busca semântica e contexto em documentos
│   │   ├── sync.ts       # Sincronização periódica com CGM
│   │   └── providers/    # Adaptadores para CGM (Libre, Health Connect)
│   └── index.ts          # Servidor Express e rotas da API REST
├── static/               # Interface Web/Mobile-First (HTML/CSS/JS)
├── AGENTS.md             # Documento de contexto contínuo para agentes IA
└── README.md             # Este documento
```

---

## 🔒 Privacidade e Segurança

- **Local-First**: Suas métricas de saúde e histórico residem no SQLite local da sua máquina.
- **Sem envio de credenciais**: Dados de acesso a APIs e tokens ficam isolados no `.env` e nunca são versionados.

---

## 📄 Licença

Este projeto é desenvolvido para fins de gerenciamento e suporte ao diabetes. Distribuído sob a licença ISC.
