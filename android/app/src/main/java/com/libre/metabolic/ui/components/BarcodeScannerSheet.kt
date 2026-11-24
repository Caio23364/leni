package com.libre.metabolic.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.libre.metabolic.R
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun BarcodeScannerDialog(
    onBarcodeDetected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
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

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(stringResource(R.string.scanner_title), style = MaterialTheme.typography.titleMedium)

                if (!hasCameraPermission) {
                    Text(
                        stringResource(R.string.scanner_permission_hint),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                        Text(stringResource(R.string.scanner_allow_camera))
                    }
                } else {
                    var cameraError by remember { mutableStateOf(false) }
                    val executor = remember { Executors.newSingleThreadExecutor() }
                    val scanner = remember {
                        val opts = BarcodeScannerOptions.Builder()
                            .setBarcodeFormats(
                                Barcode.FORMAT_EAN_13,
                                Barcode.FORMAT_EAN_8,
                                Barcode.FORMAT_UPC_A,
                                Barcode.FORMAT_UPC_E
                            )
                            .build()
                        BarcodeScanning.getClient(opts)
                    }
                    val detectedOnce = remember { AtomicBoolean(false) }

                    if (!cameraError) {
                        AndroidView(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(RoundedCornerShape(12.dp)),
                            factory = { ctx ->
                                val previewView = PreviewView(ctx).apply {
                                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                }
                                runCatching {
                                    val controller = LifecycleCameraController(ctx).apply {
                                        setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
                                    }
                                    val analyzer = MlKitAnalyzer(
                                        listOf(scanner),
                                        ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED,
                                        executor,
                                        Consumer<MlKitAnalyzer.Result> { result ->
                                            if (detectedOnce.get()) return@Consumer
                                            val code = runCatching {
                                                result.getValue(scanner)?.firstOrNull()?.rawValue
                                            }.getOrNull()
                                            if (!code.isNullOrBlank()) {
                                                if (!detectedOnce.compareAndSet(false, true)) return@Consumer
                                                previewView.post { onBarcodeDetected(code) }
                                            }
                                        }
                                    )
                                    controller.setImageAnalysisAnalyzer(executor, analyzer)
                                    controller.bindToLifecycle(lifecycleOwner)
                                    previewView.controller = controller
                                }.onFailure {
                                    cameraError = true
                                }
                                previewView
                            },
                            onRelease = { view ->
                                detectedOnce.set(true)
                                val controller = view.controller as? LifecycleCameraController
                                view.controller = null
                                runCatching { controller?.clearImageAnalysisAnalyzer() }
                                runCatching { controller?.unbind() }
                                Handler(Looper.getMainLooper()).postDelayed({
                                    runCatching { scanner.close() }
                                    runCatching { executor.shutdown() }
                                }, 500L)
                            }
                        )

                        Text(
                            stringResource(R.string.scanner_aim_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = manualBarcode,
                        onValueChange = { manualBarcode = it },
                        label = { Text(stringResource(R.string.scanner_manual_hint)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            val clean = manualBarcode.trim()
                            if (clean.isNotEmpty()) onBarcodeDetected(clean)
                        },
                        enabled = manualBarcode.isNotBlank()
                    ) {
                        Icon(Icons.Default.Search, contentDescription = stringResource(R.string.scanner_manual_lookup))
                    }
                }

                Spacer(Modifier.height(2.dp))
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.action_close))
                }
            }
        }
    }
}
