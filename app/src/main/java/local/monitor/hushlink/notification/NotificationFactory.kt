package local.monitor.hushlink.notification

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import local.monitor.hushlink.MainActivity
import local.monitor.hushlink.R
import local.monitor.hushlink.audio.CryAlertTrigger
import local.monitor.hushlink.model.BabyStatus
import local.monitor.hushlink.model.ParentConnectionStatus
import local.monitor.hushlink.service.NotificationActionReceiver
import kotlin.math.roundToInt

object NotificationFactory {

    private fun openAppIntent(context: Context, requestCode: Int, targetMode: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_TARGET_MODE, targetMode)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun actionPendingIntent(context: Context, requestCode: Int, action: String): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = action
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun buildBabyServiceNotification(
        context: Context,
        status: BabyStatus,
        pin: String,
        port: Int,
        startedAtMs: Long = 0L
    ): Notification {
        val title = when (status) {
            BabyStatus.LISTENING -> "Baby Unit • Listening"
            BabyStatus.WAITING_FOR_PARENT -> "Baby Unit • Waiting for Parent"
            BabyStatus.STOPPED -> "Baby Unit • Stopped"
        }
        val text = when (status) {
            BabyStatus.LISTENING -> "Streaming audio locally on port $port"
            BabyStatus.WAITING_FOR_PARENT -> "Pairing PIN $pin • Port $port"
            BabyStatus.STOPPED -> "Monitoring paused"
        }
        val shortChip = when (status) {
            BabyStatus.LISTENING -> "Live"
            BabyStatus.WAITING_FOR_PARENT -> "Waiting"
            BabyStatus.STOPPED -> "Paused"
        }
        val stopIntent = actionPendingIntent(
            context,
            101,
            NotificationActionReceiver.ACTION_STOP_BABY_UNIT
        )

        val builder = NotificationCompat.Builder(context, NotificationChannels.CHANNEL_LIVE_MONITOR)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(shortChip)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppIntent(context, 100, MODE_BABY))
            .addAction(0, "Turn Off", stopIntent)

        if (startedAtMs > 0L) {
            builder.setWhen(startedAtMs).setUsesChronometer(true).setShowWhen(true)
        }
        return builder.build()
    }

    fun buildParentServiceNotification(
        context: Context,
        status: ParentConnectionStatus,
        isMuted: Boolean,
        deviceName: String,
        snoozeRemainingMs: Long = 0L,
        startedAtMs: Long = 0L
    ): Notification {
        val label = deviceName.ifBlank { "Baby Unit" }
        val isSnoozed = snoozeRemainingMs > 0L
        val statusText = when (status) {
            ParentConnectionStatus.CONNECTING -> "Connecting to $label…"
            ParentConnectionStatus.CONNECTED -> when {
                isSnoozed -> "Alerts snoozed • Listening to $label"
                isMuted -> "Quiet Watch active • Detecting cries"
                else -> "Listening live to $label"
            }

            ParentConnectionStatus.RECONNECTING -> "Reconnecting to $label…"
            ParentConnectionStatus.DISCONNECTED_ALARM -> "Connection lost! Alarm active"
            ParentConnectionStatus.DISCONNECTED -> "Disconnected"
        }
        val title = when (status) {
            ParentConnectionStatus.CONNECTED -> "Parent Unit • $label"
            ParentConnectionStatus.DISCONNECTED_ALARM -> "Hushlink • Connection Lost"
            ParentConnectionStatus.RECONNECTING -> "Parent Unit • Reconnecting"
            ParentConnectionStatus.CONNECTING -> "Parent Unit • Connecting"
            ParentConnectionStatus.DISCONNECTED -> "Parent Unit • Offline"
        }
        val shortChip = when (status) {
            ParentConnectionStatus.DISCONNECTED_ALARM -> "Lost!"
            ParentConnectionStatus.RECONNECTING -> "Retry"
            ParentConnectionStatus.CONNECTING -> "Syncing"
            ParentConnectionStatus.CONNECTED -> when {
                isSnoozed -> "Snooze"
                isMuted -> "Quiet"
                else -> "Live"
            }

            ParentConnectionStatus.DISCONNECTED -> "Off"
        }

        val toggleMuteIntent = actionPendingIntent(
            context,
            201,
            NotificationActionReceiver.ACTION_TOGGLE_MUTE
        )
        val disconnectIntent = actionPendingIntent(
            context,
            202,
            NotificationActionReceiver.ACTION_DISCONNECT_PARENT
        )

        val builder = NotificationCompat.Builder(context, NotificationChannels.CHANNEL_LIVE_MONITOR)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(statusText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
            .setOngoing(true)
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(shortChip)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppIntent(context, 200, MODE_PARENT))
            .addAction(0, if (isMuted) "Unmute" else "Mute", toggleMuteIntent)
            .addAction(0, "Turn Off", disconnectIntent)

        if (startedAtMs > 0L) {
            builder.setWhen(startedAtMs).setUsesChronometer(true).setShowWhen(true)
        }
        return builder.build()
    }

    fun buildCryAlertNotification(context: Context, trigger: CryAlertTrigger): Notification {
        val (title, body) = when (trigger) {
            is CryAlertTrigger.BabyCry -> {
                val pct = (trigger.confidence * 100f).roundToInt().coerceIn(0, 100)
                "Hushlink • Baby Cry Detected ($pct%)" to "Sound detected in the nursery. Tap to listen."
            }

            is CryAlertTrigger.SustainedNoise -> {
                val db = trigger.rmsDbfs.roundToInt()
                "Hushlink • Sustained Loud Noise" to "Elevated room noise ($db dBFS) for 3+ seconds."
            }
        }

        val unmuteIntent = actionPendingIntent(
            context,
            301,
            NotificationActionReceiver.ACTION_UNMUTE_AUDIO
        )
        val snoozeIntent = actionPendingIntent(
            context,
            302,
            NotificationActionReceiver.ACTION_SNOOZE_5_MIN
        )

        return NotificationCompat.Builder(context, NotificationChannels.CHANNEL_CRY_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAppIntent(context, 300, MODE_PARENT))
            .addAction(0, "Unmute Audio", unmuteIntent)
            .addAction(0, "Snooze 5 min", snoozeIntent)
            .build()
    }

    fun buildConnectionLostNotification(context: Context): Notification {
        val silenceIntent = actionPendingIntent(
            context,
            401,
            NotificationActionReceiver.ACTION_SILENCE_ALARM
        )
        return NotificationCompat.Builder(context, NotificationChannels.CHANNEL_CONNECTION_LOST)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Hushlink • Connection Lost")
            .setContentText("Unable to reach Baby Unit. Check Wi-Fi or battery.")
            .setOngoing(true)
            .setAutoCancel(false)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAppIntent(context, 400, MODE_PARENT))
            .addAction(0, "Silence Alarm", silenceIntent)
            .build()
    }

    const val EXTRA_TARGET_MODE = "extra_target_mode"
    const val MODE_BABY = "baby"
    const val MODE_PARENT = "parent"
}
