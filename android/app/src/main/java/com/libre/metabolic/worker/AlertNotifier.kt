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
import com.libre.metabolic.car.CarVoiceReplyReceiver
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AlertNotifier @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        const val CHANNEL_ID = "metabolic_glucose_alerts"
        private const val HYPO_NOTIFICATION_ID = 1001
        private const val HYPER_NOTIFICATION_ID = 1002
        private const val SIGNAL_LOSS_NOTIFICATION_ID = 1003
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

    fun checkAndNotify(glucoseValue: Double, minutesSinceLastReading: Long) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        if (minutesSinceLastReading > 45) {
            sendCarReadyNotification(
                id = SIGNAL_LOSS_NOTIFICATION_ID,
                title = "Sinal do sensor ausente",
                body = "Última leitura há $minutesSinceLastReading min. Verifique seu sensor."
            )
            return
        }

        when {
            glucoseValue < 70.0 -> sendCarReadyNotification(
                id = HYPO_NOTIFICATION_ID,
                title = "Alerta de Hipoglicemia (${glucoseValue.toInt()} mg/dL)",
                body = "Glicose baixa: ${glucoseValue.toInt()} mg/dL. Pare com segurança e responda por voz se ingeriu 15g de carboidrato."
            )
            glucoseValue > 250.0 -> sendCarReadyNotification(
                id = HYPER_NOTIFICATION_ID,
                title = "Alerta de Hiperglicemia (${glucoseValue.toInt()} mg/dL)",
                body = "Glicose elevada: ${glucoseValue.toInt()} mg/dL. Hidrate-se e verifique insulina ativa."
            )
        }
    }

    private fun sendCarReadyNotification(id: Int, title: String, body: String) {
        val now = System.currentTimeMillis()
        val openIntent = Intent(Intent.ACTION_VIEW, Uri.parse("metabolic://home"), context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            id,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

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
            .setLabel("Ex: Comi 15g de carboidrato")
            .build()

        val markReadAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_close_clear_cancel,
            "Marcar como lida",
            markReadPendingIntent
        )
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()

        val replyAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_btn_speak_now,
            "Responder por Voz (Registrar Carbo)",
            replyPendingIntent
        )
            .addRemoteInput(remoteInput)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()

        val sender = Person.Builder()
            .setName("Copiloto Metabólico")
            .setImportant(true)
            .build()

        val userPerson = Person.Builder()
            .setName("Motorista")
            .build()

        val messagingStyle = NotificationCompat.MessagingStyle(userPerson)
            .setConversationTitle(title)
            .addMessage(body, now, sender)

        val unreadConv = NotificationCompat.CarExtender.UnreadConversation.Builder(title)
            .addMessage(body)
            .setLatestTimestamp(now)
            .setReadPendingIntent(markReadPendingIntent)
            .setReplyAction(replyPendingIntent, remoteInput)
            .build()

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setStyle(messagingStyle)
            .setContentIntent(contentPendingIntent)
            .addAction(markReadAction)
            .addAction(replyAction)
            .extend(NotificationCompat.CarExtender().setUnreadConversation(unreadConv))
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(id, notification)
    }
}
