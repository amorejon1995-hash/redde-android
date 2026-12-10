package com.onyx.app.data.net

import com.onyx.app.data.model.ServerConfig
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * **L'erreur #13 du projet Redde (2026-12-10), rejouée contre la porte réelle modélisée.**
 *
 * Sur le téléphone du propriétaire — entrée en **mode mot de passe avec la clé aussi
 * enregistrée** — la session tombait quelques minutes après un login propre : des refus
 * `invalid_or_expired_session` sur des sessions fraîches, puis des requêtes parties
 * **sans cookie** (`no_cookie`) intercalées avec les logins. Le serveur est hors de
 * cause (sessions signées de 12 h, aucune attache à l'IP, aucun redémarrage) : la
 * panne est dans l'app, en deux mécanismes que cette suite verrouille.
 *
 *  1. **La clé collée à la main sur `/api/…`.** La porte du webapp tranche sur le
 *     `Bearer` **avant** le cookie : tout `/api/…` qui sort avec la clé en mode mot de
 *     passe meurt là, cookie sain ou pas. Les lecteurs de la route des messages
 *     ([SessionTranscript], [ServeSessionMessages]) posaient la clé eux-mêmes et
 *     partaient par un client **sans bocal** : la relecture de fin de tour de la
 *     tienda 66 (13:27:42 UTC) est morte ainsi, sans reprise.
 *  2. **L'oubli par origine.** La reprise du mode « une clé » jetait les cookies de
 *     **toutes** les partitions du serveur : le client du tableau kanban, refusé
 *     toutes les ~15 s, vidait aussi la partition qui venait de se connecter — et
 *     l'état de celle-ci gardait `valid = true` sur un bocal vide, d'où les requêtes
 *     sans cookie. L'oubli est désormais borné à la partition du client qui jette, et
 *     tout oubli invalide l'état de la partition touchée : la prochaine requête
 *     rouvre la session **avant** de partir.
 */
class SessionPartitionIsolationTest {

    private val installKey = "cle-installation-du-serveur"
    private val bancoPassword = "mot-de-passe-du-banc"

    /**
     * La porte réelle, en faux serveur : elle tranche comme celle du propriétaire
     * (voir [ServeKeyRealGateTest]) et **tient le journal** de ce qu'elle refuse —
     * c'est ce journal qui fait foi, pas les apparences côté app.
     */
    private class Gate {
        val logins = AtomicInteger()
        val noCookieRefusals = AtomicInteger()
        val bearerRefusals = AtomicInteger()
        val staleCookieRefusals = AtomicInteger()
        /** L'ordre des événements de la porte : `login`, `api:<chemin>`, `refus:<raison>`. */
        val events = CopyOnWriteArrayList<String>()
        @Volatile var validToken: String? = null
        private val issued = AtomicInteger()

        fun restart() {
            validToken = null
        }

        val dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val bearer = request.getHeader("Authorization")
                return when {
                    path == "/auth/password-login" -> {
                        logins.incrementAndGet()
                        val token = "session-${issued.incrementAndGet()}"
                        validToken = token
                        events += "login"
                        MockResponse().setBody("{\"ok\":true}")
                            .addHeader("Set-Cookie", "session=$token; Path=/")
                    }

                    path.startsWith("/api/") -> when {
                        // Un Bearer se présente : le cookie n'est même pas lu, et ni la
                        // clé d'installation ni rien d'autre ne vérifie à cette porte.
                        bearer != null -> {
                            bearerRefusals.incrementAndGet()
                            events += "refus:invalid_or_expired_session"
                            MockResponse().setResponseCode(401)
                                .setBody("{\"reason\":\"invalid_or_expired_session\"}")
                        }

                        request.getHeader("Cookie").isNullOrBlank() -> {
                            noCookieRefusals.incrementAndGet()
                            events += "refus:no_cookie"
                            MockResponse().setResponseCode(401)
                                .setBody("{\"reason\":\"no_cookie\"}")
                        }

                        request.getHeader("Cookie").orEmpty().contains("session=${validToken}") -> {
                            events += "api:$path"
                            when {
                                path.startsWith("/api/auth/ws-ticket") ->
                                    MockResponse().setBody("{\"ticket\":\"t-1\"}")

                                path.contains("/messages") ->
                                    MockResponse().setBody(TRANSCRIPT)

                                else -> MockResponse().setBody("{\"ok\":true}")
                            }
                        }

                        else -> {
                            staleCookieRefusals.incrementAndGet()
                            events += "refus:invalid_or_expired_session"
                            MockResponse().setResponseCode(401)
                                .setBody("{\"reason\":\"invalid_or_expired_session\"}")
                        }
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }

    /** La forme du téléphone : clé enregistrée **et** identifiant/mot de passe. */
    private fun phoneConfig(server: MockWebServer) = ServerConfig(
        id = "test-13-phone",
        baseUrl = server.url("/").toString(),
        serveBaseUrl = server.url("/").toString(),
        apiKey = installKey,
        serveUsername = "alfredo",
        servePassword = bancoPassword,
    )

    /** Le client égaré de la panne : la même origine, la clé seule. */
    private fun strayKeyConfig(server: MockWebServer) = ServerConfig(
        id = "test-13-stray",
        baseUrl = server.url("/").toString(),
        serveBaseUrl = server.url("/").toString(),
        apiKey = installKey,
    )

    /**
     * Le cas d'acceptation, côté mécanisme : la relecture de fin de tour de la tienda 66
     * passe la porte en mode mot de passe — par le cookie, sans qu'aucun Bearer vienne
     * l'empoisonner — et la carte `places` en sort.
     */
    @Test fun settleCardsReReadRidesTheCookieInPasswordMode() = runBlocking {
        MockWebServer().use { server ->
            val gate = Gate()
            server.dispatcher = gate.dispatcher
            val config = phoneConfig(server)

            val transcript = SessionTranscript(config).newestMessages("api-session-66", limit = 60)

            val cards = SettleCards.cards(transcript)
            assertNotNull("la carte de la tienda 66 doit sortir de la relecture", cards)
            assertEquals(
                "Presidente Supermarket 66",
                cards!!.filterIsInstance<com.onyx.app.data.model.ReplyCard.Places>()
                    .single().places.single().name,
            )
            assertEquals("un login, une lecture", 1, gate.logins.get())
            assertEquals("aucun Bearer sur /api", 0, gate.bearerRefusals.get())
            assertEquals("aucune requête sans cookie", 0, gate.noCookieRefusals.get())
            assertEquals("aucun cookie refusé", 0, gate.staleCookieRefusals.get())
        }
    }

    /** Le lecteur frère (le fil et le rattrapage des tours tus) passe par la même porte. */
    @Test fun sessionMessagesReaderRidesTheCookieToo() = runBlocking {
        MockWebServer().use { server ->
            val gate = Gate()
            server.dispatcher = gate.dispatcher
            val config = phoneConfig(server)

            val rows = ServeSessionMessages(config).rows("api-session-66")

            assertTrue("le fil doit se lire : $rows", rows.isNotEmpty())
            assertEquals(1, gate.logins.get())
            assertEquals(0, gate.bearerRefusals.get())
            assertEquals(0, gate.noCookieRefusals.get())
        }
    }

    /**
     * La tempête de la panne, rejouée : le client « une clé » égaré se fait refuser et
     * jette **son** cookie mort à répétition (la cadence du tableau kanban) — la session
     * de la partition en mode mot de passe, ouverte entre-temps, doit survivre **sans
     * même un nouveau login** : son cookie n'a jamais quitté son bocal.
     */
    @Test fun keyModeStormNeverEmptiesThePasswordPartition() = runBlocking {
        MockWebServer().use { server ->
            val gate = Gate()
            server.dispatcher = gate.dispatcher
            val passwordClient = ServeClient(phoneConfig(server))
            val stray = ServeClient(strayKeyConfig(server))

            // La partition saine s'ouvre et lit.
            passwordClient.request("api/sessions")
            assertEquals(1, gate.logins.get())

            // Le serveur redémarre : tous les cookies meurent côté serveur. Le client
            // égaré martèle la porte — chaque reprise jette son cookie mort.
            gate.restart()
            repeat(3) {
                runCatching { stray.socketTicket() }
            }

            // La partition saine rouvre **sa** session par son propre login (le cookie
            // est mort côté serveur, pas volé côté app) et lit — jamais une requête
            // sans cookie ne doit atteindre la porte.
            val result = passwordClient.request("api/sessions")
            assertEquals("{\"ok\":true}", result.toString())
            assertEquals("aucune requête sans cookie, jamais", 0, gate.noCookieRefusals.get())
        }
    }

    /**
     * Le pendant direct de la signature 2, sans redémarrage : l'oubli ciblé de la partition
     * du client égaré laisse **intacte** la session de la partition en mode mot de passe
     * — même origine, même serveur, aucun nouveau login pour elle.
     */
    @Test fun aForgetScopedToOnePartitionLeavesTheOtherUntouched() = runBlocking {
        MockWebServer().use { server ->
            val gate = Gate()
            server.dispatcher = gate.dispatcher
            val passwordConfig = phoneConfig(server)
            val passwordClient = ServeClient(passwordConfig)
            passwordClient.request("api/sessions")
            assertEquals(1, gate.logins.get())

            // L'oubli du client égaré, exactement celui de sa reprise en mode clé.
            val strayState = DashboardAuthState.forConfig(strayKeyConfig(server))
            ServeCookieJar.forget(server.url("/"), strayState.cookiePartition)

            // La session saine lit toujours, sans rouvrir : son cookie n'a pas bougé.
            val result = passwordClient.request("api/sessions")
            assertEquals("{\"ok\":true}", result.toString())
            assertEquals("aucun nouveau login : la session n'a pas été volée", 1, gate.logins.get())
            assertEquals(0, gate.noCookieRefusals.get())
        }
    }

    /**
     * La réconciliation drapeau/bocal : si la partition en mode mot de passe est
     * elle-même oubliée, son état ne doit plus se croire valide — la requête suivante
     * rouvre la session **avant** de partir (le journal de la porte montre le login
     * d'abord), et jamais une requête sans cookie.
     */
    @Test fun afterItsOwnForgetTheNextRequestLogsInBeforeFiring() = runBlocking {
        MockWebServer().use { server ->
            val gate = Gate()
            server.dispatcher = gate.dispatcher
            val config = phoneConfig(server)
            val client = ServeClient(config)
            client.request("api/sessions")
            assertEquals(1, gate.logins.get())
            gate.events.clear()

            val state = DashboardAuthState.forConfig(config)
            ServeCookieJar.forget(server.url("/"), state.cookiePartition)

            val result = client.request("api/sessions")
            assertEquals("{\"ok\":true}", result.toString())
            assertEquals("le login repart avant la lecture", "login", gate.events.firstOrNull())
            assertEquals(2, gate.logins.get())
            assertEquals("jamais une requête sans cookie", 0, gate.noCookieRefusals.get())
        }
    }

    /**
     * Le ticket du tableau kanban, en mode mot de passe : c'est l'appel exact de
     * `KanbanLiveBoard.open` (`ServeClient.socketTicket`) — il doit passer par le
     * cookie de l'entrée, comme le reste de sa surface, et non par une identité
     * séparée en mode clé.
     */
    @Test fun kanbanTicketRidesTheEntryCookieInPasswordMode() = runBlocking {
        MockWebServer().use { server ->
            val gate = Gate()
            server.dispatcher = gate.dispatcher
            val boardRest = ServeClient(phoneConfig(server))

            val ticket = boardRest.socketTicket()

            assertEquals("t-1", ticket)
            assertEquals(1, gate.logins.get())
            assertEquals(0, gate.bearerRefusals.get())
            assertEquals(0, gate.noCookieRefusals.get())
        }
    }

    /** Garde-fou de la suite : le journal doit savoir refuser, sinon il ne prouve rien. */
    @Test fun theGateItselfRefusesABearerAndACookielessCall() = runBlocking {
        MockWebServer().use { server ->
            val gate = Gate()
            server.dispatcher = gate.dispatcher
            val client = okhttp3.OkHttpClient()
            val poisoned = okhttp3.Request.Builder()
                .url(server.url("/api/sessions"))
                .header("Authorization", "Bearer $installKey")
                .build()
            client.newCall(poisoned).execute().use { response ->
                assertEquals(401, response.code)
            }
            val naked = okhttp3.Request.Builder().url(server.url("/api/sessions")).build()
            client.newCall(naked).execute().use { response ->
                assertEquals(401, response.code)
            }
            assertEquals(1, gate.bearerRefusals.get())
            assertEquals(1, gate.noCookieRefusals.get())
        }
    }

    private companion object {
        /** La transcription de la tienda 66, telle que l'hôte l'écrit (voir [SessionTranscriptTest]). */
        val TRANSCRIPT = """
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
    }
}
