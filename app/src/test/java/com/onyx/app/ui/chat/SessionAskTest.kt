package com.onyx.app.ui.chat

import com.onyx.app.data.model.Waiting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * El test plantado del error #45: la conversación muestra la aprobación que el
 * servidor espera **en su sesión** — ni la de otra sesión, ni otro tipo de
 * petición, ni una espera ya vencida.
 */
class SessionAskTest {

    private fun ask(
        session: String,
        kind: Waiting.Ask.Kind = Waiting.Ask.Kind.APPROVAL,
        since: Long = 100L,
        until: Long = 500L,
        text: String = "systemctl restart x",
        requestId: String = "",
    ) = Waiting.Ask(
        id = session,
        kind = kind,
        title = null,
        text = text,
        session = session,
        since = since,
        until = until,
        profile = "coder",
        requestId = requestId,
    )

    @Test
    fun `devuelve la aprobación viva de la sesión abierta`() {
        val mine = ask("api-1")
        val found = SessionAsks.pendingApproval(listOf(ask("api-2"), mine), "api-1", nowEpochSec = 300L)
        assertEquals(mine, found)
    }

    @Test
    fun `ignora otras sesiones, otros tipos de petición y esperas vencidas`() {
        val asks = listOf(
            ask("api-2"),
            ask("api-1", kind = Waiting.Ask.Kind.QUESTION),
            ask("api-1", kind = Waiting.Ask.Kind.SUDO),
            ask("api-1", until = 250L),
        )
        assertNull(SessionAsks.pendingApproval(asks, "api-1", nowEpochSec = 300L))
        assertNull(SessionAsks.pendingApproval(asks, "api-9", nowEpochSec = 300L))
        assertNull(SessionAsks.pendingApproval(asks, null, nowEpochSec = 300L))
        assertNull(SessionAsks.pendingApproval(null, "api-1", nowEpochSec = 300L))
        assertNull(SessionAsks.pendingApproval(emptyList(), "api-1", nowEpochSec = 300L))
    }

    @Test
    fun `la respuesta del plugin se parsea y la aprobación de la sesión se encuentra`() {
        val reply = "redde-push waiting {\"waiting\":[],\"asks\":[" +
            "{\"kind\":\"approval\",\"session\":\"api-637e\",\"at\":100,\"until\":500," +
            "\"text\":\"step1.ps1\",\"id\":\"84a937d2\",\"profile\":\"coder\"}," +
            "{\"kind\":\"question\",\"session\":\"api-otra\",\"at\":110,\"until\":600,\"text\":\"¿sigo?\"}" +
            "]}"
        val listing = Waiting.parse(reply)
        assertNotNull(listing)
        val found = SessionAsks.pendingApproval(listing?.asks, "api-637e", nowEpochSec = 300L)
        assertNotNull(found)
        assertEquals("84a937d2", found?.requestId)
        assertEquals("step1.ps1", found?.text)
        assertNull(SessionAsks.pendingApproval(listing?.asks, "api-637e", nowEpochSec = 900L))
    }
}
