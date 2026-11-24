package com.libre.metabolic.worker

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.local.db.GlucoseDao
import com.libre.metabolic.domain.repository.MetabolicRepository
import com.libre.metabolic.widget.GlucoseGlanceWidget
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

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
            repository.syncLibre()

            // Retain 365 days of local readings to preserve imported LibreView CSV history
            val cutoffMs = Instant.now().minus(365, ChronoUnit.DAYS).toEpochMilli()
            glucoseDao.deleteOlderThan(cutoffMs)

            val chartResult = repository.getChartData()
            chartResult.getOrNull()?.history?.lastOrNull()?.let { latest ->
                val minsAgo = Duration.between(latest.timestamp, Instant.now()).toMinutes()
                alertNotifier.checkAndNotify(latest.value, minsAgo)
            }

            GlucoseGlanceWidget().updateAll(applicationContext)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
