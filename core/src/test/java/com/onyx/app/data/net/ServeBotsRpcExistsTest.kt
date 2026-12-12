package com.onyx.app.data.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **"Already exists" in the person's words** (1.3.119, #23). The server's
 * create refusal carries its CLI text ("Switch to it with `hermes profile
 * use writer`…") — meaningless on a phone, and most often the echo of the
 * person's own first tap on a slow creation. The refusal is translated to
 * what it is; any other refusal passes through untouched.
 */
class ServeBotsRpcExistsTest {

    @Test
    fun `an already-exists refusal names the bot, in plain words`() {
        val rpc = TransportError.Rpc(
            4062,
            "A profile named 'writer' already exists. Switch to it with `hermes profile use writer`.",
        )
        val mapped = ServeBotsRpc.alreadyExists(rpc)
        assertTrue(mapped is TransportError.Malformed)
        assertEquals(
            "A bot named writer already exists — it may have been made by your first tap. It's in your bots list.",
            mapped?.message,
        )
    }

    @Test
    fun `any other refusal is not this`() {
        assertNull(ServeBotsRpc.alreadyExists(TransportError.Rpc(4062, "disk full")))
        assertNull(ServeBotsRpc.alreadyExists(TransportError.Rpc(4001, "invalid_params")))
    }
}
