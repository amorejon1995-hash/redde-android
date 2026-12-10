package com.onyx.app.data.net

import com.onyx.app.data.model.ChatRequest
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.Transport
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/**
 * **La route de profil du transport `/v1` et l'avis de clé manquante** (Redde 1.3.107,
 * erreur #11) — modèle du serveur réel du propriétaire, mesuré le 2026-12-10 :
 *
 *  * `POST /p/helper-a/v1/chat/completions` avec la clé du serveur → `200`, réponse
 *    réelle : le préfixe **est** la route de profil du serveur API ;
 *  * le même tour sans préfixe tombe dans le profil principal (`agent:main` au journal),
 *    l'en-tête `X-Hermes-Profile` ne route pas ;
 *  * une entrée Hermes sans clé enregistrée envoyait le tour sans identité et l'écran ne
 *    montrait que le `401` générique — désormais l'app dit la vérité avant de partir :
 *    « aucune clé enregistrée ».
 */
class ChatCompletionsProfileRouteTest {

    private fun config(
        profile: String = "",
        key: String = "cle-du-serveur",
        transport: Transport = Transport.CHAT_COMPLETIONS,
        serveFields: Boolean = true,
    ) = ServerConfig(
        id = "test-profile-route",
        baseUrl = "http://10.0.2.2:8890",
        serveBaseUrl = if (serveFields) "http://10.0.2.2:8890" else "",
        serveUsername = if (serveFields) "alfredo" else "",
        apiKey = key,
        hermesProfile = profile,
        transport = transport,
    )

    @Test fun profileTurnTakesThePrefixedRoute() {
        assertEquals(
            "http://10.0.2.2:8890/p/helper-a/v1/chat/completions",
            ChatCompletionsClient.chatCompletionsUrl(config(profile = "helper-a")),
        )
    }

    @Test fun defaultProfileKeepsTheBareRoute() {
        assertEquals(
            "http://10.0.2.2:8890/v1/chat/completions",
            ChatCompletionsClient.chatCompletionsUrl(config()),
        )
        assertEquals(
            "http://10.0.2.2:8890/v1/chat/completions",
            ChatCompletionsClient.chatCompletionsUrl(config(profile = "default")),
        )
    }

    @Test fun rpcTransportNeverTakesThePrefix() {
        // Le canal RPC porte le profil dans ses paramètres ; cette adresse-ci ne sert
        // qu'aux transports `/v1`.
        assertEquals(
            "http://10.0.2.2:8890/v1/chat/completions",
            ChatCompletionsClient.chatCompletionsUrl(
                config(profile = "helper-a", transport = Transport.HERMES_SERVE),
            ),
        )
    }

    /** #11 : entrée Hermes sans clé → l'avis véridique, avant tout appel réseau. */
    @Test fun hermesEntryWithoutKeyNamesTheMissingKey() = runBlocking {
        val client = ChatCompletionsClient(config(key = ""))
        val error = runCatching {
            client.stream(ChatRequest(history = emptyList())).first()
        }.exceptionOrNull()
        assertTrue("attendu MissingApiKey, obtenu $error", error is TransportError.MissingApiKey)
        assertEquals(
            "No API key is saved. Add one in Settings.",
            (error as TransportError).userMessage(java.util.Locale.US),
        )
    }

    /** Un serveur `/v1` générique sans champ Dashboard garde son comportement sans clé. */
    @Test fun genericServerWithoutKeyIsNotBlockedByTheGuard() = runBlocking {
        val client = ChatCompletionsClient(
            config(key = "", serveFields = false).copy(baseUrl = "http://127.0.0.1:1"),
        )
        val error = runCatching {
            client.stream(ChatRequest(history = emptyList())).first()
        }.exceptionOrNull()
        assertFalse(
            "un serveur générique ne doit pas recevoir l'avis Hermes : $error",
            error is TransportError.MissingApiKey,
        )
    }
}
