// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.pedroprdh.calistonight.app.R
import io.github.pedroprdh.calistonight.app.UpdateState
import io.github.pedroprdh.calistonight.service.PinPrompt

enum class Tab(val label: Int, val icon: Int) {
    HOME(R.string.nav_home, R.drawable.ic_tab_home),
    PICTURE(R.string.nav_picture, R.drawable.ic_tab_picture),
    SYSTEM(R.string.nav_system, R.drawable.ic_tab_system),
}

/** The whole screen: a side rail on a tablet, a bottom bar where it is narrow. */
@Composable
fun HostUi(model: UiModel, actions: UiActions, initialTab: Tab = Tab.HOME) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    val newVersion = model.update is UpdateState.Available
    val icon: @Composable (Tab) -> Unit = { item ->
        BadgedBox(badge = { if (item == Tab.SYSTEM && newVersion) Badge() }) {
            Icon(painterResource(item.icon), contentDescription = null)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val rail = maxWidth >= 600.dp
        Scaffold(
            bottomBar = {
                if (!rail) {
                    NavigationBar {
                        Tab.entries.forEach { item ->
                            NavigationBarItem(
                                selected = tab == item,
                                onClick = { tab = item },
                                icon = { icon(item) },
                                label = { Text(stringResource(item.label)) },
                            )
                        }
                    }
                }
            },
        ) { insets ->
            Row(modifier = Modifier.fillMaxSize().padding(insets)) {
                if (rail) {
                    NavigationRail {
                        Spacer(Modifier.height(12.dp))
                        Tab.entries.forEach { item ->
                            NavigationRailItem(
                                selected = tab == item,
                                onClick = { tab = item },
                                icon = { icon(item) },
                                label = { Text(stringResource(item.label)) },
                            )
                        }
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    when (tab) {
                        Tab.HOME -> HomePage(model, actions)
                        Tab.PICTURE -> PicturePage(model, actions)
                        Tab.SYSTEM -> SystemPage(model, actions)
                    }
                }
            }
        }
    }
    // Over any tab: Moonlight is waiting for it.
    model.status.pinPrompt?.let { PinDialog(it, actions) }
}

@Composable
private fun PinDialog(prompt: PinPrompt, actions: UiActions) {
    var pin by remember(prompt) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = {}, // a stray touch must not cancel the pairing
        title = { Text(stringResource(R.string.pin_heading, prompt.deviceName, prompt.address)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.pin_label))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { text -> pin = text.filter { it in '0'..'9' }.take(4) },
                    textStyle = MaterialTheme.typography.displaySmall.copy(
                        textAlign = TextAlign.Center,
                        letterSpacing = 12.sp,
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(onClick = { actions.submitPin(pin) }, enabled = pin.length == 4) {
                Text(stringResource(R.string.pin_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = actions.cancelPairing) { Text(stringResource(R.string.pin_cancel)) }
        },
    )
}
