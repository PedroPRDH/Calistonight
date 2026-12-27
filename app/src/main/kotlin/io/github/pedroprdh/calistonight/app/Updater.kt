// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.concurrent.thread

data class Release(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    /** What changed, as written for the release. May be empty. */
    val notes: String = "",
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val percent: Int) : UpdateState

    /** Android is asking the user to confirm the installation. */
    data class Confirming(val release: Release) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Updates the app from the releases of the project on GitHub. Android only installs an
 * update signed with the same key as the installed app, and asks the user first.
 */
object Updater {
    private const val TAG = "Calistonight"
    private const val LATEST = "https://api.github.com/repos/PedroPRDH/Calistonight/releases/latest"
    private const val APK_NAME = "calistonight.apk"

    // How old an answer may be before opening the app asks again.
    private const val STALE_AFTER_MILLIS = 60 * 60 * 1000L

    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private var sessionId = -1
    private var installing: Release? = null
    private var checkedAt = 0L // guarded by this

    @Volatile
    var state: UpdateState = UpdateState.Idle
        private set(value) {
            field = value
            listeners.forEach { it() }
        }

    fun observe(listener: () -> Unit): AutoCloseable {
        listeners.add(listener)
        listener()
        return AutoCloseable { listeners.remove(listener) }
    }

    fun installedVersion(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    @Synchronized
    fun check(context: Context) {
        if (state is UpdateState.Checking || state is UpdateState.Downloading) return
        state = UpdateState.Checking
        checkedAt = SystemClock.elapsedRealtime()
        val application = context.applicationContext
        thread(name = "update-check") {
            state = try {
                look(application)
            } catch (e: Exception) {
                failure(e)
            }
        }
    }

    /**
     * For each time the app is opened: the server can keep the process alive for days, so an
     * old answer is asked for again, quietly. What is on screen stays unless there is a new one.
     */
    @Synchronized
    fun refresh(context: Context) {
        val shown = state
        if (shown == UpdateState.Idle) return check(context)
        if (shown !is UpdateState.UpToDate && shown !is UpdateState.Available && shown !is UpdateState.Failed) return
        val now = SystemClock.elapsedRealtime()
        if (now - checkedAt < STALE_AFTER_MILLIS) return
        checkedAt = now
        val application = context.applicationContext
        thread(name = "update-refresh") {
            val found = try {
                look(application)
            } catch (e: Exception) {
                Log.w(TAG, "cannot look for updates", e)
                return@thread
            }
            // Unless something else happened meanwhile.
            synchronized(this) { if (state === shown) state = found }
        }
    }

    private fun look(context: Context): UpdateState {
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        val latest = latestRelease()
        return if (latest != null && latest.versionCode > installed) {
            UpdateState.Available(latest)
        } else {
            UpdateState.UpToDate
        }
    }

    @Synchronized
    fun install(context: Context, release: Release) {
        if (state is UpdateState.Downloading) return
        state = UpdateState.Downloading(0)
        val application = context.applicationContext
        thread(name = "update-download") {
            try {
                downloadAndCommit(application, release)
            } catch (e: Exception) {
                state = failure(e)
            }
        }
    }

    /** What the system says about the installation started by [install]. */
    internal fun onInstallStatus(context: Context, intent: Intent) {
        if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != sessionId) return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") // The typed getter is broken on Android 13.
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> state = UpdateState.UpToDate
            PackageInstaller.STATUS_FAILURE_ABORTED ->
                state = installing?.let { UpdateState.Available(it) } ?: UpdateState.Idle
            else -> {
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                state = UpdateState.Failed(message ?: "status $status")
            }
        }
    }

    private fun failure(e: Exception): UpdateState {
        Log.w(TAG, "update failed", e)
        return UpdateState.Failed(e.message ?: e.javaClass.simpleName)
    }

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "Calistonight")
    }

    /** Null while the project has not published any release. */
    private fun latestRelease(): Release? {
        val connection = open(LATEST)
        try {
            if (connection.responseCode == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("GitHub answered ${connection.responseCode}")
            }
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            // Releases are tagged v<versionCode> by the build workflow.
            val code = json.getString("tag_name").removePrefix("v").toLongOrNull() ?: return null
            val assets = json.getJSONArray("assets")
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                if (asset.getString("name") == APK_NAME) {
                    // optString would turn a JSON null into the word "null".
                    val body = if (json.isNull("body")) "" else json.optString("body")
                    return Release(
                        code,
                        json.optString("name"),
                        asset.getString("browser_download_url"),
                        releaseNotes(body),
                    )
                }
            }
            return null
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadAndCommit(context: Context, release: Release) {
        val installer = context.packageManager.packageInstaller
        // Leftovers of earlier attempts.
        sessionId = -1
        installer.mySessions.forEach { installer.abandonSession(it.sessionId) }

        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                val connection = open(release.apkUrl)
                try {
                    if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                        throw IOException("the download answered ${connection.responseCode}")
                    }
                    val total = connection.contentLengthLong
                    session.openWrite(APK_NAME, 0, total).use { out ->
                        connection.inputStream.use { input ->
                            val buffer = ByteArray(64 * 1024)
                            var done = 0L
                            var shown = 0
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                done += read
                                val percent = if (total > 0) (done * 100 / total).toInt() else 0
                                if (percent != shown) {
                                    shown = percent
                                    state = UpdateState.Downloading(percent)
                                }
                            }
                            if (total > 0 && done != total) throw IOException("the download was cut short")
                        }
                        session.fsync(out)
                    }
                } finally {
                    connection.disconnect()
                }
                sessionId = id
                installing = release
                state = UpdateState.Confirming(release)
                val status = PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, InstallReceiver::class.java),
                    // Mutable: the system adds the result to the intent.
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(status.intentSender)
            }
        } catch (e: Exception) {
            installer.abandonSession(id)
            throw e
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Updater.onInstallStatus(context, intent)
}
