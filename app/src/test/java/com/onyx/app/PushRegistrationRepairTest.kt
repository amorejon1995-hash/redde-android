package com.onyx.app

import com.onyx.app.push.PushPairing
import com.onyx.app.push.pairingBoxJson
import com.onyx.app.push.shouldRepairPairing
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The registration, repaired (1.3.120, error #28).** The first real registration —
 * the 1.3.119's pair-on-open — landed in the plugin's device store wrong: the plugin
 * only knew Apple kinds, so a Galaxy was filed as an iPhone, and its copy of the
 * registration carried no push token at all. These tests pin the phone's half of the
 * fix: the sealed box now files the token under the real platform, a pairing made
 * before that is recognised as unrepaired, and the repair is attempted on open —
 * once per launch, only with a connection that can pair.
 */
class PushRegistrationRepairTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun body(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject
    private fun JsonObject.field(name: String): String? = get(name)?.jsonPrimitive?.content

    @Test
    fun `la boite scellee declare android et le jeton push`() {
        val box = body(pairingBoxJson("dev-1", "s3cret", "Alfredo's S24+", "fcm-token-123"))
        assertEquals("dev-1", box.field("id"))
        assertEquals("s3cret", box.field("send"))
        assertEquals("Alfredo's S24+", box.field("name"))
        assertEquals("android", box.field("kind"))
        assertEquals("fcm-token-123", box.field("token"))
    }

    @Test
    fun `sans jeton, la boite n'en invente pas`() {
        assertNull(body(pairingBoxJson("dev-1", "s3cret", "Phone", null)).field("token"))
        assertNull(body(pairingBoxJson("dev-1", "s3cret", "Phone", "")).field("token"))
        assertEquals("android", body(pairingBoxJson("dev-1", "s3cret", "Phone", null)).field("kind"))
    }

    @Test
    fun `la reparation se tente a l'ouverture, une fois, avec de quoi appairer`() {
        assertTrue(shouldRepairPairing(hasCredentials = true, tokenFiled = false, attempted = false))
        assertFalse(shouldRepairPairing(hasCredentials = true, tokenFiled = true, attempted = false))
        assertFalse(shouldRepairPairing(hasCredentials = false, tokenFiled = false, attempted = false))
        assertFalse(shouldRepairPairing(hasCredentials = true, tokenFiled = false, attempted = true))
    }

    @Test
    fun `un echec faute de plugin est retenu entre les ouvertures`() {
        // 1.3.122, the minor of #36 (Claude's counter-review of the 1.3.120):
        // the repair that found no plugin on the server is remembered across
        // launches, so a later opening does not run the same doomed repair
        // again — the per-launch `attempted` alone let every cold start try.
        assertFalse(
            shouldRepairPairing(
                hasCredentials = true, tokenFiled = false, attempted = false, rememberedMiss = true,
            ),
        )
        // Without the memory, the same opening repairs as before.
        assertTrue(
            shouldRepairPairing(
                hasCredentials = true, tokenFiled = false, attempted = false, rememberedMiss = false,
            ),
        )
    }

    @Test
    fun `un appairage d'avant le jeton se relit comme non repare`() {
        // The shape the 1.3.119 wrote: no `tokenFiled` in the stored JSON at all.
        val stored = """[{"id":"dev-1","send":"s3cret","noteKey":"a2V5","relay":"https://redde-push.tucasa-solar.xyz","host":"studio","serverId":"srv","accepted":true,"confirmed":true,"pairedAt":1797125350}]"""
        val pairings = json.decodeFromString(ListSerializer(PushPairing.serializer()), stored)
        assertEquals(1, pairings.size)
        assertFalse(pairings[0].tokenFiled)
    }

    @Test
    fun `un appairage repare garde sa marque au stockage`() {
        val pairing = PushPairing(
            id = "dev-1", send = "s3cret", noteKey = "a2V5",
            relay = "https://redde-push.tucasa-solar.xyz", serverId = "srv", tokenFiled = true,
        )
        val stored = json.encodeToString(ListSerializer(PushPairing.serializer()), listOf(pairing))
        val back = json.decodeFromString(ListSerializer(PushPairing.serializer()), stored)
        assertTrue(back[0].tokenFiled)
    }
}
