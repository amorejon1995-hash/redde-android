package com.onyx.app.data.net

import com.onyx.app.data.model.ServerConfig
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * **La porte réelle du serveur du propriétaire**, modélisée telle qu'elle tranche —
 * pas le modèle du compagnon qui a trompé les tests de la 1.3.104 (Redde 1.3.107,
 * erreurs #5 et #9, mesuré le 2026-12-10) :
 *
 *  * **webapp (9120)** : dès qu'un `Authorization: Bearer` est présent, le cookie est
 *    **ignoré** ; et la clé d'installation, seule en Bearer, n'y vérifie **pas**
 *    (`POST /api/auth/ws-ticket` avec la clé → `401 invalid_or_expired_session`). Le
 *    cookie de session, seul, ouvre tout `/api/…`.
 *  * **relais `onyx-one`** (`/onyx-browser/…`) : l'inverse — seule la clé en Bearer
 *    l'ouvre ; sans elle, `401 ident=non`.
 *  * **serveur API (8642)** : la clé en Bearer ouvre `/v1/…` et `/p/<profil>/v1/…`.
 *
 * La morsure d'avant : en mode mot de passe, l'intercepteur posait la clé sur
 * `/api/sessions…` — chaque lecture revenait `session_rejected` en boucle (#5) — et la
 * retenait sur `/onyx-browser/…`, où le relais mourait sans identité (#9).
 */
class ServeKeyRealGateTest {

    private val key = "cle-installation-du-serveur"

    /** La porte réelle, en faux serveur : elle tranche comme celle du propriétaire. */
    private class RealGate {
        val sessionAttempts = AtomicInteger()
        val sessionBearers = AtomicInteger()
        val relayAttempts = AtomicInteger()
        val relayBearers = AtomicInteger()
        val lastSessionCookie = AtomicReference<String?>(null)

        val dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val bearer = request.getHeader("Authorization")
                return when {
                    path == "/auth/password-login" -> MockResponse()
                        .setBody("{\"ok\":true}")
                        .addHeader("Set-Cookie", "session=valide; Path=/")

                    path.startsWith("/onyx-browser/") -> {
                        relayAttempts.incrementAndGet()
                        if (bearer == "Bearer cle-installation-du-serveur") {
                            relayBearers.incrementAndGet()
                            MockResponse().setBody("{\"ok\":true,\"ticket\":\"t\",\"viewer_id\":\"v\"}")
                        } else {
                            MockResponse().setResponseCode(401).setBody("{\"error\":\"ident=non\"}")
                        }
                    }

                    path.startsWith("/api/") -> {
                        sessionAttempts.incrementAndGet()
                        when {
                            // Bearer présent → le cookie est ignoré, et la clé seule
                            // ne vérifie pas à cette porte.
                            bearer != null -> {
                                sessionBearers.incrementAndGet()
                                MockResponse().setResponseCode(401)
                                    .setBody("{\"reason\":\"invalid_or_expired_session\"}")
                            }
                            request.getHeader("Cookie").orEmpty().contains("session=valide") -> {
                                lastSessionCookie.set(request.getHeader("Cookie"))
                                MockResponse().setBody("{\"ok\":true}")
                            }
                            else -> MockResponse().setResponseCode(401)
                                .setBody("{\"reason\":\"no_cookie\"}")
                        }
                    }

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }

    private fun passwordConfig(server: MockWebServer) = ServerConfig(
        id = "test-real-gate-password",
        baseUrl = server.url("/").toString(),
        serveBaseUrl = server.url("/").toString(),
        apiKey = key,
        serveUsername = "alfredo",
        servePassword = "mot-de-passe",
    )

    private fun keyConfig(server: MockWebServer) = ServerConfig(
        id = "test-real-gate-key",
        baseUrl = server.url("/").toString(),
        serveBaseUrl = server.url("/").toString(),
        apiKey = key,
    )

    /**
     * #5 : en mode mot de passe, la liste des conversations charge **par le cookie**, sans
     * qu'aucun Bearer vienne empoisonner la porte — et sans boucle de refus.
     */
    @Test fun passwordModeSessionReadsRideTheCookieAlone() = runBlocking {
        MockWebServer().use { server ->
            val gate = RealGate()
            server.dispatcher = gate.dispatcher
            val client = ServeClient(passwordConfig(server))

            val result = client.request("api/sessions")

            assertEquals("{\"ok\":true}", result.toString())
            assertEquals("un seul essai : pas de boucle de refus", 1, gate.sessionAttempts.get())
            assertEquals("aucun Bearer sur la porte du webapp", 0, gate.sessionBearers.get())
            assertTrue(gate.lastSessionCookie.get().orEmpty().contains("session=valide"))
        }
    }

    /** #9 : en mode mot de passe, le relais reçoit la clé — c'est sa seule identité. */
    @Test fun passwordModeRelayGetsTheKey() = runBlocking {
        MockWebServer().use { server ->
            val gate = RealGate()
            server.dispatcher = gate.dispatcher
            val client = ServeClient(passwordConfig(server))

            val ticket = BrowserScreenApi.observe(passwordConfig(server), client)

            assertNotNull("le relais doit ouvrir avec la clé, même en mode mot de passe", ticket)
            assertEquals(1, gate.relayAttempts.get())
            assertEquals(1, gate.relayBearers.get())
        }
    }

    /** Régression une clé : la clé ouvre toujours la porte API et le relais. */
    @Test fun keyModeStillPresentsTheKey() = runBlocking {
        MockWebServer().use { server ->
            val gate = RealGate()
            server.dispatcher = gate.dispatcher
            val config = keyConfig(server)
            val client = ServeClient(config)

            val ticket = BrowserScreenApi.observe(config, client)

            assertNotNull(ticket)
            assertEquals(1, gate.relayBearers.get())
        }
    }

    /** #9, l'avis véridique : sans clé enregistrée, l'écran doit le dire, pas accuser le plugin. */
    @Test fun missingKeyIsNamedBeforeAnyCall() {
        val sansCle = ServerConfig(id = "test-no-key", serveBaseUrl = "http://10.0.2.2:8890")
        assertTrue(BrowserScreenApi.identityMissing(sansCle))
        assertEquals(
            "No API key is saved. Add one in Settings.",
            TransportError.MissingApiKey.userMessage(java.util.Locale.US),
        )
        val avecCle = sansCle.copy(apiKey = key)
        assertFalse(BrowserScreenApi.identityMissing(avecCle))
    }
}
