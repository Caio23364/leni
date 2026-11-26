package com.libre.metabolic

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.worker.DatabaseMaintenanceWorker
import com.libre.metabolic.worker.GlucoseSyncWorker
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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
            GlucoseSyncWorker.syncSchedule(this@MetabolicApp, hasCgmSensor = hasSensor)
            val weeklyBackupEnabled = preferencesManager.isWeeklyBackupEnabled()
            DatabaseMaintenanceWorker.scheduleWeekly(this@MetabolicApp, enabled = weeklyBackupEnabled)
        }
    }
}
