// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.devhost

import io.github.pedroprdh.calistonight.crypto.IdentityStore
import io.github.pedroprdh.calistonight.crypto.PairedClients
import io.github.pedroprdh.calistonight.input.InputSink
import io.github.pedroprdh.calistonight.input.RemoteEvent
import io.github.pedroprdh.calistonight.nvhttp.HostConfig
import io.github.pedroprdh.calistonight.nvhttp.LaunchHandler
import io.github.pedroprdh.calistonight.nvhttp.NvHttpServer
import io.github.pedroprdh.calistonight.pairing.PinBroker
import io.github.pedroprdh.calistonight.stream.StreamServer
import java.io.File
import kotlin.concurrent.thread

/**
 * Runs the host on a PC, to test the protocol without an Android device. The video is synthetic:
 * a real Moonlight pairs and connects, plays a tone, but cannot show a picture.
 *
 * Options: --data DIR  --name NAME  --pin 1234 (answer automatically)  --http-port N  --https-port N
 * --record FILE (frames sent)  --input FILE (input received)  --drop-every N (lose every Nth media packet)
 * --video plain (do not ask for encrypted video)
 * Streaming needs the native libraries in java.library.path (tools/interop/run.sh builds them).
 */
fun main(args: Array<String>) {
    val options = args.toList().chunked(2).associate { it[0] to it.getOrElse(1) { "" } }
    val directory = File(options["--data"] ?: "devhost-data")
    val fixedPin = options["--pin"]
    val config = HostConfig(
        hostName = options["--name"] ?: "calistonight-dev",
        httpPort = options["--http-port"]?.toInt() ?: HostConfig.DEFAULT_HTTP_PORT,
        httpsPort = options["--https-port"]?.toInt() ?: HostConfig.DEFAULT_HTTPS_PORT,
    )

    val pins = PinBroker()
    pins.onChange = { request ->
        if (request != null) {
            if (fixedPin != null) {
                request.submit(fixedPin)
            } else {
                println("Type the PIN shown by ${request.deviceName} (${request.address}) and press Enter:")
            }
        }
    }
    val dropEvery = options["--drop-every"]?.toInt() ?: 0
    var datagrams = 0
    val stream = StreamServer(
        SyntheticVideo(options["--record"]?.let(::File)),
        SyntheticAudio(),
        input = object : InputSink {
            val record = options["--input"]?.let(::File)
            override fun onEvent(event: RemoteEvent) {
                record?.appendText("$event\n") ?: println(event)
            }
        },
        log = ::println,
        datagramFilter = { dropEvery <= 0 || ++datagrams % dropEvery != 0 },
        newDatagramSocket = ::AndroidLikeSocket,
        encryptVideo = { options["--video"] != "plain" },
    )
    val launcher = try {
        stream.start()
        stream
    } catch (e: UnsatisfiedLinkError) {
        println("Streaming disabled, native library not found: ${e.message}")
        LaunchHandler.Unavailable
    }
    val server = NvHttpServer(
        IdentityStore.loadOrCreate(directory),
        PairedClients(File(directory, "clients")),
        pins,
        config,
        launcher,
        ::println,
    )
    server.start()
    println("READY http=${server.httpPort} https=${server.httpsPort}")

    if (fixedPin == null) {
        thread(isDaemon = true) {
            generateSequence(::readLine).forEach { line ->
                if (pins.pending?.submit(line.trim()) != true) println("No pairing waiting, or not a 4-digit PIN")
            }
        }
    }
    Thread.currentThread().join()
}
