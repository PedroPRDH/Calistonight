// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.remote

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import rikka.shizuku.Shizuku
import java.util.concurrent.CopyOnWriteArraySet

enum class RemoteState {
    NOT_INSTALLED,
    NOT_RUNNING,
    NO_PERMISSION,
    CONNECTING,
    READY,

    /** Connected, but the system refuses injected input. */
    BLOCKED,
    FAILED,
}

/** The app's connection to [InputService] through Shizuku. Call from the main thread. */
object ShizukuLink {
    const val PACKAGE = "moe.shizuku.privileged.api"
    private const val TAG = "Calistonight"
    private const val PERMISSION_REQUEST = 1

    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private var application: Context? = null
    private var binding = false

    @Volatile
    internal var service: IInputService? = null
        private set

    @Volatile
    var state = RemoteState.NOT_RUNNING
        private set(value) {
            field = value
            listeners.forEach { it() }
        }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder?) {
            binding = false
            if (binder == null || !binder.pingBinder()) {
                state = RemoteState.FAILED
                return
            }
            service = IInputService.Stub.asInterface(binder)
            application?.let(ScreenShape::restoreLeftover)
            refresh()
        }

        override fun onServiceDisconnected(name: ComponentName) = lost()
    }

    fun init(context: Context) {
        if (application != null) return
        application = context.applicationContext
        Shizuku.addBinderReceivedListenerSticky { refresh() }
        Shizuku.addBinderDeadListener { lost() }
        Shizuku.addRequestPermissionResultListener { _, _ -> refresh() }
        refresh()
    }

    fun observe(listener: () -> Unit): AutoCloseable {
        listeners.add(listener)
        listener()
        return AutoCloseable { listeners.remove(listener) }
    }

    fun requestPermission() {
        if (Shizuku.pingBinder()) Shizuku.requestPermission(PERMISSION_REQUEST)
    }

    /** Looks again at how things stand, and connects if nothing is missing. */
    fun refresh() {
        val context = application ?: return
        try {
            when {
                !Shizuku.pingBinder() -> {
                    service = null
                    state = if (installed(context)) RemoteState.NOT_RUNNING else RemoteState.NOT_INSTALLED
                }
                Shizuku.isPreV11() -> state = RemoteState.FAILED
                Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED ->
                    state = RemoteState.NO_PERMISSION
                service != null -> state =
                    if (service?.canInject() == true) RemoteState.READY else RemoteState.BLOCKED
                !binding -> bind(context)
            }
        } catch (e: RemoteException) {
            Log.w(TAG, "the input service is gone", e)
            lost()
        } catch (e: RuntimeException) {
            Log.w(TAG, "cannot use Shizuku", e)
            binding = false
            state = RemoteState.FAILED
        }
    }

    private fun bind(context: Context) {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()
        val arguments = Shizuku.UserServiceArgs(ComponentName(context.packageName, InputService::class.java.name))
            .daemon(false)
            .processNameSuffix("input")
            .version(version)
        binding = true
        state = RemoteState.CONNECTING
        Shizuku.bindUserService(arguments, connection)
    }

    private fun lost() {
        service = null
        binding = false
        state = if (application?.let { installed(it) } == true) RemoteState.NOT_RUNNING else RemoteState.NOT_INSTALLED
    }

    private fun installed(context: Context) = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }
}
