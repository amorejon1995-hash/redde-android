package com.onyx.app.ui.chat

import com.onyx.app.data.model.ChatTurn
import com.onyx.app.data.model.Role
import com.onyx.app.data.net.TurnEvent
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The follow-up ask (1.3.122, #38).** The chips stopped painting: the ask
 * was the one send still going out anonymous — no session id, no thread
 * key — so the gateway derived or refused a session of its own, the stream
 * came back empty, and the failure was swallowed whole (`runCatching` +
 * `else -> Unit`), leaving `followUps = []` as the only trace. These tests
 * pin the repair: the request carries the main send's session treatment,
 * and every way the ask can fail comes back **in words**, never as a
 * silent empty list.
 */
class FollowUpAskTest {

    private val history = listOf(
        ChatTurn(role = Role.USER, text = "Hola"),
        ChatTurn(role = Role.ASSISTANT, text = "Hola, ¿en qué te ayudo?"),
    )

    @Test
    fun `the ask carries the session and the thread key, like the send before it`() {
        val request = FollowUpAsk.buildRequest(
            history = history,
            model = "hermes-agent",
            sessionId = "api-1234abcd",
            conversationKey = "conv-9",
        )
        assertEquals("api-1234abcd", request.sessionId)
        assertEquals("conv-9", request.conversationKey)
        assertEquals("hermes-agent", request.model)
        assertEquals(history.size + 1, request.history.size)
        assertEquals(FollowUpAsk.ASK, request.history.last().text)
        assertTrue(FollowUpAsk.ASK.startsWith("Suggest three short follow-up questions"))
    }

    @Test
    fun `the lines are bare, short and at most three`() {
        val lines = FollowUpAsk.parseLines(
            "- ¿Otra tienda cerca?\n* \"Muéstrame el listado\"\n• Una línea larguísima que " +
                "no cabe en una pastilla de sugerencia porque pasa de ochenta caracteres sí\nCuarta pregunta",
        )
        assertEquals(listOf("¿Otra tienda cerca?", "Muéstrame el listado", "Cuarta pregunta"), lines)
    }

    @Test
    fun `a streamed reply becomes its lines`() = runBlocking {
        val outcome = FollowUpAsk.collect(
            flowOf(
                TurnEvent.TextDelta("¿Seguimos con las ofertas?\n"),
                TurnEvent.TextDelta("¿Y las de mañana?\n"),
                TurnEvent.Done,
            ),
        )
        assertEquals(
            FollowUpAsk.Outcome.Lines(listOf("¿Seguimos con las ofertas?", "¿Y las de mañana?")),
            outcome,
        )
    }

    @Test
    fun `a refusal is a failure in words, never a silent empty list`() = runBlocking {
        val outcome = FollowUpAsk.collect(
            flow<TurnEvent> { throw IllegalStateException("The server refused: invalid_params") },
        )
        assertTrue(outcome is FollowUpAsk.Outcome.Failed)
        val reason = (outcome as FollowUpAsk.Outcome.Failed).reason
        assertTrue("the failure is stated, in words", reason.isNotBlank())
        // The house lock (AddressServerLockTest): the exception's own text is
        // never the message — the reason is the translator's wording.
        assertFalse("the raw refusal text never becomes the reason", reason.contains("invalid_params"))
    }

    @Test
    fun `an error status with no text is a failure in words`() = runBlocking {
        val outcome = FollowUpAsk.collect(
            flowOf(TurnEvent.Status("session is not canonical", isError = true), TurnEvent.Done),
        )
        assertEquals(FollowUpAsk.Outcome.Failed("session is not canonical"), outcome)
    }

    @Test
    fun `an empty reply is a failure in words, not an answer`() = runBlocking {
        val outcome = FollowUpAsk.collect(flowOf(TurnEvent.Done))
        assertTrue(outcome is FollowUpAsk.Outcome.Failed)
        assertTrue((outcome as FollowUpAsk.Outcome.Failed).reason.isNotBlank())
    }
}
