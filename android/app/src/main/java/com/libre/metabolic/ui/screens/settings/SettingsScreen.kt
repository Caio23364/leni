package com.libre.metabolic.ui.screens.settings

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun SettingsScreen(viewModel: SettingsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val savedKey by viewModel.geminiApiKey.collectAsStateWithLifecycle()
    val savedEmail by viewModel.libreEmail.collectAsStateWithLifecycle()
    val savedPassword by viewModel.librePassword.collectAsStateWithLifecycle()
    val savedRegion by viewModel.libreRegion.collectAsStateWithLifecycle()
    val savedNsUrl by viewModel.nightscoutUrl.collectAsStateWithLifecycle()
    val savedNsSecret by viewModel.nightscoutSecret.collectAsStateWithLifecycle()
    val hcEnabled by viewModel.healthConnectEnabled.collectAsStateWithLifecycle()
    val isSickDayActive by viewModel.isSickDayActive.collectAsStateWithLifecycle()

    var apiKeyText by remember(savedKey) { mutableStateOf(savedKey) }
    var libreEmailText by remember(savedEmail) { mutableStateOf(savedEmail) }
    var librePasswordText by remember(savedPassword) { mutableStateOf(savedPassword) }
    var libreRegionText by remember(savedRegion) { mutableStateOf(savedRegion) }
    var nsUrlText by remember(savedNsUrl) { mutableStateOf(savedNsUrl) }
    var nsSecretText by remember(savedNsSecret) { mutableStateOf(savedNsSecret) }
    var ageText by remember(state.ageInput) { mutableStateOf(state.ageInput) }
    var weightText by remember(state.weightInput) { mutableStateOf(state.weightInput) }

    val context = LocalContext.current
    val hcPermissions = remember {
        setOf(
            HealthPermission.getReadPermission(BloodGlucoseRecord::class),
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(ExerciseSessionRecord::class),
            HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
            HealthPermission.getReadPermission(WeightRecord::class)
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) {
        viewModel.checkHealthConnectStatus()
    }

    LaunchedEffect(Unit) {
        viewModel.checkHealthConnectStatus()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text("Configurações (On-Device)", style = MaterialTheme.typography.headlineMedium)
        }

        state.statusMessage?.let { msg ->
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(msg, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        // LibreLinkUp Direct Config
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("LibreLinkUp (CGM Nuvem)", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = libreEmailText,
                        onValueChange = { libreEmailText = it },
                        label = { Text("Email LibreLinkUp") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = librePasswordText,
                        onValueChange = { librePasswordText = it },
                        label = { Text("Senha") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = libreRegionText,
                        onValueChange = { libreRegionText = it },
                        label = { Text("Região (ex: la, us, eu)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(onClick = { viewModel.saveAndSyncLibre(libreEmailText, librePasswordText, libreRegionText) }) {
                        Text("Salvar & Sincronizar Libre")
                    }
                }
            }
        }

        // Nightscout REST API Config
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Nightscout REST API (Dexcom/xDrip+/Libre)", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = nsUrlText,
                        onValueChange = { nsUrlText = it },
                        label = { Text("URL Nightscout (ex: https://meu.herokuapp.com)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = nsSecretText,
                        onValueChange = { nsSecretText = it },
                        label = { Text("API Secret (Opcional)") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(onClick = { viewModel.saveAndSyncNightscout(nsUrlText, nsSecretText) }) {
                        Text("Salvar & Sincronizar Nightscout")
                    }
                }
            }
        }

        // Gemini API Key
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Copiloto IA (Google Gemini)", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = apiKeyText,
                        onValueChange = { apiKeyText = it },
                        label = { Text("GEMINI_API_KEY") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(onClick = { viewModel.saveGeminiApiKey(apiKeyText) }) {
                        Text("Salvar Chave")
                    }
                }
            }
        }

        // Health Connect Integration
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Android Health Connect (CGM)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = when {
                            !state.isHealthConnectAvailable -> "Health Connect não instalado ou indisponível."
                            state.hasHealthConnectPermissions -> "Permissão de leitura de glicose concedida."
                            else -> "Permissão necessária para ler registros de glicose automaticamente."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Sincronização automática", style = MaterialTheme.typography.bodyLarge)
                        Switch(
                            checked = hcEnabled,
                            onCheckedChange = { viewModel.setHealthConnectEnabled(it) }
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.isHealthConnectAvailable && !state.hasHealthConnectPermissions) {
                            Button(onClick = {
                                runCatching { permissionLauncher.launch(hcPermissions) }
                                    .onFailure {
                                        runCatching {
                                            context.startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
                                        }
                                    }
                            }) {
                                Text("Conceder Permissão")
                            }
                        }
                        OutlinedButton(
                            onClick = { viewModel.syncHealthConnectNow() },
                            enabled = state.hasHealthConnectPermissions
                        ) {
                            Text("Importar Agora")
                        }
                    }
                }
            }
        }

        // Metabolic Profile
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Perfil Metabólico", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = ageText,
                            onValueChange = { ageText = it },
                            label = { Text("Idade") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = weightText,
                            onValueChange = { weightText = it },
                            label = { Text("Peso (kg)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                    Button(onClick = { viewModel.saveProfile(ageText, weightText) }) {
                        Text("Atualizar Perfil")
                    }
                }
            }
        }

        // Sick Day Mode
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Modo Atenção (Sick Day)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Ativa o banner de hidratação e monitoramento de cetonas por 24 horas.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    if (isSickDayActive) {
                        Button(onClick = { viewModel.toggleSickDay(true) }) {
                            Text("Desativar Modo Atenção")
                        }
                    } else {
                        OutlinedButton(onClick = { viewModel.toggleSickDay(false) }) {
                            Text("Ativar por 24h")
                        }
                    }
                }
            }
        }

        // Battery Optimization Guidance (Background Sync Reliability)
        item {
            val powerManager = remember { context.getSystemService(PowerManager::class.java) }
            val isIgnoringBattery = remember {
                powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
            }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Sincronização em Segundo Plano", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (isIgnoringBattery) {
                            "Otimização de bateria desativada. Alertas e sincronização em segundo plano estão protegidos."
                        } else {
                            "Em dispositivos Xiaomi/Samsung, o modo de economia pode pausar alertas de glicose. Recomendamos permitir execução sem restrições."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!isIgnoringBattery) {
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = {
                            runCatching {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                                context.startActivity(intent)
                            }
                        }) {
                            Text("Configurar Bateria do App")
                        }
                    }
                }
            }
        }
    }
}
