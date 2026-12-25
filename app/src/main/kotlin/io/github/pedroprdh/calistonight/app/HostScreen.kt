// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.pedroprdh.calistonight.input.PictureMode
import io.github.pedroprdh.calistonight.remote.RemoteState
import io.github.pedroprdh.calistonight.remote.ShizukuLink
import io.github.pedroprdh.calistonight.service.Diagnostics
import io.github.pedroprdh.calistonight.service.Discovery
import io.github.pedroprdh.calistonight.service.HostRuntime
import io.github.pedroprdh.calistonight.service.HostState
import io.github.pedroprdh.calistonight.service.HostStatus
import io.github.pedroprdh.calistonight.service.PinPrompt
import io.github.pedroprdh.calistonight.service.VideoSettings

@Composable
fun HostScreen() {
    val context = LocalContext.current
    val status = rememberHostStatus(context)
    var localNetworkDenied by rememberSaveable { mutableStateOf(false) }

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

    Scaffold { insets ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .verticalScroll(rememberScrollState())
                .wrapContentWidth(Alignment.CenterHorizontally)
                .widthIn(max = 600.dp)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Calistonight", style = MaterialTheme.typography.headlineMedium)
            ServerSection(
                status = status,
                onStart = {
                    val missing = missingPermissions(context)
                    if (missing.isEmpty()) askForCapture() else permissions.launch(missing.toTypedArray())
                },
                onStop = { HostRuntime.stop(context) },
                onAllowCapture = askForCapture,
            )
            if (localNetworkDenied) {
                Text(stringResource(R.string.need_local_network), color = MaterialTheme.colorScheme.error)
            }
            status.pinPrompt?.let { PinCard(it) }
            RemoteSection()
            VideoSection()
            PairedSection(status.pairedDevices, onForget = { HostRuntime.unpairAll(context) })
            StabilitySection()
            UpdateSection()
            Text(stringResource(R.string.phase_note), style = MaterialTheme.typography.bodySmall)
        }
    }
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
private fun ServerSection(
    status: HostStatus,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onAllowCapture: () -> Unit,
) {
    val running = status.state == HostState.RUNNING
    Text(
        when (status.state) {
            HostState.STOPPED -> stringResource(R.string.state_stopped)
            HostState.STARTING -> stringResource(R.string.state_starting)
            HostState.RUNNING -> stringResource(R.string.state_running, status.hostName)
            HostState.FAILED -> stringResource(R.string.state_failed, status.error.orEmpty())
        },
        style = MaterialTheme.typography.titleMedium,
    )
    if (running) {
        Text(
            if (status.addresses.isEmpty()) {
                stringResource(R.string.no_address)
            } else {
                stringResource(R.string.addresses, status.addresses.joinToString())
            },
        )
        Text(
            stringResource(
                when (status.discovery) {
                    Discovery.PENDING -> R.string.discovery_pending
                    Discovery.ANNOUNCED -> R.string.discovery_announced
                    Discovery.FAILED -> R.string.discovery_failed
                },
            ),
        )
        if (status.captureAllowed) {
            Text(
                status.streamingTo?.let { stringResource(R.string.streaming_to, it) }
                    ?: stringResource(R.string.capture_ready),
            )
            val context = LocalContext.current
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                Text(stringResource(R.string.audio_missing), color = MaterialTheme.colorScheme.error)
            }
        } else {
            Text(stringResource(R.string.capture_needed), color = MaterialTheme.colorScheme.error)
            Button(onClick = onAllowCapture) { Text(stringResource(R.string.capture_allow)) }
        }
    }
    val active = running || status.state == HostState.STARTING
    Button(onClick = if (active) onStop else onStart) {
        Text(stringResource(if (active) R.string.stop else R.string.start))
    }
}

/** Keeping the host alive, and telling what went wrong. */
@Composable
@SuppressLint("BatteryLife") // A server the user starts has to keep running; this is not on the Play Store.
private fun StabilitySection() {
    val context = LocalContext.current
    fun unrestricted() =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
    var exempt by remember { mutableStateOf(unrestricted()) }
    val battery = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        exempt = unrestricted()
    }

    Text(stringResource(R.string.stability_heading), style = MaterialTheme.typography.titleMedium)
    if (exempt) {
        Text(stringResource(R.string.battery_ok))
    } else {
        Text(stringResource(R.string.battery_restricted))
        Button(
            onClick = {
                battery.launch(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:${context.packageName}"),
                    ),
                )
            },
        ) { Text(stringResource(R.string.battery_allow)) }
    }
    if (Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)) {
        Text(stringResource(R.string.battery_xiaomi), style = MaterialTheme.typography.bodySmall)
    }
    TextButton(
        onClick = {
            val send = Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, Diagnostics.report(context))
            context.startActivity(Intent.createChooser(send, null))
        },
    ) { Text(stringResource(R.string.diagnostics_share)) }
    Text(stringResource(R.string.diagnostics_note), style = MaterialTheme.typography.bodySmall)
}

/** Ceilings for the next stream; the client chooses its settings below them. */
@Composable
private fun VideoSection() {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(VideoSettings.load(context)) }
    val change = { new: VideoSettings ->
        settings = new
        new.save(context)
    }
    Text(stringResource(R.string.picture_heading), style = MaterialTheme.typography.titleMedium)
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PictureMode.entries.forEach { mode ->
            FilterChip(
                selected = mode == settings.picture,
                onClick = { change(settings.copy(picture = mode)) },
                label = { Text(stringResource(pictureName(mode))) },
            )
        }
    }
    Text(stringResource(pictureNote(settings.picture)), style = MaterialTheme.typography.bodySmall)
    val remote = rememberRemoteState()
    if (settings.picture == PictureMode.RESIZE && remote != RemoteState.READY && remote != RemoteState.BLOCKED) {
        Text(stringResource(R.string.picture_needs_shizuku), color = MaterialTheme.colorScheme.error)
    }

    Text(stringResource(R.string.video_heading), style = MaterialTheme.typography.titleMedium)
    Choices(R.string.max_resolution, listOf(0, 720, 1080, 1440), settings.maxHeight, { "${it}p" }) {
        change(settings.copy(maxHeight = it))
    }
    Choices(R.string.max_fps, listOf(0, 30, 60), settings.maxFps, { "$it" }) {
        change(settings.copy(maxFps = it))
    }
    Choices(R.string.max_bitrate, listOf(0, 5, 10, 20, 40), settings.maxMbps, { "$it Mbps" }) {
        change(settings.copy(maxMbps = it))
    }
    Text(stringResource(R.string.codec))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(true to R.string.automatic, false to R.string.codec_h264_only).forEach { (hevc, label) ->
            FilterChip(
                selected = settings.hevc == hevc,
                onClick = { change(settings.copy(hevc = hevc)) },
                label = { Text(stringResource(label)) },
            )
        }
    }
    Text(stringResource(R.string.video_note), style = MaterialTheme.typography.bodySmall)
}

private fun pictureName(mode: PictureMode) = when (mode) {
    PictureMode.FIT -> R.string.picture_fit
    PictureMode.STRETCH -> R.string.picture_stretch
    PictureMode.CROP -> R.string.picture_crop
    PictureMode.RESIZE -> R.string.picture_resize
}

private fun pictureNote(mode: PictureMode) = when (mode) {
    PictureMode.FIT -> R.string.picture_fit_note
    PictureMode.STRETCH -> R.string.picture_stretch_note
    PictureMode.CROP -> R.string.picture_crop_note
    PictureMode.RESIZE -> R.string.picture_resize_note
}

@Composable
private fun Choices(
    title: Int,
    values: List<Int>,
    selected: Int,
    label: (Int) -> String,
    onSelect: (Int) -> Unit,
) {
    Column {
        Text(stringResource(title))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            values.forEach { value ->
                FilterChip(
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    label = { Text(if (value == 0) stringResource(R.string.automatic) else label(value)) },
                )
            }
        }
    }
}

@Composable
private fun UpdateSection() {
    val context = LocalContext.current
    var state by remember { mutableStateOf(Updater.state) }
    DisposableEffect(context) {
        val subscription = Updater.observe { context.mainExecutor.execute { state = Updater.state } }
        // Once per process; afterwards the button asks again.
        if (Updater.state == UpdateState.Idle) Updater.check(context)
        onDispose { subscription.close() }
    }

    Text(
        stringResource(R.string.version, Updater.installedVersion(context)),
        style = MaterialTheme.typography.titleMedium,
    )
    when (val current = state) {
        UpdateState.Idle -> Unit
        UpdateState.Checking -> Text(stringResource(R.string.update_checking))
        UpdateState.UpToDate -> Text(stringResource(R.string.update_none))
        is UpdateState.Available -> {
            Text(stringResource(R.string.update_available, current.release.versionName))
            Button(onClick = { Updater.install(context, current.release) }) {
                Text(stringResource(R.string.update_install))
            }
        }
        is UpdateState.Downloading -> Text(stringResource(R.string.update_downloading, current.percent))
        is UpdateState.Confirming -> {
            Text(stringResource(R.string.update_confirm))
            TextButton(onClick = { Updater.install(context, current.release) }) {
                Text(stringResource(R.string.update_retry))
            }
        }
        is UpdateState.Failed -> Text(
            stringResource(R.string.update_failed, current.message),
            color = MaterialTheme.colorScheme.error,
        )
    }
    if (state !is UpdateState.Checking && state !is UpdateState.Downloading && state !is UpdateState.Confirming) {
        TextButton(onClick = { Updater.check(context) }) { Text(stringResource(R.string.update_check)) }
    }
}

/** Remote control needs Shizuku: this says what is still missing. */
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
private fun RemoteSection() {
    val context = LocalContext.current
    val state = rememberRemoteState()

    Text(stringResource(R.string.remote_heading), style = MaterialTheme.typography.titleMedium)
    Text(
        stringResource(
            when (state) {
                RemoteState.NOT_INSTALLED -> R.string.remote_not_installed
                RemoteState.NOT_RUNNING -> R.string.remote_not_running
                RemoteState.NO_PERMISSION -> R.string.remote_no_permission
                RemoteState.CONNECTING -> R.string.remote_connecting
                RemoteState.READY -> R.string.remote_ready
                RemoteState.BLOCKED -> R.string.remote_blocked
                RemoteState.FAILED -> R.string.remote_failed
            },
        ),
    )
    when (state) {
        RemoteState.NOT_INSTALLED -> Button(onClick = { open(context, SHIZUKU_DOWNLOAD) }) {
            Text(stringResource(R.string.remote_get))
        }
        RemoteState.NOT_RUNNING -> Button(onClick = { openShizuku(context) }) {
            Text(stringResource(R.string.remote_open))
        }
        RemoteState.NO_PERMISSION -> Button(onClick = { ShizukuLink.requestPermission() }) {
            Text(stringResource(R.string.remote_allow))
        }
        RemoteState.CONNECTING, RemoteState.READY -> Unit
        RemoteState.BLOCKED, RemoteState.FAILED -> Unit
    }
    if (state != RemoteState.READY) {
        TextButton(onClick = { ShizukuLink.refresh() }) { Text(stringResource(R.string.remote_check)) }
    }
}

private const val SHIZUKU_DOWNLOAD = "https://shizuku.rikka.app/download/"

private fun open(context: Context, url: String) {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

private fun openShizuku(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(ShizukuLink.PACKAGE)
    if (launch != null) context.startActivity(launch) else open(context, SHIZUKU_DOWNLOAD)
}

@Composable
private fun PinCard(prompt: PinPrompt) {
    var pin by remember(prompt) { mutableStateOf("") }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(R.string.pin_heading, prompt.deviceName, prompt.address),
                style = MaterialTheme.typography.titleMedium,
            )
            OutlinedTextField(
                value = pin,
                onValueChange = { text -> pin = text.filter { it in '0'..'9' }.take(4) },
                label = { Text(stringResource(R.string.pin_label)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { HostRuntime.submitPin(pin) }, enabled = pin.length == 4) {
                    Text(stringResource(R.string.pin_confirm))
                }
                TextButton(onClick = { HostRuntime.cancelPairing() }) {
                    Text(stringResource(R.string.pin_cancel))
                }
            }
        }
    }
}

@Composable
private fun PairedSection(devices: List<String>, onForget: () -> Unit) {
    Text(stringResource(R.string.paired_heading), style = MaterialTheme.typography.titleMedium)
    if (devices.isEmpty()) {
        Text(stringResource(R.string.paired_none))
    } else {
        devices.forEach { Text(it) }
        TextButton(onClick = onForget) { Text(stringResource(R.string.unpair_all)) }
    }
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
