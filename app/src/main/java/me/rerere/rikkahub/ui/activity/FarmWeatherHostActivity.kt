package me.rerere.rikkahub.ui.activity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.ramagro.ai.FarmHostSetup
import me.rerere.rikkahub.RouteActivity
import me.rerere.rikkahub.ui.pages.weather.WeatherPage
import me.rerere.rikkahub.ui.theme.RikkahubTheme

/** Same canonical forecast UI for embedded farm navigation; accepts no external route data. */
class FarmWeatherHostActivity : ComponentActivity() {
    companion object {
        /** Every app-side external-to-navigation Weather entry uses the same explicit private intent. */
        internal fun launchIntent(context: Context): Intent =
            Intent(context, FarmWeatherHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(FarmHostSetup.localizedContext(newBase))
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RikkahubTheme {
                // WeatherPage handles Back for its internal detail state before this host.
                BackHandler(onBack = ::closeToCallerOrHome)
                WeatherPage(onClose = ::closeToCallerOrHome)
            }
        }
    }

    private fun closeToCallerOrHome() {
        if (isTaskRoot) {
            // A forwarded/restored Weather activity can legitimately be task root.
            // Restore only the private main UI; no chat, GPS or forecast request is replayed.
            if (runCatching { startActivity(Intent(this, RouteActivity::class.java)) }.isFailure) {
                Toast.makeText(this, "Ram Agro AI Home could not open / होम नहीं खुला", Toast.LENGTH_LONG).show()
                return
            }
        }
        finish()
    }
}
