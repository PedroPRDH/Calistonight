// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.app.ui

import io.github.pedroprdh.calistonight.app.Release
import io.github.pedroprdh.calistonight.app.UpdateState
import io.github.pedroprdh.calistonight.remote.RemoteState
import io.github.pedroprdh.calistonight.service.HostStatus
import io.github.pedroprdh.calistonight.service.PairedDevice
import io.github.pedroprdh.calistonight.service.VideoSettings

/** Light or dark, or whatever the device is set to. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Everything the screen shows. */
data class UiModel(
    val status: HostStatus = HostStatus(),
    val settings: VideoSettings = VideoSettings(),
    val remote: RemoteState = RemoteState.NOT_INSTALLED,
    val update: UpdateState = UpdateState.Idle,
    val version: String = "",
    val audioAllowed: Boolean = true,
    val batteryExempt: Boolean = true,
    val xiaomi: Boolean = false,
    val localNetworkDenied: Boolean = false,
    /** Long side over short side of this device's screen. */
    val screenAspect: Float = 1.5f,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** The system can be asked to add the quick settings tile. */
    val canAddTile: Boolean = false,
    /** Start the host as soon as the app is opened. */
    val autoStart: Boolean = false,
    /** Allowed to show a window over other apps, which dimming the screen needs. */
    val overlayAllowed: Boolean = true,
)

/** Everything the user can do on it. */
class UiActions(
    val start: () -> Unit = {},
    val stop: () -> Unit = {},
    val allowCapture: () -> Unit = {},
    val submitPin: (String) -> Unit = {},
    val cancelPairing: () -> Unit = {},
    val unpairAll: () -> Unit = {},
    val unpair: (PairedDevice) -> Unit = {},
    val disconnect: () -> Unit = {},
    val addTile: () -> Unit = {},
    val changeSettings: (VideoSettings) -> Unit = {},
    val getShizuku: () -> Unit = {},
    val openShizuku: () -> Unit = {},
    val allowControl: () -> Unit = {},
    val checkShizuku: () -> Unit = {},
    val allowBackground: () -> Unit = {},
    val shareReport: () -> Unit = {},
    val checkUpdate: () -> Unit = {},
    val install: (Release) -> Unit = {},
    val changeTheme: (ThemeMode) -> Unit = {},
    val changeAutoStart: (Boolean) -> Unit = {},
    val allowOverlay: () -> Unit = {},
)
