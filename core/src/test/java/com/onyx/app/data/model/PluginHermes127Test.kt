package com.onyx.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.3.127 (R8, upstream `8760ca6`) — plugin commands live only on a Hermes
 * server: when the active server is a generic chat-completions one, they go
 * to the first saved Hermes server; everything else stays where it is.
 */
class PluginHermes127Test {

    private fun server(id: String, transport: Transport) = ServerConfig(
        id = id,
        name = id,
        transport = transport,
        baseUrl = "https://$id.example",
    )

    @Test
    fun `hermes transports carry the plugin, chat completions does not`() {
        assertTrue(PluginHermes.isHermes(Transport.HERMES_SERVE))
        assertTrue(PluginHermes.isHermes(Transport.HERMES_SESSIONS))
        assertFalse(PluginHermes.isHermes(Transport.CHAT_COMPLETIONS))
    }

    @Test
    fun `the active hermes server is used as it is`() {
        val active = server("serve", Transport.HERMES_SERVE)
        assertEquals(active, PluginHermes.resolve(active, listOf(active, server("api", Transport.CHAT_COMPLETIONS))))
    }

    @Test
    fun `a generic active server borrows the first saved hermes`() {
        val generic = server("generic", Transport.CHAT_COMPLETIONS)
        val hermes = server("hermes", Transport.HERMES_SESSIONS)
        assertEquals(hermes, PluginHermes.resolve(generic, listOf(generic, hermes)))
        assertTrue(PluginHermes.canAskPlugin(generic, listOf(generic, hermes)))
    }

    @Test
    fun `with no hermes anywhere, the active server is all there is`() {
        val generic = server("generic", Transport.CHAT_COMPLETIONS)
        assertEquals(generic, PluginHermes.resolve(generic, listOf(generic)))
        assertFalse(PluginHermes.canAskPlugin(generic, listOf(generic)))
    }
}
