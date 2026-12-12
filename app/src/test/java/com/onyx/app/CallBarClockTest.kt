package com.onyx.app

import com.onyx.app.ui.voice.callBarClock
import org.junit.Assert.assertEquals
import org.junit.Test

/** El reloj de la barra de llamada (R7): `m:ss`, `h:mm:ss` pasada la hora, nunca negativo. */
class CallBarClockTest {

    @Test
    fun `under a minute`() {
        assertEquals("0:07", callBarClock(1_000L, 8_000L))
    }

    @Test
    fun `minutes and seconds`() {
        assertEquals("12:05", callBarClock(0L, 725_000L))
    }

    @Test
    fun `past an hour`() {
        assertEquals("1:02:03", callBarClock(0L, 3_723_000L))
    }

    @Test
    fun `a clock behind the start reads zero`() {
        assertEquals("0:00", callBarClock(5_000L, 4_000L))
    }
}
