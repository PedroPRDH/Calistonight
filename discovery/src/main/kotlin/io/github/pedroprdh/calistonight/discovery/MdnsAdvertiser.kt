// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo

/** Announces the host as `_nvstream._tcp`, so Moonlight lists it without typing its address. */
class MdnsAdvertiser(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private var registration: NsdManager.RegistrationListener? = null

    /**
     * [onResult] receives the name actually registered (Android renames on conflicts), or null and
     * an `NsdManager` error code. It runs on a system thread.
     */
    fun start(name: String, port: Int, onResult: (registeredName: String?, errorCode: Int) -> Unit) {
        stop()
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = onResult(serviceInfo.serviceName, 0)

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = onResult(null, errorCode)

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        registration = listener
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun stop() {
        val listener = registration ?: return
        registration = null
        try {
            nsd.unregisterService(listener)
        } catch (ignored: IllegalArgumentException) {
            // The registration had already failed.
        }
    }

    private companion object {
        const val SERVICE_TYPE = "_nvstream._tcp"
    }
}
