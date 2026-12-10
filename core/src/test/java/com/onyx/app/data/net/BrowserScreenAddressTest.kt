package com.onyx.app.data.net

import com.onyx.app.data.model.ServerConfig
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

/**
 * **L'adresse du flux navigateur se normalise comme toutes les autres** (Redde 1.3.107,
 * vu au banc bench35svc) : une adresse de Dashboard saisie **sans schéma**
 * (`127.0.0.1:8890`) faisait mourir l'écran sur « The browser stopped: address » —
 * `BrowserScreenClient` lisait le champ brut et `webSocketUrl` rendait `null` — alors
 * que le relais répondait et que tout le reste de l'app normalise cette même adresse
 * (`ServerConfig.serveBase`). Le verrou : le client construit son URL depuis l'adresse
 * normalisée, donc la connexion **part** (elle peut échouer ensuite sur le réseau, mais
 * plus jamais sur « address »).
 */
class BrowserScreenAddressTest {

    private fun client(serveBaseUrl: String, baseUrl: String = ""): Pair<BrowserScreenClient, AtomicReference<String?>> {
        val closed = AtomicReference<String?>("unset")
        val client = BrowserScreenClient(
            server = ServerConfig(
                id = "test-browser-address",
                baseUrl = baseUrl,
                serveBaseUrl = serveBaseUrl,
                apiKey = "cle",
            ),
            onFrame = {},
            onLease = {},
            onRefused = { _, _ -> },
            onClosed = { closed.set(it) },
        )
        return client to closed
    }

    @Test fun schemelessDashboardAddressStillBuildsTheSocketUrl() {
        val (client, closed) = client("127.0.0.1:1")
        assertTrue(
            "une adresse sans schéma doit partir, pas mourir sur « address »",
            client.connect("ticket-de-test"),
        )
        assertNotEquals("address", closed.get())
        client.close()
    }

    @Test fun fullHttpsAddressStillBuildsTheSocketUrl() {
        val (client, _) = client("https://example.invalid")
        assertTrue(client.connect("ticket-de-test"))
        client.close()
    }

    @Test fun blankAddressIsTheOnlyAddressFailure() {
        val (client, closed) = client("", "")
        assertFalse(client.connect("ticket-de-test"))
        assertEquals("address", closed.get())
    }
}
