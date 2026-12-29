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
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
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
import io.github.pedroprdh.calistonight.stream.Heat
import io.github.pedroprdh.calistonight.stream.HeatGovernor
import io.github.pedroprdh.calistonight.stream.StreamServer
import io.github.pedroprdh.calistonight.stream.StreamStats
import io.github.pedroprdh.calistonight.stream.VideoCodec
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Keeps the host reachable while the app is in the background. */
class HostService : Service() {
    // Only touched on the lifecycle thread.
    private var server: NvHttpServer? = null
    private var stream: StreamServer? = null
    private var advertiser: MdnsAdvertiser? = null
    private var screenLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var watchingSystem = false
    private var figuresShown = false

    private var governor = HeatGovernor() // lifecycle thread
    @Volatile private var heat = Heat.NORMAL
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val dimmer by lazy { ScreenDimmer(applicationContext, Diagnostics::log) } // main thread
    private val recheckHeat = Runnable { lifecycle.execute(::followHeat) }

    private val thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
        Diagnostics.log("thermal status: $status")
        followHeat()
    }

    // The addresses on screen must follow the network the tablet is on.
    private val networkListener = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = refreshAddresses()
        override fun onLost(network: Network) = refreshAddresses()
    }

    // Only touched on the main thread: decides the foreground service types.
    private var capturing = false

    private val screen by lazy {
        ScreenVideoSource(
            applicationContext,
            unavailableMessage = getString(R.string.capture_missing),
            limits = {
                val settings = VideoSettings.load(applicationContext)
                val applied = if (settings.coolDown) heat else Heat.NORMAL
                VideoLimits(
                    settings.maxHeight,
                    // The lower of the two ceilings, where zero is none.
                    listOf(settings.maxFps, applied.maxFps).filter { it > 0 }.minOrNull() ?: 0,
                    settings.maxMbps * 1000,
                    settings.picture,
                    settings.hevc,
                    settings.adaptiveBitrate,
                    applied.bitratePercent,
                    settings.media,
                )
            },
            resizer = object : ScreenResizer {
                override fun match(width: Int, height: Int) = ScreenShape.match(applicationContext, width, height)
                override fun restore() = ScreenShape.restore(applicationContext)
            },
            onFailure = { lifecycle.execute { stream?.cancel() } },
            log = Diagnostics::log,
        )
    }

    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Diagnostics.install(this)
        ShizukuLink.init(this)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_SERVER, getString(R.string.channel_server), NotificationManager.IMPORTANCE_LOW),
        )
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_PAIRING, getString(R.string.channel_pairing), NotificationManager.IMPORTANCE_HIGH),
        )
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_CAPTURE, getString(R.string.channel_capture), NotificationManager.IMPORTANCE_HIGH),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // The buttons of the notification.
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_DISCONNECT -> {
                lifecycle.execute { stream?.cancel() }
                return START_STICKY
            }
        }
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
        val restarted = intent == null
        lifecycle.execute {
            startHost()
            if (consent != null) startCapture(resultCode, consent)
            if (restarted) {
                Diagnostics.log("restarted by the system, without screen capture")
                showCaptureNotification()
            }
        }
        return START_STICKY
    }

    private fun enterForeground() {
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (capturing) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        startForeground(NOTIFICATION_SERVER, serverNotification(), types)
    }

    /** The notification that stays while the host is on, with what can be done from it. */
    private fun serverNotification(): Notification {
        val status = HostRuntime.status
        val client = status.streamingTo
        val figures = status.stream?.takeIf { VideoSettings.load(this).showInfo }?.let {
            getString(R.string.notification_figures, it.fps, "%.1f".format(it.kbps / 1000.0))
        }
        val usual = when {
            client == null -> getString(R.string.server_text)
            figures == null -> getString(R.string.notification_streaming, client)
            else -> getString(R.string.notification_streaming, client) + " · " + figures
        }
        val text = if (status.overheated) getString(R.string.heat_title) + " · " + usual else usual
        val builder = builder(CHANNEL_SERVER, getString(R.string.server_title), text)
            .setOnlyAlertOnce(true)
        if (client != null) builder.addAction(action(R.string.action_disconnect, ACTION_DISCONNECT))
        return builder.addAction(action(R.string.action_stop, ACTION_STOP)).build()
    }

    private fun action(title: Int, action: String): Notification.Action {
        val intent = PendingIntent.getService(
            this,
            0,
            Intent(this, HostService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Action.Builder(null, getString(title), intent).build()
    }

    /** Only while the host runs: after stopping, this would bring the notification back. */
    private fun updateServerNotification() {
        if (server != null) notifications.notify(NOTIFICATION_SERVER, serverNotification())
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
                ScreenAudioSource(applicationContext, screen::currentProjection, Diagnostics::log),
                input = RemoteControl(applicationContext, screen::cropShift) { VideoSettings.load(applicationContext).picture },
                log = Diagnostics::log,
                onSessionChanged = { client ->
                    lifecycle.execute { setStreamingTo(client?.hostAddress) }
                },
                encryptVideo = { VideoSettings.load(applicationContext).encrypt },
                onStats = { stats -> lifecycle.execute { showStats(stats) } },
            )
            streaming.start()
            stream = streaming
            val started = NvHttpServer(
                IdentityStore.loadOrCreate(HostRuntime.directory(this)),
                HostRuntime.clients(this),
                HostRuntime.pins,
                HostConfig(hostName = name),
                streaming,
            ) { message ->
                // Moonlight asks for the server info every few seconds.
                if ("/serverinfo" in message) Log.i(TAG, message) else Diagnostics.log(message)
            }
            started.start()
            server = started
            HostRuntime.update { it.copy(state = HostState.RUNNING, hostName = name, addresses = localAddresses()) }
            HostRuntime.refreshPairedDevices(this)
            watchSystem()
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

    private fun watchSystem() {
        governor = HeatGovernor()
        heat = Heat.NORMAL
        getSystemService(PowerManager::class.java).addThermalStatusListener(lifecycle, thermalListener)
        followHeat()
        val local = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()
        getSystemService(ConnectivityManager::class.java).registerNetworkCallback(local, networkListener)
        watchingSystem = true
    }

    private fun unwatchSystem() {
        if (!watchingSystem) return
        watchingSystem = false
        getSystemService(PowerManager::class.java).removeThermalStatusListener(thermalListener)
        mainHandler.removeCallbacks(recheckHeat)
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkListener)
    }

    /** On the lifecycle thread. Lowers the stream while the device is hot, and says so. */
    private fun followHeat() {
        if (server == null) return
        val now = System.nanoTime()
        val changed = governor.update(getSystemService(PowerManager::class.java).currentThermalStatus, now)
        mainHandler.removeCallbacks(recheckHeat)
        governor.waitNanos(now)?.let { mainHandler.postDelayed(recheckHeat, TimeUnit.NANOSECONDS.toMillis(it) + 1) }
        if (!changed) return
        val before = heat
        heat = governor.heat
        Diagnostics.log("heat: $heat")
        stream?.refreshVideoLimits()
        HostRuntime.update { it.copy(overheated = heat != Heat.NORMAL) }
        updateServerNotification()
        // On the screen, so that it also reaches whoever is watching the stream.
        if (before == Heat.NORMAL && HostRuntime.status.streamingTo != null) warnAboutHeat()
    }

    private fun warnAboutHeat() {
        val warning = if (VideoSettings.load(this).coolDown) R.string.heat_lowering else R.string.heat_warning
        mainHandler.post { Toast.makeText(applicationContext, warning, Toast.LENGTH_LONG).show() }
    }

    private fun refreshAddresses() {
        lifecycle.execute {
            if (server == null) return@execute
            val addresses = localAddresses()
            if (addresses == HostRuntime.status.addresses) return@execute
            Diagnostics.log("addresses: ${addresses.joinToString()}")
            HostRuntime.update { it.copy(addresses = addresses) }
        }
    }

    private fun failToStart(e: Throwable) {
        Log.e(TAG, "cannot start the host", e)
        Diagnostics.log("cannot start the host: $e")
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
            Diagnostics.log("cannot capture the screen: $e")
            captureLost()
            return
        }
        keepScreenOn()
        notifications.cancel(NOTIFICATION_CAPTURE)
        Diagnostics.log("screen capture allowed")
        HostRuntime.update { it.copy(captureAllowed = true) }
    }

    /** The system ends the capture when the screen locks or the user stops it. */
    private fun captureLost() {
        Diagnostics.log("screen capture lost")
        stream?.cancel()
        screenLock?.release()
        screenLock = null
        HostRuntime.update { it.copy(captureAllowed = false) }
        showCaptureNotification()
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
        val dim = client != null && VideoSettings.load(this).dim
        mainHandler.post { if (dim) dimmer.start() else dimmer.stop() }
        HostRuntime.update { it.copy(streamingTo = client, stream = null) }
        updateServerNotification()
        if (client != null && heat != Heat.NORMAL) warnAboutHeat()
    }

    private fun showStats(stats: StreamStats) {
        if (HostRuntime.status.streamingTo == null) return
        val info = StreamInfo(
            stats.width,
            stats.height,
            stats.codec == VideoCodec.HEVC,
            stats.fps,
            stats.kbps,
            stats.encrypted,
            stats.bitratePercent,
            stats.repairedFrames,
            stats.lostFrames,
        )
        HostRuntime.update { it.copy(stream = info) }
        // The figures change every second; the notification only shows them if asked to.
        // Once more after the figures are turned off, to take them out.
        val show = VideoSettings.load(this).showInfo
        if (show || figuresShown) updateServerNotification()
        figuresShown = show
    }

    /** Only the app can ask for the capture again, so bring the user to it. */
    private fun showCaptureNotification() {
        if (server == null) return
        notifications.notify(
            NOTIFICATION_CAPTURE,
            notification(CHANNEL_CAPTURE, getString(R.string.capture_lost_title), getString(R.string.capture_lost_text)),
        )
    }

    private fun stopHost() {
        unwatchSystem()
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
        mainHandler.post { dimmer.stop() }
        HostRuntime.pins.onChange = {}
        // An update on its way while the service stopped would leave this one behind. Android
        // ignores the call if a newer instance already holds it in the foreground.
        notifications.cancel(NOTIFICATION_SERVER)
        notifications.cancel(NOTIFICATION_PIN)
        notifications.cancel(NOTIFICATION_CAPTURE)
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

    private fun notification(channel: String, title: String, text: String): Notification =
        builder(channel, title, text).build()

    private fun builder(channel: String, title: String, text: String): Notification.Builder {
        val builder = Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_stat_host)
            .setContentTitle(title)
            .setContentText(text)
        packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
            builder.setContentIntent(PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE))
            builder.setAutoCancel(channel == CHANNEL_CAPTURE)
        }
        return builder
    }

    private fun localAddresses(): List<String> = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .filter { it is Inet4Address && !it.isLinkLocalAddress }
        .mapNotNull { it.hostAddress }

    internal companion object {
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_CONSENT = "consent"
        const val ACTION_STOP = "io.github.pedroprdh.calistonight.STOP"
        const val ACTION_DISCONNECT = "io.github.pedroprdh.calistonight.DISCONNECT"
        private const val TAG = "Calistonight"
        private const val CHANNEL_SERVER = "server"
        private const val CHANNEL_PAIRING = "pairing"
        private const val CHANNEL_CAPTURE = "capture"
        private const val NOTIFICATION_SERVER = 1
        private const val NOTIFICATION_PIN = 2
        private const val NOTIFICATION_CAPTURE = 3

        // Shared by all instances, so a quick stop/start cannot overlap and fight for the ports.
        private val lifecycle = Executors.newSingleThreadExecutor { Thread(it, "host-lifecycle") }
    }
}
