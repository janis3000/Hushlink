package local.monitor.hushlink

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import local.monitor.hushlink.model.AppMode
import local.monitor.hushlink.model.MonitorRepository
import local.monitor.hushlink.notification.NotificationFactory
import local.monitor.hushlink.ui.HushlinkApp
import local.monitor.hushlink.ui.theme.HushlinkTheme

class MainActivity : ComponentActivity() {

    private val navigationRequestState = mutableStateOf<Pair<AppMode, Int>?>(null)
    private var requestCounter = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        extractMode(intent)?.let { mode ->
            requestCounter++
            navigationRequestState.value = mode to requestCounter
        }
        val repository = MonitorRepository.getInstance(this)

        setContent {
            HushlinkTheme {
                HushlinkApp(
                    repository = repository,
                    navigationRequest = navigationRequestState.value
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractMode(intent)?.let { mode ->
            requestCounter++
            navigationRequestState.value = mode to requestCounter
        }
    }

    private fun extractMode(intent: Intent?): AppMode? {
        return when (intent?.getStringExtra(NotificationFactory.EXTRA_TARGET_MODE)) {
            NotificationFactory.MODE_BABY -> AppMode.BABY_UNIT
            NotificationFactory.MODE_PARENT -> AppMode.PARENT_UNIT
            else -> null
        }
    }
}
