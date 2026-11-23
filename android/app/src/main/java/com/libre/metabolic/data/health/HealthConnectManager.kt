package com.libre.metabolic.data.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.libre.metabolic.data.remote.dto.HealthConnectReadingDto
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HealthConnectManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val permissions = setOf(
        HealthPermission.getReadPermission(BloodGlucoseRecord::class)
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
        return granted.containsAll(permissions)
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
}
