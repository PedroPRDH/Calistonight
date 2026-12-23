// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.pairing

import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** A client is waiting for the user to type the PIN that Moonlight shows. */
class PinRequest internal constructor(val deviceName: String, val address: String) {
    private val answer = CompletableFuture<String>()

    /** @return false if [pin] is not four digits or the request was already answered. */
    fun submit(pin: String): Boolean =
        pin.length == 4 && pin.all { it in '0'..'9' } && answer.complete(pin)

    fun cancel() {
        answer.complete("")
    }

    /** @return the PIN, or null if it was cancelled or nobody answered in time. */
    internal fun await(timeoutMillis: Long): String? = try {
        answer.get(timeoutMillis, TimeUnit.MILLISECONDS).ifEmpty { null }
    } catch (e: TimeoutException) {
        null
    }
}

/** Connects the pairing thread with whatever asks the user (app UI or console). One request at a time. */
class PinBroker {
    /** Called with the new request, or null when there is none. May run on any thread. */
    @Volatile
    var onChange: (PinRequest?) -> Unit = {}

    private var current: PinRequest? = null

    val pending: PinRequest?
        @Synchronized get() = current

    /** @return null if another device is already pairing. A retry from the same device replaces it. */
    internal fun open(deviceName: String, address: String): PinRequest? {
        val request = synchronized(this) {
            val previous = current
            if (previous != null && previous.address != address) return null
            previous?.cancel()
            PinRequest(deviceName, address).also { current = it }
        }
        onChange(request)
        return request
    }

    internal fun close(request: PinRequest) {
        val closed = synchronized(this) {
            (current === request).also { if (it) current = null }
        }
        if (closed) onChange(null)
    }

    fun cancelPending() {
        pending?.cancel()
    }
}
