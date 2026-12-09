package com.onyx.app.data.net

import com.onyx.app.data.model.ServerConfig
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Erreur #4 du projet Redde (2026-12-09) : en mode « une clé », un redémarrage du Dashboard
 * tuait la session que l'app gardait, et l'app affichait « Your session has expired. Sign in
 * again in Settings » jusqu'à une reconnexion manuelle — le serveur était sain.
 *
 * Le contrat réparé : sur un 401 de session, l'app se ré-authentifie toute seule (elle jette
 * le cookie mort, la clé repart seule) et rejoue l'appel **une fois**, sans montrer l'avis ;
 * l'avis ne sort que si la ré-authentification échoue aussi.
 */
class DashboardKeySessionRecoveryTest {

    private fun keyConfig(server: MockWebServer) = ServerConfig(
        id = "test-key-dashboard",
        baseUrl = server.url("/").toString(),
        serveBaseUrl = server.url("/").toString(),
        apiKey = "test-install-key",
    )

    private fun ok() = MockResponse().setBody("{\"ok\":true}")
    private fun expired() = MockResponse().setResponseCode(401)
        .setBody("{\"reason\":\"invalid_or_expired_session\"}")

    /**
     * Le scénario de la panne : le Dashboard dépose un cookie de session, **redémarre** (le
     * cookie devient mort : tout porteur du cookie est refusé en session expirée), puis
     * l'appel suivant doit se réparer tout seul.
     */
    @Test fun deadCookieIsDroppedAndRequestRecoversWithoutNotice() = runBlocking {
        MockWebServer().use { server ->
            val restarted = AtomicBoolean(false)
            val logins = AtomicInteger()
            val attempts = AtomicInteger()
            val retryHadDeadCookie = AtomicBoolean(true)
            val retryHadKey = AtomicBoolean(false)
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.path == "/auth/password-login") {
                        logins.incrementAndGet()
                        return MockResponse().setResponseCode(500)
                    }
                    attempts.incrementAndGet()
                    val cookie = request.getHeader("Cookie").orEmpty()
                    if (!restarted.get()) {
                        // Avant le redémarrage : la session s'ouvre, le cookie est déposé.
                        return ok().addHeader("Set-Cookie", "session=dead; Path=/")
                    }
                    if (cookie.contains("session=dead")) return expired()
                    // La tentative réparée : plus de cookie mort, la clé seule.
                    retryHadDeadCookie.set(false)
                    retryHadKey.set(request.getHeader("Authorization") == "Bearer test-install-key")
                    return ok()
                }
            }
            val client = ServeClient(keyConfig(server))
            client.request("api/profiles")
            assertEquals(1, attempts.get())

            restarted.set(true)
            val before = attempts.get()
            val result = client.request("api/profiles")

            assertEquals("{\"ok\":true}", result.toString())
            assertEquals(2, attempts.get() - before)
            assertFalse(retryHadDeadCookie.get())
            assertTrue(retryHadKey.get())
            assertEquals(0, logins.get())
        }
    }

    /** Même réparation sur le chemin `executeAuthenticated` (les corps bruts : texte, octets…). */
    @Test fun deadCookieIsDroppedAndRawCallRecovers() = runBlocking {
        MockWebServer().use { server ->
            val restarted = AtomicBoolean(false)
            val attempts = AtomicInteger()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    attempts.incrementAndGet()
                    val cookie = request.getHeader("Cookie").orEmpty()
                    if (!restarted.get()) {
                        return MockResponse().setBody("report contents")
                            .addHeader("Set-Cookie", "session=dead; Path=/")
                    }
                    if (cookie.contains("session=dead")) return expired()
                    return MockResponse().setBody("report contents")
                }
            }
            val client = ServeClient(keyConfig(server))
            assertEquals("report contents", client.text("api/files/download", mapOf("path" to "report.txt")))

            restarted.set(true)
            val before = attempts.get()
            assertEquals("report contents", client.text("api/files/download", mapOf("path" to "report.txt")))
            assertEquals(2, attempts.get() - before)
        }
    }

    /** Si même la ré-authentification est refusée, l'avis d'expiration est ce qui remonte. */
    @Test fun unrecoverableSessionExpirySurfacesTheNotice() = runBlocking {
        MockWebServer().use { server ->
            val logins = AtomicInteger()
            val attempts = AtomicInteger()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.path == "/auth/password-login") {
                        logins.incrementAndGet()
                        return MockResponse().setResponseCode(500)
                    }
                    attempts.incrementAndGet()
                    return expired()
                }
            }
            val client = ServeClient(keyConfig(server))
            val error = runCatching { client.request("api/profiles") }.exceptionOrNull()

            val http = error as TransportError.Http
            assertEquals(401, http.status)
            assertEquals(
                "Your session has expired. Sign in again in Settings.",
                http.userMessage(java.util.Locale.US),
            )
            assertEquals(2, attempts.get())
            assertEquals(0, logins.get())
        }
    }
}
