package com.libre.metabolic.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.libre.metabolic.MainActivity
import com.libre.metabolic.R
import com.libre.metabolic.car.CarVoiceReplyReceiver
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.local.db.ContextEventDao
import com.libre.metabolic.data.local.db.ContextEventEntity
import com.libre.metabolic.data.local.db.ProfileDao
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AlertNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesManager: PreferencesManager,
    private val profileDao: ProfileDao,
    private val contextEventDao: ContextEventDao
) {
    companion object {
        const val CHANNEL_ID = "metabolic_glucose_alerts"
        private const val HYPO_NOTIFICATION_ID = 1001
        private const val HYPER_NOTIFICATION_ID = 1002
        private const val SIGNAL_LOSS_NOTIFICATION_ID = 1003
        private const val COOLDOWN_PREFS = "alert_cooldowns"
        private const val COOLDOWN_MS = 45 * 60 * 1000L
    }

    private val cooldownPrefs by lazy {
        context.getSharedPreferences(COOLDOWN_PREFS, Context.MODE_PRIVATE)
    }

    init {
        createChannel()
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Alertas Glicêmicos & Android Auto",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notificações críticas de hipoglicemia, hiperglicemia e suporte por voz no Android Auto"
        }
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(channel)
    }

    suspend fun checkAndNotify(
        glucoseValue: Double,
        minutesSinceLastReading: Long,
        bypassCooldown: Boolean = false
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val alertConfig = preferencesManager.getAlertAndCalcConfig()
        if (!alertConfig.alertsEnabled) return

        val carConfig = preferencesManager.getCarConfig()
        val enableCarVoice = carConfig.moduleEnabled && carConfig.notificationsEnabled
        val hypoThreshold = alertConfig.hypoAlertThreshold
        val hyperThreshold = alertConfig.hyperAlertThreshold

        if (minutesSinceLastReading > 45 && !bypassCooldown) {
            sendCarReadyNotification(
                id = SIGNAL_LOSS_NOTIFICATION_ID,
                title = "Sinal do sensor ausente",
                body = "Última leitura há $minutesSinceLastReading min. Verifique seu sensor.",
                enableCarVoice = enableCarVoice,
                bypassCooldown = false
            )
            return
        }

        when {
            glucoseValue < hypoThreshold -> sendCarReadyNotification(
                id = HYPO_NOTIFICATION_ID,
                title = "Alerta de Hipoglicemia (${glucoseValue.toInt()} mg/dL)",
                body = "Glicose abaixo de ${hypoThreshold.toInt()} mg/dL. Ingira ${carConfig.quickCarbGrams.toInt()}g de carboidrato rápido.",
                enableCarVoice = enableCarVoice,
                bypassCooldown = bypassCooldown
            )
            glucoseValue > hyperThreshold -> sendCarReadyNotification(
                id = HYPER_NOTIFICATION_ID,
                title = "Alerta de Hiperglicemia (${glucoseValue.toInt()} mg/dL)",
                body = "Glicose acima de ${hyperThreshold.toInt()} mg/dL. Hidrate-se e verifique insulina ativa.",
                enableCarVoice = enableCarVoice,
                bypassCooldown = bypassCooldown
            )
        }
    }

    private fun canNotify(id: Int, nowMs: Long): Boolean {
        val lastNotifiedMs = cooldownPrefs.getLong("last_alert_$id", 0L)
        return nowMs - lastNotifiedMs >= COOLDOWN_MS
    }

    private fun markNotified(id: Int, nowMs: Long) {
        cooldownPrefs.edit().putLong("last_alert_$id", nowMs).apply()
    }

    private suspend fun sendCarReadyNotification(
        id: Int,
        title: String,
        body: String,
        enableCarVoice: Boolean,
        bypassCooldown: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        if (!bypassCooldown && !canNotify(id, now)) return
        val openIntent = Intent(Intent.ACTION_VIEW, Uri.parse("metabolic://home"), context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            id,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(contentPendingIntent)
            .setAutoCancel(true)

        if (enableCarVoice) {
            val markReadIntent = Intent(context, CarVoiceReplyReceiver::class.java).apply {
                action = CarVoiceReplyReceiver.ACTION_MARK_READ
                putExtra(CarVoiceReplyReceiver.EXTRA_NOTIFICATION_ID, id)
            }
            val markReadPendingIntent = PendingIntent.getBroadcast(
                context,
                id + 100,
                markReadIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val replyIntent = Intent(context, CarVoiceReplyReceiver::class.java).apply {
                action = CarVoiceReplyReceiver.ACTION_VOICE_REPLY
                putExtra(CarVoiceReplyReceiver.EXTRA_NOTIFICATION_ID, id)
            }
            val replyPendingIntent = PendingIntent.getBroadcast(
                context,
                id + 200,
                replyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )

            val remoteInput = RemoteInput.Builder(CarVoiceReplyReceiver.KEY_TEXT_REPLY)
                .setLabel(context.getString(R.string.alert_voice_hint))
                .build()

            val markReadAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_close_clear_cancel,
                context.getString(R.string.alert_mark_read),
                markReadPendingIntent
            )
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false)
                .build()

            val replyAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_btn_speak_now,
                context.getString(R.string.alert_voice_reply),
                replyPendingIntent
            )
                .addRemoteInput(remoteInput)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .setShowsUserInterface(false)
                .build()

            val sender = Person.Builder().setName("Copiloto Metabólico").setImportant(true).build()
            val userPerson = Person.Builder().setName("Motorista").build()

            val messagingStyle = NotificationCompat.MessagingStyle(userPerson)
                .setConversationTitle(title)
                .addMessage(body, now, sender)

            val unreadConv = NotificationCompat.CarExtender.UnreadConversation.Builder(title)
                .addMessage(body)
                .setLatestTimestamp(now)
                .setReadPendingIntent(markReadPendingIntent)
                .setReplyAction(replyPendingIntent, remoteInput)
                .build()

            builder.setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setStyle(messagingStyle)
                .addAction(markReadAction)
                .addAction(replyAction)
                .extend(NotificationCompat.CarExtender().setUnreadConversation(unreadConv))
        }

        NotificationManagerCompat.from(context).notify(id, builder.build())
        markNotified(id, now)
        runCatching {
            contextEventDao.insert(
                ContextEventEntity(
                    timestampEpochMs = now,
                    insightId = id.toLong(),
                    eventType = "🔔 $title",
                    description = "Notificação crítica emitida",
                    alertPrompt = "$title\n\n$body"
                )
            )
        }
    }
}
