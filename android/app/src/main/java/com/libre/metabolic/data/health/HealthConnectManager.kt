package com.libre.metabolic.data.health

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.libre.metabolic.data.remote.dto.HealthConnectReadingDto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.round

enum class HealthConnectStatus {
    AVAILABLE,
    UPDATE_REQUIRED,
    UNAVAILABLE
}

data class PhysiologicalContext(
    val sleepHoursLastNight: Double? = null,
    val avgHrvMs: Double? = null,
    val recentExerciseMinutes: Long = 0L,
    val latestWeightKg: Double? = null,
    val latestHeightCm: Double? = null
)

data class HealthConnectSyncSummary(
    val glucoseReadings: List<HealthConnectReadingDto>,
    val latestWeightKg: Double?,
    val latestHeightCm: Double?,
    val grantedPermissionsCount: Int
)

@Singleton
class HealthConnectManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        const val PROVIDER_PACKAGE_NAME = "com.google.android.apps.healthdata"
    }

    val permissions = setOf(
        HealthPermission.getReadPermission(BloodGlucoseRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
        HealthPermission.getReadPermission(WeightRecord::class),
        HealthPermission.getReadPermission(HeightRecord::class)
    )

    fun getAvailabilityStatus(): HealthConnectStatus {
        val status = runCatching {
            HealthConnectClient.getSdkStatus(context, PROVIDER_PACKAGE_NAME)
        }.getOrElse {
            runCatching { HealthConnectClient.getSdkStatus(context) }
                .getOrDefault(HealthConnectClient.SDK_UNAVAILABLE)
        }
        return when (status) {
            HealthConnectClient.SDK_AVAILABLE -> HealthConnectStatus.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectStatus.UPDATE_REQUIRED
            else -> HealthConnectStatus.UNAVAILABLE
        }
    }

    fun isAvailable(): Boolean = getAvailabilityStatus() == HealthConnectStatus.AVAILABLE

    private fun getClient(): HealthConnectClient? {
        if (!isAvailable()) return null
        return runCatching { HealthConnectClient.getOrCreate(context) }.getOrNull()
    }

    suspend fun getGrantedPermissions(): Set<String> {
        val client = getClient() ?: return emptySet()
        return runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
    }

    suspend fun hasAllPermissions(): Boolean {
        val granted = getGrantedPermissions()
        return permissions.all { it in granted }
    }

    suspend fun hasAnyPermission(): Boolean {
        val granted = getGrantedPermissions()
        return permissions.any { it in granted }
    }

    fun buildInstallOrUpdateIntent(): Intent {
        val uriString = "market://details?id=$PROVIDER_PACKAGE_NAME&url=healthconnect%3A%2F%2Fonboarding"
        return Intent(Intent.ACTION_VIEW).apply {
            setPackage("com.android.vending")
            data = Uri.parse(uriString)
            putExtra("overlay", true)
            putExtra("callerId", context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun openHealthConnectSettingsOrStore() {
        val openedSettings = runCatching {
            val intent = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS").apply {
                    putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        }.isSuccess

        if (!openedSettings) {
            val fallbackSettings = runCatching {
                context.startActivity(
                    Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }.isSuccess

            if (!fallbackSettings) {
                runCatching {
                    context.startActivity(buildInstallOrUpdateIntent())
                }.onFailure {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://play.google.com/store/apps/details?id=$PROVIDER_PACKAGE_NAME")
                            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                        )
                    }
                }
            }
        }
    }

    suspend fun readRecentGlucose(hoursBack: Long = 72): List<HealthConnectReadingDto> {
        val client = getClient() ?: return emptyList()
        val granted = getGrantedPermissions()
        val bgPerm = HealthPermission.getReadPermission(BloodGlucoseRecord::class)
        if (bgPerm !in granted) return emptyList()

        val endTime = Instant.now()
        val startTime = endTime.minus(hoursBack, ChronoUnit.HOURS)

        val request = ReadRecordsRequest(
            recordType = BloodGlucoseRecord::class,
            timeRangeFilter = TimeRangeFilter.between(startTime, endTime)
        )

        val response = runCatching { client.readRecords(request) }.getOrNull() ?: return emptyList()
        return response.records.map { record ->
            HealthConnectReadingDto(
                time = record.time.toString(),
                level = round(record.level.inMilligramsPerDeciliter * 10.0) / 10.0,
                trendArrow = null
            )
        }
    }

    suspend fun syncFullSnapshot(hoursBack: Long = 72): HealthConnectSyncSummary = coroutineScope {
        val status = getAvailabilityStatus()
        if (status == HealthConnectStatus.UPDATE_REQUIRED) {
            throw IllegalStateException("Health Connect precisa ser instalado ou atualizado na Google Play Store.")
        }
        val client = getClient()
            ?: throw IllegalStateException("Health Connect indisponível neste dispositivo.")

        val granted = getGrantedPermissions()
        if (granted.isEmpty()) {
            throw IllegalStateException("Nenhuma permissão concedida no Health Connect. Toque em 'Conceder Permissões'.")
        }

        val glucoseDeferred = async { readRecentGlucose(hoursBack) }
        val physioDeferred = async { readPhysiologicalContext(hoursBack = 24) }
        val physio = physioDeferred.await()

        HealthConnectSyncSummary(
            glucoseReadings = glucoseDeferred.await(),
            latestWeightKg = physio.latestWeightKg,
            latestHeightCm = physio.latestHeightCm,
            grantedPermissionsCount = permissions.count { it in granted }
        )
    }

    suspend fun readPhysiologicalContext(hoursBack: Long = 24): PhysiologicalContext = coroutineScope {
        val client = getClient() ?: return@coroutineScope PhysiologicalContext()
        val granted = getGrantedPermissions()
        val endTime = Instant.now()
        val startTime = endTime.minus(hoursBack, ChronoUnit.HOURS)
        val range = TimeRangeFilter.between(startTime, endTime)

        val sleepDeferred = async {
            if (granted.contains(HealthPermission.getReadPermission(SleepSessionRecord::class))) {
                runCatching {
                    val records = client.readRecords(ReadRecordsRequest(SleepSessionRecord::class, range)).records
                    if (records.isEmpty()) null
                    else records.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() } / 60.0
                }.getOrNull()
            } else null
        }

        val exerciseDeferred = async {
            if (granted.contains(HealthPermission.getReadPermission(ExerciseSessionRecord::class))) {
                runCatching {
                    client.readRecords(ReadRecordsRequest(ExerciseSessionRecord::class, range)).records
                        .sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
                }.getOrDefault(0L)
            } else 0L
        }

        val hrvDeferred = async {
            if (granted.contains(HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class))) {
                runCatching {
                    val recs = client.readRecords(ReadRecordsRequest(HeartRateVariabilityRmssdRecord::class, range)).records
                    if (recs.isEmpty()) null else recs.map { it.heartRateVariabilityMillis }.average()
                }.getOrNull()
            } else null
        }

        val weightDeferred = async {
            if (granted.contains(HealthPermission.getReadPermission(WeightRecord::class))) {
                runCatching {
                    val monthRange = TimeRangeFilter.between(endTime.minus(90, ChronoUnit.DAYS), endTime)
                    client.readRecords(ReadRecordsRequest(WeightRecord::class, monthRange)).records
                        .maxByOrNull { it.time }?.weight?.inKilograms
                        ?.let { round(it * 10.0) / 10.0 }
                }.getOrNull()
            } else null
        }

        val heightDeferred = async {
            if (granted.contains(HealthPermission.getReadPermission(HeightRecord::class))) {
                runCatching {
                    val yearRange = TimeRangeFilter.between(endTime.minus(365 * 5L, ChronoUnit.DAYS), endTime)
                    client.readRecords(ReadRecordsRequest(HeightRecord::class, yearRange)).records
                        .maxByOrNull { it.time }?.height?.inMeters
                        ?.let { round(it * 1000.0) / 10.0 } // meters -> cm (1 decimal)
                }.getOrNull()
            } else null
        }

        PhysiologicalContext(
            sleepHoursLastNight = sleepDeferred.await(),
            avgHrvMs = hrvDeferred.await(),
            recentExerciseMinutes = exerciseDeferred.await(),
            latestWeightKg = weightDeferred.await(),
            latestHeightCm = heightDeferred.await()
        )
    }
}
