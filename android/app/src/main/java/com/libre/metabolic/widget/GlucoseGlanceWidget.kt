package com.libre.metabolic.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.libre.metabolic.MainActivity
import com.libre.metabolic.R
import com.libre.metabolic.data.local.GlucoseWidgetSnapshot
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.worker.GlucoseSyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class GlucoseGlanceWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val prefs = PreferencesManager(context)
        val initialSnapshot = runCatching {
            prefs.lastGlucoseWidgetSnapshotFlow.first()
        }.getOrDefault(GlucoseWidgetSnapshot())

        provideContent {
            val snapshot by prefs.lastGlucoseWidgetSnapshotFlow.collectAsState(
                initial = initialSnapshot
            )
            val value = snapshot.value
            val trend = snapshot.trendArrow.ifBlank { "→" }
            val nowMs = System.currentTimeMillis()
            val ageMinutes = if (snapshot.timestampEpochMs > 0L) {
                ((nowMs - snapshot.timestampEpochMs) / 60_000L).coerceAtLeast(0L)
            } else -1L
            val isStale = ageMinutes > 20L

            val formattedMeta = formatWidgetTimestamp(snapshot, ageMinutes)
            val statusColor = when {
                value <= 0.0 -> Color(0xFF94A3B8)
                value < 70.0 -> Color(0xFFEF4444)
                value > 180.0 -> Color(0xFFF5A623)
                else -> Color(0xFF10B981)
            }
            val metaColor = if (isStale) Color(0xFFF5A623) else Color(0xFF94A3B8)

            GlanceTheme {
                Box(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(Color(0xFF21232A))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Column(
                        modifier = GlanceModifier
                            .fillMaxSize()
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
                            text = formattedMeta,
                            style = TextStyle(
                                color = ColorProvider(metaColor),
                                fontSize = 11.sp
                            ),
                            maxLines = 1
                        )
                    }

                    Box(
                        modifier = GlanceModifier
                            .fillMaxWidth(),
                        contentAlignment = Alignment.TopEnd
                    ) {
                        Image(
                            provider = ImageProvider(R.drawable.ic_widget_refresh),
                            contentDescription = "Sincronizar glicemia",
                            modifier = GlanceModifier
                                .size(22.dp)
                                .padding(2.dp)
                                .clickable(actionRunCallback<RefreshGlucoseWidgetAction>())
                        )
                    }
                }
            }
        }
    }

    companion object {
        private val dateTimeFormatter: DateTimeFormatter =
            DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault())
        private val timeFormatter: DateTimeFormatter =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())

        internal fun formatWidgetTimestamp(snapshot: GlucoseWidgetSnapshot, ageMinutes: Long): String {
            if (snapshot.value <= 0.0) return "mg/dL • --:--"
            val ts = snapshot.timestampEpochMs
            if (ts <= 0L) return "mg/dL • ${snapshot.formattedTime}"

            val zone = ZoneId.systemDefault()
            val readingInstant = Instant.ofEpochMilli(ts)
            val isToday = readingInstant.atZone(zone).toLocalDate() == LocalDate.now(zone)
            val clock = if (isToday) timeFormatter.format(readingInstant) else dateTimeFormatter.format(readingInstant)
            return if (ageMinutes > 20L) {
                "mg/dL • $clock • !"
            } else {
                "mg/dL • $clock"
            }
        }

        suspend fun updateAllIfPresent(context: Context) {
            runCatching {
                val manager = GlanceAppWidgetManager(context)
                val ids = manager.getGlanceIds(GlucoseGlanceWidget::class.java)
                if (ids.isNotEmpty()) {
                    GlucoseGlanceWidget().updateAll(context)
                }
            }
        }
    }
}

class RefreshGlucoseWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        GlucoseSyncWorker.enqueueImmediateSync(context, forceSync = true)
    }
}

class GlucoseGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GlucoseGlanceWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                GlucoseSyncWorker.ensurePersistentSchedule(context)
                GlucoseSyncWorker.enqueueImmediateSyncIfStale(context, maxAgeMs = 5 * 60_000L)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                GlucoseSyncWorker.ensurePersistentSchedule(context)
                GlucoseSyncWorker.enqueueImmediateSyncIfStale(context, maxAgeMs = 6 * 60_000L)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
