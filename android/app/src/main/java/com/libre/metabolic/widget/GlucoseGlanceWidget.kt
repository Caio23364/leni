package com.libre.metabolic.widget

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.libre.metabolic.MainActivity
import com.libre.metabolic.data.local.PreferencesManager

class GlucoseGlanceWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val prefs = PreferencesManager(context)
        provideContent {
            val snapshot by prefs.lastGlucoseSnapshotFlow.collectAsState(
                initial = Triple(0.0, "→", "--:--")
            )
            val value = snapshot.first
            val trend = snapshot.second
            val time = snapshot.third

            val statusColor = when {
                value <= 0.0 -> Color(0xFF94A3B8)
                value < 70.0 -> Color(0xFFEF4444)
                value > 180.0 -> Color(0xFFF59E0B)
                else -> Color(0xFF10B981)
            }

            GlanceTheme {
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(Color(0xFF21232A))
                        .padding(12.dp)
                        .clickable(actionStartActivity<MainActivity>()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (value > 0.0) value.toInt().toString() else "--",
                            style = TextStyle(
                                color = ColorProvider(statusColor),
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        if (value > 0.0) {
                            Spacer(modifier = GlanceModifier.width(4.dp))
                            Text(
                                text = trend,
                                style = TextStyle(
                                    color = ColorProvider(Color.White),
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                    }
                    Text(
                        text = "mg/dL • $time",
                        style = TextStyle(
                            color = ColorProvider(Color(0xFF94A3B8)),
                            fontSize = 11.sp
                        )
                    )
                }
            }
        }
    }
}

class GlucoseGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GlucoseGlanceWidget()
}
