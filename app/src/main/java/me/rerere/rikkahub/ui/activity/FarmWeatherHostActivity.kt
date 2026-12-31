package me.rerere.rikkahub.ui.activity

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.ramagro.ai.FarmHostSetup
import me.rerere.rikkahub.ui.pages.weather.WeatherPage
import me.rerere.rikkahub.ui.theme.RikkahubTheme

/** Same canonical forecast UI for embedded farm navigation; accepts no external route data. */
class FarmWeatherHostActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(FarmHostSetup.localizedContext(newBase))
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { RikkahubTheme { WeatherPage(onClose = ::finish) } }
    }
}
