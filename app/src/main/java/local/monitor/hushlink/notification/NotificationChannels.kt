package local.monitor.hushlink.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager

object NotificationChannels {
    const val CHANNEL_SERVICE = "hushlink_service"
    const val CHANNEL_LIVE_MONITOR = "hushlink_live_monitor"
    const val CHANNEL_CRY_ALERTS = "hushlink_cry_alerts"
    const val CHANNEL_CONNECTION_LOST = "hushlink_connection_lost"

    const val NOTIFICATION_ID_BABY_SERVICE = 1001
    const val NOTIFICATION_ID_PARENT_SERVICE = 1002
    const val NOTIFICATION_ID_CRY_ALERT = 2001
    const val NOTIFICATION_ID_CONNECTION_LOST = 3001

    fun createAll(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val liveMonitorChannel = NotificationChannel(
            CHANNEL_LIVE_MONITOR,
            "Live Monitoring Status",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Persistent live monitoring status in the status bar and lock screen"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }

        val serviceChannel = NotificationChannel(
            CHANNEL_SERVICE,
            "Monitoring Service",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Silent ongoing status for Baby Unit and Parent Unit monitoring"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }

        val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val alertAudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val cryChannel = NotificationChannel(
            CHANNEL_CRY_ALERTS,
            "Cry & Noise Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts when baby crying or sustained loud noise is detected"
            setSound(defaultSoundUri, alertAudioAttributes)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 350, 200, 350)
            enableLights(true)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }

        val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val alarmAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val connectionLostChannel = NotificationChannel(
            CHANNEL_CONNECTION_LOST,
            "Connection Lost Alarm",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "High-priority alarm if the Parent Unit loses connection to the Baby Unit"
            setSound(alarmUri, alarmAttributes)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 600, 300, 600, 300, 600)
            enableLights(true)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannels(
            listOf(liveMonitorChannel, serviceChannel, cryChannel, connectionLostChannel)
        )
    }
}
