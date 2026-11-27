package com.libre.metabolic.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bloodtype
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.libre.metabolic.R
import com.libre.metabolic.domain.model.ActiveInsulin
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.GlucoseTrend
import com.libre.metabolic.domain.model.InsightItem
import com.libre.metabolic.domain.model.TimelineEvent
import com.libre.metabolic.ui.theme.GlucoseHyper
import com.libre.metabolic.ui.theme.GlucoseHypo
import com.libre.metabolic.ui.theme.GlucoseInRange
import com.libre.metabolic.ui.theme.InsulinAccent
import com.libre.metabolic.ui.theme.MetabolicTheme
import kotlinx.coroutines.delay
import java.time.Instant

@Composable
fun BannerAlert(
    text: String,
    accentColor: Color,
    showIcon: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        color = accentColor.copy(alpha = 0.15f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showIcon) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = accentColor)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = accentColor,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GlucoseHeroCard(
    latestReading: GlucoseReading?,
    activeInsulin: ActiveInsulin,
    targetMin: Double,
    targetMax: Double,
    isSyncing: Boolean,
    hasRemoteSensorsEnabled: Boolean = true,
    onCardClick: () -> Unit,
    onSyncClick: () -> Unit,
    onMealClick: () -> Unit,
    onInsulinClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val value = latestReading?.value
    val targetGlucoseColor = when {
        value == null -> MaterialTheme.colorScheme.onSurface
        value < targetMin -> GlucoseHypo
        value > targetMax -> GlucoseHyper
        else -> GlucoseInRange
    }
    val glucoseColor by animateColorAsState(
        targetValue = targetGlucoseColor,
        animationSpec = tween(durationMillis = 450),
        label = "hero_glucose_color"
    )
    val animatedGlucoseInt by animateIntAsState(
        targetValue = value?.toInt() ?: 0,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "hero_glucose_counter"
    )
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(latestReading?.timestamp) {
        nowMs = System.currentTimeMillis()
        while (true) {
            delay(60_000L)
            nowMs = System.currentTimeMillis()
        }
    }
    val minsAgo = latestReading?.let {
        val diffMs = (nowMs - it.timestamp.toEpochMilli()).coerceAtLeast(0L)
        diffMs / 60_000L
    }
    val isLive = minsAgo != null && minsAgo <= 15L

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
            .clickable(onClick = onCardClick),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (value != null) glucoseColor.copy(alpha = 0.28f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        ),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = if (value != null) animatedGlucoseInt.toString() else "--",
                    style = MaterialTheme.typography.displayLarge,
                    color = glucoseColor
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "mg/dL",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = latestReading?.trend?.arrow ?: "→",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isLive) {
                    LivePulseDot(color = glucoseColor)
                }
                val capPrefix = if (latestReading?.isCalibration == true) "${stringResource(R.string.chart_capillary_tag)} • " else ""
                Text(
                    text = if (minsAgo != null) {
                        capPrefix + stringResource(R.string.last_reading_ago, minsAgo)
                    } else {
                        stringResource(R.string.tap_to_calibrate)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = activeInsulin.activeUnits > 0.0) {
                Surface(
                    color = InsulinAccent.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.padding(top = 12.dp)
                ) {
                    Text(
                        text = stringResource(
                            R.string.active_insulin_badge,
                            activeInsulin.activeUnits.toString(),
                            activeInsulin.durationLeftMinutes
                        ),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = InsulinAccent
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (hasRemoteSensorsEnabled) {
                    Button(onClick = onSyncClick, enabled = !isSyncing) {
                        if (isSyncing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Sync, contentDescription = stringResource(R.string.action_sync), modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(if (isSyncing) stringResource(R.string.action_syncing) else stringResource(R.string.action_sync))
                    }
                }
                OutlinedButton(onClick = onCardClick) {
                    Icon(Icons.Default.Bloodtype, contentDescription = stringResource(R.string.action_capillary), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_capillary))
                }
                OutlinedButton(onClick = onMealClick) {
                    Icon(Icons.Default.Restaurant, contentDescription = stringResource(R.string.action_meal), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_meal))
                }
                OutlinedButton(onClick = onInsulinClick) {
                    Icon(Icons.Default.Medication, contentDescription = stringResource(R.string.action_insulin), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.action_insulin))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InsightCardItem(
    insight: InsightItem,
    onOptionClick: (String) -> Unit,
    onDenyClick: () -> Unit = {},
    onVetoClick: () -> Unit = {},
    onCancelClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val sourceBadge = when {
        insight.source == "ai" -> stringResource(R.string.insight_badge_ai)
        insight.source == "ai_periodic" -> stringResource(R.string.insight_badge_ai_periodic)
        insight.type == "warning" -> stringResource(R.string.insight_badge_warning)
        else -> stringResource(R.string.insight_badge_pattern)
    }
    val containerColor = if (insight.source.startsWith("ai")) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            ) {
                Text(
                    text = sourceBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                )
            }
            if (!insight.title.isNullOrBlank()) {
                Text(
                    text = insight.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = insight.text,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                insight.options.forEach { option ->
                    AssistChip(onClick = { onOptionClick(option) }, label = { Text(option) })
                }
            }
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                TextButton(
                    onClick = onDenyClick,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ThumbDown,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.insight_action_deny),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                TextButton(
                    onClick = onVetoClick,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Block,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.insight_action_veto),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                TextButton(
                    onClick = onCancelClick,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.insight_action_cancel),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
fun TimelineEventCard(
    event: TimelineEvent,
    formattedTime: String,
    onDelete: () -> Unit,
    onViewDetails: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val hasAlertReplay = !event.alertPrompt.isNullOrBlank()
    Card(
        modifier = modifier
            .fillMaxWidth()
            .let { base -> if (onViewDetails != null) base.clickable(onClick = onViewDetails) else base },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.event_at_time, event.type, formattedTime),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (event.description.isNotBlank()) {
                        Text(
                            text = event.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onViewDetails != null) {
                        IconButton(onClick = onViewDetails) {
                            Icon(
                                imageVector = if (hasAlertReplay) Icons.Default.NotificationsActive else Icons.Default.Info,
                                contentDescription = stringResource(R.string.cd_view_event_notice),
                                tint = if (hasAlertReplay) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = stringResource(R.string.cd_delete_event),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (hasAlertReplay && onViewDetails != null) {
                Spacer(Modifier.height(6.dp))
                AssistChip(
                    onClick = onViewDetails,
                    label = { Text(stringResource(R.string.event_view_notice_btn)) },
                    leadingIcon = {
                        Icon(
                            Icons.Default.NotificationsActive,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
        }
    }
}

@Composable
fun MetricSummaryCard(
    title: String,
    value: String,
    subtitle: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.headlineMedium, color = accentColor, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LivePulseDot(
    color: Color,
    modifier: Modifier = Modifier
) {
    val pulseTransition = rememberInfiniteTransition(label = "hero_live_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100),
            repeatMode = RepeatMode.Reverse
        ),
        label = "live_dot_alpha"
    )
    Box(
        modifier = modifier
            .size(8.dp)
            .graphicsLayer { alpha = pulseAlpha }
            .background(color, CircleShape)
    )
}

@Composable
fun SingleValueDialog(
    title: String,
    label: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }
    val parsed = text.replace(',', '.').trim().toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text.replace(',', '.').trim()) },
                enabled = parsed != null && parsed > 0.0
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@Composable
fun MealDialog(
    onDismiss: () -> Unit,
    onConfirm: (Double?, String?) -> Unit
) {
    var carbs by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    val parsedCarbs = carbs.replace(',', '.').trim().toDoubleOrNull()
    val canSave = (parsedCarbs != null && parsedCarbs >= 0.0) || desc.isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_meal_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = carbs,
                    onValueChange = { carbs = it },
                    label = { Text(stringResource(R.string.dialog_meal_carbs)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text(stringResource(R.string.dialog_meal_desc)) }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(parsedCarbs, desc.trim().ifBlank { null }) },
                enabled = canSave
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InsulinDialog(
    rapidLabel: String = "Rápida",
    basalLabel: String = "Basal",
    isPremixed: Boolean = false,
    rapidHint: String = "",
    basalHint: String = "",
    onDismiss: () -> Unit,
    onConfirm: (Double?, String) -> Unit
) {
    var units by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(if (isPremixed) "Pré-mistura" else "Rápida") }
    val parsedUnits = units.replace(',', '.').trim().toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_insulin_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = units,
                    onValueChange = { units = it },
                    label = { Text(stringResource(R.string.dialog_insulin_units)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilterChip(
                        selected = type == "Rápida",
                        onClick = { type = "Rápida" },
                        label = { Text(if (rapidLabel.equals("Rápida", true)) "Rápida" else "Rápida • $rapidLabel") }
                    )
                    if (isPremixed) {
                        FilterChip(
                            selected = type == "Pré-mistura",
                            onClick = { type = "Pré-mistura" },
                            label = { Text("Pré-mistura • $rapidLabel") }
                        )
                    }
                    FilterChip(
                        selected = type == "Basal",
                        onClick = { type = "Basal" },
                        label = { Text(if (basalLabel.equals("Basal", true)) "Basal" else "Basal • $basalLabel") }
                    )
                }
                val activeHint = when (type) {
                    "Basal" -> basalHint
                    else -> rapidHint
                }
                if (activeHint.isNotBlank()) {
                    Text(
                        text = "💡 $activeHint",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(parsedUnits, type) },
                enabled = parsedUnits != null && parsedUnits > 0.0
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } }
    )
}

@Preview(showBackground = true)
@Composable
private fun GlucoseHeroCardPreview() {
    MetabolicTheme(darkTheme = true) {
        GlucoseHeroCard(
            latestReading = GlucoseReading(1L, Instant.now(), 114.0, GlucoseTrend.STABLE),
            activeInsulin = ActiveInsulin(1.5, 90),
            targetMin = 70.0,
            targetMax = 180.0,
            isSyncing = false,
            onCardClick = {},
            onSyncClick = {},
            onMealClick = {},
            onInsulinClick = {}
        )
    }
}
