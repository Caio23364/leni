package com.libre.metabolic.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.libre.metabolic.widget.GlucoseGlanceWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Re-arms the persistent low-battery sync schedule and refreshes the widget
 * after device reboot or APK update (MY_PACKAGE_REPLACED).
 */
class SyncBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                GlucoseSyncWorker.ensurePersistentSchedule(context)
                GlucoseGlanceWidget.updateAllIfPresent(context)
                GlucoseSyncWorker.enqueueImmediateSyncIfStale(context, maxAgeMs = 6 * 60_000L)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
