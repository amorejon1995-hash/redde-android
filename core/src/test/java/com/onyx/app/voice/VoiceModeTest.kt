package com.onyx.app.voice

import org.junit.Assert.assertEquals
import org.junit.Test

/** El modo de voz (R7): los ids guardados vuelven a su modo; lo desconocido es Redde. */
class VoiceModeTest {

    @Test
    fun `ids round trip`() {
        assertEquals(VoiceMode.REDDE, VoiceMode.fromId("redde"))
        assertEquals(VoiceMode.LOCAL, VoiceMode.fromId("local"))
    }

    @Test
    fun `an unknown or missing id is Redde`() {
        assertEquals(VoiceMode.REDDE, VoiceMode.fromId(null))
        assertEquals(VoiceMode.REDDE, VoiceMode.fromId("gpt-live"))
    }
}
