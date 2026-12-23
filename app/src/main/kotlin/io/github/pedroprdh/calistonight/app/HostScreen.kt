// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import io.github.pedroprdh.calistonight.service.Discovery
import io.github.pedroprdh.calistonight.service.HostRuntime
import io.github.pedroprdh.calistonight.service.HostState
import io.github.pedroprdh.calistonight.service.HostStatus
import io.github.pedroprdh.calistonight.service.PinPrompt

@Composable
fun HostScreen() {
    val context = LocalContext.current
    val status = rememberHostStatus(context)
    var localNetworkDenied by rememberSaveable { mutableStateOf(false) }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // Notifications are optional; without local network access nobody can reach the host.
        localNetworkDenied = missingPermissions(context).contains(Manifest.permission.ACCESS_LOCAL_NETWORK)
        if (!localNetworkDenied) HostRuntime.start(context)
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
                    if (missing.isEmpty()) HostRuntime.start(context) else permissions.launch(missing.toTypedArray())
                },
                onStop = { HostRuntime.stop(context) },
            )
            if (localNetworkDenied) {
                Text(stringResource(R.string.need_local_network), color = MaterialTheme.colorScheme.error)
            }
            status.pinPrompt?.let { PinCard(it) }
            PairedSection(status.pairedDevices, onForget = { HostRuntime.unpairAll(context) })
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
private fun ServerSection(status: HostStatus, onStart: () -> Unit, onStop: () -> Unit) {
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
    }
    val active = running || status.state == HostState.STARTING
    Button(onClick = if (active) onStop else onStart) {
        Text(stringResource(if (active) R.string.stop else R.string.start))
    }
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

/** Runtime permissions this Android version needs and the app does not hold yet. */
private fun missingPermissions(context: Context): List<String> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
}.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
