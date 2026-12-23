// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.devhost

import io.github.pedroprdh.calistonight.crypto.IdentityStore
import io.github.pedroprdh.calistonight.crypto.PairedClients
import io.github.pedroprdh.calistonight.nvhttp.HostConfig
import io.github.pedroprdh.calistonight.nvhttp.NvHttpServer
import io.github.pedroprdh.calistonight.pairing.PinBroker
import java.io.File
import kotlin.concurrent.thread

/**
 * Runs the pairing server on a PC, to test against a real Moonlight without an Android device.
 *
 * Options: --data DIR  --name NAME  --pin 1234 (answer automatically)  --http-port N  --https-port N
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
    val server = NvHttpServer(
        IdentityStore.loadOrCreate(directory),
        PairedClients(File(directory, "clients")),
        pins,
        config,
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
