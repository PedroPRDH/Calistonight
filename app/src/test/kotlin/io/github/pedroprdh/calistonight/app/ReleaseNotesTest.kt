// SPDX-License-Identifier: GPL-3.0-only
package io.github.pedroprdh.calistonight.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseNotesTest {
    @Test
    fun keepsTheWordsAndDropsWhatGitHubAdds() {
        val body = "## Novedades\r\n\r\n\r\n- Una **mejora** en `algo`,\r\n  explicada en dos líneas.\r\n" +
            "* Otra.\r\n\r\n\r\n**Full Changelog**: https://github.com/x/y/compare/v1...v2\r\n"
        assertEquals("Novedades\n\n• Una mejora en algo, explicada en dos líneas.\n• Otra.", releaseNotes(body))
    }

    @Test
    fun isEmptyWhenNothingWasWritten() {
        assertEquals("", releaseNotes("**Full Changelog**: https://github.com/x/y/compare/v1...v2"))
        assertEquals("", releaseNotes("## What's Changed\n* a pull request"))
        assertEquals("", releaseNotes(""))
    }
}
