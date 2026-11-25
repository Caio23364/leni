<div align="center">

# 🧠 Métricas Clínicas, Motores e Análises

**Guia completo explicando cada cálculo metabólico, regra clínica, detector de padrões e modelo preditivo do Leni (`app.leni.health`) — dividido sempre em dois tópicos: explicação leiga intuitiva e detalhamento técnico-matemático completo com fontes de saúde.**

<p>
  <a href="ENGINES_AND_ANALYTICS.md"><img src="https://img.shields.io/badge/🇺🇸_English-Read-2A2D36?style=for-the-badge" alt="English" /></a>
  <a href="ENGINES_AND_ANALYTICS.pt-BR.md"><img src="https://img.shields.io/badge/🇧🇷_Português_(BR)-Ativo-F5A623?style=for-the-badge" alt="Português (BR)" /></a>
  <a href="ARCHITECTURE_AND_MODULES.pt-BR.md"><img src="https://img.shields.io/badge/⚙️_Arquitetura_%26_Módulos-Ler-2A2D36?style=for-the-badge" alt="Arquitetura e Módulos" /></a>
  <a href="../README.pt-BR.md"><img src="https://img.shields.io/badge/📚_Central_Docs-Índice-2A2D36?style=for-the-badge" alt="Central Docs" /></a>
  <a href="../../README.pt-BR.md"><img src="https://img.shields.io/badge/📖_README-Voltar-0EA5E9?style=for-the-badge" alt="README" /></a>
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
8. [Índice de Risco Glicêmico (`GRI` + Zonas A–E) e Tempo no Alvo Estrito (`TITR 70–140 mg/dL`)](#8-índice-de-risco-glicêmico-gri--zonas-ae-e-tempo-no-alvo-estrito-titr-70140-mgdl)
9. [Fontes Médicas e Referências Científicas](#9-fontes-médicas-e-referências-científicas)

---

## 1. Tempo no Alvo e Zonas Glicêmicas (`TIR`, `TBR`, `TAR`)

### 🟢 Explicação Leiga
Imagine a sua glicemia como dirigir um carro em uma estrada dentro de uma faixa segura (por padrão entre **70 e 180 mg/dL**):
- **TIR (Tempo no Alvo / Verde):** A porcentagem do dia em que sua glicose ficou tranquila dentro da faixa segura. Para a maioria dos adultos com diabetes (fora da gestação), o objetivo clínico recomendado é passar **mais de 70% do dia** nessa faixa (cerca de 16h48min ou mais por dia).
- **TBR (Abaixo do Alvo / Vermelho):** Quanto tempo passou baixo demais (hipoglicemia abaixo de **70 mg/dL**, ou hipoglicemia clinicamente grave abaixo de **54 mg/dL**). Mesmo quedas curtas importam porque trazem risco imediato de mal-estar.
- **TAR (Acima do Alvo / Âmbar):** Quanto tempo ficou alta demais (hiperglicemia acima de **180 mg/dL**, ou severa acima de **250 mg/dL**).

Diferente da Hemoglobina Glicada (HbA1c) de laboratório — que mistura picos altos e quedas baixas numa única média de 3 meses —, o TIR mostra se você atingiu aquela média de forma suave ou numa "montanha-russa" perigosa.

### 🔬 Explicação Detalhada (Técnica & Matemática)
Calculado em [`AnalyticsEngine.calculateMetrics`](../../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt#L27-L68) sobre uma **janela móvel de 14 dias** (`Instant.now().minus(14, ChronoUnit.DAYS)` em `MetabolicRepositoryImpl.getDashboard`).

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
Implementado em [`AnalyticsEngine.calculateMetrics`](../../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt#L48-L67):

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
- **Modelo Linear de Decaimento Configurável (`DIA` do usuário & Pré-Misturadas)** ([`AnalyticsEngine.calculateActiveInsulin`](../../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt) & [`InsulinCatalog`](../../android/app/src/main/java/com/libre/metabolic/domain/model/InsulinCatalog.kt)):
  - Suporta **18 formulações clínicas** pesquisáveis em Guia → Insulinas (Basais: `NPH`, `Glargina U100/U300`, `Detemir`, `Degludeca`, `Icodec semanal 7d`; Rápidas/Ultrarrápidas: `Regular`, `Lispro`, `Lyumjev`, `Asparte`, `Glulisina`, `Fiasp`, `Afrezza inalável`; Pré-Misturadas: `Humulin/Novolin 70/30`, `NovoMix 30`, `Humalog Mix 25/50`, `Ryzodeg 70/30`).
  - Consulta `insulin_events` na janela configurada pelo usuário (`DIA`, padrão `240.0 min`, limitado a `60..480` min) e considera insulina `Rápida` (`fração = 1.0`) e `Pré-mistura` (`U_efetiva = U_k × rapidFraction`, ex.: `0.30` na NovoMix 30 / Ryzodeg 70/30), ignorando insulina `Basal` pura no cálculo de IOB.
  - Para cada dose $U_k$ (ou $U_k \cdot f_{\text{rápida}}$) registrada há $\Delta t_k \in [0, \text{DIA}]$ minutos:

```math
\text{IOB} = \sum_{k} U_k \cdot \left(1 - \frac{\Delta t_k}{\text{DIA}}\right), \qquad \text{Tempo Restante} = \max_k (\text{DIA} - \Delta t_k)
```

  - Arredondado a 2 casas decimais (`(active * 100.0).roundToInt() / 100.0`).
- **Estimativa Educacional de Bolus** ([`ToolsViewModel.calculateBolusEstimate`](../../android/app/src/main/java/com/libre/metabolic/ui/screens/tools/ToolsViewModel.kt)):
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

- **Estimador de Duração da Caneta/Ampola e Consumo Mensal** ([`AnalyticsEngine.calculateInsulinConsumption`](../../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt)):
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
- **Detecção de Lag Time** ([`AnalyticsEngine.checkLagTime`](../../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt)):
  Usa a leitura mais recente $(t_n, x_n)$ e a leitura de referência anterior $(t_b, x_b)$ separada por $\Delta t_{\min} \in [4, 60]$ minutos (com fallback para $[1, 4)$ min se não houver mais espaçadas, eliminando ruído sub-minuto e lacunas obsoletas $> 60$ min):

```math
\text{RoC} = \frac{x_n - x_b}{\Delta t_{\min}} \quad (\text{mg/dL/min}), \qquad \text{Alerta de Lag} = \bigl(|\text{RoC}| \ge 2.0\bigr)
```

- **Trajetória Exponencial Amortecida & Banda de Incerteza Difusiva** ([`AnalyticsEngine.generatePredictionCloud`](../../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt)):
  Chamado por `MetabolicRepositoryImpl.getChartData()` usando o `CV%` das últimas 12 leituras e a `RoC` atual. Para cada passo $i \in \{1..6\}$ em $m = 10i$ minutos futuros, taxa limitada $r = \text{clamp}(\text{RoC}, -2.0, +2.0)$ e volatilidade limitada $\sigma = \text{clamp}(\text{CV}, 10.0, 60.0) / 100.0$ ($\tau = 30.0\text{ min}$), o desvio do erro cresce com $\sqrt{t}$:

```math
\Delta(m) = r \cdot 30.0 \cdot \left(1 - e^{-m / 30.0}\right), \qquad \hat{y}(m) = \text{clamp}\bigl(x_n + \Delta(m),\; 20.0,\; 650.0\bigr)
```

```math
\text{spread}(i) = \hat{y}(10i) \cdot \sigma \cdot \sqrt{\frac{i}{6.0}}, \qquad \text{Faixa}(i) = \bigl[\max(20.0,\; \hat{y} - \text{spread}),\; \min(650.0,\; \hat{y} + \text{spread})\bigr]
```

---

## 5. Sequências (Streaks), Totais Diários e Downsampling do Gráfico

### 🟢 Explicação Leiga
- **Sequências (Streaks):** Mostra duas conquistas motivadoras — há quanto tempo seguido você está dentro da faixa alvo agora (`Raia TIR`) e quantos dias consecutivos fechou com **$\ge 70\%$ de Tempo no Alvo**.
- **Gráfico Rápido Sem Perder Nenhum Pico:** Mesmo com centenas de leituras em `7d` (`~2.016` pontos de 5 em 5 min), o Leni reduz a série para no máximo **120 pontos** ao desenhar — mas sempre preservando o maior pico e a menor queda de cada pedaço do dia para nunca esconder uma hipo ou hiperglicemia visualmente!

### 🔬 Explicação Detalhada (Técnica & Matemática)
- **Métricas Avançadas** ([`AnalyticsEngine.calculateAdvancedMetrics`](../../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt#L70-L129)):
  - `tirStreakFormatted`: Percorre da leitura mais recente para trás até sair de $[T_{\min}, T_{\max}]$ (`Xh Ym` ou `Ym`).
  - `daysTir70Streak`: Agrupa por data local (`yyyy-MM-dd`), percorre em ordem decrescente e conta dias consecutivos com $\text{TIR}_{\text{dia}} \ge 70.0\%$.
  - `highs24h` / `lows24h`, `exact100Count` (7d) e `totalCarbs` / `totalInsulin` desde a meia-noite local (`LocalDate.now().atStartOfDay()`).
- **Downsampling com Preservação de Extremos** ([`downsampleReadings`](../../android/app/src/main/java/com/libre/metabolic/ui/components/GlucoseChart.kt#L55-L85)):
  Se $|\text{readings}| > 120$, divide o miolo em $(120 - 2)/2 = 59$ blocos, mantém o 1º e último pontos globais e preserva **ambos** `minBy { value }` e `maxBy { value }` em ordem cronológica em cada bloco ($O(N)$ sem alocações por frame no `Canvas`).

---

## 6. Motor de Padrões e Correlações Fisiológicas (`PatternEngine`)

### 🟢 Explicação Leiga
A glicose não reage apenas à comida e à insulina — **noites mal dormidas, treinos intensos e estresse físico** também mexem muito com os números.
1. **Modo Aprendizado Inicial (48h):** Ao começar a usar o Leni, o motor observa seus primeiros dados por **48 horas** antes de emitir alertas heurísticos, evitando palpites apressados com poucos dados.
2. **Perguntas Contextuais Inteligentes (após 48h):** Usando uma janela de **72 horas**, o Leni identifica situações reais (ex.: *"Sua glicemia subiu rápido — comeu algo ou foi estresse?"*, *"Detectei 30+ min de treino e glicose < 95 mg/dL: atenção à hipo tardia"*) e oferece chips de resposta rápida.
3. **Botão "Ver aviso novamente":** Cada aviso emitido fica salvo na tabela de eventos com `alertPrompt`, permitindo reabrir exatamente a pergunta ou alerta original na lista *Últimos Eventos*.

### 🔬 Explicação Detalhada (Técnica & Matemática)
Executado em `Dispatchers.IO` em [`PatternEngine.getAllInsights`](../../android/app/src/main/java/com/libre/metabolic/domain/engine/PatternEngine.kt#L20-L303) sobre os últimos **72h** de glicose/refeições/insulinas + **24h** de `PhysiologicalContext` do Health Connect (limitado a `takeLast(3)` cards ativos):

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
- **Cálculo de IMC** ([`MetabolicProfile.bmi`](../../android/app/src/main/java/com/libre/metabolic/domain/model/Models.kt#L103-L111)):
  - Validações: `weight > 0.0` kg e `heightCm > 40.0` cm (com normalização automática de metros → cm na entrada/Health Connect se $h \le 3.0$).

```math
\text{IMC} = \frac{\text{peso}_{\text{kg}}}{(\text{altura}_{\text{cm}} / 100)^2} \quad (\text{arredondado a 1 casa decimal})
```
  - **Faixas OMS para Adultos** (`MetricsScreen.kt` / `SettingsScreen.kt`):
    - `< 18.5`: Abaixo do peso
    - `18.5 – 24.9`: Peso normal
    - `25.0 – 29.9`: Sobrepeso
    - `≥ 30.0`: Obesidade
- **Relatório PDF AGP Nativo** ([`AgpPdfExporter.kt`](../../android/app/src/main/java/com/libre/metabolic/data/local/AgpPdfExporter.kt)):
  Usa `android.graphics.pdf.PdfDocument` (A4 `595×842 pt`) em `Dispatchers.IO` com barra visual TBR/TIR/TAR, métricas AGP (14d), sequências, totais de carbs/insulina, perfil/IMC e compartilhamento seguro via `FileProvider`.

---

## 8. Índice de Risco Glicêmico (`GRI` + Zonas A–E) e Tempo no Alvo Estrito (`TITR 70–140 mg/dL`)

### 🟢 Explicação Leiga
- **GRI (*Glycemia Risk Index* — Nota Única de Risco `0–100`):** O Tempo no Alvo tradicional trata qualquer valor fora de 70–180 mg/dL de forma parecida, mas na vida real uma hipoglicemia severa abaixo de **54 mg/dL** traz risco muito mais imediato do que 190 mg/dL! Validado por Klonoff et al. (2023) com 330 especialistas internacionais em diabetes, o **GRI** condensa altas e baixas em uma nota de **0 (melhor controle) a 100 (maior risco)**, pesando muito mais hipoglicemias perigosas (`< 54` e `54–69 mg/dL`) e hiperglicemias severas (`> 250 mg/dL`). Quanto menor, melhor:
  - **Zona A (`0–20`):** Excelente controle com baixíssimo risco
  - **Zona B (`21–40`):** Bom controle geral
  - **Zona C (`41–60`):** Risco moderado — atenção para suavizar extremos
  - **Zona D (`61–80`) / Zona E (`81–100`):** Risco elevado — vale revisar extremos com seu endocrinologista
- **TITR (*Time in Tight Range* — `70–140 mg/dL`):** Mede a porcentagem do tempo em que a glicose permaneceu na faixa estreita de **normoglicemia fisiológica** (semelhante a quem não tem diabetes). Estudos recentes (2024–2025) mostram que o TITR diferencia a qualidade real do controle mesmo quando o TIR clássico (`70–180`) já está acima de 70%, tendo como meta moderna **$> 50\%$** com uso de terapias e sensores atuais.

### 🔬 Explicação Detalhada (Técnica & Matemática)
Calculado em [`AnalyticsEngine.calculateMetrics`](../../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt) e exibido em [`MetricsScreen`](../../android/app/src/main/java/com/libre/metabolic/ui/screens/metrics/MetricsScreen.kt), [`AgpPdfExporter`](../../android/app/src/main/java/com/libre/metabolic/data/local/AgpPdfExporter.kt) e no Copiloto IA Gemini:

- **Tempo no Alvo Estrito (`TITR`):**

```math
\text{TITR (\%)} = \frac{|\{x_i : 70.0 \le x_i \le 140.0\}|}{N} \times 100
```

- **Glycemia Risk Index (`GRI`, Klonoff et al. 2023, `PMC10012056`):**
  Sejam $\text{VLow} = \%\text{ leituras} < 54.0$, $\text{Low} = \%\text{ leituras} \in [54.0, 70.0)$, $\text{High} = \%\text{ leituras} \in (180.0, 250.0]$ e $\text{VHigh} = \%\text{ leituras} > 250.0$:

```math
\text{GRI} = \min\Bigl(100.0,\; (3.0 \times \text{VLow}) + (2.4 \times \text{Low}) + (1.6 \times \text{VHigh}) + (0.8 \times \text{High})\Bigr)
```

  - **Quintis de Risco Clínico:** Zona `A` (`0–20`), Zona `B` (`>20–40`), Zona `C` (`>40–60`), Zona `D` (`>60–80`), Zona `E` (`>80–100`).
  - Observação: O GRI utiliza sempre os cortes clínicos padronizados internacionais (`<54`, `54..<70`, `>180..250`, `>250 mg/dL`) independentemente de metas visuais customizadas, garantindo comparabilidade fiel com ensaios clínicos (`r = -0,92` vs. TIR).

---

## 9. Fontes Médicas e Referências Científicas

*(Artigos open-access consultados via **Europe PMC**: consulte os termos em https://europepmc.org/ e verifique sempre a licença específica de cada artigo antes de redistribuir.)*

1. **Consenso Internacional ATTD sobre Tempo no Alvo (`TIR`, `TBR`, `TAR`, `CV ≤ 36%`):**
   Battelino T, Danne T, Bergenstal RM, et al. *Clinical Targets for Continuous Glucose Monitoring Data Interpretation: Recommendations From the International Consensus on Time in Range.* **Diabetes Care.** 2019;42(8):1593–1603. DOI: [10.2337/dci19-0028](https://doi.org/10.2337/dci19-0028) • [Europe PMC (PMC6973648)](https://europepmc.org/article/PMC/PMC6973648)
2. **Glycemia Risk Index (`GRI = 3.0·VLow + 2.4·Low + 1.6·VHigh + 0.8·High`, Zonas A–E):**
   Klonoff DC, Wang J, Rodbard D, et al. *A Glycemia Risk Index (GRI) of Hypoglycemia and Hyperglycemia for Continuous Glucose Monitoring Validated by Clinician Ratings.* **J Diabetes Sci Technol.** 2023. DOI: [10.1177/19322968221085273](https://doi.org/10.1177/19322968221085273) • [Europe PMC (PMC10012056)](https://europepmc.org/article/PMC/PMC10012056)
3. **Validação do GRI em Ensaios Clínicos Randomizados (WISDM & DIAMOND) e Relação com Variabilidade:**
   *Performance of the Glycemia Risk Index in Evaluating Clinical Outcomes...* **J Diabetes Sci Technol.** 2023. DOI: [10.1177/19322968211072711](https://doi.org/10.1177/19322968211072711) • [Europe PMC (PMC10091421)](https://europepmc.org/article/PMC/PMC10091421); *Impact of glucose variability on the assessment of the glycemia risk index (GRI)...* **Endocrine.** 2023. DOI: [10.1007/s12020-023-03511-7](https://doi.org/10.1007/s12020-023-03511-7) • [Europe PMC (PMC10618378)](https://europepmc.org/article/PMC/PMC10618378)
4. **Tempo no Alvo Estrito (`TITR`, 70–140 mg/dL), Mortalidade Cardiovascular e Meta (`>50%`):**
   *Impact of time in tight range on all-cause and cardiovascular mortality in type 2 diabetes: A prospective cohort study* (n=6.061, mediana 10,9 anos). **Diabetes Obes Metab.** 2025. DOI: [10.1111/dom.16212](https://doi.org/10.1111/dom.16212) • [Europe PMC (PMC11885067)](https://europepmc.org/article/PMC/PMC11885067); *Utility of time in tight range (TITR)...* **Endocrine.** 2024. DOI: [10.1007/s12020-024-03881-6](https://doi.org/10.1007/s12020-024-03881-6) • [Europe PMC (PMC11489309)](https://europepmc.org/article/PMC/PMC11489309); *Using Time in Tight Glucose Range as a Health-Promoting Strategy...* **Diabetes Care.** 2025. DOI: [10.2337/dci24-0058](https://doi.org/10.2337/dci24-0058) • [Europe PMC (PMC11664192)](https://europepmc.org/article/PMC/PMC11664192)
5. **Indicador de Gestão da Glicose (`GMI = 3,31 + 0,02392 × média mg/dL`):**
   Bergenstal RM, Beck RW, Close KL, et al. *Glucose Management Indicator (GMI): A New Term for Estimating A1C From Continuous Glucose Monitoring.* **Diabetes Care.** 2018;41(11):2275–2280. DOI: [10.2337/dc18-1581](https://doi.org/10.2337/dc18-1581)
6. **Metas Glicêmicas, Insulina Ativa (`IOB`) e Limites de Hipoglicemia:**
   American Diabetes Association (ADA). *Standards of Care in Diabetes.* [diabetesjournals.org/care](https://diabetesjournals.org/care); Sociedade Brasileira de Diabetes (SBD). [diretriz.diabetes.org.br](https://diretriz.diabetes.org.br); *Dynamic Rule-Based Algorithm to Tune Insulin-on-Board Constraints...* **J Healthc Eng.** 2020. DOI: [10.1155/2020/1414597](https://doi.org/10.1155/2020/1414597) • [Europe PMC (PMC7201789)](https://europepmc.org/article/PMC/PMC7201789)
7. **Classificação OMS do IMC, Fisiologia do Sono/Exercício e Tabela TACO:**
   Organização Mundial da Saúde (OMS); Donga E et al. *J Clin Endocrinol Metab.* 2010;95(6):2963–2968; Colberg SR et al. *Diabetes Care.* 2016;39(11):2065–2079; NEPA/UNICAMP *TACO 4ª Edição*.
