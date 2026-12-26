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

data class PairedDevice(val id: String, val name: String)

/** Figures about the stream in progress, over the last second. */
data class StreamInfo(
    val width: Int,
    val height: Int,
    val hevc: Boolean,
    val fps: Int,
    val kbps: Int,
    val encrypted: Boolean,
    /** Of the bitrate asked for; below 100 while the network is losing video. */
    val bitratePercent: Int,
    val repairedFrames: Int,
    val lostFrames: Int,
)

data class HostStatus(
    val state: HostState = HostState.STOPPED,
    val hostName: String = "",
    val addresses: List<String> = emptyList(),
    val discovery: Discovery = Discovery.PENDING,
    val pinPrompt: PinPrompt? = null,
    val pairedDevices: List<PairedDevice> = emptyList(),
    val error: String? = null,
    val captureAllowed: Boolean = false,
    /** Address of the client being streamed to. */
    val streamingTo: String? = null,
    val stream: StreamInfo? = null,
    /** Hot enough that the stream should be lowered. */
    val overheated: Boolean = false,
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

    /**
     * Starts the host, or gives a running one the screen capture the user has just granted:
     * [resultCode] and [consent] are the result of the system's screen capture dialog.
     */
    fun start(context: Context, resultCode: Int, consent: Intent) {
        context.startForegroundService(
            Intent(context, HostService::class.java)
                .putExtra(HostService.EXTRA_RESULT_CODE, resultCode)
                .putExtra(HostService.EXTRA_CONSENT, consent),
        )
    }

    fun stop(context: Context) {
        context.stopService(Intent(context, HostService::class.java))
    }

    /** @return false if nobody is waiting for a PIN or [pin] is not four digits. */
    fun submitPin(pin: String): Boolean = pins.pending?.submit(pin) == true

    fun cancelPairing() = pins.cancelPending()

    fun unpairAll(context: Context) = clients(context).removeAll()

    fun unpair(context: Context, device: PairedDevice) = clients(context).remove(device.id)

    /** Ends the stream in progress; the host stays on. */
    fun disconnect(context: Context) {
        context.startService(Intent(context, HostService::class.java).setAction(HostService.ACTION_DISCONNECT))
    }

    fun refreshPairedDevices(context: Context) {
        val devices = clients(context).list().map { PairedDevice(it.fingerprint, it.name) }
        update { it.copy(pairedDevices = devices) }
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
