// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import io.github.pedroprdh.calistonight.crypto.IdentityStore
import io.github.pedroprdh.calistonight.discovery.MdnsAdvertiser
import io.github.pedroprdh.calistonight.nvhttp.HostConfig
import io.github.pedroprdh.calistonight.nvhttp.NvHttpServer
import io.github.pedroprdh.calistonight.pairing.PinRequest
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.Executors

/** Keeps the host reachable while the app is in the background. */
class HostService : Service() {
    // Only touched on the lifecycle thread.
    private var server: NvHttpServer? = null
    private var advertiser: MdnsAdvertiser? = null

    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_SERVER, getString(R.string.channel_server), NotificationManager.IMPORTANCE_LOW),
        )
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_PAIRING, getString(R.string.channel_pairing), NotificationManager.IMPORTANCE_HIGH),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(
                NOTIFICATION_SERVER,
                notification(CHANNEL_SERVER, getString(R.string.server_title), getString(R.string.server_text)),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } catch (e: RuntimeException) {
            // The system can refuse when it restarts the service in the background.
            Log.e(TAG, "cannot run in the foreground", e)
            HostRuntime.update { it.copy(state = HostState.FAILED, error = e.message) }
            stopSelf()
            return START_NOT_STICKY
        }
        lifecycle.execute { startHost() }
        return START_STICKY
    }

    override fun onDestroy() {
        lifecycle.execute { stopHost() }
        super.onDestroy()
    }

    private fun startHost() {
        if (server != null) return
        HostRuntime.update { HostStatus(state = HostState.STARTING, pairedDevices = it.pairedDevices) }
        try {
            val name = Settings.Global.getString(contentResolver, Settings.Global.DEVICE_NAME)
                ?.takeIf { it.isNotBlank() } ?: Build.MODEL
            HostRuntime.pins.onChange = ::showPinRequest
            val started = NvHttpServer(
                IdentityStore.loadOrCreate(HostRuntime.directory(this)),
                HostRuntime.clients(this),
                HostRuntime.pins,
                HostConfig(hostName = name),
            ) { Log.i(TAG, it) }
            started.start()
            server = started
            HostRuntime.update { it.copy(state = HostState.RUNNING, hostName = name, addresses = localAddresses()) }
            HostRuntime.refreshPairedDevices(this)
            advertiser = MdnsAdvertiser(this).also { mdns ->
                mdns.start(name, started.httpPort) { registered, errorCode ->
                    if (registered == null) Log.w(TAG, "mDNS registration failed: $errorCode")
                    val result = if (registered != null) Discovery.ANNOUNCED else Discovery.FAILED
                    HostRuntime.update { if (it.state == HostState.RUNNING) it.copy(discovery = result) else it }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "cannot start the host", e)
            HostRuntime.update { it.copy(state = HostState.FAILED, error = e.message ?: e.javaClass.simpleName) }
            stopSelf()
        }
    }

    private fun stopHost() {
        advertiser?.stop()
        advertiser = null
        server?.close()
        server = null
        HostRuntime.pins.onChange = {}
        notifications.cancel(NOTIFICATION_PIN)
        HostRuntime.update {
            // A failed start keeps its error on screen.
            if (it.state == HostState.FAILED) it else HostStatus(pairedDevices = it.pairedDevices)
        }
    }

    private fun showPinRequest(request: PinRequest?) {
        val prompt = request?.let { PinPrompt(it.deviceName, it.address) }
        HostRuntime.update { it.copy(pinPrompt = prompt) }
        if (prompt == null) {
            notifications.cancel(NOTIFICATION_PIN)
        } else {
            notifications.notify(
                NOTIFICATION_PIN,
                notification(
                    CHANNEL_PAIRING,
                    getString(R.string.pin_title),
                    getString(R.string.pin_text, prompt.deviceName),
                ),
            )
        }
    }

    private fun notification(channel: String, title: String, text: String): Notification {
        val builder = Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_stat_host)
            .setContentTitle(title)
            .setContentText(text)
        packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
            builder.setContentIntent(PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE))
        }
        return builder.build()
    }

    private fun localAddresses(): List<String> = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .filter { it is Inet4Address && !it.isLinkLocalAddress }
        .mapNotNull { it.hostAddress }

    private companion object {
        const val TAG = "Calistonight"
        const val CHANNEL_SERVER = "server"
        const val CHANNEL_PAIRING = "pairing"
        const val NOTIFICATION_SERVER = 1
        const val NOTIFICATION_PIN = 2

        // Shared by all instances, so a quick stop/start cannot overlap and fight for the ports.
        val lifecycle = Executors.newSingleThreadExecutor { Thread(it, "host-lifecycle") }
    }
}
