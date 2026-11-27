package com.libre.metabolic.data.health

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateRequest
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
import kotlin.reflect.KClass

enum class HealthConnectStatus {
    AVAILABLE,
    UPDATE_REQUIRED,
    UNAVAILABLE
}

data class HealthConnectPermissionDetail(
    val permission: String,
    val labelKey: String,
    val granted: Boolean
)

data class PhysiologicalContext(
    val sleepHoursLastNight: Double? = null,
    val stepsCount: Long = 0L,
    val avgHeartRateBpm: Double? = null,
    val avgHrvMs: Double? = null,
    val recentExerciseMinutes: Long = 0L,
    val latestWeightKg: Double? = null,
    val latestHeightCm: Double? = null
)

data class HealthConnectSyncSummary(
    val glucoseReadings: List<HealthConnectReadingDto>,
    val sleepHours: Double?,
    val stepsCount: Long,
    val avgHeartRateBpm: Double?,
    val exerciseMinutes: Long,
    val avgHrvMs: Double?,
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
        private const val PHYSIO_CACHE_TTL_MS = 5L * 60L * 1000L

        /**
         * Merges overlapping [start, end] intervals (clamped to [windowStart, windowEnd])
         * to prevent double-counting when multiple apps/wearables write to Health Connect.
         */
        fun mergeIntervalMinutes(
            intervals: List<Pair<Instant, Instant>>,
            windowStart: Instant,
            windowEnd: Instant
        ): Long {
            val clamped = intervals.mapNotNull { (s, e) ->
                val start = if (s.isBefore(windowStart)) windowStart else s
                val end = if (e.isAfter(windowEnd)) windowEnd else e
                if (end.isAfter(start)) start to end else null
            }.sortedBy { it.first }
            if (clamped.isEmpty()) return 0L

            var totalMs = 0L
            var curStart = clamped.first().first
            var curEnd = clamped.first().second
            for (i in 1 until clamped.size) {
                val (nextStart, nextEnd) = clamped[i]
                if (!nextStart.isAfter(curEnd)) {
                    if (nextEnd.isAfter(curEnd)) curEnd = nextEnd
                } else {
                    totalMs += Duration.between(curStart, curEnd).toMillis()
                    curStart = nextStart
                    curEnd = nextEnd
                }
            }
            totalMs += Duration.between(curStart, curEnd).toMillis()
            return totalMs / 60_000L
        }
    }

    val glucoseReadPermission = HealthPermission.getReadPermission(BloodGlucoseRecord::class)
    val sleepReadPermission = HealthPermission.getReadPermission(SleepSessionRecord::class)
    val stepsReadPermission = HealthPermission.getReadPermission(StepsRecord::class)
    val heartRateReadPermission = HealthPermission.getReadPermission(HeartRateRecord::class)
    val exerciseReadPermission = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    val hrvReadPermission = HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)
    val weightReadPermission = HealthPermission.getReadPermission(WeightRecord::class)
    val heightReadPermission = HealthPermission.getReadPermission(HeightRecord::class)
    val backgroundReadPermission = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

    val permissions = setOf(
        glucoseReadPermission,
        sleepReadPermission,
        stepsReadPermission,
        heartRateReadPermission,
        exerciseReadPermission,
        hrvReadPermission,
        weightReadPermission,
        heightReadPermission,
        backgroundReadPermission
    )

    fun getAvailabilityStatus(): HealthConnectStatus {
        val status = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching { HealthConnectClient.getSdkStatus(context) }
                .getOrDefault(HealthConnectClient.SDK_UNAVAILABLE)
        } else {
            runCatching { HealthConnectClient.getSdkStatus(context, PROVIDER_PACKAGE_NAME) }
                .getOrElse {
                    runCatching { HealthConnectClient.getSdkStatus(context) }
                        .getOrDefault(HealthConnectClient.SDK_UNAVAILABLE)
                }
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

    @Volatile
    private var cachedPhysioContext: PhysiologicalContext? = null

    @Volatile
    private var cachedPhysioHoursBack: Long = -1L

    @Volatile
    private var cachedPhysioTimestampMs: Long = 0L

    suspend fun getPermissionDetails(): List<HealthConnectPermissionDetail> {
        val granted = getGrantedPermissions()
        return listOf(
            HealthConnectPermissionDetail(glucoseReadPermission, "glucose", glucoseReadPermission in granted),
            HealthConnectPermissionDetail(sleepReadPermission, "sleep", sleepReadPermission in granted),
            HealthConnectPermissionDetail(stepsReadPermission, "steps", stepsReadPermission in granted),
            HealthConnectPermissionDetail(heartRateReadPermission, "heart_rate", heartRateReadPermission in granted),
            HealthConnectPermissionDetail(exerciseReadPermission, "exercise", exerciseReadPermission in granted),
            HealthConnectPermissionDetail(hrvReadPermission, "hrv", hrvReadPermission in granted),
            HealthConnectPermissionDetail(weightReadPermission, "weight", weightReadPermission in granted),
            HealthConnectPermissionDetail(heightReadPermission, "height", heightReadPermission in granted),
            HealthConnectPermissionDetail(backgroundReadPermission, "background", backgroundReadPermission in granted)
        )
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
        val status = getAvailabilityStatus()
        if (status == HealthConnectStatus.UPDATE_REQUIRED || status == HealthConnectStatus.UNAVAILABLE) {
            if (openPlayStoreForHealthConnect()) return
        }

        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                add(
                    Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS").apply {
                        putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
            add(
                Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                add(
                    Intent("android.health.connect.action.HEALTH_HOME_SETTINGS").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            }
        }

        for (intent in candidates) {
            if (runCatching { context.startActivity(intent) }.isSuccess) {
                return
            }
        }
        openPlayStoreForHealthConnect()
    }

    private fun openPlayStoreForHealthConnect(): Boolean {
        if (runCatching { context.startActivity(buildInstallOrUpdateIntent()) }.isSuccess) {
            return true
        }
        return runCatching {
            context.startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=$PROVIDER_PACKAGE_NAME")
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            )
        }.isSuccess
    }

    private suspend fun <T : Record> readAllRecords(
        client: HealthConnectClient,
        recordType: KClass<T>,
        timeRangeFilter: TimeRangeFilter
    ): List<T> {
        val collected = mutableListOf<T>()
        var pageToken: String? = null
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = recordType,
                    timeRangeFilter = timeRangeFilter,
                    pageToken = pageToken
                )
            )
            collected.addAll(response.records)
            pageToken = response.pageToken
        } while (!pageToken.isNullOrBlank())
        return collected
    }

    suspend fun readRecentGlucose(hoursBack: Long = 168): List<HealthConnectReadingDto> {
        val client = getClient() ?: return emptyList()
        val granted = getGrantedPermissions()
        if (glucoseReadPermission !in granted) return emptyList()

        val endTime = Instant.now()
        val startTime = endTime.minus(hoursBack, ChronoUnit.HOURS)
        return readAllRecords(
            client = client,
            recordType = BloodGlucoseRecord::class,
            timeRangeFilter = TimeRangeFilter.between(startTime, endTime)
        ).mapNotNull { record ->
            val mgDl = round(record.level.inMilligramsPerDeciliter * 10.0) / 10.0
            if (mgDl in 20.0..650.0) {
                HealthConnectReadingDto(
                    time = record.time.toString(),
                    level = mgDl,
                    trendArrow = null
                )
            } else {
                null
            }
        }
    }

    suspend fun syncFullSnapshot(hoursBack: Long = 168): HealthConnectSyncSummary = coroutineScope {
        val status = getAvailabilityStatus()
        if (status == HealthConnectStatus.UPDATE_REQUIRED) {
            throw IllegalStateException("Health Connect precisa ser instalado ou atualizado na Google Play Store.")
        }
        if (status == HealthConnectStatus.UNAVAILABLE) {
            throw IllegalStateException("Health Connect não está disponível ou ativado neste aparelho.")
        }

        val granted = getGrantedPermissions()
        if (granted.isEmpty()) {
            throw IllegalStateException("Nenhuma permissão concedida. Toque em 'Conceder Permissões' ou abra 'Gerenciar'.")
        }

        val glucoseDeferred = async {
            if (glucoseReadPermission in granted) {
                readRecentGlucose(hoursBack)
            } else emptyList()
        }
        val physioDeferred = async { readPhysiologicalContext(hoursBack = 24, forceRefresh = true) }
        val physio = physioDeferred.await()

        HealthConnectSyncSummary(
            glucoseReadings = glucoseDeferred.await(),
            sleepHours = physio.sleepHoursLastNight,
            stepsCount = physio.stepsCount,
            avgHeartRateBpm = physio.avgHeartRateBpm,
            exerciseMinutes = physio.recentExerciseMinutes,
            avgHrvMs = physio.avgHrvMs,
            latestWeightKg = physio.latestWeightKg,
            latestHeightCm = physio.latestHeightCm,
            grantedPermissionsCount = permissions.count { it in granted }
        )
    }

    suspend fun readPhysiologicalContext(
        hoursBack: Long = 24,
        forceRefresh: Boolean = false
    ): PhysiologicalContext = coroutineScope {
        val nowMs = System.currentTimeMillis()
        val cached = cachedPhysioContext
        if (!forceRefresh &&
            cached != null &&
            cachedPhysioHoursBack == hoursBack &&
            (nowMs - cachedPhysioTimestampMs) < PHYSIO_CACHE_TTL_MS
        ) {
            return@coroutineScope cached
        }
        val client = getClient() ?: return@coroutineScope PhysiologicalContext()
        val granted = getGrantedPermissions()
        val endTime = Instant.now()
        val startTime = endTime.minus(hoursBack, ChronoUnit.HOURS)
        val range = TimeRangeFilter.between(startTime, endTime)

        val sleepDeferred = async {
            if (sleepReadPermission in granted) {
                runCatching {
                    val records = readAllRecords(client, SleepSessionRecord::class, range)
                    if (records.isEmpty()) null
                    else {
                        val mergedMins = mergeIntervalMinutes(
                            intervals = records.map { it.startTime to it.endTime },
                            windowStart = startTime,
                            windowEnd = endTime
                        )
                        if (mergedMins > 0L) round((mergedMins / 60.0) * 10.0) / 10.0 else null
                    }
                }.getOrNull()
            } else null
        }

        val stepsDeferred = async {
            if (stepsReadPermission in granted) {
                runCatching {
                    val agg = client.aggregate(
                        AggregateRequest(
                            metrics = setOf(StepsRecord.COUNT_TOTAL),
                            timeRangeFilter = range
                        )
                    )
                    agg[StepsRecord.COUNT_TOTAL]
                        ?: readAllRecords(client, StepsRecord::class, range).sumOf { it.count }
                }.getOrDefault(0L)
            } else 0L
        }

        val heartRateDeferred = async {
            if (heartRateReadPermission in granted) {
                runCatching {
                    val aggAvg = client.aggregate(
                        AggregateRequest(
                            metrics = setOf(HeartRateRecord.BPM_AVG),
                            timeRangeFilter = range
                        )
                    )[HeartRateRecord.BPM_AVG]
                    if (aggAvg != null) {
                        round(aggAvg.toDouble() * 10.0) / 10.0
                    } else {
                        val samples = readAllRecords(client, HeartRateRecord::class, range)
                            .flatMap { it.samples }
                        if (samples.isEmpty()) null
                        else round(samples.map { it.beatsPerMinute }.average() * 10.0) / 10.0
                    }
                }.getOrNull()
            } else null
        }

        val exerciseDeferred = async {
            if (exerciseReadPermission in granted) {
                runCatching {
                    val records = readAllRecords(client, ExerciseSessionRecord::class, range)
                    mergeIntervalMinutes(
                        intervals = records.map { it.startTime to it.endTime },
                        windowStart = startTime,
                        windowEnd = endTime
                    )
                }.getOrDefault(0L)
            } else 0L
        }

        val hrvDeferred = async {
            if (hrvReadPermission in granted) {
                runCatching {
                    val vals = readAllRecords(client, HeartRateVariabilityRmssdRecord::class, range)
                        .map { it.heartRateVariabilityMillis }
                        .filter { it.isFinite() && it > 0.0 }
                    if (vals.isEmpty()) null else round(vals.average() * 10.0) / 10.0
                }.getOrNull()
            } else null
        }

        val weightDeferred = async {
            if (weightReadPermission in granted) {
                runCatching {
                    val monthRange = TimeRangeFilter.between(endTime.minus(90, ChronoUnit.DAYS), endTime)
                    readAllRecords(client, WeightRecord::class, monthRange)
                        .maxByOrNull { it.time }?.weight?.inKilograms
                        ?.let { round(it * 10.0) / 10.0 }
                }.getOrNull()
            } else null
        }

        val heightDeferred = async {
            if (heightReadPermission in granted) {
                runCatching {
                    val yearRange = TimeRangeFilter.between(endTime.minus(365 * 5L, ChronoUnit.DAYS), endTime)
                    readAllRecords(client, HeightRecord::class, yearRange)
                        .maxByOrNull { it.time }?.height?.inMeters
                        ?.let { round(it * 1000.0) / 10.0 }
                }.getOrNull()
            } else null
        }

        val result = PhysiologicalContext(
            sleepHoursLastNight = sleepDeferred.await(),
            stepsCount = stepsDeferred.await(),
            avgHeartRateBpm = heartRateDeferred.await(),
            avgHrvMs = hrvDeferred.await(),
            recentExerciseMinutes = exerciseDeferred.await(),
            latestWeightKg = weightDeferred.await(),
            latestHeightCm = heightDeferred.await()
        )
        cachedPhysioContext = result
        cachedPhysioHoursBack = hoursBack
        cachedPhysioTimestampMs = System.currentTimeMillis()
        result
    }
}
