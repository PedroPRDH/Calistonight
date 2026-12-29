// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.service

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import io.github.pedroprdh.calistonight.media.hardwareVideoEncoders
import io.github.pedroprdh.calistonight.remote.ShizukuLink
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What happened lately, so the user can send it when something fails: recent events, the last
 * crash and why the system ended the app. Holds device names and local addresses, no secrets.
 * Nothing leaves the device unless the user shares it.
 */
object Diagnostics {
    private const val TAG = "Calistonight"
    private const val MAX_LINES = 300
    private const val MAX_CRASH = 8000

    private val lines = ArrayDeque<String>()
    private var installed = false

    internal fun log(message: String) {
        Log.i(TAG, message)
        add("${time(System.currentTimeMillis())} $message")
    }

    /** Keeps the trace of a crash for the next report. */
    @Synchronized
    fun install(context: Context) {
        if (installed) return
        installed = true
        val file = crashFile(context)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                file.writeText(
                    "${time(System.currentTimeMillis())} in ${thread.name}\n" +
                        Log.getStackTraceString(error).take(MAX_CRASH) +
                        "before it:\n" + recent().takeLast(40).joinToString("\n"),
                )
            } catch (e: Exception) {
                Log.w(TAG, "cannot save the crash", e)
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun report(context: Context): String = buildString {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        appendLine("Calistonight ${info.versionName} (${info.longVersionCode})")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.DISPLAY})")
        val power = context.getSystemService(PowerManager::class.java)
        appendLine(
            "battery unrestricted: ${power.isIgnoringBatteryOptimizations(context.packageName)}, " +
                "thermal status: ${power.currentThermalStatus}",
        )
        appendLine("hardware video encoders: ${hardwareVideoEncoders()}")
        appendLine("Shizuku: ${ShizukuLink.state}")
        appendLine("draw over other apps: ${Settings.canDrawOverlays(context)}")
        appendLine(VideoSettings.load(context).toString())
        val status = HostRuntime.status
        appendLine("host: ${status.state}, capture: ${status.captureAllowed}, streaming to: ${status.streamingTo}")
        status.error?.let { appendLine("error: $it") }

        appendExits(context)

        val crash = crashFile(context)
        if (crash.exists()) {
            appendLine()
            appendLine("== last crash")
            appendLine(crash.readText())
        }
        appendLine()
        appendLine("== events")
        recent().forEach { appendLine(it) }
    }

    private fun StringBuilder.appendExits(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val exits = context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(context.packageName, 0, 5)
        if (exits.isEmpty()) return
        appendLine()
        appendLine("== last times the app ended")
        for (exit: ApplicationExitInfo in exits) {
            appendLine("${time(exit.timestamp)} reason ${exit.reason} status ${exit.status} ${exit.description.orEmpty()}")
        }
    }

    @Synchronized
    private fun add(line: String) {
        lines.addLast(line)
        while (lines.size > MAX_LINES) lines.removeFirst()
    }

    @Synchronized
    private fun recent(): List<String> = lines.toList()

    private fun time(millis: Long) = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date(millis))

    private fun crashFile(context: Context) = File(context.filesDir, "crash.txt")
}
