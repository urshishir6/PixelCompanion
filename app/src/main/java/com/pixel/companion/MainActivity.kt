package com.pixel.companion

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.pixel.companion.ui.screens.MemoryAndTasksScreen
import com.pixel.companion.ui.screens.PixelCompanionScreen
import com.pixel.companion.ui.screens.SettingsScreen
import com.pixel.companion.ui.theme.PixelTheme
import com.pixel.companion.ui.viewmodel.PixelViewModel

private enum class PixelRoute {
    COMPANION,
    MEMORIES,
    SETTINGS
}

class MainActivity : ComponentActivity() {

    private val viewModel: PixelViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.startSensorsAndServicesIfPermitted()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableKioskSystemUi()
        requestStartupPermissionsIfNeeded()

        setContent {
            val settings by viewModel.settings.collectAsState()
            var route by remember { mutableStateOf(PixelRoute.COMPANION) }

            // Apply Keep Screen Awake & window brightness dynamically
            LaunchedEffect(settings.keepScreenAwake, settings.screenBrightness) {
                if (settings.keepScreenAwake) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                val lp = window.attributes
                lp.screenBrightness = if (settings.screenBrightness < 0f) {
                    WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                } else {
                    settings.screenBrightness.coerceIn(0.05f, 1.0f)
                }
                window.attributes = lp
            }

            PixelTheme {
                val container = (application as PixelApplication).container
                when (route) {
                    PixelRoute.COMPANION -> PixelCompanionScreen(
                        viewModel = viewModel,
                        onOpenMemories = { route = PixelRoute.MEMORIES },
                        onOpenSettings = { route = PixelRoute.SETTINGS }
                    )

                    PixelRoute.MEMORIES -> MemoryAndTasksScreen(
                        viewModel = viewModel,
                        onBack = { route = PixelRoute.COMPANION }
                    )

                    PixelRoute.SETTINGS -> SettingsScreen(
                        viewModel = viewModel,
                        onRequestMicAndNotif = { requestStartupPermissionsIfNeeded(force = true) },
                        onRequestCalendar = {
                            permissionLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR))
                        },
                        onOpenWriteSettings = { container.tabletControlManager.openWriteSettingsScreen() },
                        onOpenAccessibility = { container.tabletControlManager.openAccessibilitySettings() },
                        onOpenExactAlarm = { container.reminderScheduler.openExactAlarmSettings() },
                        canScheduleExact = container.reminderScheduler.canScheduleExact(),
                        canWriteSettings = Settings.System.canWrite(this),
                        onBack = { route = PixelRoute.COMPANION }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        enableKioskSystemUi()
        viewModel.startSensorsAndServicesIfPermitted()
    }

    override fun onPause() {
        super.onPause()
        viewModel.stopSensorsOnBackground()
    }

    private fun enableKioskSystemUi() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun requestStartupPermissionsIfNeeded(force: Boolean = false) {
        val needed = mutableListOf<String>()
        if (force || ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (force || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        } else {
            viewModel.startSensorsAndServicesIfPermitted()
        }
    }
}
