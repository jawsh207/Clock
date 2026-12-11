package app.time.clock

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.time.clock.alarm.Notifications
import app.time.clock.ui.ClockApp
import app.time.clock.ui.theme.ClockTheme

class MainActivity : ComponentActivity() {

    // Kept in state so a notification tap can send the app to another tab.
    private var launchIntent by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notifications.createChannels(this)
        // Only a fresh start uses the intent. After a rotation or a restore, the saved tab and
        // screen come back by themselves, and the old intent must not move them again.
        launchIntent = if (savedInstanceState == null) intent else null
        enableEdgeToEdge()
        setContent {
            ClockTheme {
                ClockApp(intent = launchIntent)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchIntent = intent
    }
}
