// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.devhost

import io.github.pedroprdh.calistonight.stream.AudioSource
import io.github.pedroprdh.calistonight.stream.PcmSink
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

/** A tone of 440 Hz on the left and 880 Hz on the right, paced like a sound card. */
class SyntheticAudio : AudioSource {
    @Volatile private var running = false
    private var producer: Thread? = null

    override fun start(samplesPerChannel: Int, sink: PcmSink): Boolean {
        stop()
        running = true
        producer = thread(name = "synthetic-audio") {
            val frame = ShortArray(samplesPerChannel * 2)
            var sample = 0L
            var due = System.nanoTime()
            while (running) {
                for (i in 0 until samplesPerChannel) {
                    val seconds = sample++ / 48_000.0
                    frame[i * 2] = (8000 * sin(2 * PI * 440 * seconds)).toInt().toShort()
                    frame[i * 2 + 1] = (8000 * sin(2 * PI * 880 * seconds)).toInt().toShort()
                }
                sink.onPcm(frame)
                due += samplesPerChannel * 1_000_000_000L / 48_000
                LockSupport.parkNanos(due - System.nanoTime())
            }
        }
        return true
    }

    override fun stop() {
        running = false
        producer?.join(1000)
        producer = null
    }
}
