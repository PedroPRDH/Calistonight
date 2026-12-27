// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.devhost

import java.net.DatagramPacket
import java.net.DatagramSocket

/**
 * Android's [DatagramSocket] holds its own lock while it receives, and changing an option needs
 * the same lock. Newer desktop Java does not, so without this the tests miss such a deadlock.
 */
class AndroidLikeSocket(port: Int) : DatagramSocket(port) {
    @Synchronized
    override fun receive(p: DatagramPacket) = super.receive(p)

    @Synchronized
    override fun setTrafficClass(tc: Int) = super.setTrafficClass(tc)
}
