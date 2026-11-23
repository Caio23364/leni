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
import androidx.core.content.ContextCompat
import com.libre.metabolic.MainActivity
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
            "Alertas Glicêmicos",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notificações de hipoglicemia, hiperglicemia e perda de sinal do sensor"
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
            sendNotification(
                id = SIGNAL_LOSS_NOTIFICATION_ID,
                title = "Sinal do sensor ausente",
                body = "Última leitura há ${minutesSinceLastReading} min. Verifique seu sensor ou sincronize."
            )
            return
        }

        when {
            glucoseValue < 70.0 -> sendNotification(
                id = HYPO_NOTIFICATION_ID,
                title = "Atenção: Glicose Baixa (${glucoseValue.toInt()} mg/dL)",
                body = "Considere ingerir 15g de carboidrato de ação rápida e monitorar."
            )
            glucoseValue > 250.0 -> sendNotification(
                id = HYPER_NOTIFICATION_ID,
                title = "Glicose Elevada (${glucoseValue.toInt()} mg/dL)",
                body = "Hidrate-se e verifique insulina ativa ou cetonas se necessário."
            )
        }
    }

    private fun sendNotification(id: Int, title: String, body: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("metabolic://home"), context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(id, notification)
    }
}
