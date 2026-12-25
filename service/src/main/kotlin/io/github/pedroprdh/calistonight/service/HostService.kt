// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import io.github.pedroprdh.calistonight.crypto.IdentityStore
import io.github.pedroprdh.calistonight.discovery.MdnsAdvertiser
import io.github.pedroprdh.calistonight.media.ScreenAudioSource
import io.github.pedroprdh.calistonight.media.ScreenResizer
import io.github.pedroprdh.calistonight.media.ScreenVideoSource
import io.github.pedroprdh.calistonight.media.VideoLimits
import io.github.pedroprdh.calistonight.nvhttp.HostConfig
import io.github.pedroprdh.calistonight.nvhttp.NvHttpServer
import io.github.pedroprdh.calistonight.pairing.PinRequest
import io.github.pedroprdh.calistonight.remote.RemoteControl
import io.github.pedroprdh.calistonight.remote.ScreenShape
import io.github.pedroprdh.calistonight.remote.ShizukuLink
import io.github.pedroprdh.calistonight.stream.StreamServer
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.Executors

/** Keeps the host reachable while the app is in the background. */
class HostService : Service() {
    // Only touched on the lifecycle thread.
    private var server: NvHttpServer? = null
    private var stream: StreamServer? = null
    private var advertiser: MdnsAdvertiser? = null
    private var screenLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    // Only touched on the main thread: decides the foreground service types.
    private var capturing = false

    private val screen by lazy {
        ScreenVideoSource(
            applicationContext,
            unavailableMessage = getString(R.string.capture_missing),
            limits = {
                val settings = VideoSettings.load(applicationContext)
                VideoLimits(settings.maxHeight, settings.maxFps, settings.maxMbps * 1000, settings.picture)
            },
            resizer = object : ScreenResizer {
                override fun match(width: Int, height: Int) = ScreenShape.match(applicationContext, width, height)
                override fun restore() = ScreenShape.restore(applicationContext)
            },
            onFailure = { lifecycle.execute { stream?.cancel() } },
            log = { Log.i(TAG, it) },
        )
    }

    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ShizukuLink.init(this)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_SERVER, getString(R.string.channel_server), NotificationManager.IMPORTANCE_LOW),
        )
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_PAIRING, getString(R.string.channel_pairing), NotificationManager.IMPORTANCE_HIGH),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val consent = intent?.consent()
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        if (consent != null) capturing = true
        try {
            // Android 14+ wants the mediaProjection type in place before the projection is used.
            enterForeground()
        } catch (e: RuntimeException) {
            // The system can refuse when it restarts the service in the background.
            Log.e(TAG, "cannot run in the foreground", e)
            HostRuntime.update { it.copy(state = HostState.FAILED, error = e.message) }
            stopSelf()
            return START_NOT_STICKY
        }
        lifecycle.execute {
            startHost()
            if (consent != null) startCapture(resultCode, consent)
        }
        return START_STICKY
    }

    private fun enterForeground() {
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (capturing) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        startForeground(
            NOTIFICATION_SERVER,
            notification(CHANNEL_SERVER, getString(R.string.server_title), getString(R.string.server_text)),
            types,
        )
    }

    @Suppress("DEPRECATION") // The typed getter is broken on Android 13.
    private fun Intent.consent(): Intent? = getParcelableExtra(EXTRA_CONSENT)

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
            val streaming = StreamServer(
                screen,
                ScreenAudioSource(applicationContext, screen::currentProjection) { Log.i(TAG, it) },
                input = RemoteControl(applicationContext) { VideoSettings.load(applicationContext).picture },
                log = { Log.i(TAG, it) },
                onSessionChanged = { client ->
                    lifecycle.execute { setStreamingTo(client?.hostAddress) }
                },
            )
            streaming.start()
            stream = streaming
            val started = NvHttpServer(
                IdentityStore.loadOrCreate(HostRuntime.directory(this)),
                HostRuntime.clients(this),
                HostRuntime.pins,
                HostConfig(hostName = name),
                streaming,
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
            failToStart(e)
        } catch (e: UnsatisfiedLinkError) {
            failToStart(e)
        }
    }

    private fun failToStart(e: Throwable) {
        Log.e(TAG, "cannot start the host", e)
        HostRuntime.update { it.copy(state = HostState.FAILED, error = e.message ?: e.javaClass.simpleName) }
        stopSelf()
    }

    private fun startCapture(resultCode: Int, consent: Intent) {
        if (server == null) return
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val projection = checkNotNull(manager.getMediaProjection(resultCode, consent))
            screen.attach(projection) { lifecycle.execute(::captureLost) }
        } catch (e: RuntimeException) {
            Log.e(TAG, "cannot capture the screen", e)
            captureLost()
            return
        }
        keepScreenOn()
        HostRuntime.update { it.copy(captureAllowed = true) }
    }

    /** The system ends the capture when the screen locks or the user stops it. */
    private fun captureLost() {
        stream?.cancel()
        screenLock?.release()
        screenLock = null
        HostRuntime.update { it.copy(captureAllowed = false) }
        mainExecutor.execute {
            if (!capturing) return@execute
            capturing = false
            if (HostRuntime.status.state == HostState.RUNNING) {
                try {
                    enterForeground()
                } catch (e: RuntimeException) {
                    Log.w(TAG, "cannot update the foreground service", e)
                }
            }
        }
    }

    // Locking ends the screen capture, so the screen stays on while the host holds it.
    @Suppress("DEPRECATION")
    private fun keepScreenOn() {
        if (screenLock != null) return
        screenLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "$TAG:capture")
            .apply { acquire() }
    }

    private fun setStreamingTo(client: String?) {
        if (stream == null) return
        if (client == null) {
            wifiLock?.release()
            wifiLock = null
        } else if (wifiLock == null) {
            // Without a lock, Wi-Fi power saving adds delay to every packet.
            @Suppress("DEPRECATION")
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = getSystemService(WifiManager::class.java)
                .createWifiLock(mode, "$TAG:stream")
                .apply { acquire() }
        }
        HostRuntime.update { it.copy(streamingTo = client) }
    }

    private fun stopHost() {
        advertiser?.stop()
        advertiser = null
        server?.close()
        server = null
        stream?.close()
        stream = null
        screen.release()
        screenLock?.release()
        screenLock = null
        wifiLock?.release()
        wifiLock = null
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

    internal companion object {
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_CONSENT = "consent"
        private const val TAG = "Calistonight"
        private const val CHANNEL_SERVER = "server"
        private const val CHANNEL_PAIRING = "pairing"
        private const val NOTIFICATION_SERVER = 1
        private const val NOTIFICATION_PIN = 2

        // Shared by all instances, so a quick stop/start cannot overlap and fight for the ports.
        private val lifecycle = Executors.newSingleThreadExecutor { Thread(it, "host-lifecycle") }
    }
}
