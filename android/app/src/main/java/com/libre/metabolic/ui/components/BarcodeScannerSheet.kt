package com.libre.metabolic.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import java.util.concurrent.Executors

@Composable
fun BarcodeScannerDialog(
    onBarcodeDetected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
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
                Text("Escanear Código de Barras", style = MaterialTheme.typography.titleMedium)

                if (!hasCameraPermission) {
                    Text(
                        "Permita o acesso à câmera para ler códigos EAN-13 offline.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                        Text("Permitir Câmera")
                    }
                } else {
                    var cameraController by remember { mutableStateOf<LifecycleCameraController?>(null) }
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
                    val detectedOnce = remember { java.util.concurrent.atomic.AtomicBoolean(false) }

                    DisposableEffect(Unit) {
                        onDispose {
                            cameraController?.clearImageAnalysisAnalyzer()
                            cameraController?.unbind()
                            scanner.close()
                            executor.shutdown()
                        }
                    }

                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp),
                        factory = { ctx ->
                            val previewView = PreviewView(ctx)
                            val controller = LifecycleCameraController(ctx).apply {
                                setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
                            }
                            cameraController = controller
                            val analyzer = MlKitAnalyzer(
                                listOf(scanner),
                                ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED,
                                executor,
                                Consumer<MlKitAnalyzer.Result> { result ->
                                    if (detectedOnce.get()) return@Consumer
                                    val code = result.getValue(scanner)?.firstOrNull()?.rawValue
                                    if (!code.isNullOrBlank()) {
                                        if (!detectedOnce.compareAndSet(false, true)) return@Consumer
                                        previewView.post { onBarcodeDetected(code) }
                                    }
                                }
                            )
                            controller.setImageAnalysisAnalyzer(executor, analyzer)
                            controller.bindToLifecycle(lifecycleOwner)
                            previewView.controller = controller
                            previewView
                        }
                    )

                    Text(
                        "Aponte para o código de barras do alimento (Open Food Facts).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("Fechar")
                }
            }
        }
    }
}
