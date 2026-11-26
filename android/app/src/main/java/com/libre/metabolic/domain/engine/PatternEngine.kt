package com.libre.metabolic.domain.engine

import com.libre.metabolic.data.health.PhysiologicalContext
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.InsightItem
import com.libre.metabolic.domain.model.InsulinMarker
import com.libre.metabolic.domain.model.MealMarker
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object PatternEngine {

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        .withZone(ZoneId.systemDefault())

    private fun isPt(): Boolean = Locale.getDefault().language.equals("pt", ignoreCase = true)

    private fun isBolusInsulin(type: String): Boolean =
        AnalyticsEngine.isRapidType(type) || AnalyticsEngine.isPremixedType(type)

    fun getAllInsights(
        glucose: List<GlucoseReading>,
        meals: List<MealMarker>,
        insulins: List<InsulinMarker>,
        physio: PhysiologicalContext = PhysiologicalContext()
    ): List<InsightItem> {
        val sorted = glucose
            .filter { it.value.isFinite() && it.value > 0.0 }
            .sortedBy { it.timestamp }
        val observationHours = if (sorted.size >= 2) {
            Duration.between(sorted.first().timestamp, sorted.last().timestamp).toHours()
        } else 0L

        if (observationHours < 48L) {
            return listOf(
                InsightItem(
                    id = 0L,
                    type = "info",
                    text = if (isPt()) {
                        "🧠 Aprendendo seu metabolismo (primeiras 24–72h): Estou observando seus padrões de glicose, sono e refeições antes de gerar insights."
                    } else {
                        "🧠 Learning your metabolism (first 24–72h): Observing your glucose, sleep, and meal patterns before surfacing insights."
                    },
                    options = if (isPt()) listOf("👍 Entendi") else listOf("👍 Got it"),
                    ruleKey = "learning_mode"
                )
            )
        }

        val insights = mutableListOf<InsightItem>()
        insights += detectUnexpectedPeaks(sorted, meals)
        insights += detectPostprandialHypo(sorted, insulins)
        insights += detectDelayedBolus(sorted, insulins)
        insights += detectMissedBolus(sorted, meals, insulins)
        insights += detectPhysiologicalCorrelations(sorted, physio)
        insights += detectNocturnalTrend(sorted)

        if (insights.isEmpty()) {
            return listOf(
                InsightItem(
                    id = 1L,
                    type = "question",
                    text = if (isPt()) {
                        "Tudo parece tranquilo nas últimas horas! Alguma nota extra?"
                    } else {
                        "Everything looks steady over the last few hours! Any extra note?"
                    },
                    options = if (isPt()) {
                        listOf("🍽️ Comida", "💉 Insulina", "🧠 Estresse", "🤒 Doente", "🤷 Não sei")
                    } else {
                        listOf("🍽️ Food", "💉 Insulin", "🧠 Stress", "🤒 Sick", "🤷 Not sure")
                    },
                    ruleKey = "quiet_checkin"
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

            if ((latestMs - currentMs) !in 0L..(3 * 60 * 60 * 1000L)) continue

            val minVal = g[minDeque.first()].value
            if (r.value - minVal >= 40.0) {
                val hasRecentMeal = meals.any {
                    it.timestamp.toEpochMilli() in (currentMs - 60 * 60 * 1000L)..currentMs
                }
                if (!hasRecentMeal) {
                    val timeStr = timeFormatter.format(r.timestamp)
                    val text = if (isPt()) {
                        "Sua glicemia subiu rápido (${r.value.toInt()} mg/dL) às $timeStr. Mudou alguma coisa?"
                    } else {
                        "Your glucose rose rapidly (${r.value.toInt()} mg/dL) at $timeStr. Did something change?"
                    }
                    if (insights.none { it.text == text }) {
                        insights += InsightItem(
                            id = currentMs / 1000L,
                            type = "question",
                            text = text,
                            options = if (isPt()) {
                                listOf("🍽️ Comida", "🧠 Estresse", "🏃 Exercício", "🤷 Não sei")
                            } else {
                                listOf("🍽️ Food", "🧠 Stress", "🏃 Exercise", "🤷 Not sure")
                            },
                            ruleKey = "unexpected_peak"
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
            if (!isBolusInsulin(ins.type)) continue
            val startMs = ins.timestamp.toEpochMilli()
            if ((latestMs - startMs) !in 0L..(6 * 60 * 60 * 1000L)) continue

            val windowData = g.filter { it.timestamp.toEpochMilli() in startMs..(startMs + 3 * 60 * 60 * 1000L) }
            if (windowData.isNotEmpty() && windowData.minOf { it.value } < 70.0) {
                val timeStr = timeFormatter.format(ins.timestamp)
                val text = if (isPt()) {
                    "Sua glicose caiu muito após a insulina rápida das $timeStr. Considere rever o fator de sensibilidade."
                } else {
                    "Your glucose dropped low after the rapid insulin at $timeStr. Consider reviewing your sensitivity factor with your doctor."
                }
                if (insights.none { it.text == text }) {
                    insights += InsightItem(
                        id = (startMs / 1000L) + 1L,
                        type = "warning",
                        text = text,
                        options = if (isPt()) listOf("👍 Entendi", "📝 Anotar detalhe") else listOf("👍 Got it", "📝 Add note"),
                        ruleKey = "postprandial_hypo"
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
            if (!isBolusInsulin(ins.type)) continue
            val startMs = ins.timestamp.toEpochMilli()
            if ((latestMs - startMs) !in 0L..(4 * 60 * 60 * 1000L)) continue

            val windowData = g.filter { it.timestamp.toEpochMilli() in (startMs - 15 * 60 * 1000L)..startMs }
            if (windowData.isNotEmpty()) {
                val valAtBolus = windowData.last().value
                if (valAtBolus > 180.0) {
                    val timeStr = timeFormatter.format(ins.timestamp)
                    val text = if (isPt()) {
                        "Às $timeStr, você aplicou insulina com a glicose já alta (${valAtBolus.toInt()} mg/dL). Foi correção ou esqueceu de aplicar antes de comer?"
                    } else {
                        "At $timeStr, you logged insulin while glucose was already high (${valAtBolus.toInt()} mg/dL). Was it a correction or a delayed meal bolus?"
                    }
                    if (insights.none { it.text == text }) {
                        insights += InsightItem(
                            id = (startMs / 1000L) + 2L,
                            type = "warning",
                            text = text,
                            options = if (isPt()) {
                                listOf("⚖️ Correção", "🍽️ Esqueci de aplicar", "🤷 Não sei")
                            } else {
                                listOf("⚖️ Correction", "🍽️ Delayed bolus", "🤷 Not sure")
                            },
                            ruleKey = "delayed_bolus"
                        )
                    }
                }
            }
        }
        return insights
    }

    private fun detectMissedBolus(
        g: List<GlucoseReading>,
        meals: List<MealMarker>,
        insulins: List<InsulinMarker>
    ): List<InsightItem> {
        if (meals.isEmpty() || g.isEmpty()) return emptyList()
        val bolusInsulins = insulins.filter { isBolusInsulin(it.type) }
        val refMs = maxOf(g.last().timestamp.toEpochMilli(), System.currentTimeMillis())
        val insights = mutableListOf<InsightItem>()

        for (m in meals) {
            val carbs = m.carbsGrams ?: 0.0
            if (carbs.isFinite() && carbs >= 15.0) {
                val startMs = m.timestamp.toEpochMilli()
                if ((refMs - startMs) !in 0L..(5 * 60 * 60 * 1000L)) continue

                val isHypoRescue = carbs <= 20.0 && g.any { reading ->
                    val rMs = reading.timestamp.toEpochMilli()
                    rMs in (startMs - 15 * 60 * 1000L)..startMs && reading.value < 70.0
                }
                if (isHypoRescue) continue

                val windowIns = bolusInsulins.filter {
                    it.timestamp.toEpochMilli() in (startMs - 60 * 60 * 1000L)..(startMs + 60 * 60 * 1000L)
                }
                if (windowIns.isEmpty()) {
                    val timeStr = timeFormatter.format(m.timestamp)
                    val text = if (isPt()) {
                        "Notei uma refeição de ${carbs.toInt()}g às $timeStr, mas nenhum registro de insulina rápida próximo. Você aplicou e não anotou?"
                    } else {
                        "I noticed a ${carbs.toInt()}g carb meal at $timeStr with no rapid insulin logged nearby. Did you dose without logging?"
                    }
                    if (insights.none { it.text == text }) {
                        insights += InsightItem(
                            id = (startMs / 1000L) + 3L,
                            type = "question",
                            text = text,
                            options = if (isPt()) {
                                listOf("💉 Sim, apliquei", "❌ Não apliquei", "🔄 Omitido intencional")
                            } else {
                                listOf("💉 Yes, dosed", "❌ Didn't dose", "🔄 Intentionally skipped")
                            },
                            ruleKey = "missed_bolus"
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
        if (nightData.size < 2) return emptyList()
        val metrics = AnalyticsEngine.calculateMetrics(nightData.map { it.value })
        if (metrics.totalReadings < 2) return emptyList()

        return listOf(
            InsightItem(
                id = 999999L,
                type = "info",
                text = if (isPt()) {
                    "Sua tendência noturna recente (00h-06h) tem média de ${metrics.mean} mg/dL e CV de ${metrics.cv}%."
                } else {
                    "Your recent overnight trend (00:00–06:00) averages ${metrics.mean} mg/dL with a CV of ${metrics.cv}%."
                },
                options = listOf("🌙 Ok"),
                ruleKey = "nocturnal_trend"
            )
        )
    }

    private fun detectPhysiologicalCorrelations(
        glucose: List<GlucoseReading>,
        physio: PhysiologicalContext
    ): List<InsightItem> {
        val insights = mutableListOf<InsightItem>()
        val latestMs = glucose.lastOrNull()?.timestamp?.toEpochMilli()
        val last24hGlucose = if (latestMs != null) {
            val cutoff24h = latestMs - 24L * 60L * 60L * 1000L
            glucose.filter { it.timestamp.toEpochMilli() in cutoff24h..latestMs }
        } else emptyList()

        val sleep = physio.sleepHoursLastNight
        if (sleep != null && sleep.isFinite() && sleep < 6.0 && last24hGlucose.any { it.value > 160.0 }) {
            insights += InsightItem(
                id = 888001L,
                type = "info",
                text = if (isPt()) {
                    "Você dormiu cerca de ${"%.1f".format(sleep)}h na última noite. Sono curto pode elevar o cortisol e acentuar picos matinais."
                } else {
                    "You slept around ${"%.1f".format(sleep)}h last night. Short sleep can raise cortisol and amplify morning spikes."
                },
                options = if (isPt()) listOf("😴 Entendi", "📝 Registrar estresse") else listOf("😴 Got it", "📝 Log stress"),
                ruleKey = "short_sleep_spike"
            )
        }
        if (physio.recentExerciseMinutes >= 30 && glucose.lastOrNull()?.value?.let { it < 95.0 } == true) {
            insights += InsightItem(
                id = 888002L,
                type = "warning",
                text = if (isPt()) {
                    "Detectei ${physio.recentExerciseMinutes} min de treino nas últimas 24h e sua glicose está abaixo de 95 mg/dL. Atenção à hipoglicemia tardia."
                } else {
                    "Detected ${physio.recentExerciseMinutes} min of exercise in the last 24h and glucose is below 95 mg/dL. Watch for delayed hypoglycemia."
                },
                options = if (isPt()) listOf("🏃 Vou monitorar", "🍎 Fiz lanche") else listOf("🏃 Will monitor", "🍎 Had a snack"),
                ruleKey = "exercise_delayed_hypo"
            )
        }
        val hrv = physio.avgHrvMs
        if (hrv != null && hrv < 25.0) {
            insights += InsightItem(
                id = 888003L,
                type = "info",
                text = if (isPt()) {
                    "Sua HRV média está baixa (${hrv.toInt()} ms), indicando possível estresse fisiológico ou cansaço."
                } else {
                    "Your average HRV is low (${hrv.toInt()} ms), suggesting possible physiological stress or fatigue."
                },
                options = if (isPt()) listOf("🧠 Estou estressado", "👍 Ok") else listOf("🧠 Feeling stressed", "👍 Ok"),
                ruleKey = "low_hrv_stress"
            )
        }
        return insights
    }
}
