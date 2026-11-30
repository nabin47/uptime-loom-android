package io.github.nabin47.uptimeloom.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Splash screen: stays only until the data has loaded (usually a blink).
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        val shownAt = System.currentTimeMillis()
        splash.setKeepOnScreenCondition { !vm.state.value.loaded && System.currentTimeMillis() - shownAt < 1_500 }
        enableEdgeToEdge()
        if (savedInstanceState == null) handleShare(intent)
        setContent {
            val state by vm.state.collectAsStateWithLifecycle()
            UptimeTheme(state.settings.theme, state.settings.dynamicColor) {
                AppRoot(state, vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.onAppResumed()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** "Share → Uptime Loom" from Google Maps or another app. */
    private fun handleShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            vm.onShared(intent.getStringExtra(Intent.EXTRA_TEXT))
        }
    }
}
