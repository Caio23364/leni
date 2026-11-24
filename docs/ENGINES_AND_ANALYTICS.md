<div align="center">

# 🧠 Clinical Metrics, Engines & Analyses

**Deep-dive guide explaining every metabolic calculation, clinical rule, pattern detector, and prediction model inside Leni (`app.leni.health`) — written in two tracks: accessible everyday intuition and exact mathematical/engineering specifications with clinical references.**

<p>
  <a href="ENGINES_AND_ANALYTICS.md"><img src="https://img.shields.io/badge/🇺🇸_English-Active-F5A623?style=for-the-badge" alt="English" /></a>
  <a href="ENGINES_AND_ANALYTICS.pt-BR.md"><img src="https://img.shields.io/badge/🇧🇷_Português_(BR)-Ler-2A2D36?style=for-the-badge" alt="Português (BR)" /></a>
  <a href="ARCHITECTURE_AND_MODULES.md"><img src="https://img.shields.io/badge/⚙️_Architecture_%26_Modules-Read-2A2D36?style=for-the-badge" alt="Architecture & Modules" /></a>
  <a href="../README.md"><img src="https://img.shields.io/badge/📖_README-Back-0EA5E9?style=for-the-badge" alt="README" /></a>
</p>

> ⚠️ **Educational Notice:** All calculations, predictions, and pattern prompts described below are strictly **informational and educational**. They organize personal glucose data based on international diabetes guidelines and do not replace clinical judgment or medical prescriptions.

</div>

---

## 📑 Table of Contents

1. [Time in Range & Glycemic Zones (`TIR`, `TBR`, `TAR`)](#1-time-in-range--glycemic-zones-tir-tbr-tar)
2. [Mean Glucose, Glycemic Variability (`CV%`) & Estimated `GMI`](#2-mean-glucose-glycemic-variability-cv--estimated-gmi)
3. [Active Insulin (`IOB`) & Bolus Calculator](#3-active-insulin-iob--bolus-calculator)
4. [CGM vs. Blood Lag Time & 60-Minute Prediction Cloud](#4-cgm-vs-blood-lag-time--60-minute-prediction-cloud)
5. [Streaks, Daily Totals & Curve Downsampling](#5-streaks-daily-totals--curve-downsampling)
6. [Pattern Engine & Physiological Correlations (`PatternEngine`)](#6-pattern-engine--physiological-correlations-patternengine)
7. [Metabolic Profile, BMI (`kg/m²`) & Native AGP PDF](#7-metabolic-profile-bmi-kgm²--native-agp-pdf)
8. [Clinical & Scientific References](#8-clinical--scientific-references)

---

## 1. Time in Range & Glycemic Zones (`TIR`, `TBR`, `TAR`)

### 🟢 Layman's Explanation
Imagine your glucose is like driving a car on a highway inside a safe lane (by default **70 to 180 mg/dL**):
- **TIR (Time in Range / Green):** The percentage of the day your glucose stayed safely inside the lane. For most non-pregnant adults with diabetes, clinical guidelines aim for **more than 70%** of the day in range (over ~16 hours and 48 minutes per day).
- **TBR (Time Below Range / Red):** How much time you spent too low (hypoglycemia: below **70 mg/dL**, or clinically serious below **54 mg/dL**). Even short dips matter because low blood sugar causes immediate symptoms and safety risks.
- **TAR (Time Above Range / Amber):** How much time you spent too high (hyperglycemia: above **180 mg/dL**, or severe above **250 mg/dL**).

Unlike a traditional 3-month lab blood test (HbA1c), which blends highs and lows into one average, TIR shows whether you achieved that average smoothly or by swinging between dangerous highs and lows.

### 🔬 Detailed Technical & Mathematical Breakdown
Implemented in [`AnalyticsEngine.calculateMetrics`](../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt#L27-L68) over a **14-day rolling window** (`Instant.now().minus(14, ChronoUnit.DAYS)` in `MetabolicRepositoryImpl.getDashboard`).

- **Sensor vs. Capillary Isolation:**
  - `GlucoseDao.getReadingsSince(since)` excludes manual capillary entries (`isCalibration = 1`) and sensor errors (`isError = 1`) so fingerstick calibrations do not skew continuous CGM zone percentages.
  - **Capillary-Only Fallback:** If the user has no CGM readings in the 14-day window (`cgmReadings.ifEmpty`), `MetabolicRepositoryImpl` seamlessly switches to `getAllValidReadingsSince(since)` so fingerstick-only users still get TIR, TBR, TAR, CV, GMI, streaks, and AGP reports.
- **Zone Formulas** (for $N$ valid readings $> 0$, non-NaN, with configurable user targets $T_{\min} = 70.0$, $T_{\max} = 180.0$):

```math
\text{TIR (\%)} = \frac{|\{x_i : T_{\min} \le x_i \le T_{\max}\}|}{N} \times 100
```

```math
\text{TBR (\%)} = \frac{|\{x_i : x_i < T_{\min}\}|}{N} \times 100, \qquad \text{Severe Hypo (\%)} = \frac{|\{x_i : x_i < 54.0\}|}{N} \times 100
```

```math
\text{TAR (\%)} = \frac{|\{x_i : x_i > T_{\max}\}|}{N} \times 100, \qquad \text{Severe Hyper (\%)} = \frac{|\{x_i : x_i > 250.0\}|}{N} \times 100
```

- **Clinical Consensus Targets (ATTD / ADA):** TIR $> 70\%$, TBR $< 4\%$ (`< 70 mg/dL`), Level 2 Hypo $< 1\%$ (`< 54 mg/dL`), TAR $< 25\%$ (`> 180 mg/dL`), Level 2 Hyper $< 5\%$ (`> 250 mg/dL`). Values are rounded to 1 decimal place (`(v * 10.0).roundToInt() / 10.0`).

---

## 2. Mean Glucose, Glycemic Variability (`CV%`) & Estimated `GMI`

### 🟢 Layman's Explanation
- **Mean Glucose:** Your simple average blood sugar across the last 14 days.
- **CV% (Coefficient of Variation):** Measures how much your glucose "rollercoasters." Two people can both average 140 mg/dL — one staying flat between 110 and 170 mg/dL (low CV, calm ride), and another bouncing between 50 and 290 mg/dL (high CV, bumpy rollercoaster). Staying at or below **36%** means stable control with far fewer sudden lows.
- **GMI (Glucose Management Indicator):** Think of GMI as an "estimated lab A1c" calculated directly from your 14-day average sensor glucose. Because individual red blood cells live different lifespans, your real lab HbA1c can still differ slightly from your GMI.

### 🔬 Detailed Technical & Mathematical Breakdown
Computed in [`AnalyticsEngine.calculateMetrics`](../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt#L48-L67):

- **Sample Mean ($\bar{x}$) & Sample Standard Deviation ($s$):**

```math
\bar{x} = \frac{1}{N}\sum_{i=1}^{N} x_i, \qquad s = \begin{cases} \sqrt{\frac{1}{N-1}\sum_{i=1}^{N}(x_i - \bar{x})^2} & \text{if } N > 1 \\ 0 & \text{if } N = 1 \end{cases}
```

- **Coefficient of Variation (`CV%`):**

```math
\text{CV (\%)} = \frac{s}{\bar{x}} \times 100
```

Clinical stability threshold per International Consensus: $\text{CV} \le 36\%$ (`Estável` / `Stable` vs. high variability).

- **Glucose Management Indicator (`GMI%`):** Exact empirical regression from Bergenstal et al. (*Diabetes Care*, 2018):

```math
\text{GMI (\%)} = 3.31 + (0.02392 \times \bar{x}_{\text{mg/dL}})
```

---

## 3. Active Insulin (`IOB`) & Bolus Calculator

### 🟢 Layman's Explanation
- **Active Insulin (IOB — Insulin on Board):** Rapid-acting insulin does not work instantly and vanish — it keeps lowering blood sugar over its duration of action (commonly **3 to 5 hours**, configurable to your exact insulin in **Tools → Insulins**). If you took 4 units an hour ago, most of it is still actively working in your body! Showing remaining IOB protects against **"insulin stacking"** (taking a second correction dose on top of insulin that hasn't finished working yet, which can trigger delayed hypoglycemia).
- **Bolus Calculator:** Combines two simple pieces — insulin to cover the **carbohydrates** you are about to eat (`Meal Bolus`) plus any extra insulin needed to bring high blood sugar down to your target (`Correction Bolus`) — **minus your remaining Active Insulin** so you don't double-dose!

### 🔬 Detailed Technical & Mathematical Breakdown
- **Configurable Linear IOB Decay Model** ([`AnalyticsEngine.calculateActiveInsulin`](../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt)):
  - Queries `insulin_events` over the user's configured rapid insulin duration (`DIA`, default `240.0 minutes`, clamped `60..480` min).
  - Filters strictly for rapid/bolus entries (`type.equals("Rápida", ignoreCase = true)`) — long-acting/basal doses are excluded from bolus IOB.
  - For each bolus dose $U_k$ administered $\Delta t_k \in [0, \text{DIA}]$ minutes ago:

```math
\text{IOB} = \sum_{k} U_k \cdot \left(1 - \frac{\Delta t_k}{\text{DIA}}\right), \qquad \text{Duration Left} = \max_k (\text{DIA} - \Delta t_k)
```

  - Rounded to 2 decimal places (`(active * 100.0).roundToInt() / 100.0`).
- **Educational Bolus Estimator** ([`ToolsViewModel.calculateBolusEstimate`](../android/app/src/main/java/com/libre/metabolic/ui/screens/tools/ToolsViewModel.kt)):
  Given carbs $C$ (g), Insulin-to-Carb Ratio $\text{ICR} \ge 1.0$ (g/U), Insulin Sensitivity / Correction Factor $\text{FSI} \ge 1.0$ (mg/dL per U), current glucose $G$, target glucose $G_{\text{target}}$, and active insulin $\text{IOB}$:

```math
B_{\text{meal}} = \frac{C}{\max(\text{ICR}, 1.0)}
```

```math
B_{\text{raw\_corr}} = \begin{cases} \frac{G - G_{\text{target}}}{\max(\text{FSI}, 1.0)} & \text{if } G \text{ is present and } G > G_{\text{target}} \\ 0 & \text{otherwise} \end{cases}
```

```math
B_{\text{corr}} = \max(0.0,\; B_{\text{raw\_corr}} - \text{IOB}), \qquad B_{\text{total}} = B_{\text{meal}} + B_{\text{corr}}
```

  Note: IOB only offsets **correction** insulin and clamps at zero (`max(0.0, rawCorr - activeInsulin)`) so previously logged insulin never erases coverage for fresh meal carbohydrates, while `isHighDoseWarning = totalBolus >= 15.0` triggers a UI double-check banner.

- **Pen / Vial Lifespan & Monthly Consumption Estimator** ([`AnalyticsEngine.calculateInsulinConsumption`](../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt)):
  Over up to 30 observed days (`D` in `1..30`) with average daily dose `avgDailyUnits` and container size `U_pen` (e.g., `300U` pen or `1000U` vial):

```math
\text{Days per Pen} = \frac{U_{\text{pen}}}{\text{Avg Daily Units}}, \qquad \text{Containers / Month} = \frac{\text{Avg Daily Units} \times 30}{U_{\text{pen}}}
```

  If the user marks when a new pen/vial was opened (`openedAtEpochMs`), remaining units equal `max(0, U_pen - unitsUsedSinceOpened)` and remaining days equal `remainingUnits / avgDailyUnits`.

---

## 4. CGM vs. Blood Lag Time & 60-Minute Prediction Cloud

### 🟢 Layman's Explanation
- **Interstitial Lag Time:** CGM sensors measure glucose in the fluid *between* cells (interstitial fluid), not directly inside a vein. When blood sugar rises or crashes very quickly, the sensor trails real blood sugar by roughly **5 to 15 minutes** — like seeing a train just after it passed a bridge. When Leni sees glucose changing fast ($\ge 2$ mg/dL per minute), it warns you that a fingerstick blood test may differ from the sensor reading.
- **Prediction Cloud:** Over the next **60 minutes** (drawn every 10 minutes), Leni projects where your glucose is heading based on your current speed, gradually slowing the slope down (assuming trends don't sprint in a straight line forever) and widening a shaded uncertainty fan based on how volatile (`CV%`) your glucose has been lately.

### 🔬 Detailed Technical & Mathematical Breakdown
- **Lag Time Detection** ([`AnalyticsEngine.checkLagTime`](../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt#L131-L143)):
  Uses the last two chronological readings $(t_{n-1}, x_{n-1})$ and $(t_n, x_n)$ where $\Delta t_{\min} = (t_n - t_{n-1})/60000 > 0$:

```math
\text{RoC} = \frac{x_n - x_{n-1}}{\Delta t_{\min}} \quad (\text{mg/dL/min}), \qquad \text{Lag Warning} = \bigl(|\text{RoC}| \ge 2.0\bigr)
```

- **Exponentially Damped Trajectory & Uncertainty Cloud** ([`AnalyticsEngine.generatePredictionCloud`](../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt#L145-L166)):
  Invoked in `MetabolicRepositoryImpl.getChartData()` using the recent 12-reading $\text{CV\%}$ and current $\text{RoC}$. For horizon steps $i \in \{1..6\}$ at $m = 10i$ minutes ahead, clamped rate $r = \text{clamp}(\text{RoC}, -2.0, +2.0)$, and variance floor $\sigma = \max(\text{CV}, 10.0) / 100.0$ ($\tau = 30.0\text{ min}$):

```math
\Delta(m) = r \cdot 30.0 \cdot \left(1 - e^{-m / 30.0}\right), \qquad \hat{y}(m) = \max\bigl(20.0,\; x_n + \Delta(m)\bigr)
```

```math
\text{spread}(i) = \hat{y}(10i) \cdot \sigma \cdot \left(\frac{i}{6.0}\right), \qquad \text{Band}(i) = \bigl[\max(20.0,\; \hat{y} - \text{spread}),\; \hat{y} + \text{spread}\bigr]
```

---

## 5. Streaks, Daily Totals & Curve Downsampling

### 🟢 Layman's Explanation
- **Streaks:** Shows two positive milestones — how long your glucose has currently stayed inside your target range without dipping or spiking (`Raia TIR`), and how many consecutive calendar days you hit the clinical goal of **$\ge 70\%$ Time in Range**.
- **Smooth Charting Without Lag:** Even if your sensor records hundreds of points over 7 days (`~2,016` points at 5-min intervals), Leni intelligently shrinks the series to at most **120 points** before drawing on screen — while always keeping every peak and valley so no high spike or low dip ever gets smoothed away!

### 🔬 Detailed Technical & Mathematical Breakdown
- **Advanced Metrics** ([`AnalyticsEngine.calculateAdvancedMetrics`](../android/app/src/main/java/com/libre/metabolic/domain/engine/AnalyticsEngine.kt#L70-L129)):
  - `tirStreakFormatted`: Walks newest-to-oldest until a reading falls outside $[T_{\min}, T_{\max}]$ and formats elapsed duration (`Xh Ym` or `Ym`).
  - `daysTir70Streak`: Groups readings by local calendar date (`yyyy-MM-dd`), iterates descending from today, and counts consecutive days where $\text{TIR}_{\text{day}} \ge 70.0\%$.
  - `highs24h` / `lows24h`, `exact100Count` (7d), and `totalCarbs` / `totalInsulin` since local midnight (`LocalDate.now().atStartOfDay()`).
- **Peak/Valley-Preserving Downsampling** ([`downsampleReadings`](../android/app/src/main/java/com/libre/metabolic/ui/components/GlucoseChart.kt#L55-L85)):
  When $|\text{readings}| > 120$, divides the interior series into $(120 - 2)/2 = 59$ buckets, preserves first & last readings, and keeps **both** the local `minBy { value }` and `maxBy { value }` ordered chronologically inside every bucket ($O(N)$ pass, zero hidden extrema).

---

## 6. Pattern Engine & Physiological Correlations (`PatternEngine`)

### 🟢 Layman's Explanation
Glucose doesn't only respond to food and insulin — **poor sleep, intense exercise, and physical stress** all push glucose up or down behind the scenes.
1. **First 48h Learning Mode:** When you first install Leni, it won't spam guesses right away. During the first **48 hours** of data, it shows a calm learning banner while collecting baseline glucose, meal, and sleep data.
2. **Smart Check-Ins (After 48h):** Once it has enough context (analyzing a **72-hour** window), Leni watches for real-life patterns and asks helpful quick-tap questions (e.g., *"Your glucose jumped fast — did you eat something, feel stressed, or exercise?"* or *"You worked out for 30+ min and your glucose is below 95 — watch out for delayed lows!"*).
3. **Replayable Notices:** Every warning or answer is saved in **Recent Events**, where a **"View notice again"** button lets you re-read the exact prompt later.

### 🔬 Detailed Technical & Mathematical Breakdown
Executed on `Dispatchers.IO` inside [`PatternEngine.getAllInsights`](../android/app/src/main/java/com/libre/metabolic/domain/engine/PatternEngine.kt#L20-L303) over the last **72 hours** of glucose/meals/insulins + **24 hours** of Health Connect `PhysiologicalContext` (bounded to `takeLast(3)` active cards):

| Detector Method | Window / Trigger Condition | Output & Clinical Rationale |
| --- | --- | --- |
| **48h Learning Mode** | `Duration.between(first, last).toHours() < 48L` | Suppresses premature heuristic guesses until ≥48h of observation span exists |
| `detectUnexpectedPeaks` | $O(N)$ monotonic deque sliding window (`30 min`); reading within last `3h` has `value - windowMin >= 40.0 mg/dL` AND no logged meal in `[t - 60 min, t]` | Flags rapid glycemic excursion possibly caused by unlogged food, stress, or hidden carbs |
| `detectPostprandialHypo` | Rapid insulin within last `6h` followed by reading `< 70.0 mg/dL` inside `[t_ins, t_ins + 3h]` | Alerts to possible over-correction or overly aggressive sensitivity/ICR |
| `detectDelayedBolus` | Rapid insulin within last `4h` where reading at bolus (`[t_ins - 15 min, t_ins]`) was already `> 180.0 mg/dL` | Distinguishes correction dose vs. late meal pre-bolus |
| `detectMissedBolus` | Meal $\ge 15\text{g}$ carbs within last `5h` with zero rapid insulin inside `[t_meal - 60 min, t_meal + 60 min]` | Checks whether bolus was omitted or taken without logging |
| `detectPhysiologicalCorrelations` | • **Short Sleep:** `sleepHours < 6.0` and any glucose `> 160.0 mg/dL`<br>• **Exercise:** `exerciseMinutes >= 30` (24h) and latest glucose `< 95.0 mg/dL`<br>• **Low HRV:** `avgHrvMs < 25.0 ms` (RMSSD) | Surfaces evidence-linked lifestyle context: sleep deprivation/cortisol insulin resistance, post-exercise delayed hypoglycemia, and autonomic fatigue/stress |
| `detectNocturnalTrend` | Readings between `00:00` and `05:59` local time | Computes overnight `mean` and `CV%` |

---

## 7. Metabolic Profile, BMI (`kg/m²`) & Native AGP PDF

### 🟢 Layman's Explanation
Entering your **age, weight, and height** (or importing weight/height automatically from Google Health Connect) lets Leni calculate your **Body Mass Index (BMI)**, track it alongside your glucose metrics, include it as context for the AI Copilot, and print a clean **1-page AGP Clinical PDF** you can share directly with your endocrinologist or nutritionist.

### 🔬 Detailed Technical & Mathematical Breakdown
- **BMI Computation** ([`MetabolicProfile.bmi`](../android/app/src/main/java/com/libre/metabolic/domain/model/Models.kt#L103-L111)):
  - Guards: `weight > 0.0` kg and `heightCm > 40.0` cm (with automatic meters → centimeters normalization during input/import if $h \le 3.0$).

```math
\text{BMI} = \frac{\text{weight}_{\text{kg}}}{(\text{height}_{\text{cm}} / 100)^2} \quad (\text{rounded to 1 decimal place})
```
  - **WHO Adult Classification Tiers** (`MetricsScreen.kt` / `SettingsScreen.kt`):
    - `< 18.5`: Underweight
    - `18.5 – 24.9`: Normal weight
    - `25.0 – 29.9`: Overweight
    - `≥ 30.0`: Obesity
- **Native A4 AGP Report** ([`AgpPdfExporter.kt`](../android/app/src/main/java/com/libre/metabolic/data/local/AgpPdfExporter.kt)):
  Uses Android `android.graphics.pdf.PdfDocument` (A4 `595×842 pt`) on `Dispatchers.IO` to draw a color-coded stacked TBR/TIR/TAR bar, all 14-day AGP metrics, streaks, today's carb/insulin totals, BMI/profile summary, and export via `FileProvider`.

---

## 8. Clinical & Scientific References

1. **ATTD International Consensus on Time in Range (TIR, TBR, TAR, CV ≤ 36%):**
   Battelino T, Danne T, Bergenstal RM, et al. *Clinical Targets for Continuous Glucose Monitoring Data Interpretation: Recommendations From the International Consensus on Time in Range.* **Diabetes Care.** 2019;42(8):1593–1603. DOI: [10.2337/dci19-0028](https://doi.org/10.2337/dci19-0028)
2. **Glucose Management Indicator (GMI Formula: `3.31 + 0.02392 × mean_mg/dL`):**
   Bergenstal RM, Beck RW, Close KL, et al. *Glucose Management Indicator (GMI): A New Term for Estimating A1C From Continuous Glucose Monitoring.* **Diabetes Care.** 2018;41(11):2275–2280. DOI: [10.2337/dc18-1581](https://doi.org/10.2337/dc18-1581)
3. **Glycemic Goals & Level 1 / Level 2 Hypoglycemia & Hyperglycemia Thresholds (`<70`, `<54`, `>180`, `>250 mg/dL`):**
   American Diabetes Association (ADA). *Standards of Care in Diabetes — Glycemic Goals and Hypoglycemia.* **Diabetes Care** (Annual Updates). [diabetesjournals.org/care](https://diabetesjournals.org/care)
4. **Brazilian Diabetes Guidelines & Carb Counting Concepts:**
   Sociedade Brasileira de Diabetes (SBD). *Diretrizes da Sociedade Brasileira de Diabetes.* [diretriz.diabetes.org.br](https://diretriz.diabetes.org.br)
5. **Bolus Math, Sensitivity (FSI/ISF), ICR & Insulin on Board (IOB / 4h DIA):**
   Walsh J, Roberts R. *Pumping Insulin: Everything You Need to Succeed on an Insulin Pump.* Torrey Pines Press (Standard bolus/IOB linear & curvilinear decay clinical frameworks).
6. **BMI Adult Classification Cutoffs (`18.5 / 25.0 / 30.0 kg/m²`):**
   World Health Organization (WHO). *A healthy lifestyle — WHO recommendations (Body Mass Index - BMI).* [who.int](https://www.who.int/europe/news-room/fact-sheets/item/a-healthy-lifestyle---who-recommendations)
7. **Sleep Deprivation, Exercise & Physiological Glucose Interactions:**
   Donga E, et al. *A single night of partial sleep deprivation induces insulin resistance.* **J Clin Endocrinol Metab.** 2010;95(6):2963–2968; Colberg SR, et al. *Physical Activity/Exercise and Diabetes: A Position Statement of the ADA.* **Diabetes Care.** 2016;39(11):2065–2079.
8. **Brazilian Food Composition Database (TACO RAG):**
   NEPA — Núcleo de Estudos e Pesquisas em Alimentação / UNICAMP. *Tabela Brasileira de Composição de Alimentos (TACO), 4ª Edição revisada e ampliada.*
