// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.pedroprdh.calistonight.app.R
import io.github.pedroprdh.calistonight.app.UpdateState
import io.github.pedroprdh.calistonight.remote.RemoteState
import io.github.pedroprdh.calistonight.service.Discovery
import io.github.pedroprdh.calistonight.service.HostState
import io.github.pedroprdh.calistonight.service.PairedDevice

/** How the host is doing, and what is still missing to use it. */
@Composable
fun HomePage(model: UiModel, actions: UiActions) {
    Page(
        title = "Calistonight",
        action = { ThemeButton(model, actions) },
        first = {
            if (model.update.isNews()) Section(color = MaterialTheme.colorScheme.tertiaryContainer) {
                UpdateStatus(model.update, actions)
            }
            StatusCard(model, actions)
            if (model.status.overheated) HeatCard(model.settings.coolDown)
            if (model.status.streamingTo != null) StreamCard(model, actions)
        },
        // In one column the guide comes right after the status, where a new user looks.
        second = {
            SetupCard(model, actions)
            PairedCard(model.status.pairedDevices, actions)
        },
    )
}

private fun UpdateState.isNews() =
    this is UpdateState.Available || this is UpdateState.Downloading || this is UpdateState.Confirming

@Composable
private fun HeatCard(lowering: Boolean) {
    Section(color = MaterialTheme.colorScheme.errorContainer) {
        Text(stringResource(R.string.heat_card_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(if (lowering) R.string.heat_card_lowered else R.string.heat_card_kept))
    }
}

@Composable
private fun StatusCard(model: UiModel, actions: UiActions) {
    val status = model.status
    val running = status.state == HostState.RUNNING
    val colors = MaterialTheme.colorScheme
    // A phone on its side has no height to spare for decoration.
    val short = LocalConfiguration.current.screenHeightDp < 480
    Section(
        color = when {
            status.state == HostState.FAILED -> colors.errorContainer
            running -> colors.primaryContainer
            else -> colors.surfaceContainerLow
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!short) {
                Box(
                    modifier = Modifier.size(96.dp).clip(CircleShape).background(colorResource(R.color.launcher_background)),
                    contentAlignment = Alignment.Center,
                ) {
                    // The launcher drawing keeps a wide margin, as adaptive icons must.
                    Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(150.dp))
                }
            }
            Text(
                when (status.state) {
                    HostState.STOPPED -> stringResource(R.string.state_stopped)
                    HostState.STARTING -> stringResource(R.string.state_starting)
                    HostState.FAILED -> stringResource(R.string.state_failed, status.error.orEmpty())
                    HostState.RUNNING -> when {
                        status.streamingTo != null -> stringResource(R.string.streaming_to, status.streamingTo.orEmpty())
                        status.captureAllowed -> stringResource(R.string.title_ready)
                        else -> stringResource(R.string.title_needs_capture)
                    }
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            if (running) {
                Text(
                    if (status.addresses.isEmpty()) {
                        stringResource(R.string.no_address)
                    } else {
                        status.addresses.joinToString("\n")
                    },
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                Text(
                    when (status.discovery) {
                        Discovery.PENDING -> stringResource(R.string.discovery_pending)
                        Discovery.ANNOUNCED -> stringResource(R.string.visible_as, status.hostName)
                        Discovery.FAILED -> stringResource(R.string.discovery_failed)
                    },
                    textAlign = TextAlign.Center,
                )
                if (status.captureAllowed && status.streamingTo == null) {
                    Text(stringResource(R.string.capture_ready), textAlign = TextAlign.Center)
                }
            }
            if (model.localNetworkDenied) {
                Text(stringResource(R.string.need_local_network), color = colors.error, textAlign = TextAlign.Center)
            }
            if (running && !status.captureAllowed) {
                Button(onClick = actions.allowCapture, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Text(stringResource(R.string.capture_allow), style = MaterialTheme.typography.titleMedium)
                }
            }
            if (running || status.state == HostState.STARTING) {
                val content = if (running) colors.onPrimaryContainer else colors.onSurface
                OutlinedButton(
                    onClick = actions.stop,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    border = BorderStroke(1.dp, content),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = content),
                ) {
                    Text(stringResource(R.string.stop), style = MaterialTheme.typography.titleMedium)
                }
            } else {
                DimOption(model, actions)
                Button(onClick = actions.start, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Text(stringResource(R.string.start), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

/** Chosen before starting the host; asks for the permission it needs when turned on. */
@Composable
private fun DimOption(model: UiModel, actions: UiActions) {
    val settings = model.settings
    Toggle(R.string.dim_screen, R.string.dim_screen_note, settings.dim) {
        actions.changeSettings(settings.copy(dim = it))
        if (it && !model.overlayAllowed) actions.allowOverlay()
    }
    if (settings.dim && !model.overlayAllowed) {
        Text(stringResource(R.string.dim_screen_missing), color = MaterialTheme.colorScheme.error)
        FilledTonalButton(onClick = actions.allowOverlay) { Text(stringResource(R.string.dim_screen_allow)) }
    }
}

@Composable
private fun SetupCard(model: UiModel, actions: UiActions) {
    val status = model.status
    val running = status.state == HostState.RUNNING
    val controlReady = model.remote == RemoteState.READY
    val done = running && status.captureAllowed && status.pairedDevices.isNotEmpty() &&
        controlReady && model.batteryExempt
    Section(title = stringResource(if (done) R.string.setup_done else R.string.setup_heading)) {
        Step(
            number = 1,
            done = running,
            title = stringResource(R.string.step_server),
            detail = stringResource(R.string.step_server_detail),
        )
        val capture = running && status.captureAllowed
        Step(
            number = 2,
            done = capture,
            title = stringResource(R.string.step_capture),
            detail = stringResource(
                when {
                    capture && !model.audioAllowed -> R.string.audio_missing
                    capture -> R.string.step_capture_done
                    running -> R.string.capture_needed
                    else -> R.string.step_capture_wait
                },
            ),
            problem = capture && !model.audioAllowed,
        )
        Step(
            number = 3,
            done = status.pairedDevices.isNotEmpty(),
            title = stringResource(R.string.step_pair),
            detail = if (status.pairedDevices.isEmpty()) {
                stringResource(R.string.step_pair_detail)
            } else {
                stringResource(R.string.step_pair_done, status.pairedDevices.size)
            },
        )
        Step(
            number = 4,
            done = controlReady,
            title = stringResource(R.string.step_control),
            detail = stringResource(model.remote.description()),
        ) { RemoteButton(model.remote, actions) }
        Step(
            number = 5,
            done = model.batteryExempt,
            title = stringResource(R.string.step_background),
            detail = stringResource(if (model.batteryExempt) R.string.battery_ok else R.string.battery_restricted),
        ) {
            if (!model.batteryExempt) {
                FilledTonalButton(onClick = actions.allowBackground) { Text(stringResource(R.string.battery_allow)) }
            }
        }
    }
}

@Composable
private fun Step(
    number: Int,
    done: Boolean,
    title: String,
    detail: String,
    problem: Boolean = false,
    action: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        val circle = Modifier.size(32.dp).clip(CircleShape)
        Box(
            modifier = if (done) circle.background(colors.primary) else circle.border(2.dp, colors.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (done) {
                Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp), tint = colors.onPrimary)
            } else {
                Text("$number", color = colors.onSurfaceVariant)
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = if (problem) colors.error else colors.onSurfaceVariant,
            )
            action()
        }
    }
}

/** The stream in progress: its figures if the user wants them, and a way to end it. */
@Composable
private fun StreamCard(model: UiModel, actions: UiActions) {
    val settings = model.settings
    Section(title = stringResource(R.string.stream_heading)) {
        Row(
            modifier = Modifier.toggleable(
                value = settings.showInfo,
                role = Role.Switch,
                onValueChange = { actions.changeSettings(settings.copy(showInfo = it)) },
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.stream_show_info), modifier = Modifier.weight(1f))
            Switch(checked = settings.showInfo, onCheckedChange = null)
        }
        if (settings.showInfo) {
            val info = model.status.stream
            if (info == null) {
                Text(stringResource(R.string.stream_waiting), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Figure(R.string.stream_video, "${info.width}×${info.height} · ${if (info.hevc) "HEVC" else "H.264"}")
                Figure(R.string.stream_fps, "${info.fps}")
                Figure(R.string.stream_bitrate, "%.1f Mbps".format(info.kbps / 1000.0))
                if (info.bitratePercent < 100) {
                    Figure(R.string.stream_reduced, "${info.bitratePercent} %")
                }
                Figure(
                    R.string.stream_network,
                    if (info.repairedFrames == 0 && info.lostFrames == 0) {
                        stringResource(R.string.stream_no_losses)
                    } else {
                        stringResource(R.string.stream_losses, info.repairedFrames, info.lostFrames)
                    },
                )
                Figure(
                    R.string.stream_encryption,
                    stringResource(if (info.encrypted) R.string.stream_encrypted else R.string.stream_plain),
                )
            }
        }
        FilledTonalButton(onClick = actions.disconnect) { Text(stringResource(R.string.stream_disconnect)) }
    }
}

@Composable
private fun Figure(label: Int, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(label),
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, textAlign = TextAlign.End)
    }
}

@Composable
private fun PairedCard(devices: List<PairedDevice>, actions: UiActions) {
    // The one device to forget, or all of them.
    var forgetting by remember { mutableStateOf<PairedDevice?>(null) }
    var forgettingAll by remember { mutableStateOf(false) }
    Section(title = stringResource(R.string.paired_heading)) {
        if (devices.isEmpty()) {
            Text(stringResource(R.string.paired_none))
        } else {
            devices.forEach { device ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(device.name, style = MaterialTheme.typography.bodyLarge)
                        // Moonlight often sends the same name from every device.
                        Text(
                            stringResource(R.string.paired_id, device.id.take(6).uppercase()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { forgetting = device }) { Text(stringResource(R.string.unpair_confirm_yes)) }
                }
            }
            if (devices.size > 1) {
                TextButton(onClick = { forgettingAll = true }) { Text(stringResource(R.string.unpair_all)) }
            }
        }
    }
    val one = forgetting
    if (one != null || forgettingAll) {
        val dismiss = {
            forgetting = null
            forgettingAll = false
        }
        AlertDialog(
            onDismissRequest = dismiss,
            text = {
                Text(
                    if (one != null) {
                        stringResource(R.string.unpair_one_confirm, one.name, one.id.take(6).uppercase())
                    } else {
                        stringResource(R.string.unpair_confirm)
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (one != null) actions.unpair(one) else actions.unpairAll()
                        dismiss()
                    },
                ) { Text(stringResource(R.string.unpair_confirm_yes)) }
            },
            dismissButton = {
                TextButton(onClick = dismiss) { Text(stringResource(R.string.pin_cancel)) }
            },
        )
    }
}
