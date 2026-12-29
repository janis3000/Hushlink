package local.monitor.hushlink

import android.app.Application
import local.monitor.hushlink.model.MonitorRepository
import local.monitor.hushlink.notification.NotificationChannels

class HushlinkApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationChannels.createAll(this)
        MonitorRepository.getInstance(this)
    }
}
