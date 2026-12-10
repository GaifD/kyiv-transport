package com.gaifd.kyivtransport.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.gaifd.kyivtransport.data.Live
import com.gaifd.kyivtransport.data.Prefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // osmdroid: кэш плиток и «представление» для серверов карт.
        Configuration.getInstance().load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = packageName

        val prefs = Prefs(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(0x00000000, 0x00000000),
            navigationBarStyle = SystemBarStyle.auto(0x00000000, 0x00000000),
        )
        setContent {
            var theme by remember { mutableIntStateOf(prefs.theme) }
            val sysDark = isSystemInDarkTheme()
            val light = when (theme) {
                1 -> false
                2 -> true
                else -> !sysDark
            }
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = light
                    isAppearanceLightNavigationBars = light
                }
            }
            KyivTheme(light) {
                MapScreen(prefs, theme = theme, onTheme = { theme = it; prefs.theme = it })
            }
        }

        // Обновляем, пока приложение на экране; в фоне не тратим трафик и батарею.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    Live.refresh()
                    delay(REFRESH_MS)
                }
            }
        }
    }

    companion object {
        const val REFRESH_MS = 10_000L
    }
}
