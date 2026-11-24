package com.libre.metabolic.data.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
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

data class PhysiologicalContext(
    val sleepHoursLastNight: Double? = null,
    val avgHrvMs: Double? = null,
    val recentExerciseMinutes: Long = 0L,
    val latestWeightKg: Double? = null
)

@Singleton
class HealthConnectManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val permissions = setOf(
        HealthPermission.getReadPermission(BloodGlucoseRecord::class),
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
        HealthPermission.getReadPermission(WeightRecord::class)
    )

    fun isAvailable(): Boolean {
        return HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    }

    private fun getClient(): HealthConnectClient? {
        return if (isAvailable()) HealthConnectClient.getOrCreate(context) else null
    }

    suspend fun hasAllPermissions(): Boolean {
        val client = getClient() ?: return false
        val granted = client.permissionController.getGrantedPermissions()
        return granted.contains(HealthPermission.getReadPermission(BloodGlucoseRecord::class))
    }

    suspend fun readRecentGlucose(hoursBack: Long = 24): List<HealthConnectReadingDto> {
        val client = getClient() ?: return emptyList()
        if (!hasAllPermissions()) return emptyList()

        val endTime = Instant.now()
        val startTime = endTime.minus(hoursBack, ChronoUnit.HOURS)

        val request = ReadRecordsRequest(
            recordType = BloodGlucoseRecord::class,
            timeRangeFilter = TimeRangeFilter.between(startTime, endTime)
        )

        val response = client.readRecords(request)
        return response.records.map { record ->
            HealthConnectReadingDto(
                time = record.time.toString(),
                level = record.level.inMilligramsPerDeciliter,
                trendArrow = null
            )
        }
    }

    suspend fun readPhysiologicalContext(hoursBack: Long = 24): PhysiologicalContext = coroutineScope {
        val client = getClient() ?: return@coroutineScope PhysiologicalContext()
        val granted = runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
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
                    val weekRange = TimeRangeFilter.between(endTime.minus(14, ChronoUnit.DAYS), endTime)
                    client.readRecords(ReadRecordsRequest(WeightRecord::class, weekRange)).records
                        .maxByOrNull { it.time }?.weight?.inKilograms
                }.getOrNull()
            } else null
        }

        PhysiologicalContext(
            sleepHoursLastNight = sleepDeferred.await(),
            avgHrvMs = hrvDeferred.await(),
            recentExerciseMinutes = exerciseDeferred.await(),
            latestWeightKg = weightDeferred.await()
        )
    }
}
