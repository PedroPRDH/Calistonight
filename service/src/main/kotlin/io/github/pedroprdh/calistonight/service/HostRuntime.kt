// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.service

import android.content.Context
import android.content.Intent
import io.github.pedroprdh.calistonight.crypto.PairedClients
import io.github.pedroprdh.calistonight.pairing.PinBroker
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet

enum class HostState { STOPPED, STARTING, RUNNING, FAILED }

enum class Discovery { PENDING, ANNOUNCED, FAILED }

data class PinPrompt(val deviceName: String, val address: String)

data class HostStatus(
    val state: HostState = HostState.STOPPED,
    val hostName: String = "",
    val addresses: List<String> = emptyList(),
    val discovery: Discovery = Discovery.PENDING,
    val pinPrompt: PinPrompt? = null,
    val pairedDevices: List<String> = emptyList(),
    val error: String? = null,
)

/** What the UI sees of the host service. Both live in the same process. */
object HostRuntime {
    internal val pins = PinBroker()

    private val listeners = CopyOnWriteArraySet<(HostStatus) -> Unit>()

    @Volatile
    var status = HostStatus()
        private set

    /** [listener] gets the current status now and every change later, on any thread. */
    fun observe(listener: (HostStatus) -> Unit): AutoCloseable {
        listeners.add(listener)
        listener(status)
        return AutoCloseable { listeners.remove(listener) }
    }

    fun start(context: Context) {
        context.startForegroundService(Intent(context, HostService::class.java))
    }

    fun stop(context: Context) {
        context.stopService(Intent(context, HostService::class.java))
    }

    /** @return false if nobody is waiting for a PIN or [pin] is not four digits. */
    fun submitPin(pin: String): Boolean = pins.pending?.submit(pin) == true

    fun cancelPairing() = pins.cancelPending()

    fun unpairAll(context: Context) = clients(context).removeAll()

    fun refreshPairedDevices(context: Context) {
        val names = clients(context).list().map { it.name }
        update { it.copy(pairedDevices = names) }
    }

    internal fun directory(context: Context) = File(context.filesDir, "host")

    internal fun clients(context: Context): PairedClients {
        val application = context.applicationContext
        return PairedClients(File(directory(application), "clients")) { refreshPairedDevices(application) }
    }

    @Synchronized
    internal fun update(transform: (HostStatus) -> HostStatus) {
        status = transform(status)
        listeners.forEach { it(status) }
    }
}
