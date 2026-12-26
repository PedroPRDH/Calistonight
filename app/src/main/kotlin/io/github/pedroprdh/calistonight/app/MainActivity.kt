// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.pedroprdh.calistonight.app.ui.CalistonightTheme
import io.github.pedroprdh.calistonight.app.ui.ThemeMode
import io.github.pedroprdh.calistonight.service.Diagnostics
import io.github.pedroprdh.calistonight.service.HostRuntime
import io.github.pedroprdh.calistonight.service.HostTileService

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Diagnostics.install(applicationContext)
        val preferences = getSharedPreferences("ui", Context.MODE_PRIVATE)
        var autoStart by mutableStateOf(preferences.getBoolean(AUTO_START, false))
        // Not again when the activity is rebuilt.
        if (savedInstanceState == null) {
            // Reopening from the recent apps repeats the tile's intent, which must not count twice.
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) readStartRequest(intent)
            if (autoStart) startRequests++
        }
        var theme by mutableStateOf(
            ThemeMode.entries.find { it.name == preferences.getString(THEME, null) } ?: ThemeMode.SYSTEM,
        )
        setContent {
            val dark = when (theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // The icons of the system bars must contrast with the theme chosen here.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
                )
                onDispose {}
            }
            CalistonightTheme(dark) {
                HostScreen(
                    resumes = resumes,
                    startRequests = startRequests,
                    theme = theme,
                    autoStart = autoStart,
                    onAutoStart = {
                        autoStart = it
                        preferences.edit().putBoolean(AUTO_START, it).apply()
                    },
                    onTheme = {
                        theme = it
                        preferences.edit().putString(THEME, it.name).apply()
                    },
                )
            }
        }
    }

    private var resumes by mutableIntStateOf(0)
    private var startRequests by mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readStartRequest(intent)
    }

    private fun readStartRequest(intent: Intent) {
        if (intent.component?.className == HostTileService.START_ACTIVITY) startRequests++
    }

    override fun onResume() {
        super.onResume()
        resumes++
    }

    override fun onStart() {
        super.onStart()
        HostRuntime.refreshPairedDevices(this)
    }

    private companion object {
        const val THEME = "theme"
        const val AUTO_START = "autoStart"

        // What enableEdgeToEdge uses by default behind three-button navigation.
        val LIGHT_SCRIM = Color.argb(0xe6, 0xff, 0xff, 0xff)
        val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}
