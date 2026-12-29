package local.monitor.hushlink.service

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import local.monitor.hushlink.model.MonitorRepository
import local.monitor.hushlink.model.ServiceCommand
import local.monitor.hushlink.notification.NotificationChannels

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val repository = MonitorRepository.getInstance(context)
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

        when (intent.action) {
            ACTION_STOP_BABY_UNIT -> {
                repository.sendCommand(ServiceCommand.StopBabyUnit)
                if (!BabyUnitService.isRunning) {
                    context.stopService(Intent(context, BabyUnitService::class.java))
                }
            }

            ACTION_TOGGLE_MUTE -> {
                repository.sendCommand(ServiceCommand.ToggleMute)
            }

            ACTION_UNMUTE_AUDIO -> {
                repository.sendCommand(ServiceCommand.Unmute)
                notificationManager?.cancel(NotificationChannels.NOTIFICATION_ID_CRY_ALERT)
            }

            ACTION_SNOOZE_5_MIN -> {
                repository.sendCommand(ServiceCommand.Snooze5Min)
                notificationManager?.cancel(NotificationChannels.NOTIFICATION_ID_CRY_ALERT)
            }

            ACTION_SILENCE_ALARM -> {
                repository.sendCommand(ServiceCommand.SilenceAlarm)
                notificationManager?.cancel(NotificationChannels.NOTIFICATION_ID_CONNECTION_LOST)
            }

            ACTION_DISCONNECT_PARENT -> {
                repository.sendCommand(ServiceCommand.DisconnectParent)
                notificationManager?.cancel(NotificationChannels.NOTIFICATION_ID_CONNECTION_LOST)
                if (!ParentUnitService.isRunning) {
                    context.stopService(Intent(context, ParentUnitService::class.java))
                }
            }
        }
    }

    companion object {
        const val ACTION_STOP_BABY_UNIT = "local.monitor.hushlink.action.STOP_BABY_UNIT"
        const val ACTION_TOGGLE_MUTE = "local.monitor.hushlink.action.TOGGLE_MUTE"
        const val ACTION_UNMUTE_AUDIO = "local.monitor.hushlink.action.UNMUTE_AUDIO"
        const val ACTION_SNOOZE_5_MIN = "local.monitor.hushlink.action.SNOOZE_5_MIN"
        const val ACTION_SILENCE_ALARM = "local.monitor.hushlink.action.SILENCE_ALARM"
        const val ACTION_DISCONNECT_PARENT = "local.monitor.hushlink.action.DISCONNECT_PARENT"
    }
}
