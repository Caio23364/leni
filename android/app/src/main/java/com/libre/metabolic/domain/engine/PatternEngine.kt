package com.libre.metabolic.domain.engine

import com.libre.metabolic.data.health.PhysiologicalContext
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.InsightItem
import com.libre.metabolic.domain.model.InsulinMarker
import com.libre.metabolic.domain.model.MealMarker
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object PatternEngine {

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        .withZone(ZoneId.systemDefault())

    fun getAllInsights(
        glucose: List<GlucoseReading>,
        meals: List<MealMarker>,
        insulins: List<InsulinMarker>,
        physio: PhysiologicalContext = PhysiologicalContext()
    ): List<InsightItem> {
        val sorted = glucose.sortedBy { it.timestamp }
        val observationHours = if (sorted.size >= 2) {
            Duration.between(sorted.first().timestamp, sorted.last().timestamp).toHours()
        } else 0L

        if (observationHours < 48L) {
            return listOf(
                InsightItem(
                    id = 0L,
                    type = "info",
                    text = "🧠 Aprendendo seu metabolismo (primeiras 24–72h): Estou observando seus padrões de glicose, sono e refeições antes de gerar insights.",
                    options = listOf("👍 Entendi")
                )
            )
        }

        val insights = mutableListOf<InsightItem>()
        insights += detectUnexpectedPeaks(sorted, meals)
        insights += detectPostprandialHypo(sorted, insulins)
        insights += detectDelayedBolus(sorted, insulins)
        insights += detectMissedBolus(meals, insulins)
        insights += detectPhysiologicalCorrelations(sorted, physio)
        insights += detectNocturnalTrend(sorted)

        if (insights.isEmpty()) {
            return listOf(
                InsightItem(
                    id = 1L,
                    type = "question",
                    text = "Tudo parece tranquilo nas últimas horas! Alguma nota extra?",
                    options = listOf("🍽️ Comida", "💉 Insulina", "🧠 Estresse", "🤒 Doente", "🤷 Não sei")
                )
            )
        }
        return insights.takeLast(3)
    }

    private fun detectUnexpectedPeaks(g: List<GlucoseReading>, meals: List<MealMarker>): List<InsightItem> {
        if (g.isEmpty()) return emptyList()
        val latestMs = g.last().timestamp.toEpochMilli()
        val insights = mutableListOf<InsightItem>()
        val minDeque = ArrayDeque<Int>()

        for (i in g.indices) {
            val r = g[i]
            val currentMs = r.timestamp.toEpochMilli()
            while (minDeque.isNotEmpty() && g[minDeque.last()].value >= r.value) {
                minDeque.removeLast()
            }
            minDeque.addLast(i)

            val windowStartMs = currentMs - 30 * 60 * 1000L
            while (minDeque.isNotEmpty() && g[minDeque.first()].timestamp.toEpochMilli() < windowStartMs) {
                minDeque.removeFirst()
            }

            if (latestMs - currentMs > 3 * 60 * 60 * 1000L) continue

            val minVal = g[minDeque.first()].value
            if (r.value - minVal >= 40.0) {
                val hasRecentMeal = meals.any {
                    it.timestamp.toEpochMilli() in (currentMs - 60 * 60 * 1000L)..currentMs
                }
                if (!hasRecentMeal) {
                    val timeStr = timeFormatter.format(r.timestamp)
                    val text = "Sua glicemia subiu rápido (${r.value.toInt()} mg/dL) às $timeStr. Mudou alguma coisa?"
                    if (insights.none { it.text == text }) {
                        insights += InsightItem(
                            id = currentMs / 1000L,
                            type = "question",
                            text = text,
                            options = listOf("🍽️ Comida", "🧠 Estresse", "🏃 Exercício", "🤷 Não sei")
                        )
                    }
                }
            }
        }
        return insights
    }

    private fun detectPostprandialHypo(g: List<GlucoseReading>, insulins: List<InsulinMarker>): List<InsightItem> {
        if (g.isEmpty() || insulins.isEmpty()) return emptyList()
        val latestMs = g.last().timestamp.toEpochMilli()
        val insights = mutableListOf<InsightItem>()

        for (ins in insulins) {
            if (!ins.type.equals("Rápida", ignoreCase = true)) continue
            val startMs = ins.timestamp.toEpochMilli()
            if (latestMs - startMs > 6 * 60 * 60 * 1000L) continue

            val windowData = g.filter { it.timestamp.toEpochMilli() in startMs..(startMs + 3 * 60 * 60 * 1000L) }
            if (windowData.isNotEmpty() && windowData.minOf { it.value } < 70.0) {
                val timeStr = timeFormatter.format(ins.timestamp)
                val text = "Sua glicose caiu muito após a insulina rápida das $timeStr. Considere rever o fator de sensibilidade."
                if (insights.none { it.text == text }) {
                    insights += InsightItem(
                        id = (startMs / 1000L) + 1L,
                        type = "warning",
                        text = text,
                        options = listOf("👍 Entendi", "📝 Anotar detalhe")
                    )
                }
            }
        }
        return insights
    }

    private fun detectDelayedBolus(g: List<GlucoseReading>, insulins: List<InsulinMarker>): List<InsightItem> {
        if (g.isEmpty() || insulins.isEmpty()) return emptyList()
        val latestMs = g.last().timestamp.toEpochMilli()
        val insights = mutableListOf<InsightItem>()

        for (ins in insulins) {
            if (!ins.type.equals("Rápida", ignoreCase = true)) continue
            val startMs = ins.timestamp.toEpochMilli()
            if (latestMs - startMs > 4 * 60 * 60 * 1000L) continue

            val windowData = g.filter { it.timestamp.toEpochMilli() in (startMs - 15 * 60 * 1000L)..startMs }
            if (windowData.isNotEmpty()) {
                val valAtBolus = windowData.last().value
                if (valAtBolus > 180.0) {
                    val timeStr = timeFormatter.format(ins.timestamp)
                    val text = "Às $timeStr, você aplicou insulina com a glicose já alta (${valAtBolus.toInt()} mg/dL). Foi correção ou esqueceu de aplicar antes de comer?"
                    if (insights.none { it.text == text }) {
                        insights += InsightItem(
                            id = (startMs / 1000L) + 2L,
                            type = "warning",
                            text = text,
                            options = listOf("⚖️ Correção", "🍽️ Esqueci de aplicar", "🤷 Não sei")
                        )
                    }
                }
            }
        }
        return insights
    }

    private fun detectMissedBolus(meals: List<MealMarker>, insulins: List<InsulinMarker>): List<InsightItem> {
        if (meals.isEmpty()) return emptyList()
        val rapidInsulins = insulins.filter { it.type.equals("Rápida", ignoreCase = true) }
        val nowMs = System.currentTimeMillis()
        val insights = mutableListOf<InsightItem>()

        for (m in meals) {
            if ((m.carbsGrams ?: 0.0) >= 15.0) {
                val startMs = m.timestamp.toEpochMilli()
                if (nowMs - startMs > 5 * 60 * 60 * 1000L) continue

                val windowIns = rapidInsulins.filter {
                    it.timestamp.toEpochMilli() in (startMs - 60 * 60 * 1000L)..(startMs + 60 * 60 * 1000L)
                }
                if (windowIns.isEmpty()) {
                    val timeStr = timeFormatter.format(m.timestamp)
                    val text = "Notei uma refeição de ${m.carbsGrams?.toInt()}g às $timeStr, mas nenhum registro de insulina rápida próximo. Você aplicou e não anotou?"
                    if (insights.none { it.text == text }) {
                        insights += InsightItem(
                            id = (startMs / 1000L) + 3L,
                            type = "question",
                            text = text,
                            options = listOf("💉 Sim, apliquei", "❌ Não apliquei", "🔄 Omitido intencional")
                        )
                    }
                }
            }
        }
        return insights
    }

    private fun detectNocturnalTrend(glucose: List<GlucoseReading>): List<InsightItem> {
        val nightData = glucose.filter {
            val hour = it.timestamp.atZone(ZoneId.systemDefault()).hour
            hour in 0..5
        }
        if (nightData.isEmpty()) return emptyList()
        val metrics = AnalyticsEngine.calculateMetrics(nightData.map { it.value })
        if (metrics.totalReadings == 0) return emptyList()

        return listOf(
            InsightItem(
                id = 999999L,
                type = "info",
                text = "Sua tendência noturna recente (00h-06h) tem média de ${metrics.mean} mg/dL e CV de ${metrics.cv}%.",
                options = listOf("🌙 Ok")
            )
        )
    }

    private fun detectPhysiologicalCorrelations(
        glucose: List<GlucoseReading>,
        physio: PhysiologicalContext
    ): List<InsightItem> {
        val insights = mutableListOf<InsightItem>()
        val sleep = physio.sleepHoursLastNight
        if (sleep != null && sleep < 6.0 && glucose.any { it.value > 160.0 }) {
            insights += InsightItem(
                id = 888001L,
                type = "info",
                text = "Você dormiu cerca de ${"%.1f".format(sleep)}h na última noite. Sono curto pode elevar o cortisol e acentuar picos matinais.",
                options = listOf("😴 Entendi", "📝 Registrar estresse")
            )
        }
        if (physio.recentExerciseMinutes >= 30 && glucose.lastOrNull()?.value?.let { it < 95.0 } == true) {
            insights += InsightItem(
                id = 888002L,
                type = "warning",
                text = "Detectei ${physio.recentExerciseMinutes} min de treino nas últimas 24h e sua glicose está abaixo de 95 mg/dL. Atenção à hipoglicemia tardia.",
                options = listOf("🏃 Vou monitorar", "🍎 Fiz lanche")
            )
        }
        val hrv = physio.avgHrvMs
        if (hrv != null && hrv < 25.0) {
            insights += InsightItem(
                id = 888003L,
                type = "info",
                text = "Sua HRV média está baixa (${hrv.toInt()} ms), indicando possível estresse fisiológico ou cansaço.",
                options = listOf("🧠 Estou estressado", "👍 Ok")
            )
        }
        return insights
    }
}
