// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.stream

/**
 * Reed-Solomon parity over GF(2^8), bit-compatible with the decoder of the Moonlight client
 * (nanors: polynomial 0x11D and a Cauchy matrix).
 */
internal object ReedSolomon {
    private val inverse = IntArray(256)
    private val multiply = ByteArray(256 * 256)

    init {
        val exp = IntArray(510)
        val log = IntArray(256)
        var value = 1
        for (power in 0 until 255) {
            exp[power] = value
            exp[power + 255] = value
            log[value] = power
            value = value shl 1
            if (value >= 256) value = value xor 0x11D
        }
        for (a in 1 until 256) {
            inverse[a] = exp[255 - log[a]]
            for (b in 1 until 256) multiply[a * 256 + b] = exp[log[a] + log[b]].toByte()
        }
    }

    /**
     * [shards] holds [data] + [parity] consecutive shards of [shardSize] bytes. The parity
     * shards are overwritten. [matrix] replaces the Cauchy coefficients, row by row.
     */
    fun encode(shards: ByteArray, data: Int, parity: Int, shardSize: Int, matrix: IntArray? = null) {
        require(data > 0 && parity > 0 && data + parity <= 255) { "Invalid shard count" }
        for (row in 0 until parity) {
            val output = (data + row) * shardSize
            shards.fill(0, output, output + shardSize)
            for (column in 0 until data) {
                val coefficient = matrix?.get(row * data + column) ?: inverse[(parity + column) xor row]
                val table = coefficient * 256
                val input = column * shardSize
                for (i in 0 until shardSize) {
                    val product = multiply[table + (shards[input + i].toInt() and 0xFF)]
                    shards[output + i] = (shards[output + i].toInt() xor product.toInt()).toByte()
                }
            }
        }
    }
}
