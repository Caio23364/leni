package com.libre.metabolic.ui.screens.tools

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.libre.metabolic.R
import com.libre.metabolic.data.local.InsulinRegimenConfig
import com.libre.metabolic.domain.model.InsulinCatalog
import com.libre.metabolic.domain.model.InsulinCatalogEntry
import com.libre.metabolic.domain.model.InsulinCategory
import com.libre.metabolic.domain.model.InsulinConsumptionItem
import com.libre.metabolic.ui.components.BarcodeScannerDialog
import com.libre.metabolic.ui.theme.GlucoseHyper
import com.libre.metabolic.ui.theme.GlucoseHypo
import com.libre.metabolic.ui.theme.GlucoseInRange
import kotlin.math.roundToInt

private data class ToolsTabItem(val id: String, val label: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsScreen(viewModel: ToolsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val uiConfig by viewModel.uiCustomization.collectAsStateWithLifecycle()
    val insulinRegimen by viewModel.insulinRegimen.collectAsStateWithLifecycle()

    val availableTabs = buildList {
        add(ToolsTabItem("calc", stringResource(R.string.tools_tab_calc)))
        add(ToolsTabItem("insulins", stringResource(R.string.tools_tab_insulins)))
        add(ToolsTabItem("sensors", stringResource(R.string.tools_tab_sensors)))
        if (uiConfig.openFdaModuleEnabled) {
            add(ToolsTabItem("labels", stringResource(R.string.tools_tab_labels)))
        }
    }
    val safeTabIdx = state.selectedTab.coerceIn(0, availableTabs.lastIndex)

    Column(modifier = Modifier.fillMaxSize()) {
        SecondaryScrollableTabRow(selectedTabIndex = safeTabIdx, edgePadding = 16.dp) {
            availableTabs.forEachIndexed { index, item ->
                Tab(
                    selected = safeTabIdx == index,
                    onClick = { viewModel.selectTab(index) },
                    text = { Text(item.label, maxLines = 1) }
                )
            }
        }

        when (availableTabs[safeTabIdx].id) {
            "calc" -> MealCalculatorTab(
                state = state,
                barcodeEnabled = uiConfig.barcodeModuleEnabled,
                foodSearchEnabled = uiConfig.foodSearchModuleEnabled,
                viewModel = viewModel
            )
            "insulins" -> InsulinsInfoTab(
                state = state,
                regimen = insulinRegimen,
                viewModel = viewModel
            )
            "sensors" -> SensorsInfoTab()
            "labels" -> MedicationsInfoTab(state = state, viewModel = viewModel)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MealCalculatorTab(
    state: ToolsUiState,
    barcodeEnabled: Boolean,
    foodSearchEnabled: Boolean,
    viewModel: ToolsViewModel
) {
    var showScanner by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    val animatedBolus by animateFloatAsState(
        targetValue = state.totalBolus.toFloat(),
        animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing),
        label = "bolus_counter"
    )
    val displayBolus = ((animatedBolus * 10f).roundToInt() / 10.0)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(stringResource(R.string.tools_calc_title), style = MaterialTheme.typography.titleLarge)
        }

        // Flexible Food Search + Barcode block (adapts cleanly when either or both are disabled)
        if (foodSearchEnabled || barcodeEnabled) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (foodSearchEnabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = state.foodSearchQuery,
                                    onValueChange = viewModel::updateFoodSearchQuery,
                                    label = { Text(stringResource(R.string.tools_food_search_hint)) },
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = {
                                            focusManager.clearFocus()
                                            viewModel.searchFoodByName()
                                        }
                                    ),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                FilledTonalIconButton(
                                    onClick = {
                                        focusManager.clearFocus()
                                        viewModel.searchFoodByName()
                                    },
                                    modifier = Modifier.size(52.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Search,
                                        contentDescription = stringResource(R.string.tools_food_search_btn)
                                    )
                                }
                                if (barcodeEnabled) {
                                    FilledTonalIconButton(
                                        onClick = { showScanner = true },
                                        modifier = Modifier.size(52.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.QrCodeScanner,
                                            contentDescription = stringResource(R.string.tools_scan_barcode)
                                        )
                                    }
                                }
                            }
                        } else if (barcodeEnabled) {
                            Button(
                                onClick = { showScanner = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.tools_scan_barcode))
                            }
                        }

                        // "Você quis dizer:" clickable suggestions
                        AnimatedVisibility(
                            visible = foodSearchEnabled && state.liveDidYouMean.isNotEmpty(),
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        Icons.Default.AutoFixHigh,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.tools_did_you_mean),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    state.liveDidYouMean.forEach { suggestion ->
                                        SuggestionChip(
                                            onClick = {
                                                focusManager.clearFocus()
                                                viewModel.applyDidYouMeanAndSearch(suggestion)
                                            },
                                            label = { Text(suggestion, fontWeight = FontWeight.SemiBold) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (state.isScanningLookup) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                    Text(
                        stringResource(R.string.scanner_lookup_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        state.scannerError?.let { err ->
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        if (state.searchResults.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.tools_search_results_title, state.searchResults.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(state.searchResults, key = { "${it.barcode}_${it.name}" }) { item ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.selectSearchedProduct(item) }
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            item.nutriscoreGrade?.let { grade ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = grade,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        if (item.brand.isNotBlank()) {
                            Text(
                                text = item.brand,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "100g: ${item.carbsPer100g}g carbs (${item.netCarbsPer100g}g líq.)" +
                                (item.carbsPerServing?.let { " • Porção: ${it}g" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        if (state.tacoItems.isNotEmpty() && state.searchResults.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.tools_taco_local_match),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            items(state.tacoItems, key = { "taco_${it.name}" }) { taco ->
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = taco.carbsPer100g != null) { viewModel.selectTacoItem(taco) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(taco.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            val sub = buildString {
                                append("Por 100g")
                                taco.carbsPer100g?.let { append(" • ${it.roundToInt()}g carbs") }
                                taco.kcalPer100g?.let { append(" • $it kcal") }
                            }
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        if (taco.carbsPer100g != null) {
                            AssistChip(
                                onClick = { viewModel.selectTacoItem(taco) },
                                label = { Text("Usar") }
                            )
                        }
                    }
                }
            }
        }

        state.scannedProduct?.let { prod ->
            item {
                val portionsNumeric = state.portionsInput.replace(',', '.').toDoubleOrNull()?.coerceAtLeast(0.0) ?: 1.0
                val baseCarbs = ToolsViewModel.baseCarbsFor(prod, state.portionBasis)
                val scaledCarbs = ToolsViewModel.calculateScaledCarbs(prod, state.portionBasis, portionsNumeric)
                val scaledKcal = if (prod.kcalPer100g > 0.0 && state.portionBasis == PortionBasis.PER_100G) {
                    (prod.kcalPer100g * portionsNumeric).roundToInt()
                } else null

                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            AnimatedVisibility(visible = state.isLoadingProductImage || state.selectedProductImage != null) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.size(84.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                        val bmp = state.selectedProductImage
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp,
                                                contentDescription = prod.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clip(RoundedCornerShape(12.dp))
                                            )
                                        } else {
                                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                        }
                                    }
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = prod.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = viewModel::clearSelectedProduct,
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close), modifier = Modifier.size(20.dp))
                                    }
                                }
                                val metaParts = listOfNotNull(
                                    prod.brand.takeIf { it.isNotBlank() },
                                    prod.quantity,
                                    "EAN ${prod.barcode}"
                                ).joinToString(" • ")
                                Text(
                                    metaParts,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                prod.nutriscoreGrade?.let { grade ->
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Text(
                                            text = "Nutri-Score $grade",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Estimated Glycemic Index (IG) + Tricolor Bar
                        val estimatedGi = remember(prod) { ToolsViewModel.estimateGlycemicIndex(prod) }
                        val glycemicLoad = ToolsViewModel.calculateGlycemicLoad(estimatedGi, scaledCarbs)
                        val giLabel = when {
                            estimatedGi <= 55 -> "Boa escolha diária"
                            estimatedGi <= 69 -> "Saborear com moderação"
                            else -> "Atenção: pico glicêmico rápido"
                        }
                        val giColor = when {
                            estimatedGi <= 55 -> GlucoseInRange
                            estimatedGi <= 69 -> GlucoseHyper
                            else -> GlucoseHypo
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = "Índice Glicêmico Estimado",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = giLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = giColor,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Text(
                                        text = "$estimatedGi",
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = giColor
                                    )
                                }

                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(20.dp)
                                ) {
                                    val barHeight = 10.dp.toPx()
                                    val barTop = (size.height - barHeight) / 2f
                                    val w55 = size.width * 0.55f
                                    val w70 = size.width * 0.70f

                                    drawRoundRect(
                                        color = GlucoseInRange,
                                        topLeft = Offset(0f, barTop),
                                        size = Size(w55, barHeight),
                                        cornerRadius = CornerRadius(barHeight / 2f, barHeight / 2f)
                                    )
                                    drawRect(
                                        color = GlucoseHyper,
                                        topLeft = Offset(w55 - 2f, barTop),
                                        size = Size((w70 - w55) + 4f, barHeight)
                                    )
                                    drawRoundRect(
                                        color = GlucoseHypo,
                                        topLeft = Offset(w70, barTop),
                                        size = Size(size.width - w70, barHeight),
                                        cornerRadius = CornerRadius(barHeight / 2f, barHeight / 2f)
                                    )

                                    val markerX = ((estimatedGi / 100f).coerceIn(0.05f, 0.95f)) * size.width
                                    val cy = size.height / 2f
                                    drawCircle(color = Color.White, radius = 9.dp.toPx(), center = Offset(markerX, cy))
                                    drawCircle(
                                        color = Color(0xFF21232A),
                                        radius = 9.dp.toPx(),
                                        center = Offset(markerX, cy),
                                        style = Stroke(width = 3.dp.toPx())
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("● Baixo ≤ 55", style = MaterialTheme.typography.labelSmall, color = GlucoseInRange)
                                    Text("● Médio 56–69", style = MaterialTheme.typography.labelSmall, color = GlucoseHyper)
                                    Text("● Alto ≥ 70", style = MaterialTheme.typography.labelSmall, color = GlucoseHypo)
                                }
                            }
                        }

                        // Base choice: Serving vs 100g
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            prod.carbsPerServing?.let { srvCarbs ->
                                val srvLabel = prod.servingSize?.let { "Porção ($it): ${srvCarbs}g" } ?: "Porção: ${srvCarbs}g"
                                FilterChip(
                                    selected = state.portionBasis == PortionBasis.SERVING,
                                    onClick = { viewModel.selectPortionBasis(PortionBasis.SERVING) },
                                    label = { Text(srvLabel) }
                                )
                            }
                            FilterChip(
                                selected = state.portionBasis == PortionBasis.PER_100G,
                                onClick = { viewModel.selectPortionBasis(PortionBasis.PER_100G) },
                                label = { Text("100g: ${prod.netCarbsPer100g}g líq. (${prod.carbsPer100g}g total)") }
                            )
                        }

                        // Grafite & Âmbar Portion Block + Real-Time Glycemic Load (50+ friendly)
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFF21232A),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.tools_portions_label),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color(0xFFF5A623),
                                    fontWeight = FontWeight.SemiBold
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    FilledTonalIconButton(
                                        onClick = { viewModel.stepPortions(-0.5) },
                                        modifier = Modifier.size(52.dp)
                                    ) {
                                        Icon(Icons.Default.Remove, contentDescription = "-0.5")
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = "${state.portionsInput}x",
                                            style = MaterialTheme.typography.displaySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFFF5A623)
                                        )
                                        val unitSummary = if (state.portionBasis == PortionBasis.SERVING) {
                                            prod.servingSize?.let { "porção ($it)" } ?: "porção"
                                        } else "100g"
                                        Text(
                                            text = "$unitSummary • ${scaledCarbs}g carbs" +
                                                (scaledKcal?.let { " • $it kcal" } ?: ""),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.85f)
                                        )
                                    }
                                    FilledTonalIconButton(
                                        onClick = { viewModel.stepPortions(0.5) },
                                        modifier = Modifier.size(52.dp)
                                    ) {
                                        Icon(Icons.Default.Add, contentDescription = "+0.5")
                                    }
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    listOf("0.5", "1", "1.5", "2", "3").forEach { qty ->
                                        val isSel = state.portionsInput == qty
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (isSel) Color(0xFFF5A623) else Color.White.copy(alpha = 0.12f),
                                            modifier = Modifier.clickable { viewModel.updatePortions(qty) }
                                        ) {
                                            Text(
                                                text = "${qty}x",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isSel) Color(0xFF21232A) else Color.White,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                            )
                                        }
                                    }
                                }

                                HorizontalDivider(color = Color.White.copy(alpha = 0.15f))

                                val glLabel = when {
                                    glycemicLoad <= 10.0 -> "Baixa"
                                    glycemicLoad < 20.0 -> "Moderada"
                                    else -> "Alta"
                                }
                                val glColor = when {
                                    glycemicLoad <= 10.0 -> GlucoseInRange
                                    glycemicLoad < 20.0 -> GlucoseHyper
                                    else -> GlucoseHypo
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = "Carga Glicêmica da Porção",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White.copy(alpha = 0.8f)
                                        )
                                        Text(
                                            text = "$glycemicLoad",
                                            style = MaterialTheme.typography.headlineMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = glColor.copy(alpha = 0.22f)
                                    ) {
                                        Text(
                                            text = glLabel,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = glColor,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            text = "Por 100g: ${prod.kcalPer100g.toInt()} kcal • Açúcares: ${prod.sugarsPer100g}g • Fibras: ${prod.fiberPer100g}g • Proteínas: ${prod.proteinsPer100g}g • Gorduras: ${prod.fatPer100g}g",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Button(
                            onClick = viewModel::registerScannedProductAsMeal,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.tools_register_meal))
                        }
                        state.mealSavedMessage?.let { msg ->
                            Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = state.carbsInput,
                        onValueChange = viewModel::updateCarbs,
                        label = { Text(stringResource(R.string.tools_carbs_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = state.icrInput,
                        onValueChange = viewModel::updateIcr,
                        label = { Text(stringResource(R.string.tools_icr_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = state.glucoseInput,
                        onValueChange = viewModel::updateGlucose,
                        label = { Text(stringResource(R.string.tools_glucose_label)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (state.glucoseInput.isNotBlank()) {
                                    IconButton(onClick = { viewModel.updateGlucose("") }) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = stringResource(R.string.tools_glucose_clear),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                if (state.isSensorConnected) {
                                    if (state.isFetchingSensorGlucose) {
                                        Box(
                                            modifier = Modifier.size(48.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp
                                            )
                                        }
                                    } else {
                                        IconButton(onClick = viewModel::fetchCurrentGlucoseFromSensor) {
                                            Icon(
                                                Icons.Default.Sensors,
                                                contentDescription = stringResource(R.string.tools_glucose_refresh_sensor),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    if (state.isSensorConnected || state.latestSensorGlucose != null) {
                        val latestVal = state.latestSensorGlucose
                        val latestTs = state.latestSensorTimestampMs
                        val minsAgo = latestTs?.let { ((System.currentTimeMillis() - it) / 60_000L).coerceAtLeast(0L) }
                        val ageText = when {
                            minsAgo == null || minsAgo < 1L -> stringResource(R.string.tools_glucose_sensor_now)
                            minsAgo < 60L -> stringResource(R.string.tools_glucose_sensor_mins_ago, minsAgo.toInt())
                            else -> stringResource(R.string.tools_glucose_sensor_hours_ago, (minsAgo / 60L).toInt())
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (latestVal != null) {
                                AssistChip(
                                    onClick = viewModel::useLatestSensorGlucose,
                                    enabled = !state.isFetchingSensorGlucose,
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Sensors,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(
                                                R.string.tools_glucose_use_sensor,
                                                latestVal.roundToInt(),
                                                state.latestSensorTrend.orEmpty().ifBlank { "→" },
                                                ageText
                                            ),
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                )
                            }
                            if (state.isSensorConnected) {
                                AssistChip(
                                    onClick = viewModel::fetchCurrentGlucoseFromSensor,
                                    enabled = !state.isFetchingSensorGlucose,
                                    leadingIcon = {
                                        if (state.isFetchingSensorGlucose) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(14.dp),
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Icon(
                                                Icons.Default.Sync,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = if (state.isFetchingSensorGlucose) {
                                                stringResource(R.string.tools_glucose_sensor_loading)
                                            } else {
                                                stringResource(R.string.tools_glucose_fetch_sensor)
                                            },
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                )
                            }
                        }
                    }
                    state.sensorFetchError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = state.targetInput,
                            onValueChange = viewModel::updateTarget,
                            label = { Text(stringResource(R.string.tools_target_label)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = state.fsiInput,
                            onValueChange = viewModel::updateFsi,
                            label = { Text(stringResource(R.string.tools_fsi_label)) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Text(
                        text = "💡 1 unidade cobre ${state.icrInput.ifBlank { "15" }}g de carboidrato e baixa ${state.fsiInput.ifBlank { "50" }} mg/dL na glicose.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { focusManager.clearFocus() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.tools_calc_button))
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.tools_dose_title), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "$displayBolus U",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(
                            R.string.tools_dose_breakdown,
                            state.mealBolus.toString(),
                            state.correctionBolus.toString(),
                            state.activeInsulinDeducted.toString()
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    AnimatedVisibility(visible = state.isHighDoseWarning) {
                        Column {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.tools_high_dose_warn),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (state.totalBolus > 0.0) {
                        Button(
                            onClick = viewModel::recordCalculatedBolus,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("💉 Registrar aplicação de $displayBolus U")
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    state.bolusSavedMessage?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        text = stringResource(R.string.tools_dose_disclaimer),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showScanner && barcodeEnabled) {
        BarcodeScannerDialog(
            onBarcodeDetected = { code ->
                showScanner = false
                viewModel.lookupBarcode(code)
            },
            onDismiss = { showScanner = false }
        )
    }
}

@Composable
private fun MedicationsInfoTab(state: ToolsUiState, viewModel: ToolsViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(stringResource(R.string.tools_meds_title), style = MaterialTheme.typography.titleLarge)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.medicationQuery,
                    onValueChange = viewModel::updateMedicationQuery,
                    label = { Text(stringResource(R.string.tools_meds_hint)) },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Button(onClick = viewModel::searchMedication) {
                    Icon(Icons.Default.Search, contentDescription = null)
                }
            }
        }
        if (state.isLookingUpMedication) {
            item { CircularProgressIndicator(modifier = Modifier.size(24.dp)) }
        }
        state.medicationError?.let { err ->
            item { Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        }
        state.medicationInfo?.let { info ->
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(info.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(info.glycemicNote, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        Text(info.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InsulinsInfoTab(
    state: ToolsUiState,
    regimen: InsulinRegimenConfig,
    viewModel: ToolsViewModel
) {
    LaunchedEffect(Unit) {
        viewModel.refreshInsulinConsumption()
    }

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<InsulinCategory?>(null) }
    var showFineTuning by remember { mutableStateOf(false) }

    var rapidName by remember(regimen) { mutableStateOf(regimen.rapidName) }
    var rapidOnset by remember(regimen) { mutableStateOf(regimen.rapidOnsetMinutes.toString()) }
    var rapidPeak by remember(regimen) { mutableStateOf(regimen.rapidPeakMinutes.toString()) }
    var rapidDuration by remember(regimen) { mutableStateOf(regimen.rapidDurationMinutes.toString()) }
    var rapidUnitsPerCont by remember(regimen) { mutableStateOf(regimen.rapidUnitsPerContainer.toInt().toString()) }
    var rapidContType by remember(regimen) { mutableStateOf(regimen.rapidContainerType) }

    var basalName by remember(regimen) { mutableStateOf(regimen.basalName) }
    var basalDurationHours by remember(regimen) { mutableStateOf(regimen.basalDurationHours.toString()) }
    var basalDailyUnits by remember(regimen) {
        mutableStateOf(if (regimen.basalDailyScheduledUnits > 0.0) regimen.basalDailyScheduledUnits.toInt().toString() else "")
    }
    var basalUnitsPerCont by remember(regimen) { mutableStateOf(regimen.basalUnitsPerContainer.toInt().toString()) }
    var basalContType by remember(regimen) { mutableStateOf(regimen.basalContainerType) }

    val filteredCatalog = remember(searchQuery, selectedCategory) {
        InsulinCatalog.search(query = searchQuery, category = selectedCategory)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth().animateContentSize()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.insulin_regimen_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.insulin_regimen_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Active summary pills so user immediately sees what powers IOB, chart, alerts & AI
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "⚡ Bolus / Refeição: ${regimen.rapidName}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Início ~${regimen.rapidOnsetMinutes} min • Pico ~${regimen.rapidPeakMinutes} min • DIA ${regimen.rapidDurationMinutes} min" +
                                    if (regimen.isPremixed) " • Pré-mistura (${(regimen.rapidFraction * 100).toInt()}% rápida)" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (regimen.rapidClinicalNotes.isNotBlank()) {
                                Text(
                                    text = regimen.rapidClinicalNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                            Text(
                                text = "🛡️ Basal / Contínua: ${regimen.basalName}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Duração ~${regimen.basalDurationHours}h • ${regimen.basalContainerType}" +
                                    if (regimen.basalDailyScheduledUnits > 0.0) " • ${regimen.basalDailyScheduledUnits.toInt()}U/dia" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (regimen.basalClinicalNotes.isNotBlank()) {
                                Text(
                                    text = regimen.basalClinicalNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Category filter + Searchable Autocomplete Picker
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("Todas (${InsulinCatalog.entries.size})") }
                        )
                        InsulinCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                                label = { Text(cat.labelPt) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Pesquisar marca ou princípio ativo") },
                        placeholder = { Text("Ex: Tresiba, Lantus, Zulrik, Fiasp, Ryzodeg, SUS...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Limpar")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Scrollable filtered catalog selector list (1-tap apply to whole app)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            filteredCatalog.forEach { entry ->
                                val isCurrentSelected = regimen.rapidName == entry.displayName ||
                                    regimen.basalName == entry.displayName
                                InsulinCatalogSelectorRow(
                                    entry = entry,
                                    isSelected = isCurrentSelected,
                                    onSelect = {
                                        viewModel.applyCatalogEntry(entry)
                                        searchQuery = ""
                                    }
                                )
                            }
                        }
                    }

                    // Collapsible fine-tuning & fixed basal dose
                    TextButtonOrToggle(
                        expanded = showFineTuning,
                        onClick = { showFineTuning = !showFineTuning }
                    )

                    AnimatedVisibility(visible = showFineTuning) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = rapidName,
                                onValueChange = { rapidName = it },
                                label = { Text(stringResource(R.string.insulin_rapid_name_label)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = rapidOnset,
                                    onValueChange = { rapidOnset = it },
                                    label = { Text(stringResource(R.string.insulin_onset_label)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = rapidDuration,
                                    onValueChange = { rapidDuration = it },
                                    label = { Text(stringResource(R.string.insulin_dia_label)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = rapidUnitsPerCont,
                                    onValueChange = { rapidUnitsPerCont = it },
                                    label = { Text(stringResource(R.string.insulin_units_per_pen_label)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = rapidContType,
                                    onValueChange = { rapidContType = it },
                                    label = { Text(stringResource(R.string.insulin_container_label)) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.4f)
                                )
                            }

                            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                            OutlinedTextField(
                                value = basalName,
                                onValueChange = { basalName = it },
                                label = { Text(stringResource(R.string.insulin_basal_name_label)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = basalDurationHours,
                                    onValueChange = { basalDurationHours = it },
                                    label = { Text(stringResource(R.string.insulin_basal_duration_h)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = basalDailyUnits,
                                    onValueChange = { basalDailyUnits = it },
                                    label = { Text(stringResource(R.string.insulin_basal_daily_u)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = basalUnitsPerCont,
                                    onValueChange = { basalUnitsPerCont = it },
                                    label = { Text(stringResource(R.string.insulin_units_per_pen_label)) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = basalContType,
                                    onValueChange = { basalContType = it },
                                    label = { Text(stringResource(R.string.insulin_container_label)) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.4f)
                                )
                            }

                            Button(
                                onClick = {
                                    viewModel.saveInsulinRegimen(
                                        regimen.copy(
                                            rapidName = rapidName,
                                            rapidOnsetMinutes = rapidOnset.toIntOrNull() ?: regimen.rapidOnsetMinutes,
                                            rapidPeakMinutes = rapidPeak.toIntOrNull() ?: regimen.rapidPeakMinutes,
                                            rapidDurationMinutes = rapidDuration.toIntOrNull() ?: regimen.rapidDurationMinutes,
                                            rapidUnitsPerContainer = rapidUnitsPerCont.toDoubleOrNull() ?: regimen.rapidUnitsPerContainer,
                                            rapidContainerType = rapidContType,
                                            basalName = basalName,
                                            basalDurationHours = basalDurationHours.toIntOrNull() ?: regimen.basalDurationHours,
                                            basalDailyScheduledUnits = basalDailyUnits.toDoubleOrNull() ?: 0.0,
                                            basalUnitsPerContainer = basalUnitsPerCont.toDoubleOrNull() ?: regimen.basalUnitsPerContainer,
                                            basalContainerType = basalContType
                                        )
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.insulin_save_regimen))
                            }
                        }
                    }

                    state.insulinSavedMessage?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        state.consumptionReport?.let { report ->
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth().animateContentSize()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = stringResource(R.string.insulin_consumption_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(R.string.insulin_consumption_window, report.observedDays),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        InsulinConsumptionSection(
                            item = report.rapid,
                            onMarkNewOpened = viewModel::markRapidContainerOpenedNow
                        )
                        HorizontalDivider()
                        InsulinConsumptionSection(
                            item = report.basal,
                            onMarkNewOpened = viewModel::markBasalContainerOpenedNow
                        )
                    }
                }
            }
        }

        item {
            Text(
                text = "Guia Farmacológico Completo (${filteredCatalog.size})",
                style = MaterialTheme.typography.titleLarge
            )
        }
        items(filteredCatalog, key = { "guide_${it.id}" }) { entry ->
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${entry.activeIngredient} (${entry.brands.joinToString(", ")})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${entry.category.labelPt} • ${entry.subCategory} • Início: ${entry.onsetLabel} • Pico: ${entry.peakLabel} • Duração: ${entry.durationLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = entry.clinicalNotes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun InsulinCatalogSelectorRow(
    entry: InsulinCatalogEntry,
    isSelected: Boolean,
    onSelect: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
        else MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = entry.brands.joinToString(", "),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Text(
                    text = if (isSelected) "✓ Em uso" else entry.subCategory,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = "${entry.activeIngredient} • Início ${entry.onsetLabel} • Duração ${entry.durationLabel}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TextButtonOrToggle(expanded: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            if (expanded) "Ocultar ajuste fino & dose basal diária"
            else "Ajuste fino (DIA, unidades/caneta e dose basal fixa)"
        )
    }
}

@Composable
private fun InsulinConsumptionSection(
    item: InsulinConsumptionItem,
    onMarkNewOpened: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "${item.category}: ${item.name}",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "${item.containerLabel} • Média: ${item.avgDailyUnits} U/dia",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (item.doseCount > 0) {
            Text(
                text = stringResource(
                    R.string.insulin_consumption_details,
                    item.doseCount,
                    item.loggedDays,
                    item.totalPeriodUnits.toString()
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (item.estimatedDaysPerContainer != null && item.estimatedContainersPerMonth != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(
                            R.string.insulin_duration_estimate,
                            item.estimatedDaysPerContainer.toString()
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = stringResource(
                            R.string.insulin_monthly_estimate,
                            item.estimatedContainersPerMonth.toString(),
                            item.estimatedMonthlyUnits.toInt()
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        } else {
            Text(
                text = stringResource(R.string.insulin_no_consumption_data),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item.remainingUnitsInCurrentContainer?.let { rem ->
            val frac = (rem / item.unitsPerContainer).toFloat().coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { frac },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
            )
            Text(
                text = stringResource(
                    R.string.insulin_remaining_estimate,
                    rem.toString(),
                    item.unitsUsedSinceOpened.toString(),
                    item.estimatedDaysLeftInCurrentContainer?.toString() ?: "--"
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        OutlinedButton(
            onClick = onMarkNewOpened,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.insulin_open_new_container))
        }
    }
}

@Composable
private fun SensorsInfoTab() {
    val sensors = remember {
        listOf(
            Triple("FreeStyle Libre 2 / 3", "Duração: 14 dias • Leituras contínuas", "Mede a glicose no líquido intersticial. Pode haver atraso fisiológico (lag time) de 5–10 min em variações rápidas."),
            Triple("Dexcom G6 / G7", "Duração: 10 dias • Leituras a cada 5 min", "Integração nativa com alertas preditivos e Health Connect."),
            Triple("Nightscout / xDrip+ / Juggluco", "REST API Aberta", "Compatível com quase qualquer sensor CGM via integração Nightscout nas Configurações."),
            Triple("Boas Práticas de Uso (CGM)", "Calibração & Ponta de Dedo", "Sempre confirme com glicemia capilar quando os sintomas não corresponderem ao valor exibido pelo sensor.")
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Text(stringResource(R.string.tools_sensors_title), style = MaterialTheme.typography.titleLarge) }
        items(sensors, key = { it.first }) { (title, sub, desc) ->
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(sub, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
