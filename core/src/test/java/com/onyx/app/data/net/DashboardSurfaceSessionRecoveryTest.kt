package com.onyx.app.data.net

import com.onyx.app.data.model.ServerConfig
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Erreur #5 du projet Redde (2026-12-09) : la réparation de session de la 1.3.102 (erreur #4)
 * couvrait la route d'état et la route de texte/RPC, mais les écrans du Dashboard mouraient
 * quand même sur « Your session has expired » — Kanban, les éditeurs de mémoire (USER.md,
 * MEMORY.md, SOUL.md, ENVIRONMENT.md), Tools, Logs — et la liste des conversations de l'écran
 * principal avec eux (capture du 2026-12-09 20:42, déjà en 1.3.103).
 *
 * Le contrat, surface par surface, sur le même serveur simulé que la 1.3.102 : le Dashboard
 * dépose un cookie de session, **redémarre** (le cookie devient mort), et l'appel suivant doit
 * se réparer tout seul — cookie jeté, clé seule, **une** reprise, aucun avis. L'avis exact ne
 * sort que si la reprise est refusée aussi. La lecture des messages d'une session
 * ([ServeSessionMessages]) passe désormais par la même porte ; son contrat à elle reste le
 * silence (vide) quand la reprise échoue, parce que c'est un rattrapage, pas un écran.
 */
class DashboardSurfaceSessionRecoveryTest {

    private fun keyConfig(server: MockWebServer) = ServerConfig(
        id = "test-key-surfaces",
        baseUrl = server.url("/").toString(),
        serveBaseUrl = server.url("/").toString(),
        apiKey = "test-install-key",
    )

    /**
     * Le serveur de la panne. Avant le redémarrage, il sert et dépose le cookie ; après, tout
     * porteur du cookie mort est refusé en session expirée, et la clé seule passe.
     * [rejectFirstAfterRestart] sert la lecture des messages, qui ne porte pas de cookie :
     * chez elle, le refus post-redémarrage frappe la première tentative, quelle qu'elle soit.
     */
    private class SurfaceServer(
        private val alwaysExpired: Boolean = false,
        private val rejectFirstAfterRestart: Boolean = false,
    ) : Dispatcher() {
        val restarted = AtomicBoolean(false)
        val attempts = AtomicInteger()
        val retryHadDeadCookie = AtomicBoolean(true)
        val retryHadKey = AtomicBoolean(false)
        private val postRestartAttempts = AtomicInteger()

        private fun expired() = MockResponse().setResponseCode(401)
            .setBody("{\"reason\":\"invalid_or_expired_session\"}")

        private fun payload(path: String): String = when {
            path.contains("/messages") -> "{\"messages\":[{\"role\":\"assistant\",\"content\":\"reply while away\"}]}"
            path.startsWith("/api/sessions") -> "{\"sessions\":[{\"id\":\"s1\",\"title\":\"Hola\"}]}"
            path.startsWith("/api/plugins/kanban/") -> "{\"columns\":[{\"name\":\"triage\",\"tasks\":[{\"id\":\"t1\",\"title\":\"Card one\"}]}]}"
            path.startsWith("/api/fs/read-text") -> "{\"text\":\"memory body\"}"
            path.startsWith("/api/tools/toolsets") -> "{\"toolsets\":[{\"name\":\"core\",\"enabled\":true}]}"
            path.startsWith("/api/logs") -> "{\"lines\":[\"first line\",\"second line\"]}"
            else -> "{}"
        }

        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            if (path == "/auth/password-login") return MockResponse().setResponseCode(500)
            attempts.incrementAndGet()
            if (alwaysExpired) return expired()
            val cookie = request.getHeader("Cookie").orEmpty()
            if (!restarted.get()) {
                return MockResponse().setBody(payload(path))
                    .addHeader("Set-Cookie", "session=dead; Path=/")
            }
            val attempt = postRestartAttempts.incrementAndGet()
            if (cookie.contains("session=dead")) return expired()
            if (rejectFirstAfterRestart && attempt == 1) return expired()
            retryHadDeadCookie.set(cookie.contains("session=dead"))
            retryHadKey.set(request.getHeader("Authorization") == "Bearer test-install-key")
            return MockResponse().setBody(payload(path))
        }
    }

    /** Joue la panne sur un appel : un aller sain, le redémarrage, puis l'appel qui doit se réparer. */
    private fun <T> runSurface(
        server: MockWebServer,
        dispatcher: SurfaceServer,
        call: suspend () -> T,
    ): T = runBlocking {
        server.dispatcher = dispatcher
        call()
        assertEquals(1, dispatcher.attempts.get())
        dispatcher.restarted.set(true)
        val before = dispatcher.attempts.get()
        val result = call()
        assertEquals("one refused attempt + one recovered retry", 2, dispatcher.attempts.get() - before)
        assertFalse(dispatcher.retryHadDeadCookie.get())
        assertTrue(dispatcher.retryHadKey.get())
        result
    }

    private fun assertUnrecoverable(call: suspend () -> Unit) = runBlocking {
        val error = runCatching { call() }.exceptionOrNull()
        val http = error as TransportError.Http
        assertEquals(401, http.status)
        assertEquals(
            "Your session has expired. Sign in again in Settings.",
            http.userMessage(Locale.US),
        )
    }

    // — La liste des conversations de l'écran principal (`GET api/sessions`) —

    @Test fun conversationListRecoversFromDeadSession() {
        MockWebServer().use { server ->
            val dispatcher = SurfaceServer()
            val summaries = runSurface(server, dispatcher) {
                ServeSessionsApi(ServeClient(keyConfig(server))).summaries()
            }
            assertEquals(listOf("s1"), summaries.map { it.id })
        }
    }

    @Test fun conversationListShowsTheNoticeWhenRecoveryFails() {
        MockWebServer().use { server ->
            val dispatcher = SurfaceServer(alwaysExpired = true)
            server.dispatcher = dispatcher
            assertUnrecoverable { ServeSessionsApi(ServeClient(keyConfig(server))).summaries() }
            assertEquals(2, dispatcher.attempts.get())
        }
    }

    // — Kanban (`GET api/plugins/kanban/board`) —

    @Test fun kanbanBoardRecoversFromDeadSession() {
        MockWebServer().use { server ->
            val dispatcher = SurfaceServer()
            val board = runSurface(server, dispatcher) {
                ServeKanbanApi(ServeClient(keyConfig(server))).board()
            }
            assertEquals(listOf("Card one"), board.cards.map { it.title })
        }
    }

    @Test fun kanbanBoardShowsTheNoticeWhenRecoveryFails() {
        MockWebServer().use { server ->
            val dispatcher = SurfaceServer(alwaysExpired = true)
            server.dispatcher = dispatcher
            assertUnrecoverable { ServeKanbanApi(ServeClient(keyConfig(server))).board() }
            assertEquals(2, dispatcher.attempts.get())
        }
    }

    // — Les éditeurs de mémoire (`GET api/fs/read-text` : USER.md, MEMORY.md, SOUL.md…) —

    @Test fun memoryFileReadRecoversFromDeadSession() {
        MockWebServer().use { server ->
            val dispatcher = SurfaceServer()
            val file = runSurface(server, dispatcher) {
                ServeFilesApi(ServeClient(keyConfig(server))).readText("MEMORY.md")
            }
            assertEquals("memory body", file.text)
        }
    }

    @Test fun memoryFileReadShowsTheNoticeWhenRecoveryFails() {
        MockWebServer().use { server ->
            val dispatcher = SurfaceServer(alwaysExpired = true)
            server.dispatcher = dispatcher
            assertUnrecoverable { ServeFilesApi(ServeClient(keyConfig(server))).readText("MEMORY.md") }
            assertEquals(2, dispatcher.attempts.get())
        }
    }

    // — Tools (`GET api/tools/toolsets`) —

    @Test fun toolsetsRecoverFromDeadSession() {
        MockWebServer().use { server ->
            val dispatcher = SurfaceServer()
            val toolsets = runSurface(server, dispatcher) {
                ServeToolsetsApi(ServeClient(keyConfig(server))).toolsets()
            }
            assertEquals(listOf("core"), toolsets.map { it.name })
        }
    }

    @Test fun toolsetsShowTheNoticeWhenRecoveryFails() {
        MockWebServer().use { server ->
            val dispatcher = SurfaceServer(alwaysExpired = true)
            server.dispatcher = dispatcher
            assertUnrecoverable { ServeToolsetsApi(ServeClient(keyConfig(server))).toolsets() }
            assertEquals(2, dispatcher.attempts.get())
        }
    }

    // — Logs (`GET api/logs`) —

    @Test fun logsRecoverFromDeadSession() {
        MockWebServer().use { server ->
            val dispatcher = SurfaceServer()
            val lines = runSurface(server, dispatcher) {
                ServeGatewayApi(ServeClient(keyConfig(server))).logs()
            }
            assertEquals(listOf("first line", "second line"), lines.map { it.text })
        }
    }

    @Test fun logsShowTheNoticeWhenRecoveryFails() {
        MockWebServer().use { server ->
            val dispatcher = SurfaceServer(alwaysExpired = true)
            server.dispatcher = dispatcher
            assertUnrecoverable { ServeGatewayApi(ServeClient(keyConfig(server))).logs() }
            assertEquals(2, dispatcher.attempts.get())
        }
    }

    // — Les messages d'une session (`GET api/sessions/{id}/messages`), la lecture en direct —

    @Test fun sessionMessagesRecoverThroughTheSharedDoor() = runBlocking {
        MockWebServer().use { server ->
            val dispatcher = SurfaceServer(rejectFirstAfterRestart = true)
            server.dispatcher = dispatcher
            val messages = ServeSessionMessages(keyConfig(server))
            assertEquals("reply while away", messages.rows("conv1").single().text)
            dispatcher.restarted.set(true)
            val before = dispatcher.attempts.get()
            assertEquals("reply while away", messages.rows("conv1").single().text)
            assertEquals("one refused attempt + one recovered retry", 2, dispatcher.attempts.get() - before)
        }
    }

    @Test fun sessionMessagesStaySilentWhenRecoveryFails() = runBlocking {
        MockWebServer().use { server ->
            val dispatcher = SurfaceServer(alwaysExpired = true)
            server.dispatcher = dispatcher
            val rows = ServeSessionMessages(keyConfig(server)).rows("conv1")
            assertTrue(rows.isEmpty())
            assertEquals(2, dispatcher.attempts.get())
        }
    }
}
