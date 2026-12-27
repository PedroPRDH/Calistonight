// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.app

// Where GitHub starts adding its own list of changes after the words written for a release.
private val GENERATED = listOf("## What's Changed", "## New Contributors", "**Full Changelog**", "<!--")

/** The words written for a release, as plain text: Markdown marks and GitHub's additions removed. */
internal fun releaseNotes(body: String): String {
    val lines = mutableListOf<String>()
    for (line in body.lineSequence()) {
        if (GENERATED.any(line::startsWith)) break
        val text = line.trim().replace("**", "").replace("`", "")
        val above = lines.lastOrNull().orEmpty()
        when {
            text.isEmpty() -> if (above.isNotEmpty()) lines.add("")
            text.startsWith("- ") || text.startsWith("* ") -> lines.add("• " + text.drop(2))
            text.startsWith("#") -> lines.add(text.trimStart('#').trim())
            // An indented line carries on the one above.
            line.startsWith(" ") && above.isNotEmpty() -> lines[lines.lastIndex] = "$above $text"
            else -> lines.add(text)
        }
    }
    return lines.joinToString("\n").trim()
}
