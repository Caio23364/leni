package com.libre.metabolic.car

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.libre.metabolic.domain.repository.MetabolicRepository
import com.libre.metabolic.worker.AlertNotifier
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class CarVoiceReplyReceiver : BroadcastReceiver() {

    @Inject
    lateinit var repository: MetabolicRepository

    companion object {
        const val ACTION_MARK_READ = "com.libre.metabolic.ACTION_CAR_MARK_READ"
        const val ACTION_VOICE_REPLY = "com.libre.metabolic.ACTION_CAR_VOICE_REPLY"
        const val KEY_TEXT_REPLY = "key_car_voice_reply"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 1001)

        when (intent.action) {
            ACTION_MARK_READ -> {
                NotificationManagerCompat.from(context).cancel(notificationId)
            }
            ACTION_VOICE_REPLY -> {
                val replyText = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(KEY_TEXT_REPLY)
                    ?.toString()
                    ?.trim()
                    .orEmpty()

                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        if (replyText.isNotBlank()) {
                            val carbsAfterKeyword = Regex(
                                """(?:carbo(?:idrato)?s?|carb(?:s)?|cho)\s*(?:de|:)?\s*(\d+(?:[.,]\d+)?)\s*g\b""",
                                RegexOption.IGNORE_CASE
                            ).find(replyText)?.groupValues?.getOrNull(1)
                            val carbsBeforeKeyword = Regex(
                                """(\d+(?:[.,]\d+)?)\s*g\s*(?:de\s+)?(?:carbo(?:idrato)?s?|carb(?:s)?|cho)\b""",
                                RegexOption.IGNORE_CASE
                            ).find(replyText)?.groupValues?.getOrNull(1)
                            val carbs = (carbsAfterKeyword ?: carbsBeforeKeyword)
                                ?.replace(',', '.')
                                ?.toDoubleOrNull()
                                ?.takeIf { it > 0.0 && it <= 500.0 }

                            if (carbs != null) {
                                repository.recordMeal(carbs, "Voz Android Auto: $replyText")
                            } else {
                                repository.recordContextEvent(0L, "Nota Android Auto", replyText)
                            }
                        }
                    } finally {
                        NotificationManagerCompat.from(context).cancel(notificationId)
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}
