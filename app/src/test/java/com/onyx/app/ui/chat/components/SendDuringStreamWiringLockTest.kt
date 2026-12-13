package com.onyx.app.ui.chat.components

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **The #33 wiring lock (1.3.121).** The composer's mid-turn send rule is opt-in per
 * caller: the flag exists since #29 (1.3.120) but only the room asked for it, so in
 * the 1:1 chat the button stayed Stop for the whole reply and a written message
 * could not leave — the owner's capture on the 1.3.120. This lock reads the two call
 * sites and fails on the pre-#33 tree: it references nothing of the fix itself, only
 * the shape of the calls, so it bites on the source as it stood.
 */
class SendDuringStreamWiringLockTest {

    private fun source(path: String): String =
        listOf(File(path), File("../$path")).first { it.isFile }.readText()

    @Test
    fun `the one-to-one chat asks for mid-turn send`() {
        val screen = source("app/src/main/java/com/onyx/app/ui/chat/ChatScreen.kt")
        assertTrue(
            "AVANT (#33) : the 1:1 composer call passed no sendDuringStream — " +
                "its button stayed Stop for the whole reply",
            screen.contains("sendDuringStream = true"),
        )
    }

    @Test
    fun `the room still asks for mid-turn send`() {
        val room = source("app/src/main/java/com/onyx/app/ui/bots/GroupComposer.kt")
        assertTrue(
            "the room composer call must keep sendDuringStream = true (#29)",
            room.contains("sendDuringStream = true"),
        )
    }
}
