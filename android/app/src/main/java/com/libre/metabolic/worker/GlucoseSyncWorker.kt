package com.libre.metabolic.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.local.db.GlucoseDao
import com.libre.metabolic.domain.repository.MetabolicRepository
import com.libre.metabolic.widget.GlucoseGlanceWidget
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

@HiltWorker
class GlucoseSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val repository: MetabolicRepository,
    private val glucoseDao: GlucoseDao,
    private val preferencesManager: PreferencesManager,
    private val alertNotifier: AlertNotifier
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val forceSync = inputData.getBoolean(KEY_FORCE_SYNC, false)
        val hasCgmCreds = preferencesManager.hasCgmCredentials()
        val hcOn = preferencesManager.healthConnectEnabledFlow.first()
        val nowMs = System.currentTimeMillis()
        var syncSucceededOrSkipped = true

        return try {
            val lastSyncMs = preferencesManager.getLastSensorSyncAtMs()
            val recentlySynced = !forceSync && lastSyncMs > 0L && (nowMs - lastSyncMs) < MIN_SYNC_COOLDOWN_MS

            if (!recentlySynced) {
                if (hasCgmCreds || hcOn) {
                    val syncResult = repository.syncLibre()
                    if (syncResult.isFailure) {
                        syncSucceededOrSkipped = false
                    }
                } else {
                    glucoseDao.getLatestReading()?.takeIf { !it.isError }?.let { latest ->
                        val minsAgo = Duration.between(
                            Instant.ofEpochMilli(latest.timestampEpochMs),
                            Instant.now()
                        ).toMinutes()
                        alertNotifier.checkAndNotify(latest.value, minsAgo)
                    }
                }
            }

            // Retain 365 days of readings, running SQLite deletion at most once per 24h to save battery & flash I/O
            val lastPruneMs = preferencesManager.getLastGlucosePruneMs()
            if (nowMs - lastPruneMs >= PRUNE_INTERVAL_MS) {
                val cutoffMs = Instant.now().minus(365, ChronoUnit.DAYS).toEpochMilli()
                glucoseDao.deleteOlderThan(cutoffMs)
                preferencesManager.markGlucosePrunedNow(nowMs)
            }

            // Fast-exits immediately if < 4h since last AI run or < 48h observation span
            repository.runPeriodicAiInsightIfDue()

            // Refresh home screen widget only if at least one instance is pinned
            GlucoseGlanceWidget.updateAllIfPresent(applicationContext)

            if (syncSucceededOrSkipped || runAttemptCount >= MAX_RETRY_ATTEMPTS) {
                Result.success()
            } else {
                Result.retry()
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (runAttemptCount >= MAX_RETRY_ATTEMPTS) Result.success() else Result.retry()
        } finally {
            // Re-arm the 6-minute chain safely while a remote CGM sensor is active.
            // The 15-minute PeriodicWorkRequest watchdog is NEVER cancelled, so the loop always self-heals.
            val stillHasCgm = runCatching { preferencesManager.hasCgmCredentials() }.getOrDefault(hasCgmCreds)
            syncSchedule(
                context = applicationContext,
                hasCgmSensor = stillHasCgm,
                rearmFromWorker = true
            )
        }
    }

    companion object {
        const val SIX_MINUTE_WORK_NAME = "metabolic_glucose_6m_sync"
        const val PERIODIC_WORK_NAME = "metabolic_glucose_sync"
        const val IMMEDIATE_WORK_NAME = "metabolic_glucose_immediate_sync"
        private const val KEY_FORCE_SYNC = "force_sync"

        private const val MIN_SYNC_COOLDOWN_MS = 90_000L
        private const val PRUNE_INTERVAL_MS = 24L * 60L * 60L * 1000L
        private const val MAX_RETRY_ATTEMPTS = 3

        /**
         * Ensures the unbreakable 15-minute periodic watchdog is always registered
         * and arms the 6-minute adaptive CGM chain when LibreLinkUp/Nightscout credentials exist.
         */
        suspend fun ensurePersistentSchedule(context: Context) {
            val prefs = PreferencesManager(context.applicationContext)
            val hasCgm = prefs.hasCgmCredentials()
            val hcOn = runCatching { prefs.healthConnectEnabledFlow.first() }.getOrDefault(true)
            syncSchedule(
                context = context.applicationContext,
                hasCgmSensor = hasCgm,
                hasHealthConnect = hcOn,
                rearmFromWorker = false,
                forceReplace = false
            )
        }

        fun syncSchedule(
            context: Context,
            hasCgmSensor: Boolean,
            hasHealthConnect: Boolean = true,
            rearmFromWorker: Boolean = false,
            forceReplace: Boolean = false
        ) {
            val workManager = WorkManager.getInstance(context)

            // Permanent 15-minute watchdog: survives reboots, process deaths, Doze, and network drops.
            // If Health Connect is enabled, avoid network constraint so local HC sync still works offline.
            val periodicConstraints = if (hasCgmSensor && !hasHealthConnect) {
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            } else {
                Constraints.NONE
            }
            val periodicRequest = PeriodicWorkRequestBuilder<GlucoseSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(periodicConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()

            workManager.enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                if (forceReplace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
                periodicRequest
            )

            // Adaptive 6-minute chain for remote CGM sensors (never cancels the 15-min watchdog).
            if (hasCgmSensor) {
                val sixMinConstraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val sixMinRequest = OneTimeWorkRequestBuilder<GlucoseSyncWorker>()
                    .setInitialDelay(6, TimeUnit.MINUTES)
                    .setConstraints(sixMinConstraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                    .build()
                val policy = when {
                    rearmFromWorker -> ExistingWorkPolicy.REPLACE
                    forceReplace -> ExistingWorkPolicy.REPLACE
                    else -> ExistingWorkPolicy.KEEP
                }
                workManager.enqueueUniqueWork(
                    SIX_MINUTE_WORK_NAME,
                    policy,
                    sixMinRequest
                )
            } else if (!rearmFromWorker) {
                workManager.cancelUniqueWork(SIX_MINUTE_WORK_NAME)
            }
        }

        fun enqueueImmediateSync(context: Context, forceSync: Boolean = false) {
            val workManager = WorkManager.getInstance(context)
            val data = Data.Builder()
                .putBoolean(KEY_FORCE_SYNC, forceSync)
                .build()
            val request = OneTimeWorkRequestBuilder<GlucoseSyncWorker>()
                .setInputData(data)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            workManager.enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        suspend fun enqueueImmediateSyncIfStale(context: Context, maxAgeMs: Long = 5 * 60_000L) {
            val prefs = PreferencesManager(context.applicationContext)
            if (!prefs.hasAnySyncSourceEnabled()) return
            val lastSyncMs = prefs.getLastSensorSyncAtMs()
            val nowMs = System.currentTimeMillis()
            if (lastSyncMs <= 0L || (nowMs - lastSyncMs) >= maxAgeMs) {
                enqueueImmediateSync(context.applicationContext, forceSync = false)
            }
        }
    }
}
