package com.libre.metabolic

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.worker.GlucoseSyncWorker
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltAndroidApp
class MetabolicApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var preferencesManager: PreferencesManager

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            val hasSensor = preferencesManager.isLibreEnabled() || preferencesManager.isNightscoutEnabled()
            if (hasSensor) {
                WorkManager.getInstance(this@MetabolicApp).cancelUniqueWork("metabolic_glucose_sync")
                GlucoseSyncWorker.scheduleNextSixMinuteSync(this@MetabolicApp, enabled = true)
            } else {
                GlucoseSyncWorker.scheduleNextSixMinuteSync(this@MetabolicApp, enabled = false)
                schedulePeriodicSync()
            }
        }
    }

    private fun schedulePeriodicSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<GlucoseSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "metabolic_glucose_sync",
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}
