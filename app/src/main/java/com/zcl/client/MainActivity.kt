package com.zcl.client

import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.zcl.client.ui.OreColors
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val launcher by lazy { androidx.lifecycle.ViewModelProvider(this)[LauncherState::class.java] }
    private val gameActivity = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { launcher.onGameReturned() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        launcher.restoreGameRequest(savedInstanceState)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        updateSystemBars()
        setContent {
            val colors = darkColorScheme(
                background = OreColors.Background,
                surface = OreColors.Surface,
                primary = OreColors.Green,
                onPrimary = Color.White,
                onBackground = OreColors.Text,
                onSurface = OreColors.Text,
            )
            MaterialTheme(colorScheme = colors) {
                LauncherApp(
                    launcher = launcher,
                    onLaunch = { instanceId ->
                        lifecycleScope.launch {
                            launcher.launchIntent(instanceId)?.let { intent ->
                                try {
                                    gameActivity.launch(intent)
                                } catch (error: Exception) {
                                    launcher.onGameReturned(error)
                                }
                            }
                        }
                    },
                    onLaunchG1 = { startActivity(Intent(this, GameActivity::class.java)) },
                )
            }
        }
    }

    /**
     * Landscape keeps the immersive game-like shell. Portrait is a normal
     * launcher surface, so the status and navigation bars stay visible and the
     * Compose root consumes their insets.
     */
    private fun updateSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        launcher.saveGameRequest(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) updateSystemBars()
    }

}
