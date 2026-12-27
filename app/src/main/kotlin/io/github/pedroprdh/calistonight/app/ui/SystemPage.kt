// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import io.github.pedroprdh.calistonight.app.R
import io.github.pedroprdh.calistonight.app.UpdateState
import io.github.pedroprdh.calistonight.remote.RemoteState

/** What the host needs from Android, updates and diagnostics. */
@Composable
fun SystemPage(model: UiModel, actions: UiActions) {
    Page(
        title = stringResource(R.string.nav_system),
        action = { ThemeButton(model, actions) },
        first = {
            Section(title = stringResource(R.string.launch_heading)) {
                Toggle(R.string.auto_start, R.string.auto_start_note, model.autoStart, actions.changeAutoStart)
            }
            Section(title = stringResource(R.string.remote_heading)) {
                Text(stringResource(model.remote.description()))
                RemoteButton(model.remote, actions)
                if (model.remote != RemoteState.READY) {
                    TextButton(onClick = actions.checkShizuku) { Text(stringResource(R.string.remote_check)) }
                }
            }
            Section(title = stringResource(R.string.stability_heading)) {
                Text(stringResource(if (model.batteryExempt) R.string.battery_ok else R.string.battery_restricted))
                if (!model.batteryExempt) {
                    FilledTonalButton(onClick = actions.allowBackground) { Text(stringResource(R.string.battery_allow)) }
                }
                if (model.xiaomi) {
                    Text(stringResource(R.string.battery_xiaomi), style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        second = {
            if (model.canAddTile) Section(title = stringResource(R.string.tile_heading)) {
                Text(stringResource(R.string.tile_note))
                FilledTonalButton(onClick = actions.addTile) { Text(stringResource(R.string.tile_add)) }
            }
            Section(title = stringResource(R.string.updates_heading)) {
                Text(stringResource(R.string.version, model.version))
                UpdateStatus(model.update, actions)
                val busy = model.update is UpdateState.Checking || model.update is UpdateState.Downloading ||
                    model.update is UpdateState.Confirming
                if (!busy) {
                    TextButton(onClick = actions.checkUpdate) { Text(stringResource(R.string.update_check)) }
                }
            }
            Section(title = stringResource(R.string.diagnostics_heading)) {
                Text(stringResource(R.string.diagnostics_note))
                FilledTonalButton(onClick = actions.shareReport) { Text(stringResource(R.string.diagnostics_share)) }
            }
        },
    )
}

@Composable
internal fun UpdateStatus(update: UpdateState, actions: UiActions) {
    when (update) {
        UpdateState.Idle -> Unit
        UpdateState.Checking -> Text(stringResource(R.string.update_checking))
        UpdateState.UpToDate -> Text(stringResource(R.string.update_none))
        is UpdateState.Available -> {
            Text(stringResource(R.string.update_available, update.release.versionName))
            if (update.release.notes.isNotEmpty() && booleanResource(R.bool.show_release_notes)) {
                ReleaseNotes(update.release.notes)
            }
            Button(onClick = { actions.install(update.release) }) { Text(stringResource(R.string.update_install)) }
        }
        is UpdateState.Downloading -> {
            Text(stringResource(R.string.update_downloading, update.percent))
            LinearProgressIndicator(progress = { update.percent / 100f }, modifier = Modifier.fillMaxWidth())
        }
        is UpdateState.Confirming -> {
            Text(stringResource(R.string.update_confirm))
            TextButton(onClick = { actions.install(update.release) }) { Text(stringResource(R.string.update_retry)) }
        }
        is UpdateState.Failed -> Text(
            stringResource(R.string.update_failed, update.message),
            color = MaterialTheme.colorScheme.error,
        )
    }
}

/** A few lines of what changed, and the rest on request. */
@Composable
private fun ReleaseNotes(notes: String) {
    var whole by rememberSaveable(notes) { mutableStateOf(false) }
    var cut by remember(notes) { mutableStateOf(false) }
    Text(
        notes,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = if (whole) Int.MAX_VALUE else 6,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (!whole) cut = it.hasVisualOverflow },
    )
    if (cut) {
        TextButton(onClick = { whole = !whole }) {
            Text(stringResource(if (whole) R.string.notes_less else R.string.notes_more))
        }
    }
}

internal fun RemoteState.description() = when (this) {
    RemoteState.NOT_INSTALLED -> R.string.remote_not_installed
    RemoteState.NOT_RUNNING -> R.string.remote_not_running
    RemoteState.NO_PERMISSION -> R.string.remote_no_permission
    RemoteState.CONNECTING -> R.string.remote_connecting
    RemoteState.READY -> R.string.remote_ready
    RemoteState.BLOCKED -> R.string.remote_blocked
    RemoteState.FAILED -> R.string.remote_failed
}

/** The one thing to do about Shizuku now, if there is one. */
@Composable
internal fun RemoteButton(state: RemoteState, actions: UiActions) {
    val (label, action) = when (state) {
        RemoteState.NOT_INSTALLED -> R.string.remote_get to actions.getShizuku
        RemoteState.NOT_RUNNING -> R.string.remote_open to actions.openShizuku
        RemoteState.NO_PERMISSION -> R.string.remote_allow to actions.allowControl
        RemoteState.CONNECTING, RemoteState.READY, RemoteState.BLOCKED, RemoteState.FAILED -> return
    }
    FilledTonalButton(onClick = action) { Text(stringResource(label)) }
}
