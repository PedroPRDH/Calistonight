// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.pedroprdh.calistonight.app.ui.HostUi
import io.github.pedroprdh.calistonight.app.ui.ThemeMode
import io.github.pedroprdh.calistonight.app.ui.UiActions
import io.github.pedroprdh.calistonight.app.ui.UiModel
import io.github.pedroprdh.calistonight.remote.RemoteState
import io.github.pedroprdh.calistonight.remote.ShizukuLink
import io.github.pedroprdh.calistonight.service.Diagnostics
import io.github.pedroprdh.calistonight.service.HostRuntime
import io.github.pedroprdh.calistonight.service.HostState
import io.github.pedroprdh.calistonight.service.HostTileService
import io.github.pedroprdh.calistonight.service.HostStatus
import io.github.pedroprdh.calistonight.service.VideoSettings

/**
 * Connects the screen to the host. [resumes] changes each time the app comes back to the front,
 * when what the user did in the system settings has to be read again; [startRequests] each time
 * the host is to be started unasked: by the quick settings tile, or on opening with [autoStart].
 */
@Composable
@SuppressLint("BatteryLife") // A server the user starts has to keep running; this is not on the Play Store.
fun HostScreen(
    resumes: Int,
    startRequests: Int,
    theme: ThemeMode,
    autoStart: Boolean,
    onAutoStart: (Boolean) -> Unit,
    onTheme: (ThemeMode) -> Unit,
) {
    val context = LocalContext.current
    val status = rememberHostStatus(context)
    val remote = rememberRemoteState()
    val update = rememberUpdateState(context)
    LaunchedEffect(resumes) { Updater.refresh(context) }
    var settings by remember { mutableStateOf(VideoSettings.load(context)) }
    var localNetworkDenied by rememberSaveable { mutableStateOf(false) }

    fun unrestricted() =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    var batteryExempt by remember(resumes) { mutableStateOf(unrestricted()) }
    val battery = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        batteryExempt = unrestricted()
    }
    val audioAllowed = remember(resumes, status) {
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    val overlayAllowed = remember(resumes) { Settings.canDrawOverlays(context) }
    // Shizuku may have been started while the app was away.
    LaunchedEffect(resumes) { ShizukuLink.refresh() }

    val screenCapture = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val consent = it.data
        if (it.resultCode == Activity.RESULT_OK && consent != null) {
            HostRuntime.start(context, it.resultCode, consent)
        } else {
            // Pairing still works without it.
            HostRuntime.start(context)
        }
    }
    val askForCapture = { screenCapture.launch(screenCaptureIntent(context)) }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // Notifications are optional; without local network access nobody can reach the host.
        localNetworkDenied = missingPermissions(context).contains(Manifest.permission.ACCESS_LOCAL_NETWORK)
        if (!localNetworkDenied) askForCapture()
    }

    val start = {
        val missing = missingPermissions(context)
        if (missing.isEmpty()) askForCapture() else permissions.launch(missing.toTypedArray())
    }
    LaunchedEffect(startRequests) {
        val state = HostRuntime.status.state
        if (startRequests > 0 && (state == HostState.STOPPED || state == HostState.FAILED)) start()
    }

    val model = UiModel(
        status = status,
        settings = settings,
        remote = remote,
        update = update,
        version = remember { Updater.installedVersion(context) },
        audioAllowed = audioAllowed,
        batteryExempt = batteryExempt,
        xiaomi = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true),
        localNetworkDenied = localNetworkDenied,
        screenAspect = remember { screenAspect(context) },
        theme = theme,
        autoStart = autoStart,
        overlayAllowed = overlayAllowed,
        canAddTile = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
    )
    val actions = UiActions(
        start = start,
        stop = { HostRuntime.stop(context) },
        allowCapture = askForCapture,
        submitPin = { HostRuntime.submitPin(it) },
        cancelPairing = { HostRuntime.cancelPairing() },
        unpairAll = { HostRuntime.unpairAll(context) },
        unpair = { HostRuntime.unpair(context, it) },
        disconnect = { HostRuntime.disconnect(context) },
        addTile = { addTile(context) },
        changeSettings = {
            settings = it
            it.save(context)
        },
        getShizuku = { open(context, SHIZUKU_DOWNLOAD) },
        openShizuku = { openShizuku(context) },
        allowControl = { ShizukuLink.requestPermission() },
        checkShizuku = { ShizukuLink.refresh() },
        allowBackground = {
            battery.launch(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}"),
                ),
            )
        },
        shareReport = {
            val send = Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, Diagnostics.report(context))
            context.startActivity(Intent.createChooser(send, null))
        },
        checkUpdate = { Updater.check(context) },
        install = { Updater.install(context, it) },
        changeTheme = onTheme,
        changeAutoStart = onAutoStart,
        allowOverlay = {
            open(context, Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
        },
    )
    HostUi(model, actions)
}

@Composable
private fun rememberHostStatus(context: Context): HostStatus {
    var status by remember { mutableStateOf(HostRuntime.status) }
    DisposableEffect(context) {
        val subscription = HostRuntime.observe { context.mainExecutor.execute { status = HostRuntime.status } }
        onDispose { subscription.close() }
    }
    return status
}

@Composable
private fun rememberRemoteState(): RemoteState {
    val context = LocalContext.current
    var state by remember { mutableStateOf(ShizukuLink.state) }
    DisposableEffect(context) {
        ShizukuLink.init(context)
        val subscription = ShizukuLink.observe { context.mainExecutor.execute { state = ShizukuLink.state } }
        ShizukuLink.refresh()
        onDispose { subscription.close() }
    }
    return state
}

@Composable
private fun rememberUpdateState(context: Context): UpdateState {
    var state by remember { mutableStateOf(Updater.state) }
    DisposableEffect(context) {
        val subscription = Updater.observe { context.mainExecutor.execute { state = Updater.state } }
        onDispose { subscription.close() }
    }
    return state
}

/** Asks the system to put the host's switch in the quick settings; it shows its own dialog. */
private fun addTile(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    context.getSystemService(StatusBarManager::class.java).requestAddTileService(
        ComponentName(context, HostTileService::class.java),
        context.getString(R.string.app_name),
        Icon.createWithResource(context, io.github.pedroprdh.calistonight.service.R.drawable.ic_stat_host),
        context.mainExecutor,
    ) {}
}

private const val SHIZUKU_DOWNLOAD = "https://shizuku.rikka.app/download/"

private fun open(context: Context, url: String) {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

private fun open(context: Context, action: String, data: Uri) {
    context.startActivity(Intent(action, data))
}

private fun openShizuku(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(ShizukuLink.PACKAGE)
    if (launch != null) context.startActivity(launch) else open(context, SHIZUKU_DOWNLOAD)
}

private fun screenAspect(context: Context): Float {
    val panel = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).mode
    val long = maxOf(panel.physicalWidth, panel.physicalHeight)
    return long.toFloat() / minOf(panel.physicalWidth, panel.physicalHeight)
}

private fun screenCaptureIntent(context: Context) =
    context.getSystemService(MediaProjectionManager::class.java).let {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // The whole screen: a single app window is not what a remote desktop is for.
            it.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            it.createScreenCaptureIntent()
        }
    }

/** Runtime permissions this Android version needs and the app does not hold yet. */
private fun missingPermissions(context: Context): List<String> = buildList {
    add(Manifest.permission.RECORD_AUDIO) // optional: without it there is no sound
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
}.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
