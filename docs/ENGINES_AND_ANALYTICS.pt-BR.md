<div align="center">

# 🧠 Métricas Clínicas, Motores e Análises

**Guia completo explicando cada cálculo metabólico, regra clínica, detector de padrões e modelo preditivo do Leni (`app.leni.health`) — dividido sempre em dois tópicos: explicação leiga intuitiva e detalhamento técnico-matemático completo com fontes de saúde.**

<p>
  <a href="ENGINES_AND_ANALYTICS.md"><img src="https://img.shields.io/badge/🇺🇸_English-Read-2A2D36?style=for-the-badge" alt="English" /></a>
  <a href="ENGINES_AND_ANALYTICS.pt-BR.md"><img src="https://img.shields.io/badge/🇧🇷_Português_(BR)-Ativo-F5A623?style=for-the-badge" alt="Português (BR)" /></a>
  <a href="ARCHITECTURE_AND_MODULES.pt-BR.md"><img src="https://img.shields.io/badge/⚙️_Arquitetura_%26_Módulos-Ler-2A2D36?style=for-the-badge" alt="Arquitetura e Módulos" /></a>
  <a href="../README.pt-BR.md"><img src="https://img.shields.io/badge/📖_README-Voltar-0EA5E9?style=for-the-badge" alt="README" /></a>
</p>

> ⚠️ **Aviso Educacional:** Todos os cálculos, predições e insights descritos abaixo têm caráter exclusivamente **informativo e educacional**. Eles organizam dados pessoais com base em consensos internacionais de diabetes e não substituem conduta médica nem prescrição clínica.

</div>

---

## 📑 Índice

1. [Tempo no Alvo e Zonas Glicêmicas (`TIR`, `TBR`, `TAR`)](#1-tempo-no-alvo-e-zonas-glicêmicas-tir-tbr-tar)
2. [Média Glicêmica, Variabilidade (`CV%`) e `GMI` Estimado](#2-média-glicêmica-variabilidade-cv-e-gmi-estimado)
3. [Insulina Ativa (`IOB`) e Calculadora de Bolus](#3-insulina-ativa-iob-e-calculadora-de-bolus)
4. [Lag Time do Sensor e Nuvem de Predição (60 min)](#4-lag-time-do-sensor-e-nuvem-de-predição-60-min)
5. [Sequências (Streaks), Totais Diários e Downsampling do Gráfico](#5-sequências-streaks-totais-diários-e-downsampling-do-gráfico)
6. [Motor de Padrões e Correlações Fisiológicas (`PatternEngine`)](#6-motor-de-padrões-e-correlações-fisiológicas-patternengine)
7. [Perfil Metabólico, IMC (`kg/m²`) e Exportador PDF AGP](#7-perfil-metabólico-imc-kgm²-e-exportador-pdf-agp)
8. [Fontes Médicas e Referências Científicas](#8-fontes-médicas-e-referências-científicas)

---

## 1. Tempo no Alvo e Zonas Glicêmicas (`TIR`, `TBR`, `TAR`)

### 🟢 Explicação Leiga
Imagine a sua glicemia como dirigir um carro em uma estrada dentro de uma faixa segura (por padrão entre **70 e 180 mg/dL**):
- **TIR (Tempo no Alvo / Verde):** A porcentagem do dia em que sua glicose ficou tranquila dentro da faixa segura. Para a maioria dos adultos com diabetes (fora da gestação), o objetivo clínico recomendado é passar **mais de 70% do dia** nessa faixa (cerca de 16h48min ou mais por dia).
- **TBR (Abaixo do Alvo / Vermelho):** Quanto tempo passou baixo demais (hipoglicemia abaixo de **70 mg/dL**, ou hipoglicemia clinicamente grave abaixo de **54 mg/dL**). Mesmo quedas curtas importam porque trazem risco imediato de mal-estar.
- **TAR (Acima do Alvo / Âmbar):** Quanto tempo ficou alta demais (hiperglicemia acima de **180 mg/dL**, ou severa acima de **250 mg/dL**).

Diferente da Hemoglobina Glicada (HbA1c) de laboratório — que mistura picos altos e quedas baixas numa única média de 3 meses —, o TIR mostra se você atingiu aquela média de forma suave ou numa "montanha-russa" perigosa.

### 🔬 Explicação Detalhada (Técnica & Matemática)
Calculado em [`AnalyticsEngine.calculateMetrics`](../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt#L27-L68) sobre uma **janela móvel de 14 dias** (`Instant.now().minus(14, ChronoUnit.DAYS)` em `MetabolicRepositoryImpl.getDashboard`).

- **Isolamento CGM vs. Capilar:**
  - `GlucoseDao.getReadingsSince(since)` filtra `isError = 0 AND isCalibration = 0`, impedindo que calibrações isoladas de ponta de dedo distorçam a estatística contínua do sensor.
  - **Modo 100% Capilar (Fallback sem Sensor):** Se não houver leituras CGM nos últimos 14 dias (`cgmReadings.ifEmpty`), `MetabolicRepositoryImpl` passa a usar `getAllValidReadingsSince(since)` automaticamente — garantindo gráficos, métricas clínicas, streaks e PDF AGP mesmo para quem registra apenas glicemia capilar manual.
- **Equações de Distribuição** (para $N$ leituras válidas $> 0$, não-NaN, com metas configuráveis $T_{\min} = 70.0$, $T_{\max} = 180.0$):

```math
\text{TIR (\%)} = \frac{|\{x_i : T_{\min} \le x_i \le T_{\max}\}|}{N} \times 100
```

```math
\text{TBR (\%)} = \frac{|\{x_i : x_i < T_{\min}\}|}{N} \times 100, \qquad \text{Hipo Severa (\%)} = \frac{|\{x_i : x_i < 54.0\}|}{N} \times 100
```

```math
\text{TAR (\%)} = \frac{|\{x_i : x_i > T_{\max}\}|}{N} \times 100, \qquad \text{Hiper Severa (\%)} = \frac{|\{x_i : x_i > 250.0\}|}{N} \times 100
```

- **Metas de Consenso (ATTD / ADA / SBD):** TIR $> 70\%$, TBR $< 4\%$ (`< 70 mg/dL`), Hipo Nível 2 $< 1\%$ (`< 54 mg/dL`), TAR $< 25\%$ (`> 180 mg/dL`), Hiper Nível 2 $< 5\%$ (`> 250 mg/dL`). Arredondamento para 1 casa decimal (`(v * 10.0).roundToInt() / 10.0`).

---

## 2. Média Glicêmica, Variabilidade (`CV%`) e `GMI` Estimado

### 🟢 Explicação Leiga
- **Média Glicêmica:** A média simples de todas as leituras válidas nos últimos 14 dias.
- **CV% (Coeficiente de Variabilidade):** Mede o quanto sua glicemia "sobe e desce". Duas pessoas podem ter exatamente a mesma média de 140 mg/dL: uma andando estável entre 110 e 170 mg/dL (CV baixo, dia calmo) e outra oscilando entre 50 e 290 mg/dL (CV alto, montanha-russa). Manter o CV em $\le 36\%$ indica estabilidade glicêmica e menor risco de hipoglicemias.
- **GMI (Glucose Management Indicator):** É a antiga "HbA1c estimada" — uma fórmula validada que traduz sua média de glicose dos últimos 14 dias no valor equivalente aproximado de uma hemoglobina glicada. *(A HbA1c real colhida em sangue ainda pode variar ligeiramente conforme a renovação individual das hemácias.)*

### 🔬 Explicação Detalhada (Técnica & Matemática)
Implementado em [`AnalyticsEngine.calculateMetrics`](../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt#L48-L67):

- **Média Amostral ($\bar{x}$) e Desvio-Padrão Amostral ($s$):**

```math
\bar{x} = \frac{1}{N}\sum_{i=1}^{N} x_i, \qquad s = \begin{cases} \sqrt{\frac{1}{N-1}\sum_{i=1}^{N}(x_i - \bar{x})^2} & \text{se } N > 1 \\ 0 & \text{se } N = 1 \end{cases}
```

- **Coeficiente de Variação (`CV%`):**

```math
\text{CV (\%)} = \frac{s}{\bar{x}} \times 100
```

Limiar clínico internacional de estabilidade: $\text{CV} \le 36\%$ (`Estável` vs. variabilidade elevada).

- **Fórmula GMI (%)** (regressão empírica de Bergenstal et al., *Diabetes Care* 2018):

```math
\text{GMI (\%)} = 3.31 + (0.02392 \times \bar{x}_{\text{mg/dL}})
```

---

## 3. Insulina Ativa (`IOB`) e Calculadora de Bolus

### 🟢 Explicação Leiga
- **Insulina Ativa (IOB — *Insulin on Board*):** A insulina rápida não age e desaparece em um minuto; ela continua fazendo efeito no organismo durante toda a sua janela de ação (normalmente **3 a 5 horas**, ajustável para a sua insulina exata em **Guia → Insulinas**). Se você aplicou 4 unidades há 1 hora, grande parte dessa insulina ainda está trabalhando! Mostrar quanto ainda resta ativo ajuda a evitar o **"empilhamento de insulina"** (aplicar nova correção em cima de uma dose que ainda está agindo, o que pode causar hipoglicemia tardia).
- **Calculadora de Bolus:** Soma duas partes fáceis de entender — a dose para cobrir os **carboidratos** da refeição (`Bolus Refeição`) mais a dose para corrigir a glicemia atual até a meta (`Bolus Correção`), **descontando automaticamente a Insulina Ativa** da parte de correção para não haver overdose.

### 🔬 Explicação Detalhada (Técnica & Matemática)
- **Modelo Linear de Decaimento Configurável (`DIA` do usuário)** ([`AnalyticsEngine.calculateActiveInsulin`](../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt)):
  - Consulta `insulin_events` na janela configurada pelo usuário (`DIA`, padrão `240.0 min`, limitado a `60..480` min) e considera exclusivamente insulina rápida/bolus (`type.equals("Rápida", ignoreCase = true)`), ignorando insulina basal.
  - Para cada dose $U_k$ registrada há $\Delta t_k \in [0, \text{DIA}]$ minutos:

```math
\text{IOB} = \sum_{k} U_k \cdot \left(1 - \frac{\Delta t_k}{\text{DIA}}\right), \qquad \text{Tempo Restante} = \max_k (\text{DIA} - \Delta t_k)
```

  - Arredondado a 2 casas decimais (`(active * 100.0).roundToInt() / 100.0`).
- **Estimativa Educacional de Bolus** ([`ToolsViewModel.calculateBolusEstimate`](../android/app/src/main/java/com/libre/metabolic/ui/screens/tools/ToolsViewModel.kt)):
  Dados carboidratos $C$ (g), Razão Insulina/Carb $\text{ICR} \ge 1.0$ (g/1U), Fator de Sensibilidade $\text{FSI} \ge 1.0$ (mg/dL por 1U), glicemia atual $G$, meta $G_{\text{alvo}}$ e $\text{IOB}$:

```math
B_{\text{refeição}} = \frac{C}{\max(\text{ICR}, 1.0)}
```

```math
B_{\text{corr\_bruta}} = \begin{cases} \frac{G - G_{\text{alvo}}}{\max(\text{FSI}, 1.0)} & \text{se } G \text{ informado e } G > G_{\text{alvo}} \\ 0 & \text{caso contrário} \end{cases}
```

```math
B_{\text{correção}} = \max(0.0,\; B_{\text{corr\_bruta}} - \text{IOB}), \qquad B_{\text{total}} = B_{\text{refeição}} + B_{\text{correção}}
```

  Note que a IOB desconta apenas a **correção** e faz clamp em zero (`max(0.0, rawCorr - activeInsulin)`), evitando que um bolus anterior anule a cobertura de uma nova refeição; doses $\ge 15.0\text{ U}$ ativam `isHighDoseWarning` na UI para dupla checagem.

- **Estimador de Duração da Caneta/Ampola e Consumo Mensal** ([`AnalyticsEngine.calculateInsulinConsumption`](../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt)):
  Sobre até 30 dias observados (`D` em `1..30`) com média diária `avgDailyUnits` e capacidade do recipiente `U_caneta` (ex.: `300U` caneta 3 mL ou `1000U` frasco-ampola 10 mL):

```math
\text{Dias por Caneta} = \frac{U_{\text{caneta}}}{\text{Média Diária}}, \qquad \text{Canetas / Mês} = \frac{\text{Média Diária} \times 30}{U_{\text{caneta}}}
```

  Quando o usuário marca a abertura de uma nova caneta/ampola (`openedAtEpochMs`), o saldo restante equivale a `max(0, U_caneta - unidadesUsadasDesdeAbertura)` e os dias restantes estimados equivalem a `unidadesRestantes / médiaDiária`.

---

## 4. Lag Time do Sensor e Nuvem de Predição (60 min)

### 🟢 Explicação Leiga
- **Lag Time (Atraso Fisiológico do Sensor):** O sensor de glicose (CGM) mede o açúcar no líquido *entre* as células (líquido intersticial), e não diretamente dentro do sangue. Quando a glicose está subindo ou caindo muito rápido, o sensor fica **5 a 15 minutos atrás** do valor real no dedo — como olhar a traseira de um trem logo depois que ele passou. Sempre que a velocidade passa de **2 mg/dL por minuto**, o Leni sinaliza para você confirmar no glicosímetro capilar se estiver com sintomas.
- **Nuvem de Predição (60 minutos):** Desenha um leque pontilhado para a próxima 1 hora (pontos de 10 em 10 min). O modelo projeta sua velocidade atual, mas suaviza gradualmente a curva (já que nenhuma subida ou queda dura para sempre na mesma velocidade) e abre uma faixa de incerteza proporcional ao seu `CV%` recente.

### 🔬 Explicação Detalhada (Técnica & Matemática)
- **Detecção de Lag Time** ([`AnalyticsEngine.checkLagTime`](../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt#L131-L143)):
  Com as duas últimas leituras cronológicas $(t_{n-1}, x_{n-1})$ e $(t_n, x_n)$, onde $\Delta t_{\min} = (t_n - t_{n-1})/60000 > 0$:

```math
\text{RoC} = \frac{x_n - x_{n-1}}{\Delta t_{\min}} \quad (\text{mg/dL/min}), \qquad \text{Alerta de Lag} = \bigl(|\text{RoC}| \ge 2.0\bigr)
```

- **Trajetória Exponencial Amortecida & Banda de Incerteza** ([`AnalyticsEngine.generatePredictionCloud`](../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt#L145-L166)):
  Chamado por `MetabolicRepositoryImpl.getChartData()` usando o `CV%` das últimas 12 leituras e a `RoC` atual. Para cada passo $i \in \{1..6\}$ em $m = 10i$ minutos futuros, taxa limitada $r = \text{clamp}(\text{RoC}, -2.0, +2.0)$ e piso $\sigma = \max(\text{CV}, 10.0) / 100.0$ ($\tau = 30.0\text{ min}$):

```math
\Delta(m) = r \cdot 30.0 \cdot \left(1 - e^{-m / 30.0}\right), \qquad \hat{y}(m) = \max\bigl(20.0,\; x_n + \Delta(m)\bigr)
```

```math
\text{spread}(i) = \hat{y}(10i) \cdot \sigma \cdot \left(\frac{i}{6.0}\right), \qquad \text{Faixa}(i) = \bigl[\max(20.0,\; \hat{y} - \text{spread}),\; \hat{y} + \text{spread}\bigr]
```

---

## 5. Sequências (Streaks), Totais Diários e Downsampling do Gráfico

### 🟢 Explicação Leiga
- **Sequências (Streaks):** Mostra duas conquistas motivadoras — há quanto tempo seguido você está dentro da faixa alvo agora (`Raia TIR`) e quantos dias consecutivos fechou com **$\ge 70\%$ de Tempo no Alvo**.
- **Gráfico Rápido Sem Perder Nenhum Pico:** Mesmo com centenas de leituras em `7d` (`~2.016` pontos de 5 em 5 min), o Leni reduz a série para no máximo **120 pontos** ao desenhar — mas sempre preservando o maior pico e a menor queda de cada pedaço do dia para nunca esconder uma hipo ou hiperglicemia visualmente!

### 🔬 Explicação Detalhada (Técnica & Matemática)
- **Métricas Avançadas** ([`AnalyticsEngine.calculateAdvancedMetrics`](../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt#L70-L129)):
  - `tirStreakFormatted`: Percorre da leitura mais recente para trás até sair de $[T_{\min}, T_{\max}]$ (`Xh Ym` ou `Ym`).
  - `daysTir70Streak`: Agrupa por data local (`yyyy-MM-dd`), percorre em ordem decrescente e conta dias consecutivos com $\text{TIR}_{\text{dia}} \ge 70.0\%$.
  - `highs24h` / `lows24h`, `exact100Count` (7d) e `totalCarbs` / `totalInsulin` desde a meia-noite local (`LocalDate.now().atStartOfDay()`).
- **Downsampling com Preservação de Extremos** ([`downsampleReadings`](../android/app/src/main/java/com/libre/metabolic/ui/components/GlucoseChart.kt#L55-L85)):
  Se $|\text{readings}| > 120$, divide o miolo em $(120 - 2)/2 = 59$ blocos, mantém o 1º e último pontos globais e preserva **ambos** `minBy { value }` e `maxBy { value }` em ordem cronológica em cada bloco ($O(N)$ sem alocações por frame no `Canvas`).

---

## 6. Motor de Padrões e Correlações Fisiológicas (`PatternEngine`)

### 🟢 Explicação Leiga
A glicose não reage apenas à comida e à insulina — **noites mal dormidas, treinos intensos e estresse físico** também mexem muito com os números.
1. **Modo Aprendizado Inicial (48h):** Ao começar a usar o Leni, o motor observa seus primeiros dados por **48 horas** antes de emitir alertas heurísticos, evitando palpites apressados com poucos dados.
2. **Perguntas Contextuais Inteligentes (após 48h):** Usando uma janela de **72 horas**, o Leni identifica situações reais (ex.: *"Sua glicemia subiu rápido — comeu algo ou foi estresse?"*, *"Detectei 30+ min de treino e glicose < 95 mg/dL: atenção à hipo tardia"*) e oferece chips de resposta rápida.
3. **Botão "Ver aviso novamente":** Cada aviso emitido fica salvo na tabela de eventos com `alertPrompt`, permitindo reabrir exatamente a pergunta ou alerta original na lista *Últimos Eventos*.

### 🔬 Explicação Detalhada (Técnica & Matemática)
Executado em `Dispatchers.IO` em [`PatternEngine.getAllInsights`](../android/app/src/main/java/com/libre/metabolic/domain/engine/PatternEngine.kt#L20-L303) sobre os últimos **72h** de glicose/refeições/insulinas + **24h** de `PhysiologicalContext` do Health Connect (limitado a `takeLast(3)` cards ativos):

| Detector | Janela / Condição Exata | Saída e Racional Clínico |
| --- | --- | --- |
| **Modo Aprendizado 48h** | `Duration.between(first, last).toHours() < 48L` | Bloqueia heurísticas prematuras até acumular ≥48h de amplitude temporal |
| `detectUnexpectedPeaks` | Deque monótono $O(N)$ em janela deslizante de `30 min`; leitura nas últimas `3h` com `value - min(window) >= 40.0 mg/dL` E sem refeição em `[t - 60 min, t]` | Identifica excursão rápida sem carboidrato registrado |
| `detectPostprandialHypo` | Insulina `Rápida` nas últimas `6h` seguida de leitura `< 70.0 mg/dL` em `[t_ins, t_ins + 3h]` | Sugere revisar Fator de Sensibilidade ou ICR junto ao médico |
| `detectDelayedBolus` | Insulina `Rápida` nas últimas `4h` aplicada com glicemia já `> 180.0 mg/dL` (`[t_ins - 15 min, t_ins]`) | Diferencia dose de correção vs. atraso de pré-bolus na refeição |
| `detectMissedBolus` | Refeição $\ge 15\text{g}$ carbs nas últimas `5h` sem insulina rápida em `[t_meal - 60 min, t_meal + 60 min]` | Checa omissão ou esquecimento de registro de insulina |
| `detectPhysiologicalCorrelations` | • **Sono Curto:** `sleepHours < 6.0` e alguma glicose `> 160.0 mg/dL`<br>• **Exercício:** `exerciseMinutes >= 30` (24h) e última glicose `< 95.0 mg/dL`<br>• **HRV Baixa:** `avgHrvMs < 25.0 ms` (RMSSD) | Correlações fisiológicas com resistência insulínica por cortisol, hipoglicemia pós-treino tardia e estresse autonômico/fadiga |
| `detectNocturnalTrend` | Leituras entre `00:00` e `05:59` (horário local) | Resume `mean` e `CV%` da madrugada |

---

## 7. Perfil Metabólico, IMC (`kg/m²`) e Exportador PDF AGP

### 🟢 Explicação Leiga
Preencher sua **idade, peso e altura** (ou sincronizar peso e altura automaticamente pelo Google Health Connect) permite que o Leni calcule seu **IMC (Índice de Massa Corporal)**, exiba sua faixa nas Métricas Clínicas, contextualize o Copiloto IA e gere um **Relatório PDF AGP em A4** completo pronto para levar ao seu médico.

### 🔬 Explicação Detalhada (Técnica & Matemática)
- **Cálculo de IMC** ([`MetabolicProfile.bmi`](../android/app/src/main/java/com/libre/metabolic/domain/model/Models.kt#L103-L111)):
  - Validações: `weight > 0.0` kg e `heightCm > 40.0` cm (com normalização automática de metros → cm na entrada/Health Connect se $h \le 3.0$).

```math
\text{IMC} = \frac{\text{peso}_{\text{kg}}}{(\text{altura}_{\text{cm}} / 100)^2} \quad (\text{arredondado a 1 casa decimal})
```
  - **Faixas OMS para Adultos** (`MetricsScreen.kt` / `SettingsScreen.kt`):
    - `< 18.5`: Abaixo do peso
    - `18.5 – 24.9`: Peso normal
    - `25.0 – 29.9`: Sobrepeso
    - `≥ 30.0`: Obesidade
- **Relatório PDF AGP Nativo** ([`AgpPdfExporter.kt`](../android/app/src/main/java/com/libre/metabolic/data/local/AgpPdfExporter.kt)):
  Usa `android.graphics.pdf.PdfDocument` (A4 `595×842 pt`) em `Dispatchers.IO` com barra visual TBR/TIR/TAR, métricas AGP (14d), sequências, totais de carbs/insulina, perfil/IMC e compartilhamento seguro via `FileProvider`.

---

## 8. Fontes Médicas e Referências Científicas

1. **Consenso Internacional ATTD sobre Tempo no Alvo (`TIR`, `TBR`, `TAR`, `CV ≤ 36%`):**
   Battelino T, Danne T, Bergenstal RM, et al. *Clinical Targets for Continuous Glucose Monitoring Data Interpretation: Recommendations From the International Consensus on Time in Range.* **Diabetes Care.** 2019;42(8):1593–1603. DOI: [10.2337/dci19-0028](https://doi.org/10.2337/dci19-0028)
2. **Indicador de Gestão da Glicose (`GMI = 3,31 + 0,02392 × média mg/dL`):**
   Bergenstal RM, Beck RW, Close KL, et al. *Glucose Management Indicator (GMI): A New Term for Estimating A1C From Continuous Glucose Monitoring.* **Diabetes Care.** 2018;41(11):2275–2280. DOI: [10.2337/dc18-1581](https://doi.org/10.2337/dc18-1581)
3. **Metas Glicêmicas e Níveis 1/2 de Hipoglicemia e Hiperglicemia (`<70`, `<54`, `>180`, `>250 mg/dL`):**
   American Diabetes Association (ADA). *Standards of Care in Diabetes — Glycemic Goals and Hypoglycemia.* **Diabetes Care**. [diabetesjournals.org/care](https://diabetesjournals.org/care)
4. **Diretrizes Brasileiras de Diabetes e Contagem de Carboidratos:**
   Sociedade Brasileira de Diabetes (SBD). *Diretrizes da Sociedade Brasileira de Diabetes.* [diretriz.diabetes.org.br](https://diretriz.diabetes.org.br)
5. **Conceitos de Razão Insulina/Carboidrato (ICR), Fator de Sensibilidade (FSI) e IOB (`DIA 4h`):**
   Walsh J, Roberts R. *Pumping Insulin: Everything You Need to Succeed on an Insulin Pump.* Torrey Pines Press.
6. **Classificação Adulta do Índice de Massa Corporal (`IMC`):**
   Organização Mundial da Saúde (OMS / WHO). *Body Mass Index (BMI) Recommendations for Adults.* [who.int](https://www.who.int/europe/news-room/fact-sheets/item/a-healthy-lifestyle---who-recommendations)
7. **Privação de Sono, Exercício Físico e Resposta Glicêmica:**
   Donga E, et al. *A single night of partial sleep deprivation induces insulin resistance.* **J Clin Endocrinol Metab.** 2010;95(6):2963–2968; Colberg SR, et al. *Physical Activity/Exercise and Diabetes: A Position Statement of the ADA.* **Diabetes Care.** 2016;39(11):2065–2079.
8. **Base Nutricional Brasileira para RAG Local:**
   NEPA — Núcleo de Estudos e Pesquisas em Alimentação / UNICAMP. *Tabela Brasileira de Composição de Alimentos (TACO), 4ª Edição revisada e ampliada.*
