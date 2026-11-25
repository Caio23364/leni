package com.libre.metabolic.data.local

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.libre.metabolic.domain.model.DashboardState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AgpPdfExporter @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun exportAndShare(dashboard: DashboardState): Result<File> = try {
        val file = withContext(Dispatchers.IO) {
            val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
            reportsDir.listFiles { _, name -> name.startsWith("AGP_Report_") && name.endsWith(".pdf") }
                ?.forEach { it.delete() }

            val doc = PdfDocument()
            try {
                val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4
                val page = doc.startPage(pageInfo)
                val canvas = page.canvas

                val titlePaint = Paint().apply {
                    color = Color.parseColor("#0F172A")
                    textSize = 22f
                    isFakeBoldText = true
                }
                val subtitlePaint = Paint().apply {
                    color = Color.parseColor("#475569")
                    textSize = 12f
                }
                val sectionPaint = Paint().apply {
                    color = Color.parseColor("#0EA5E9")
                    textSize = 15f
                    isFakeBoldText = true
                }
                val bodyPaint = Paint().apply {
                    color = Color.parseColor("#1E293B")
                    textSize = 13f
                }

                val m = dashboard.metrics
                val adv = dashboard.advancedMetrics
                val nowStr = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))

                var y = 60f
                canvas.drawText("Relatório Clínico AGP — Leni Inteligência Metabólica", 40f, y, titlePaint)
                y += 22f
                canvas.drawText("Gerado em: $nowStr • Janela: Últimos 14 dias (${m.totalReadings} leituras)", 40f, y, subtitlePaint)

                // Visual TIR / TBR / TAR Stacked Bar
                y += 24f
                val barWidth = 515f
                val barHeight = 22f
                val p = dashboard.profile
                val tMin = kotlin.math.round(p.targetMin).toInt()
                val tMax = kotlin.math.round(p.targetMax).toInt()
                val totalPct = (m.hypo + m.tir + m.hyper).toFloat()
                if (m.totalReadings <= 0 || totalPct <= 0f) {
                    val emptyPaint = Paint().apply { color = Color.parseColor("#CBD5E1") }
                    canvas.drawRect(40f, y, 40f + barWidth, y + barHeight, emptyPaint)
                } else {
                    val denom = totalPct.coerceAtLeast(100f)
                    val hypoW = ((m.hypo.toFloat() / denom) * barWidth).coerceIn(0f, barWidth)
                    val tirW = ((m.tir.toFloat() / denom) * barWidth).coerceIn(0f, barWidth - hypoW)
                    val hyperW = (barWidth - hypoW - tirW).coerceAtLeast(0f)

                    val hypoPaint = Paint().apply { color = Color.parseColor("#EF4444") }
                    val tirPaint = Paint().apply { color = Color.parseColor("#10B981") }
                    val hyperPaint = Paint().apply { color = Color.parseColor("#F5A623") }

                    canvas.drawRect(40f, y, 40f + hypoW, y + barHeight, hypoPaint)
                    canvas.drawRect(40f + hypoW, y, 40f + hypoW + tirW, y + barHeight, tirPaint)
                    canvas.drawRect(40f + hypoW + tirW, y, 40f + hypoW + tirW + hyperW, y + barHeight, hyperPaint)
                }
                y += barHeight + 16f
                canvas.drawText("TBR <$tMin: ${m.hypo}%   |   TIR ${tMin}–${tMax}: ${m.tir}% (Meta ≥70%)   |   TAR >$tMax: ${m.hyper}% (Meta <25%)", 40f, y, subtitlePaint)

                y += 32f
                canvas.drawText("1. Métricas Padrão AGP (Ambulatory Glucose Profile)", 40f, y, sectionPaint)
                y += 24f
                canvas.drawText("• Tempo no Alvo (TIR ${tMin}–${tMax} mg/dL): ${m.tir}%  (Meta ≥ 70%)", 48f, y, bodyPaint)
                y += 22f
                canvas.drawText("• Abaixo do Alvo (TBR < $tMin mg/dL): ${m.hypo}%  |  Severa (< 54): ${m.severeHypo}%", 48f, y, bodyPaint)
                y += 22f
                canvas.drawText("• Acima do Alvo (TAR > $tMax mg/dL): ${m.hyper}%  |  Severa (> 250): ${m.severeHyper}%", 48f, y, bodyPaint)
                y += 22f
                canvas.drawText("• Glicemia Média: ${m.mean} mg/dL", 48f, y, bodyPaint)
                y += 22f
                canvas.drawText("• GMI (HbA1c estimada): ${m.gmi}%", 48f, y, bodyPaint)
                y += 22f
                canvas.drawText("• Variabilidade Glicêmica (CV): ${m.cv}%  (Meta ≤ 36%)", 48f, y, bodyPaint)
                y += 22f
                canvas.drawText("• Normoglicemia Estrita (TITR 70–140 mg/dL): ${m.titr}%  (Ref. > 50%)", 48f, y, bodyPaint)
                y += 22f
                canvas.drawText("• Índice de Risco Glicêmico (GRI): ${m.gri} — Zona ${m.griZone} (0–100, menor é melhor)", 48f, y, bodyPaint)

                y += 40f
                canvas.drawText("2. Resumo Recente & Perfil", 40f, y, sectionPaint)
                y += 24f
                canvas.drawText("• Raia atual no alvo: ${adv.tirStreakFormatted}  |  Dias seguidos ≥70% TIR: ${adv.daysTir70Streak}d", 48f, y, bodyPaint)
                y += 22f
                canvas.drawText("• Hiper / Hipo nas últimas 24h: ${adv.highs24h} / ${adv.lows24h}", 48f, y, bodyPaint)
                y += 22f
                canvas.drawText("• Carboidratos hoje: ${adv.totalCarbs.toInt()} g  |  Insulina hoje: ${adv.totalInsulin} U", 48f, y, bodyPaint)
                y += 22f
                val bmiText = p.bmi?.let { " • IMC $it kg/m²" } ?: ""
                val heightText = p.heightCm?.let { " • Altura ${it.toInt()} cm" } ?: ""
                canvas.drawText("• Perfil: Idade ${p.age ?: "--"} anos • Peso ${p.weight ?: "--"} kg$heightText$bmiText", 48f, y, bodyPaint)

                y += 50f
                canvas.drawText("Aviso: Relatório informativo de suporte ao acompanhamento médico.", 40f, y, subtitlePaint)

                doc.finishPage(page)

                val generatedFile = File(reportsDir, "AGP_Report_${System.currentTimeMillis()}.pdf")
                FileOutputStream(generatedFile).use { doc.writeTo(it) }
                generatedFile
            } finally {
                doc.close()
            }
        }

        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Compartilhar Relatório AGP (PDF)").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
        Result.success(file)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Result.failure(e)
    }
}
