package com.onyx.app

import com.onyx.app.push.PairingLink
import com.onyx.app.push.PluginCommands
import com.onyx.app.push.PluginOffer
import com.onyx.app.push.PushCrypto
import com.onyx.app.push.RelayClient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le contrat d'appairage, côté téléphone : la lecture des codes et des offres, et les corps
 * que le relais attend — tels que son README les épelle (« App-side registration contract »).
 */
class PushPairingFlowTest {

    private val keyB64u = "j0DFrbaPJWJK5bIU6nZ6bslNgp09e14a0bpvPiE4KF8"
    private val ownRelay = "https://redde-push.tucasa-solar.xyz"

    @Test
    fun `un lien complet se lit, avec son relais`() {
        val link = PairingLink.parse(
            "https://hermes.example/connect#push=$keyB64u&relay=https%3A%2F%2Fredde-push.tucasa-solar.xyz",
        )!!
        assertEquals(keyB64u, link.publicKeyB64u)
        assertEquals(ownRelay, link.relay)
    }

    @Test
    fun `un lien sans relais prend celui de ce deploiement`() {
        val link = PairingLink.parse("redde://connect?push=$keyB64u")!!
        assertEquals(ownRelay, link.relay)
        val bare = PairingLink.parse(keyB64u)!!
        assertEquals(keyB64u, bare.publicKeyB64u)
        assertEquals(ownRelay, bare.relay)
    }

    @Test
    fun `le relais public de la reference n'est jamais pris`() {
        val link = PairingLink.parse(
            "https://hermes.example/connect#push=$keyB64u&relay=https%3A%2F%2Fredde-push.goosehouse.org",
        )!!
        assertEquals(ownRelay, link.relay)
    }

    @Test
    fun `un texte sans cle utilisable est refuse`() {
        assertNull(PairingLink.parse(""))
        assertNull(PairingLink.parse("https://example.com/connect"))
        assertNull(PairingLink.parse("https://example.com/connect#push=abc"))
        assertNull(PairingLink.parse("bonjour"))
    }

    @Test
    fun `l'offre du greffon se lit, et seulement elle`() {
        // La ligne réelle du greffon 1.62.0 : quatre mots, le rendez-vous se dérive de la clé.
        val offer = PluginOffer.parse("redde-push offer $keyB64u $ownRelay")!!
        assertEquals(keyB64u, offer.publicKeyB64u)
        assertEquals("45178c46725bbf53272efb845dfb22e3", offer.rendezvous)
        assertEquals(ownRelay, offer.relay)
        assertNull(PluginOffer.parse("redde-push offer $keyB64u"))
        assertNull(PluginOffer.parse("redde-push paired studio"))
        assertNull(PluginOffer.parse("redde-push offer abc $ownRelay"))
        assertNull(PluginOffer.parse("redde-push offer $keyB64u 45178c46725bbf53272efb845dfb22e3 $ownRelay"))
    }

    @Test
    fun `les lignes du greffon se reconnaissent`() {
        assertEquals("studio", PluginCommands.pairedHost("redde-push paired studio"))
        assertNull(PluginCommands.pairedHost("redde-push offer x"))
        assertEquals(
            "that pairing code is not the one this Hermes is waiting for",
            PluginCommands.refusal("redde-push refused: that pairing code is not the one this Hermes is waiting for"),
        )
        assertNull(PluginCommands.refusal("redde-push paired studio"))
    }

    private fun body(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject
    private fun JsonObject.field(name: String): String = getValue(name).jsonPrimitive.content

    @Test
    fun `le corps d'enregistrement est celui du contrat`() {
        val body = body(RelayClient.registrationBody("token-123", "s3cret", "com.onyx.app"))
        assertEquals("token-123", body.field("token"))
        assertEquals("android", body.field("platform"))
        assertEquals("prod", body.field("env"))
        assertEquals("com.onyx.app", body.field("topic"))
        // Le secret ne voyage jamais : seulement son SHA-256.
        assertEquals(
            PushCrypto.sha256Hex("s3cret".toByteArray(Charsets.UTF_8)),
            body.field("auth"),
        )
        assertTrue(body.field("auth").matches(Regex("[0-9a-f]{64}")))
    }

    @Test
    fun `le corps de reponse d'appairage porte la cle et la boite`() {
        val body = body(RelayClient.pairingAnswerBody("PUB", "BOX"))
        assertEquals("PUB", body.field("pub"))
        assertEquals("BOX", body.field("box"))
    }

    @Test
    fun `le rendez-vous d'un code est celui de sa cle`() {
        // Le slot où la réponse se dépose dérive de la clé du greffon, comme le greffon l'attend.
        val offered = PushCrypto.b64uDecode(keyB64u)!!
        assertEquals("45178c46725bbf53272efb845dfb22e3", PushCrypto.rendezvousId(offered))
    }
}
