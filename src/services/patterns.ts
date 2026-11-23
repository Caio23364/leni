import { calculateMetrics } from "./analytics";

export type GlucoseReading = { timestamp: Date; value: number };
export type MealEvent = { timestamp: Date; carbs_g: number | null };
export type InsulinEvent = { timestamp: Date; type: string; units: number | null };

export type Insight = {
  id: number;
  type: "info" | "warning" | "question";
  text: string;
  options: string[];
};

export class PatternEngine {
  public detectUnexpectedPeaks(glucose: GlucoseReading[], meals: MealEvent[]): Insight[] {
    const insights: Insight[] = [];
    if (glucose.length === 0) return insights;

    const g = [...glucose].sort((a, b) => a.timestamp.getTime() - b.timestamp.getTime());
    const m = [...meals].sort((a, b) => a.timestamp.getTime() - b.timestamp.getTime());

    const latestTime = g[g.length - 1].timestamp.getTime();

    for (let i = 0; i < g.length; i++) {
      const currentTime = g[i].timestamp.getTime();
      const currentVal = g[i].value;

      // Ignore alerts older than 3 hours
      if (latestTime - currentTime > 3 * 60 * 60 * 1000) continue;

      const windowStart = currentTime - 30 * 60 * 1000;
      const windowData = g.filter(
        (val) => val.timestamp.getTime() >= windowStart && val.timestamp.getTime() <= currentTime
      );

      if (windowData.length > 0) {
        const minVal = Math.min(...windowData.map((d) => d.value));
        if (currentVal - minVal >= 40) {
          const mealStart = currentTime - 60 * 60 * 1000;
          const recentMeals = m.filter(
            (meal) =>
              meal.timestamp.getTime() >= mealStart && meal.timestamp.getTime() <= currentTime
          );

          if (recentMeals.length === 0) {
            const timeStr = new Date(currentTime).toLocaleTimeString("pt-BR", {
              hour: "2-digit",
              minute: "2-digit",
            });
            const text = `Sua glicemia subiu rápido (${currentVal} mg/dL) às ${timeStr}. Mudou alguma coisa?`;
            
            if (!insights.some((i) => i.text === text)) {
              insights.push({
                id: Math.floor(currentTime / 1000),
                type: "question",
                text,
                options: ["🍽️ Comida", "🧠 Estresse", "🏃 Exercício", "🤷 Não sei"],
              });
            }
          }
        }
      }
    }
    return insights;
  }

  public detectPostprandialHypo(glucose: GlucoseReading[], insulin: InsulinEvent[]): Insight[] {
    const insights: Insight[] = [];
    if (glucose.length === 0 || insulin.length === 0) return insights;

    const g = [...glucose].sort((a, b) => a.timestamp.getTime() - b.timestamp.getTime());
    const latestTime = g[g.length - 1].timestamp.getTime();

    for (const ins of insulin) {
      if (ins.type.toLowerCase() === "rápida") {
        const startTime = ins.timestamp.getTime();
        if (latestTime - startTime > 6 * 60 * 60 * 1000) continue;

        const endTime = startTime + 3 * 60 * 60 * 1000;
        const windowData = g.filter(
          (val) => val.timestamp.getTime() >= startTime && val.timestamp.getTime() <= endTime
        );

        if (windowData.length > 0) {
          const minVal = Math.min(...windowData.map((d) => d.value));
          if (minVal < 70) {
            const timeStr = new Date(startTime).toLocaleTimeString("pt-BR", {
              hour: "2-digit",
              minute: "2-digit",
            });
            const text = `Sua glicose caiu muito após a insulina rápida das ${timeStr}. Considere rever o fator de sensibilidade.`;

            if (!insights.some((i) => i.text === text)) {
              insights.push({
                id: Math.floor(startTime / 1000) + 1,
                type: "warning",
                text,
                options: ["👍 Entendi", "📝 Anotar detalhe"],
              });
            }
          }
        }
      }
    }
    return insights;
  }

  public detectNocturnalTrend(glucose: GlucoseReading[]): Insight[] {
    const insights: Insight[] = [];
    if (glucose.length === 0) return insights;

    const nightData = glucose.filter((d) => {
      const hour = d.timestamp.getHours();
      return hour >= 0 && hour < 6;
    });

    if (nightData.length > 0) {
      const values = nightData.map((d) => d.value);
      const metrics = calculateMetrics(values);
      if (metrics.total_readings > 0) {
        insights.push({
          id: 999999,
          type: "info",
          text: `Sua tendência noturna recente (00h-06h) tem média de ${metrics.mean} mg/dL e CV de ${metrics.cv}%.`,
          options: ["🌙 Ok"],
        });
      }
    }

    return insights;
  }

  public detectDelayedBolus(glucose: GlucoseReading[], insulin: InsulinEvent[]): Insight[] {
    const insights: Insight[] = [];
    if (glucose.length === 0 || insulin.length === 0) return insights;

    const g = [...glucose].sort((a, b) => a.timestamp.getTime() - b.timestamp.getTime());
    const latestTime = g[g.length - 1].timestamp.getTime();

    for (const ins of insulin) {
      if (ins.type.toLowerCase() === "rápida") {
        const startTime = ins.timestamp.getTime();
        if (latestTime - startTime > 4 * 60 * 60 * 1000) continue;

        const windowStart = startTime - 15 * 60 * 1000;
        const windowData = g.filter(
          (val) => val.timestamp.getTime() >= windowStart && val.timestamp.getTime() <= startTime
        );

        if (windowData.length > 0) {
          const valAtBolus = windowData[windowData.length - 1].value;
          if (valAtBolus > 180) {
            const timeStr = new Date(startTime).toLocaleTimeString("pt-BR", {
              hour: "2-digit",
              minute: "2-digit",
            });
            const text = `Às ${timeStr}, você aplicou insulina com a glicose já alta (${valAtBolus} mg/dL). Foi correção ou esqueceu de aplicar antes de comer?`;

            if (!insights.some((i) => i.text === text)) {
              insights.push({
                id: Math.floor(startTime / 1000) + 2,
                type: "warning",
                text,
                options: ["⚖️ Correção", "🍽️ Esqueci de aplicar", "🤷 Não sei"],
              });
            }
          }
        }
      }
    }
    return insights;
  }

  public detectMissedBolus(meals: MealEvent[], insulin: InsulinEvent[]): Insight[] {
    const insights: Insight[] = [];
    if (meals.length === 0) return insights;

    const i = [...insulin]
      .filter((ins) => ins.type.toLowerCase() === "rápida")
      .sort((a, b) => a.timestamp.getTime() - b.timestamp.getTime());

    const now = Date.now();

    for (const m of meals) {
      if (m.carbs_g && m.carbs_g >= 15) {
        const startTime = m.timestamp.getTime();
        if (now - startTime > 5 * 60 * 60 * 1000) continue;

        const windowStart = startTime - 60 * 60 * 1000;
        const windowEnd = startTime + 60 * 60 * 1000;

        const windowIns = i.filter(
          (ins) => ins.timestamp.getTime() >= windowStart && ins.timestamp.getTime() <= windowEnd
        );

        if (windowIns.length === 0) {
          const timeStr = new Date(startTime).toLocaleTimeString("pt-BR", {
            hour: "2-digit",
            minute: "2-digit",
          });
          const text = `Notei uma refeição de ${m.carbs_g}g às ${timeStr}, mas nenhum registro de insulina rápida próximo. Você aplicou e não anotou?`;

          if (!insights.some((i) => i.text === text)) {
            insights.push({
              id: Math.floor(startTime / 1000) + 3,
              type: "question",
              text,
              options: ["💉 Sim, apliquei", "❌ Não apliquei", "🔄 Omitido intencional"],
            });
          }
        }
      }
    }
    return insights;
  }

  public getAllInsights(glucose: GlucoseReading[], meals: MealEvent[], insulin: InsulinEvent[]): Insight[] {
    const insights: Insight[] = [];
    insights.push(...this.detectUnexpectedPeaks(glucose, meals));
    insights.push(...this.detectPostprandialHypo(glucose, insulin));
    insights.push(...this.detectDelayedBolus(glucose, insulin));
    insights.push(...this.detectMissedBolus(meals, insulin));
    insights.push(...this.detectNocturnalTrend(glucose));

    return insights.slice(-3); // Limit to 3 most recent
  }
}
