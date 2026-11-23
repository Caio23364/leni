package com.libre.metabolic.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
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
import java.time.Instant

@Composable
fun GlucoseChart(
    readings: List<GlucoseReading>,
    predictions: List<PredictionPoint>,
    meals: List<MealMarker>,
    insulins: List<InsulinMarker>,
    targetMin: Double = 70.0,
    targetMax: Double = 180.0,
    modifier: Modifier = Modifier
) {
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    if (readings.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .height(220.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "Sem leituras disponíveis neste período.",
                style = MaterialTheme.typography.bodyMedium,
                color = mutedColor
            )
        }
        return
    }

    val minVal = 40.0
    val maxVal = maxOf(
        260.0,
        (readings.maxOfOrNull { it.value } ?: 220.0) + 20.0,
        (predictions.maxOfOrNull { it.max } ?: 220.0) + 10.0
    )

    val startMs = readings.first().timestamp.toEpochMilli()
    val endMs = maxOf(
        readings.last().timestamp.toEpochMilli(),
        predictions.lastOrNull()?.timestamp?.toEpochMilli() ?: readings.last().timestamp.toEpochMilli()
    ).coerceAtLeast(startMs + 60_000L)

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .padding(vertical = 8.dp)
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

            // Target Range Band (70 - 180 mg/dL)
            val yTargetMax = yFor(targetMax)
            val yTargetMin = yFor(targetMin)
            drawRect(
                color = GlucoseInRange.copy(alpha = 0.10f),
                topLeft = Offset(0f, yTargetMax),
                size = Size(width, yTargetMin - yTargetMax)
            )

            // Dashed threshold lines
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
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

            // Prediction Cloud
            if (predictions.isNotEmpty()) {
                val lastReading = readings.last()
                val cloudPath = Path().apply {
                    moveTo(xFor(lastReading.timestamp), yFor(lastReading.value))
                    predictions.forEach { p -> lineTo(xFor(p.timestamp), yFor(p.max)) }
                    predictions.reversed().forEach { p -> lineTo(xFor(p.timestamp), yFor(p.min)) }
                    close()
                }
                drawPath(
                    path = cloudPath,
                    color = GlucosePrediction.copy(alpha = 0.18f)
                )

                val predLine = Path().apply {
                    moveTo(xFor(lastReading.timestamp), yFor(lastReading.value))
                    predictions.forEach { p -> lineTo(xFor(p.timestamp), yFor(p.predicted)) }
                }
                drawPath(
                    path = predLine,
                    color = GlucosePrediction,
                    style = Stroke(width = 4f, pathEffect = dashEffect)
                )
            }

            // Smooth Glucose Curve
            val curvePath = Path()
            readings.forEachIndexed { index, r ->
                val x = xFor(r.timestamp)
                val y = yFor(r.value)
                if (index == 0) {
                    curvePath.moveTo(x, y)
                } else {
                    val prev = readings[index - 1]
                    val prevX = xFor(prev.timestamp)
                    val prevY = yFor(prev.value)
                    val midX = (prevX + x) / 2f
                    curvePath.cubicTo(midX, prevY, midX, y, x, y)
                }
            }
            drawPath(
                path = curvePath,
                color = GlucoseInRange,
                style = Stroke(width = 5f, cap = StrokeCap.Round)
            )

            // Meal Markers (Amber triangles/circles at bottom)
            meals.forEach { meal ->
                val mx = xFor(meal.timestamp)
                drawCircle(
                    color = MealAccent,
                    radius = 9f,
                    center = Offset(mx, height - 14f)
                )
            }

            // Insulin Markers (Sky blue dots near top)
            insulins.forEach { ins ->
                val ix = xFor(ins.timestamp)
                drawCircle(
                    color = InsulinAccent,
                    radius = 9f,
                    center = Offset(ix, 14f)
                )
            }

            // Latest reading dot
            val latest = readings.last()
            val dotColor = when {
                latest.value < targetMin -> GlucoseHypo
                latest.value > targetMax -> GlucoseHyper
                else -> GlucoseInRange
            }
            drawCircle(
                color = Color.White,
                radius = 12f,
                center = Offset(xFor(latest.timestamp), yFor(latest.value))
            )
            drawCircle(
                color = dotColor,
                radius = 8f,
                center = Offset(xFor(latest.timestamp), yFor(latest.value))
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Alvo: ${targetMin.toInt()}–${targetMax.toInt()} mg/dL", style = MaterialTheme.typography.labelMedium, color = mutedColor)
            Text("● Refeição   ● Insulina", style = MaterialTheme.typography.labelMedium, color = mutedColor)
        }
    }
}
