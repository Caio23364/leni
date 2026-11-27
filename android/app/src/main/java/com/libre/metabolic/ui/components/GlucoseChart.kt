package com.libre.metabolic.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.libre.metabolic.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.InsulinMarker
import com.libre.metabolic.domain.model.MealMarker
import com.libre.metabolic.domain.model.PredictionPoint
import com.libre.metabolic.ui.theme.GlucoseHyper
import com.libre.metabolic.ui.theme.GlucoseHypo
import com.libre.metabolic.ui.theme.GlucoseInRange
import com.libre.metabolic.ui.theme.GlucosePrediction
import com.libre.metabolic.ui.theme.InsulinAccent
import com.libre.metabolic.ui.theme.MealAccent

/**
 * Downsamples dense CGM series (e.g. 288+ points/day) to a bounded number of points
 * while preserving the first, last, local min, and local max in each bucket.
 */
fun downsampleReadings(readings: List<GlucoseReading>, maxPoints: Int = 120): List<GlucoseReading> {
    if (readings.size <= maxPoints || maxPoints < 4) return readings
    val bucketCount = (maxPoints - 2) / 2
    val bucketSize = (readings.size - 2).toDouble() / bucketCount.toDouble()
    val result = ArrayList<GlucoseReading>(maxPoints)
    result.add(readings.first())

    for (i in 0 until bucketCount) {
        val start = 1 + (i * bucketSize).toInt()
        val end = if (i == bucketCount - 1) {
            readings.size - 1
        } else {
            (1 + ((i + 1) * bucketSize).toInt()).coerceAtMost(readings.size - 1)
        }
        if (start >= end) continue
        val slice = readings.subList(start, end)
        val minItem = slice.minBy { it.value }
        val maxItem = slice.maxBy { it.value }
        if (minItem.timestamp.isBefore(maxItem.timestamp)) {
            result.add(minItem)
            if (maxItem !== minItem) result.add(maxItem)
        } else {
            result.add(maxItem)
            if (minItem !== maxItem) result.add(minItem)
        }
    }
    result.add(readings.last())
    return result
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GlucoseChart(
    readings: List<GlucoseReading>,
    predictions: List<PredictionPoint>,
    meals: List<MealMarker>,
    insulins: List<InsulinMarker>,
    targetMin: Double = 70.0,
    targetMax: Double = 180.0,
    rapidDurationMinutes: Int = 240,
    basalDurationHours: Int = 24,
    rapidInsulinName: String = "",
    basalInsulinName: String = "",
    modifier: Modifier = Modifier
) {
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val primaryColor = MaterialTheme.colorScheme.primary

    if (readings.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .height(220.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = stringResource(R.string.chart_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = mutedColor
            )
        }
        return
    }

    val sampledReadings = remember(readings) { downsampleReadings(readings, maxPoints = 120) }
    val hasCapillary = remember(sampledReadings) { sampledReadings.any { it.isCalibration } }
    var selectedReading by remember(sampledReadings) { mutableStateOf<GlucoseReading?>(null) }
    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()) }
    val dateTimeFormatter = remember { DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault()) }

    val minVal = remember(sampledReadings, predictions) {
        minOf(
            40.0,
            (sampledReadings.minOfOrNull { it.value } ?: 40.0) - 5.0,
            (predictions.minOfOrNull { it.min } ?: 40.0) - 5.0
        ).coerceAtLeast(20.0)
    }
    val maxVal = remember(sampledReadings, predictions) {
        maxOf(
            260.0,
            (sampledReadings.maxOfOrNull { it.value } ?: 220.0) + 20.0,
            (predictions.maxOfOrNull { it.max } ?: 220.0) + 10.0
        )
    }

    val isSinglePoint = sampledReadings.size == 1 && predictions.isEmpty()
    val startMs = if (isSinglePoint) {
        sampledReadings.first().timestamp.toEpochMilli() - 30 * 60_000L
    } else {
        sampledReadings.first().timestamp.toEpochMilli()
    }
    val endMs = if (isSinglePoint) {
        sampledReadings.first().timestamp.toEpochMilli() + 30 * 60_000L
    } else {
        maxOf(
            sampledReadings.last().timestamp.toEpochMilli(),
            predictions.lastOrNull()?.timestamp?.toEpochMilli() ?: sampledReadings.last().timestamp.toEpochMilli()
        ).coerceAtLeast(startMs + 60_000L)
    }

    val isMultiDay = (endMs - startMs) > 26 * 3_600_000L
    val activeFormatter = if (isMultiDay) dateTimeFormatter else timeFormatter

    val filteredMeals = remember(meals, startMs, endMs) {
        meals.filter {
            val ms = it.timestamp.toEpochMilli()
            ms in startMs..endMs
        }
    }
    val filteredInsulins = remember(insulins, startMs, endMs, rapidDurationMinutes, basalDurationHours) {
        val maxWindowBackMs = maxOf(
            rapidDurationMinutes.toLong() * 60_000L,
            basalDurationHours.toLong() * 3_600_000L
        )
        insulins.filter {
            val ms = it.timestamp.toEpochMilli()
            ms <= endMs && (ms + maxWindowBackMs) >= startMs
        }
    }

    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f) }
    val predStroke = remember(dashEffect) { Stroke(width = 4f, pathEffect = dashEffect) }
    val curveStroke = remember { Stroke(width = 5f, cap = StrokeCap.Round) }
    val cloudPath = remember { Path() }
    val predLine = remember { Path() }
    val curvePath = remember { Path() }
    val selectionLineColor = mutedColor.copy(alpha = 0.35f)

    Column(modifier = modifier.fillMaxWidth()) {
        Box(modifier = Modifier.height(20.dp).fillMaxWidth()) {
            selectedReading?.let { sel ->
                val capTag = if (sel.isCalibration) " (${stringResource(R.string.chart_capillary_tag)})" else ""
                Text(
                    text = stringResource(
                        R.string.chart_selected_point,
                        sel.value.toInt(),
                        sel.trend.arrow,
                        activeFormatter.format(sel.timestamp)
                    ) + capTag,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            val yValues = listOf(
                Triple(maxVal, mutedColor, "${maxVal.toInt()}"),
                Triple(targetMax, GlucoseHyper.copy(alpha = 0.8f), "${targetMax.toInt()}"),
                Triple(targetMin, GlucoseHypo.copy(alpha = 0.8f), "${targetMin.toInt()}"),
                Triple(minVal, mutedColor, "${minVal.toInt()}")
            )
            Layout(
                modifier = Modifier
                    .height(220.dp)
                    .padding(vertical = 8.dp, horizontal = 2.dp),
                content = {
                    yValues.forEach { (_, color, text) ->
                        Text(text = text, style = MaterialTheme.typography.labelSmall, color = color)
                    }
                }
            ) { measurables, constraints ->
                val looseConstraints = constraints.copy(minWidth = 0, minHeight = 0)
                val placeables = measurables.map { it.measure(looseConstraints) }
                val width = placeables.maxOfOrNull { it.width } ?: constraints.minWidth
                val height = constraints.maxHeight
                layout(width, height) {
                    placeables.forEachIndexed { i, placeable ->
                        val (v, _, _) = yValues[i]
                        val ratio = ((v - minVal) / (maxVal - minVal)).toFloat().coerceIn(0f, 1f)
                        val yCenter = (1f - ratio) * height
                        val maxY = (height - placeable.height).coerceAtLeast(0)
                        val y = (yCenter - placeable.height / 2f).roundToInt().coerceIn(0, maxY)
                        placeable.placeRelative(x = 0, y = y)
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(220.dp)
                    .padding(vertical = 8.dp)
                .semantics {
                    contentDescription = "Gráfico de curva glicêmica com ${sampledReadings.size} leituras, faixa-alvo de ${targetMin.toInt()} a ${targetMax.toInt()} mg/dL"
                }
                .pointerInput(sampledReadings, startMs, endMs) {
                    detectTapGestures { offset ->
                        val ratio = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        val targetMs = startMs + (ratio * (endMs - startMs)).toLong()
                        val nearest = sampledReadings.minByOrNull {
                            kotlin.math.abs(it.timestamp.toEpochMilli() - targetMs)
                        }
                        selectedReading = if (selectedReading?.timestamp == nearest?.timestamp) null else nearest
                    }
                }
        ) {
            val width = size.width
            val height = size.height

            fun xFor(instant: Instant): Float {
                val ratio = (instant.toEpochMilli() - startMs).toFloat() / (endMs - startMs).toFloat()
                return (ratio.coerceIn(0f, 1f)) * width
            }

            fun yFor(value: Double): Float {
                val ratio = ((value - minVal) / (maxVal - minVal)).toFloat().coerceIn(0f, 1f)
                return height - (ratio * height)
            }

            val yTargetMax = yFor(targetMax)
            val yTargetMin = yFor(targetMin)
            drawRect(
                color = GlucoseInRange.copy(alpha = 0.10f),
                topLeft = Offset(0f, yTargetMax),
                size = Size(width, yTargetMin - yTargetMax)
            )

            drawLine(
                color = GlucoseHyper.copy(alpha = 0.5f),
                start = Offset(0f, yTargetMax),
                end = Offset(width, yTargetMax),
                strokeWidth = 2f,
                pathEffect = dashEffect
            )
            drawLine(
                color = GlucoseHypo.copy(alpha = 0.5f),
                start = Offset(0f, yTargetMin),
                end = Offset(width, yTargetMin),
                strokeWidth = 2f,
                pathEffect = dashEffect
            )

            if (predictions.isNotEmpty()) {
                val lastReading = sampledReadings.last()
                cloudPath.reset()
                cloudPath.moveTo(xFor(lastReading.timestamp), yFor(lastReading.value))
                for (i in predictions.indices) {
                    val p = predictions[i]
                    cloudPath.lineTo(xFor(p.timestamp), yFor(p.max))
                }
                for (i in predictions.lastIndex downTo 0) {
                    val p = predictions[i]
                    cloudPath.lineTo(xFor(p.timestamp), yFor(p.min))
                }
                cloudPath.close()
                drawPath(path = cloudPath, color = GlucosePrediction.copy(alpha = 0.18f))

                predLine.reset()
                predLine.moveTo(xFor(lastReading.timestamp), yFor(lastReading.value))
                for (i in predictions.indices) {
                    val p = predictions[i]
                    predLine.lineTo(xFor(p.timestamp), yFor(p.predicted))
                }
                drawPath(
                    path = predLine,
                    color = GlucosePrediction,
                    style = predStroke
                )
            }

            if (sampledReadings.size >= 2) {
                for (index in 1 until sampledReadings.size) {
                    val prev = sampledReadings[index - 1]
                    val curr = sampledReadings[index]
                    val prevX = xFor(prev.timestamp)
                    val prevY = yFor(prev.value)
                    val x = xFor(curr.timestamp)
                    val y = yFor(curr.value)
                    val midX = (prevX + x) / 2f
                    val segAvg = (prev.value + curr.value) / 2.0
                    val segColor = when {
                        segAvg < targetMin -> GlucoseHypo
                        segAvg > targetMax -> GlucoseHyper
                        else -> GlucoseInRange
                    }
                    curvePath.reset()
                    curvePath.moveTo(prevX, prevY)
                    curvePath.cubicTo(midX, prevY, midX, y, x, y)
                    drawPath(
                        path = curvePath,
                        color = segColor,
                        style = curveStroke
                    )
                }
            } else {
                val single = sampledReadings.first()
                val singleY = yFor(single.value)
                drawLine(
                    color = GlucoseInRange.copy(alpha = 0.35f),
                    start = Offset(0f, singleY),
                    end = Offset(width, singleY),
                    strokeWidth = 2f,
                    pathEffect = dashEffect
                )
            }

            // Highlight capillary fingerstick points distinctly
            sampledReadings.forEach { r ->
                if (r.isCalibration) {
                    val cx = xFor(r.timestamp)
                    val cy = yFor(r.value)
                    val capColor = when {
                        r.value < targetMin -> GlucoseHypo
                        r.value > targetMax -> GlucoseHyper
                        else -> GlucoseInRange
                    }
                    drawCircle(color = capColor, radius = 10f, center = Offset(cx, cy))
                    drawCircle(color = Color.White, radius = 5f, center = Offset(cx, cy))
                }
            }

            filteredMeals.forEach { meal ->
                drawCircle(color = MealAccent, radius = 9f, center = Offset(xFor(meal.timestamp), height - 14f))
            }

            filteredInsulins.forEach { ins ->
                val insMs = ins.timestamp.toEpochMilli()
                val isBasal = ins.type.equals("Basal", ignoreCase = true)
                val durationMs = if (isBasal) {
                    basalDurationHours.coerceIn(6, 168) * 3_600_000L
                } else {
                    rapidDurationMinutes.coerceIn(60, 480) * 60_000L
                }
                val actionStartRatio = ((insMs - startMs).toFloat() / (endMs - startMs).toFloat()).coerceIn(0f, 1f)
                val actionEndRatio = (((insMs + durationMs) - startMs).toFloat() / (endMs - startMs).toFloat()).coerceIn(0f, 1f)
                val startPx = actionStartRatio * width
                val endPx = actionEndRatio * width

                if (endPx > startPx) {
                    if (isBasal) {
                        drawLine(
                            color = GlucosePrediction.copy(alpha = 0.45f),
                            start = Offset(startPx, 28f),
                            end = Offset(endPx, 28f),
                            strokeWidth = 6f,
                            cap = StrokeCap.Round
                        )
                    } else {
                        drawRect(
                            color = InsulinAccent.copy(alpha = 0.22f),
                            topLeft = Offset(startPx, 6f),
                            size = Size((endPx - startPx).coerceAtLeast(4f), 14f)
                        )
                        val peakRatio = (((insMs + (durationMs * 0.35).toLong()) - startMs).toFloat() / (endMs - startMs).toFloat())
                        if (peakRatio in 0f..1f) {
                            drawCircle(color = InsulinAccent.copy(alpha = 0.7f), radius = 4f, center = Offset(peakRatio * width, 13f))
                        }
                    }
                }
                if (insMs in startMs..endMs) {
                    val markerColor = if (isBasal) GlucosePrediction else InsulinAccent
                    drawCircle(color = markerColor, radius = 9f, center = Offset(xFor(ins.timestamp), 14f))
                }
            }

            val latest = sampledReadings.last()
            val dotColor = when {
                latest.value < targetMin -> GlucoseHypo
                latest.value > targetMax -> GlucoseHyper
                else -> GlucoseInRange
            }
            drawCircle(color = Color.White, radius = 12f, center = Offset(xFor(latest.timestamp), yFor(latest.value)))
            drawCircle(color = dotColor, radius = 8f, center = Offset(xFor(latest.timestamp), yFor(latest.value)))

            selectedReading?.let { sel ->
                val selX = xFor(sel.timestamp)
                val selY = yFor(sel.value)
                drawLine(
                    color = selectionLineColor,
                    start = Offset(selX, 0f),
                    end = Offset(selX, height),
                    strokeWidth = 1.5f,
                    pathEffect = dashEffect
                )
                drawCircle(color = primaryColor.copy(alpha = 0.35f), radius = 14f, center = Offset(selX, selY))
                drawCircle(color = primaryColor, radius = 7f, center = Offset(selX, selY))
                drawCircle(color = Color.White, radius = 3.5f, center = Offset(selX, selY))
            }
        }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 28.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val midMs = startMs + (endMs - startMs) / 2L
            Text(activeFormatter.format(Instant.ofEpochMilli(startMs)), style = MaterialTheme.typography.labelSmall, color = mutedColor)
            Text(activeFormatter.format(Instant.ofEpochMilli(midMs)), style = MaterialTheme.typography.labelSmall, color = mutedColor)
            Text(activeFormatter.format(Instant.ofEpochMilli(endMs)), style = MaterialTheme.typography.labelSmall, color = mutedColor)
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                stringResource(R.string.chart_target_range, targetMin.toInt(), targetMax.toInt()),
                style = MaterialTheme.typography.labelMedium,
                color = mutedColor
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasCapillary) {
                    Text(stringResource(R.string.chart_legend_capillary), style = MaterialTheme.typography.labelMedium, color = GlucoseInRange)
                }
                Text(stringResource(R.string.chart_legend_meal), style = MaterialTheme.typography.labelMedium, color = MealAccent)
                val rapidLabel = rapidInsulinName.substringBefore(" (").ifBlank { "Rápida" }
                val rapidHrs = kotlin.math.round((rapidDurationMinutes / 60.0) * 10.0) / 10.0
                val fmtRapidHrs = if (rapidHrs % 1.0 == 0.0) "${rapidHrs.toInt()}h" else "${rapidHrs}h"
                Text("💉 $rapidLabel ($fmtRapidHrs)", style = MaterialTheme.typography.labelMedium, color = InsulinAccent)
                if (filteredInsulins.any { it.type.equals("Basal", ignoreCase = true) }) {
                    val basalLabel = basalInsulinName.substringBefore(" (").ifBlank { "Basal" }
                    Text("🛡️ $basalLabel (${basalDurationHours}h)", style = MaterialTheme.typography.labelMedium, color = GlucosePrediction)
                }
            }
        }
    }
}
