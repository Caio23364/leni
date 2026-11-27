package com.libre.metabolic.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.libre.metabolic.R
import com.libre.metabolic.ui.theme.GlucoseInRange
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private fun formatNameForBarcode(format: Int): String = when (format) {
    Barcode.FORMAT_EAN_13 -> "EAN-13"
    Barcode.FORMAT_EAN_8 -> "EAN-8"
    Barcode.FORMAT_UPC_A -> "UPC-A"
    Barcode.FORMAT_UPC_E -> "UPC-E"
    Barcode.FORMAT_CODE_128 -> "CODE-128"
    Barcode.FORMAT_QR_CODE -> "QR"
    else -> "Código"
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(ExperimentalGetImage::class)
@Composable
fun BarcodeScannerDialog(
    onBarcodeDetected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var manualBarcode by remember { mutableStateOf("") }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> hasCameraPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.QrCodeScanner,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            stringResource(R.string.scanner_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            stringResource(R.string.scanner_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
                }
            }

            if (!hasCameraPermission) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            stringResource(R.string.scanner_permission_hint),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                            Text(stringResource(R.string.scanner_allow_camera))
                        }
                    }
                }
            } else {
                var cameraErrorMsg by remember { mutableStateOf<String?>(null) }
                var cameraRef by remember { mutableStateOf<Camera?>(null) }
                var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
                var torchEnabled by remember { mutableStateOf(false) }
                var hasFlashUnit by remember { mutableStateOf(false) }
                var zoomLinear by remember { mutableFloatStateOf(0.15f) }
                var focusTapPoint by remember { mutableStateOf<Offset?>(null) }
                var isFocusing by remember { mutableStateOf(false) }
                var detectedCode by remember { mutableStateOf<String?>(null) }
                var detectedFormat by remember { mutableStateOf<String?>(null) }
                var statusBanner by remember { mutableStateOf<String?>(null) }

                val detectedOnce = remember { AtomicBoolean(false) }
                val isClosing = remember { AtomicBoolean(false) }
                val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
                val scanner = remember {
                    val opts = BarcodeScannerOptions.Builder()
                        .setBarcodeFormats(
                            Barcode.FORMAT_EAN_13,
                            Barcode.FORMAT_EAN_8,
                            Barcode.FORMAT_UPC_A,
                            Barcode.FORMAT_UPC_E,
                            Barcode.FORMAT_CODE_128,
                            Barcode.FORMAT_QR_CODE
                        )
                        .build()
                    BarcodeScanning.getClient(opts)
                }

                // Auto-fade focus indicator after tap
                LaunchedEffect(focusTapPoint) {
                    if (focusTapPoint != null) {
                        delay(1300L)
                        focusTapPoint = null
                        isFocusing = false
                    }
                }

                // Brief visual lock confirmation before returning detected barcode
                LaunchedEffect(detectedCode) {
                    val code = detectedCode ?: return@LaunchedEffect
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    delay(260L)
                    onBarcodeDetected(code)
                }

                DisposableEffect(Unit) {
                    onDispose {
                        isClosing.set(true)
                        detectedOnce.set(true)
                        analysisExecutor.execute {
                            runCatching { scanner.close() }
                        }
                        runCatching { analysisExecutor.shutdown() }
                    }
                }

                DisposableEffect(lifecycleOwner, previewViewRef) {
                    val previewView = previewViewRef ?: return@DisposableEffect onDispose { }
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                    val mainExecutor = ContextCompat.getMainExecutor(context)

                    val listener = Runnable {
                        if (isClosing.get()) return@Runnable
                        runCatching {
                            val cameraProvider = cameraProviderFuture.get()

                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }

                            val resolutionSelector = ResolutionSelector.Builder()
                                .setResolutionStrategy(
                                    ResolutionStrategy(
                                        Size(1280, 720),
                                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                    )
                                )
                                .build()

                            val imageAnalysis = ImageAnalysis.Builder()
                                .setResolutionSelector(resolutionSelector)
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()

                            imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                if (isClosing.get() || detectedOnce.get()) {
                                    imageProxy.close()
                                    return@setAnalyzer
                                }
                                val mediaImage = imageProxy.image
                                if (mediaImage == null) {
                                    imageProxy.close()
                                    return@setAnalyzer
                                }
                                val inputImage = runCatching {
                                    InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                                }.getOrNull()

                                if (inputImage == null) {
                                    imageProxy.close()
                                    return@setAnalyzer
                                }

                                scanner.process(inputImage)
                                    .addOnSuccessListener { barcodes ->
                                        if (isClosing.get() || detectedOnce.get()) return@addOnSuccessListener
                                        val match = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }
                                        val raw = match?.rawValue?.trim()
                                        if (!raw.isNullOrBlank() && detectedOnce.compareAndSet(false, true)) {
                                            detectedFormat = formatNameForBarcode(match.format)
                                            detectedCode = raw
                                        }
                                    }
                                    .addOnCompleteListener {
                                        imageProxy.close()
                                    }
                            }

                            cameraProvider.unbindAll()
                            val boundCamera = cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                imageAnalysis
                            )
                            cameraRef = boundCamera
                            hasFlashUnit = boundCamera.cameraInfo.hasFlashUnit()
                            // Slight initial zoom helps macro focus on small food barcodes
                            boundCamera.cameraControl.setLinearZoom(zoomLinear)
                        }.onFailure { err ->
                            cameraErrorMsg = err.localizedMessage ?: "Erro ao iniciar câmera"
                        }
                    }

                    cameraProviderFuture.addListener(listener, mainExecutor)

                    onDispose {
                        runCatching {
                            if (cameraProviderFuture.isDone) {
                                cameraProviderFuture.get().unbindAll()
                            }
                        }
                        cameraRef = null
                    }
                }

                if (cameraErrorMsg != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                stringResource(R.string.scanner_camera_error_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "${stringResource(R.string.scanner_camera_error_sub)} ($cameraErrorMsg)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                } else {
                    val focusScale by animateFloatAsState(
                        targetValue = if (isFocusing) 0.85f else 1.0f,
                        animationSpec = tween(durationMillis = 220),
                        label = "focus_ring_scale"
                    )
                    val primaryAmber = MaterialTheme.colorScheme.primary
                    val frameColor = if (detectedCode != null) GlucoseInRange else primaryAmber

                    // Viewfinder Box with Tap-to-Focus + Framing Square + Torch
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(270.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(Color.Black)
                    ) {
                        AndroidView(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectTapGestures { tapOffset ->
                                        val view = previewViewRef ?: return@detectTapGestures
                                        val cam = cameraRef ?: return@detectTapGestures
                                        focusTapPoint = tapOffset
                                        isFocusing = true
                                        statusBanner = context.getString(R.string.scanner_focusing)
                                        runCatching {
                                            val point = view.meteringPointFactory.createPoint(tapOffset.x, tapOffset.y)
                                            val action = FocusMeteringAction.Builder(
                                                point,
                                                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                                            )
                                                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                                .build()
                                            cam.cameraControl.startFocusAndMetering(action)
                                                .addListener(
                                                    { statusBanner = null },
                                                    ContextCompat.getMainExecutor(context)
                                                )
                                        }
                                    }
                                },
                            factory = { ctx ->
                                PreviewView(ctx).apply {
                                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                    previewViewRef = this
                                }
                            }
                        )

                        // Darkened Scrim + Framing Reticle + Laser Line + Tap Focus Square
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        ) {
                            val boxW = size.width * 0.78f
                            val boxH = size.height * 0.56f
                            val left = (size.width - boxW) / 2f
                            val top = (size.height - boxH) / 2f
                            val frameRect = Rect(left, top, left + boxW, top + boxH)
                            val cornerPx = 18.dp.toPx()

                            // Scrim outside scanning window
                            drawRect(color = Color.Black.copy(alpha = 0.52f))
                            drawRoundRect(
                                color = Color.Transparent,
                                topLeft = frameRect.topLeft,
                                size = frameRect.size,
                                cornerRadius = CornerRadius(cornerPx, cornerPx),
                                blendMode = BlendMode.Clear
                            )

                            // Subtle inner border
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.28f),
                                topLeft = frameRect.topLeft,
                                size = frameRect.size,
                                cornerRadius = CornerRadius(cornerPx, cornerPx),
                                style = Stroke(width = 1.5.dp.toPx())
                            )

                            // Bold corner brackets indicating barcode target zone
                            val bracketLen = 26.dp.toPx()
                            val strokeW = 4.dp.toPx()
                            val r = frameRect.right
                            val b = frameRect.bottom

                            // Top-Left
                            drawLine(frameColor, Offset(left, top + bracketLen), Offset(left, top + 6f), strokeW, StrokeCap.Round)
                            drawLine(frameColor, Offset(left + 6f, top), Offset(left + bracketLen, top), strokeW, StrokeCap.Round)
                            // Top-Right
                            drawLine(frameColor, Offset(r - bracketLen, top), Offset(r - 6f, top), strokeW, StrokeCap.Round)
                            drawLine(frameColor, Offset(r, top + 6f), Offset(r, top + bracketLen), strokeW, StrokeCap.Round)
                            // Bottom-Left
                            drawLine(frameColor, Offset(left, b - bracketLen), Offset(left, b - 6f), strokeW, StrokeCap.Round)
                            drawLine(frameColor, Offset(left + 6f, b), Offset(left + bracketLen, b), strokeW, StrokeCap.Round)
                            // Bottom-Right
                            drawLine(frameColor, Offset(r - bracketLen, b), Offset(r - 6f, b), strokeW, StrokeCap.Round)
                            drawLine(frameColor, Offset(r, b - 6f), Offset(r, b - bracketLen), strokeW, StrokeCap.Round)

                            // Tap-to-focus square indicator
                            focusTapPoint?.let { tap ->
                                val ringSize = 54.dp.toPx() * focusScale
                                val half = ringSize / 2f
                                val clampedX = tap.x.coerceIn(half, size.width - half)
                                val clampedY = tap.y.coerceIn(half, size.height - half)
                                drawRoundRect(
                                    color = primaryAmber,
                                    topLeft = Offset(clampedX - half, clampedY - half),
                                    size = androidx.compose.ui.geometry.Size(ringSize, ringSize),
                                    cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx()),
                                    style = Stroke(width = 2.5.dp.toPx())
                                )
                                drawCircle(
                                    color = primaryAmber,
                                    radius = 3.dp.toPx(),
                                    center = Offset(clampedX, clampedY)
                                )
                            }
                        }

                        if (detectedCode == null) {
                            ScannerLaserOverlay(laserColor = primaryAmber.copy(alpha = 0.85f))
                        }

                        // Top overlay controls: status pill + torch button
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color.Black.copy(alpha = 0.65f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        Icons.Default.CenterFocusStrong,
                                        contentDescription = null,
                                        tint = if (detectedCode != null) GlucoseInRange else primaryAmber,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    val pillText = when {
                                        detectedCode != null -> stringResource(
                                            R.string.scanner_detected_badge,
                                            detectedFormat ?: "EAN",
                                            detectedCode!!
                                        )
                                        statusBanner != null -> statusBanner!!
                                        else -> stringResource(R.string.scanner_tap_focus_hint)
                                    }
                                    Text(
                                        text = pillText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            if (hasFlashUnit) {
                                FilledTonalIconButton(
                                    onClick = {
                                        val next = !torchEnabled
                                        torchEnabled = next
                                        runCatching { cameraRef?.cameraControl?.enableTorch(next) }
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = if (torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                                        contentDescription = stringResource(R.string.scanner_toggle_flash),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        // Bottom instruction inside viewfinder
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.Black.copy(alpha = 0.6f),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.scanner_aim_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }

                    // Smooth Zoom Slider for small packaging barcodes
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.scanner_zoom_label),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = zoomLinear,
                            onValueChange = { newZoom ->
                                zoomLinear = newZoom
                                runCatching { cameraRef?.cameraControl?.setLinearZoom(newZoom) }
                            },
                            valueRange = 0f..0.75f,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${(1f + zoomLinear * 2f).let { "%.1fx".format(it) }}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Manual barcode fallback
            AnimatedVisibility(visible = true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = manualBarcode,
                        onValueChange = { manualBarcode = it.filter { ch -> ch.isDigit() } },
                        label = { Text(stringResource(R.string.scanner_manual_hint)) },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Search
                        ),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                val clean = manualBarcode.trim()
                                if (clean.length >= 4) onBarcodeDetected(clean)
                            }
                        ),
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                    Button(
                        onClick = {
                            val clean = manualBarcode.trim()
                            if (clean.isNotEmpty()) onBarcodeDetected(clean)
                        },
                        enabled = manualBarcode.trim().length >= 4,
                        modifier = Modifier.height(54.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.Search, contentDescription = stringResource(R.string.scanner_manual_lookup))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.scanner_manual_btn))
                    }
                }
            }
        }
    }
}

@Composable
private fun ScannerLaserOverlay(
    laserColor: Color,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "scanner_laser")
    val scanProgress by infiniteTransition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1750, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "laser_line"
    )
    Canvas(modifier = modifier.fillMaxSize()) {
        val boxW = size.width * 0.78f
        val boxH = size.height * 0.56f
        val left = (size.width - boxW) / 2f
        val top = (size.height - boxH) / 2f
        val r = left + boxW
        val laserY = top + (boxH * scanProgress)
        drawLine(
            color = laserColor,
            start = Offset(left + 12.dp.toPx(), laserY),
            end = Offset(r - 12.dp.toPx(), laserY),
            strokeWidth = 2.5.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}
