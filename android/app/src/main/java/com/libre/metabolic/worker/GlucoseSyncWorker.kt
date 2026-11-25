package com.libre.metabolic.worker

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.local.db.GlucoseDao
import com.libre.metabolic.domain.repository.MetabolicRepository
import com.libre.metabolic.widget.GlucoseGlanceWidget
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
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
        return try {
            val libreOn = preferencesManager.isLibreEnabled()
            val nsOn = preferencesManager.isNightscoutEnabled()
            val hcOn = preferencesManager.healthConnectEnabledFlow.first()
            if (libreOn || nsOn || hcOn) {
                repository.syncLibre()
            }

            // Retain 365 days of local readings to preserve imported LibreView CSV history
            val cutoffMs = Instant.now().minus(365, ChronoUnit.DAYS).toEpochMilli()
            glucoseDao.deleteOlderThan(cutoffMs)

            val chartResult = repository.getChartData()
            chartResult.getOrNull()?.history?.lastOrNull()?.let { latest ->
                val minsAgo = Duration.between(latest.timestamp, Instant.now()).toMinutes()
                alertNotifier.checkAndNotify(latest.value, minsAgo)
            }

            // Brief 4h AI insight check (automatically respects >= 48h initial observation window)
            repository.runPeriodicAiInsightIfDue()

            GlucoseGlanceWidget().updateAll(applicationContext)

            // Re-arm the 6-minute background loop while a remote CGM sensor is active
            scheduleNextSixMinuteSync(applicationContext, enabled = libreOn || nsOn)

            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val SIX_MINUTE_WORK_NAME = "metabolic_glucose_6m_sync"

        fun scheduleNextSixMinuteSync(context: Context, enabled: Boolean) {
            val workManager = WorkManager.getInstance(context)
            if (!enabled) {
                workManager.cancelUniqueWork(SIX_MINUTE_WORK_NAME)
                return
            }
            workManager.cancelUniqueWork("metabolic_glucose_sync")
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<GlucoseSyncWorker>()
                .setInitialDelay(6, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            workManager.enqueueUniqueWork(
                SIX_MINUTE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
