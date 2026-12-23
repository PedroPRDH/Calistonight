// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.pairing

/** The small XML dialect of GameStream responses. Errors travel in the root's `status_code`. */
object Xml {
    private const val HEADER = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"

    fun ok(body: String = ""): String = "$HEADER<root status_code=\"200\">$body</root>"

    fun error(code: Int, message: String, body: String = ""): String =
        "$HEADER<root status_code=\"$code\" status_message=\"${escape(message)}\">$body</root>"

    fun element(name: String, value: Any): String = "<$name>${escape(value.toString())}</$name>"

    private fun escape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
