package com.onyx.app.ui.design

import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.Transport
import com.onyx.app.data.net.ChatCompletionsClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Le chemin réellement servi** par le serveur du propriétaire — modèle réel, pas compagnon.
 *
 * Avant la 1.3.107, ce verrou protégeait la prémisse du compagnon Onyx (« il ne sert que
 * `/v1/…` et `/api/…` ; `/p/<profil>` part au tableau de bord → `405` »). Mesuré sur le
 * serveur réel le 2026-12-10, c'est faux aux deux bouts :
 *
 *  * le tunnel du propriétaire route `/p/<profil>/v1/.*` vers le serveur API de la
 *    passerelle, et la **clé du serveur** y est acceptée (les profils portent la même clé) :
 *    `POST /p/helper-a/v1/chat/completions` → `200` avec réponse réelle ;
 *  * en mode « une clé », le canal RPC du tableau de bord ne peut **pas** naître : sa porte
 *    refuse la clé en Bearer (`POST /api/auth/ws-ticket` → `401
 *    invalid_or_expired_session`). Forcer ce canal sans mot de passe condamnait chaque
 *    envoi de profil à un `401` (erreur #11 du projet Redde).
 *
 * Le verrou, désormais : un tour de bot sur profil nommé part par le canal que le serveur
 * réel sert **avec l'identité dont dispose l'entrée** — `/p/<profil>/v1/chat/completions`
 * en « une clé », le RPC du tableau de bord (qui porte `profile`) en mode mot de passe —
 * et la base partagée ne porte jamais le préfixe (les lectures de session en ont besoin nue).
 */
class ProfileBotPathServedLockTest {

    private fun serveur(profil: String = "") = ServerConfig(
        id = "default",
        name = "Redde",
        baseUrl = "http://10.0.2.2:8890",
        serveBaseUrl = "http://10.0.2.2:8890",
        apiKey = "cle-du-serveur",
        hermesProfile = profil,
        transport = Transport.HERMES_SESSIONS,
    )

    /** Le chemin du tour, **exactement** tel qu'il part : l'adresse que le client `/v1` construit. */
    private fun cheminDuTour(bot: String?): String =
        ChatCompletionsClient.chatCompletionsUrl(ProfileInForce.appliedTo(serveur(), bot))
            .removePrefix("http://10.0.2.2:8890")

    @Test
    fun `en une cle le tour d un bot part sur la route de profil que la passerelle sert`() {
        for (bot in listOf("coder", "qa-tester", "scout", "kilo")) {
            val chemin = cheminDuTour(bot)
            assertEquals(
                "$bot : le tour doit partir sur `POST /p/$bot/v1/chat/completions` — la route " +
                    "que le tunnel du propriétaire sert avec la clé du serveur",
                "/p/$bot/v1/chat/completions",
                chemin,
            )
        }
    }

    @Test
    fun `en une cle le profil est porte par l adresse du tour jamais par la base`() {
        val config = ProfileInForce.appliedTo(serveur(), "coder")
        assertEquals(Transport.CHAT_COMPLETIONS, config.transport)
        assertEquals("coder", config.effectiveProfile)
        assertEquals("http://10.0.2.2:8890", config.apiBaseUrl)
        assertTrue(
            ChatCompletionsClient.chatCompletionsUrl(config)
                .endsWith("/p/coder/v1/chat/completions"),
        )
    }

    @Test
    fun `en mode mot de passe le profil est porte par le canal RPC`() {
        val avecMotDePasse = serveur().copy(serveUsername = "alfredo", servePassword = "secret")
        val config = ProfileInForce.appliedTo(avecMotDePasse, "coder")
        // Le RPC du tableau de bord porte `profile` dans ses paramètres (session.create,
        // session.resume, prompt.submit…) : c'est le canal complet quand la session peut
        // s'ouvrir par identifiant/mot de passe.
        assertEquals(
            "coder : avec un mot de passe, le tour doit passer par le canal qui porte " +
                "`profile` (RPC du tableau de bord)",
            Transport.HERMES_SERVE,
            config.transport,
        )
        assertEquals("coder", config.effectiveProfile)
    }

    @Test
    fun `le bot principal ne change pas le transport et ne prefixe rien`() {
        val config = ProfileInForce.appliedTo(serveur(), "")
        assertEquals(null, config.effectiveProfile)
        assertEquals(Transport.HERMES_SESSIONS, config.transport)
        assertEquals(
            "/v1/chat/completions",
            ChatCompletionsClient.chatCompletionsUrl(config).removePrefix("http://10.0.2.2:8890"),
        )
    }
}
