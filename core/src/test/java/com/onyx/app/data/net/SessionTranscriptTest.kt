package com.onyx.app.data.net

import com.onyx.app.data.model.ChatMessage
import com.onyx.app.data.model.ReplyCard
import com.onyx.app.data.model.Role
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.ToolActivity
import com.onyx.app.data.model.ToolStatus
import com.onyx.app.data.model.Transport
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **La carte de la tienda 66, par le chemin réel complet** (erreur #6 du projet Redde,
 * 2026-12-09).
 *
 * Le tour vivant, tel que l'`api_server` le sert : le flux n'annonce `redde_show` **que par
 * son nom** (`hermes.tool.progress` — ni arguments, ni réponse du plugin), donc la réponse
 * assemblée depuis le flux n'a rien à dessiner, et c'est mesuré ici, pas supposé. La
 * transcription du même tour, elle, porte l'appel entier : c'est la relecture de fin de tour
 * ([SessionTranscript] + [SettleCards], le `settleCards` de la référence) qui pose la carte
 * `places` sous la réponse.
 *
 * Et la porte : un tour **sans** appel de cartes ne déclenche aucune relecture — [SettleCards.needed]
 * est le seul juge, interrogé ici sur les formes de réponses qui comptent.
 */
class SessionTranscriptTest {

    // — Le tour vivant : le flux ne nomme que l'outil ————————————————————————————————

    private fun streamedReply(): ChatMessage {
        val sse = listOf(
            """event: hermes.tool.progress
data: {"tool":"redde_show","label":"Showing places","toolCallId":"call-66","status":"running"}""",
            """data: {"choices":[{"index":0,"delta":{"content":"Aquí tienes las ofertas de la tienda 66."},"finish_reason":null}]}""",
            """event: hermes.tool.progress
data: {"tool":"redde_show","label":"Showing places","toolCallId":"call-66","status":"completed"}""",
            """data: {"choices":[{"index":0,"delta":{},"finish_reason":"stop"}]}""",
            "data: [DONE]",
        ).joinToString("\n\n", postfix = "\n\n")

        val server = MockWebServer()
        server.start()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/event-stream")
                .setBody(sse),
        )
        val config = ServerConfig(
            id = "settle-stream",
            name = "Settle stream",
            baseUrl = server.url("/").toString().trimEnd('/'),
            transport = Transport.CHAT_COMPLETIONS,
        )
        try {
            val events = runBlocking {
                ChatCompletionsClient(config, OkHttpClient())
                    .stream(
                        com.onyx.app.data.model.ChatRequest(
                            history = listOf(
                                com.onyx.app.data.model.ChatTurn(
                                    role = Role.USER,
                                    text = "Dame las ofertas de la tienda 66",
                                ),
                            ),
                        ),
                    )
                    .toList()
            }
            // La réponse telle que le magasin de tours l'assemble : l'étape porte le nom et
            // l'état, **ni args ni output** — c'est la forme exacte de la panne.
            val started = events.filterIsInstance<TurnEvent.ToolStarted>()
            val finished = events.filterIsInstance<TurnEvent.ToolFinished>()
            assertEquals(listOf("redde_show"), started.map { it.name })
            assertTrue("le flux ne donne aucun argument", started.all { it.args == null })
            assertEquals(listOf(false), finished.map { it.failed })
            val text = events.filterIsInstance<TurnEvent.TextDelta>().joinToString("") { it.text }
            return ChatMessage(
                id = "reply-66",
                role = Role.ASSISTANT,
                text = text,
                createdAt = 1L,
                tools = started.map { start ->
                    ToolActivity(
                        id = "step-${start.name}",
                        name = start.name,
                        status = if (finished.any { it.name == start.name && !it.failed }) {
                            ToolStatus.COMPLETED
                        } else {
                            ToolStatus.RUNNING
                        },
                    )
                },
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `le flux seul ne donne aucune carte, et la porte demande la relecture`() {
        val reply = streamedReply()
        // Le trou, mesuré : la résolution sur la réponse du flux ne trouve rien à dessiner.
        assertTrue(
            "la réponse du flux ne doit porter aucune carte",
            com.onyx.app.data.model.ReplyCards.resolve(listOf(reply)).single().cards.isNullOrEmpty(),
        )
        // Et c'est précisément la forme qui ouvre la porte de la relecture.
        assertTrue("un appel de cartes sans cartes doit déclencher la relecture", SettleCards.needed(reply))
    }

    // — La transcription du même tour : l'appel entier ————————————————————————————

    /**
     * La session de la tienda 66, telle que l'hôte l'a écrite : l'appel `redde_show` avec ses
     * arguments (en chaîne JSON, comme la base les tient), la réponse du plugin avec les
     * cartes remplies, et le texte final du tour.
     */
    private val transcriptBody = """
        {"messages":[
          {"id": 11, "role": "user", "content": "Dame las ofertas de la tienda 66", "timestamp": 1765400000.0},
          {"id": 12, "role": "assistant", "content": "", "timestamp": 1765400001.0,
           "tool_calls": [{"id": "call-66", "type": "function",
             "function": {"name": "redde_show",
               "arguments": "{\"cards\":[{\"type\":\"places\",\"title\":\"Tienda 66\",\"places\":[{\"name\":\"Presidente Supermarket 66\",\"address\":\"3260 Davie Blvd, Fort Lauderdale, FL\"}]}]}"}}]},
          {"id": 13, "role": "tool", "tool_name": "redde_show", "timestamp": 1765400002.0,
           "content": "{\"cards\":[{\"type\":\"places\",\"title\":\"Tienda 66 — ofertas\",\"places\":[{\"name\":\"Presidente Supermarket 66\",\"address\":\"3260 Davie Blvd, Fort Lauderdale, FL\",\"hours\":\"Open until 9 PM\"}]}]}"},
          {"id": 14, "role": "assistant", "content": "Aquí tienes las ofertas de la tienda 66.", "timestamp": 1765400003.0}
        ]}
    """.trimIndent()

    @Test
    fun `la transcription relue pose la carte places sous la reponse`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody(transcriptBody))
            val config = ServerConfig(
                id = "settle-transcript",
                baseUrl = server.url("/").toString(),
                serveBaseUrl = server.url("/").toString(),
                apiKey = "test-key",
            )
            val transcript = SessionTranscript(config).newestMessages("api-session-66", limit = 60)

            // La projection demandée est celle de la référence : les plus récents, bornés.
            val request = server.takeRequest()
            assertTrue("order=latest demandé : ${request.path}", request.path.orEmpty().contains("order=latest"))
            assertTrue("limit=60 demandé : ${request.path}", request.path.orEmpty().contains("limit=60"))
            assertEquals("Bearer test-key", request.getHeader("Authorization"))

            // Le mappage : une seule réponse, ses étapes **avec** arguments et résultat.
            val reply = transcript.last { it.role == Role.ASSISTANT }
            assertEquals("Aquí tienes las ofertas de la tienda 66.", reply.text)
            val step = reply.tools.single { it.name == "redde_show" }
            assertNotNull("les arguments de l'appel doivent survivre à la relecture", step.args)
            assertNotNull("la réponse du plugin doit survivre à la relecture", step.output)

            // La résolution : la carte du plugin (celle qu'il a remplie prime sur les arguments).
            val cards = SettleCards.cards(transcript)
            assertNotNull("la carte doit sortir de la transcription", cards)
            val places = cards!!.filterIsInstance<ReplyCard.Places>().single()
            assertEquals("Tienda 66 — ofertas", places.title)
            assertEquals("Presidente Supermarket 66", places.places.single().name)
            assertEquals("Open until 9 PM", places.places.single().hours)
        }
    }

    @Test
    fun `l enveloppe data se lit aussi`() = runBlocking {
        MockWebServer().use { server ->
            val inner = transcriptBody.substringAfter("{\"messages\":").substringBeforeLast("}").trim()
            server.enqueue(MockResponse().setResponseCode(200).setBody("{\"data\":$inner}"))
            val config = ServerConfig(
                id = "settle-data",
                baseUrl = server.url("/").toString(),
                serveBaseUrl = server.url("/").toString(),
                apiKey = "test-key",
            )
            val cards = SettleCards.cards(SessionTranscript(config).newestMessages("s", limit = 60))
            assertNotNull(cards)
            assertEquals(
                "Presidente Supermarket 66",
                cards!!.filterIsInstance<ReplyCard.Places>().single().places.single().name,
            )
        }
    }

    @Test
    fun `une demande de cle dans la transcription devient sa carte`() {
        val rows = SessionTranscript.parseRows(
            """
            {"messages":[
              {"role": "assistant", "content": "",
               "tool_calls": [{"function": {"name": "request_secret", "arguments": "{\"name\":\"OPENAI_API_KEY\"}"}}]},
              {"role": "tool", "tool_name": "request_secret",
               "content": "{\"id\":\"req-1\",\"name\":\"OPENAI_API_KEY\",\"profile\":\"default\",\"why\":\"pour les images\"}"},
              {"role": "assistant", "content": "Il me faut une clé."}
            ]}
            """.trimIndent(),
        )
        val cards = SettleCards.cards(SessionTranscript.mapStored(rows))
        val key = cards!!.filterIsInstance<ReplyCard.KeyAsk>().single()
        assertEquals("req-1", key.id)
        assertEquals("OPENAI_API_KEY", key.name)
    }

    @Test
    fun `sans appel de cartes, la transcription ne donne rien`() {
        val rows = SessionTranscript.parseRows(
            """
            {"messages":[
              {"role": "user", "content": "¿Qué hora es?"},
              {"role": "assistant", "content": "",
               "tool_calls": [{"function": {"name": "terminal", "arguments": "{\"command\":\"date\"}"}}]},
              {"role": "tool", "tool_name": "terminal", "content": "Wed Dec  9 20:47:00 EST 2026"},
              {"role": "assistant", "content": "Son las 8:47 PM."}
            ]}
            """.trimIndent(),
        )
        assertNull(SettleCards.cards(SessionTranscript.mapStored(rows)))
    }

    // — La porte : quand la relecture a lieu, et quand elle n'a pas lieu ————————————

    private fun replyWith(
        tools: List<ToolActivity>,
        cards: List<ReplyCard>? = null,
    ) = ChatMessage(id = "r", role = Role.ASSISTANT, text = "Voilà.", createdAt = 1L, tools = tools, cards = cards)

    private fun step(name: String, status: ToolStatus = ToolStatus.COMPLETED) =
        ToolActivity(id = "s-$name", name = name, status = status)

    @Test
    fun `la porte s ouvre pour les trois noms et se ferme pour le reste`() {
        assertTrue(SettleCards.needed(replyWith(listOf(step("redde_show")))))
        assertTrue(SettleCards.needed(replyWith(listOf(step("onyx_show")))))
        assertTrue(SettleCards.needed(replyWith(listOf(step("request_secret")))))
        // Un tour sans appel de cartes : **aucune lecture** — c'est le cas qui compte, il est
        // celui de presque tous les tours.
        assertFalse(SettleCards.needed(replyWith(listOf(step("terminal")))))
        assertFalse(SettleCards.needed(replyWith(emptyList())))
        // L'appel a raté : la transcription dirait la même chose, on ne relit pas.
        assertFalse(SettleCards.needed(replyWith(listOf(step("redde_show", ToolStatus.FAILED)))))
        // Les cartes sont déjà là (le Dashboard les porte en direct) : rien à relire.
        assertFalse(
            SettleCards.needed(
                replyWith(
                    listOf(step("redde_show")),
                    cards = listOf(ReplyCard.Places(title = null, places = listOf(ReplyCard.Place(name = "X")))),
                ),
            ),
        )
    }

    @Test
    fun `les lignes de controle d une routine ne sont jamais peintes`() {
        // 1.3.119, #24: a cron run's stored thread opens with the scheduler's
        // wrapper as its "user" row and may close with the literal [SILENT].
        // Neither is conversation; the run's real words and tool steps stay.
        val rows = listOf(
            SessionTranscript.StoredRow(
                id = "w",
                role = "user",
                text = "[IMPORTANT: You are running as a scheduled cron job. DELIVERY: …]\n\nThe prompt.",
            ),
            SessionTranscript.StoredRow(
                id = "a1",
                role = "assistant",
                text = "",
                toolCalls = listOf(SessionTranscript.StoredCall("terminal", null)),
            ),
            SessionTranscript.StoredRow(id = "t1", role = "tool", text = "{\"output\": \"ok\"}", toolName = "terminal"),
            SessionTranscript.StoredRow(id = "a2", role = "assistant", text = "[SILENT]"),
            SessionTranscript.StoredRow(id = "a3", role = "assistant", text = "The real answer."),
        )
        val painted = SessionTranscript.mapStored(rows)
        assertTrue(painted.none { it.text.contains("IMPORTANT: You are running") })
        assertTrue(painted.none { it.text.trim() == "[SILENT]" })
        assertTrue(painted.any { it.text == "The real answer." })
        // A silent run alone paints nothing at all.
        assertTrue(
            SessionTranscript.mapStored(
                listOf(
                    SessionTranscript.StoredRow(id = "w", role = "user", text = "[IMPORTANT: You are running as a scheduled cron job…"),
                    SessionTranscript.StoredRow(id = "a", role = "assistant", text = "[SILENT]"),
                ),
            ).isEmpty(),
        )
    }

    @Test
    fun `une lecture refusee ou vide reste silencieuse`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(500))
            val config = ServerConfig(
                id = "settle-fail",
                baseUrl = server.url("/").toString(),
                serveBaseUrl = server.url("/").toString(),
                apiKey = "test-key",
            )
            assertTrue(SessionTranscript(config).newestMessages("s", limit = 60).isEmpty())
        }
    }
}
