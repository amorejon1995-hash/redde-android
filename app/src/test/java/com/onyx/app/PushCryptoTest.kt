package com.onyx.app

import com.onyx.app.push.PushCrypto
import com.onyx.app.push.toHex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The push cryptography against the plugin's own vectors (produced by `core.py`, pinned in
 * the reference's `PushTests`): X25519, the HKDF derivation, the key id, the rendezvous slot
 * and both sealed forms must agree byte for byte, or no note will ever open.
 */
class PushCryptoTest {

    private val pluginPrivate = ByteArray(32) { it.toByte() }
    private val phonePrivate = ByteArray(32) { (it + 32).toByte() }

    private val offeredB64u = "j0DFrbaPJWJK5bIU6nZ6bslNgp09e14a0bpvPiE4KF8"
    private val answeredB64u = "NYBy1jZYgNGu6jKa35EhODhR7SGijjt16WXQ0s0WYlQ"
    private val noteKeyHex = "cad4112e909263b723613b895715fabcce5c9d1f2a55284ecccfd66d5abd4c51"
    private val boxKeyHex = "4568438b3839ff1bc281370fb9bd943edc872677c7abaff81c0795db2ea633e1"

    private fun hex(text: String): ByteArray =
        ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    @Test
    fun `les cles publiques sont celles du greffon`() {
        assertEquals(offeredB64u, PushCrypto.b64uEncode(PushCrypto.publicKey(pluginPrivate)))
        assertEquals(answeredB64u, PushCrypto.b64uEncode(PushCrypto.publicKey(phonePrivate)))
    }

    @Test
    fun `le secret partage et la derivation tombent sur les vecteurs`() {
        val offered = PushCrypto.b64uDecode(offeredB64u)!!
        val answered = PushCrypto.b64uDecode(answeredB64u)!!
        val sharedA = PushCrypto.sharedSecret(pluginPrivate, answered)
        val sharedB = PushCrypto.sharedSecret(phonePrivate, offered)
        assertArrayEquals(sharedA, sharedB)
        val (noteKey, boxKey) = PushCrypto.deriveKeys(sharedA, offered, answered)
        assertEquals(noteKeyHex, noteKey.toHex())
        assertEquals(boxKeyHex, boxKey.toHex())
        assertEquals("45178c46725bbf53272efb845dfb22e3", PushCrypto.rendezvousId(offered))
        assertEquals("ae202bee", PushCrypto.keyId(noteKey).toHex())
    }

    @Test
    fun `la note scellee du greffon s'ouvre`() {
        val payload = "riAr7gcHBwcHBwcHBwcHB5XtQB18k8wLkb6EI7GxAo+pJKgpKO/vLbTOXDSqgIbsR+P5sxa1pSOLV8Ub6F3zCst82T7z4RXapXOswQWO7V4f7Y+tDMP4evQUERsSDxUg05If2LCUEpATsir0/C6EWKXnKKkLpGOu8QO7KP20rSQF7pVmX7wOtt264A2pLfXCYd/voFRUlFYwiamZBh9iBcTQOXS66E+DqQxTtifc9S2Rq0XPHBI="
        val sealed = PushCrypto.b64Decode(payload)!!
        val noteKey = hex(noteKeyHex)
        assertArrayEquals(PushCrypto.keyId(noteKey), sealed.copyOfRange(0, 4))
        val plain = PushCrypto.open(noteKey, sealed.copyOfRange(4, sealed.size), "dev-test-0001".toByteArray())
        assertNotNull(plain)
        assertEquals(
            "{\"v\":1,\"k\":\"reply\",\"at\":1791330000,\"n\":\"studio\",\"s\":\"20261006_101500_ab12cd\"," +
                "\"t\":\"Nightly build\",\"b\":\"The build is **green**.\\n\\nAll 381 tests pass.\"}",
            String(plain!!, Charsets.UTF_8),
        )
    }

    @Test
    fun `le scellement a nonce fixe reproduit la note du greffon`() {
        val noteKey = hex(noteKeyHex)
        val json = "{\"v\":1,\"k\":\"reply\",\"at\":1791330000,\"n\":\"studio\",\"s\":\"20261006_101500_ab12cd\"," +
            "\"t\":\"Nightly build\",\"b\":\"The build is **green**.\\n\\nAll 381 tests pass.\"}"
        val sealed = PushCrypto.seal(
            noteKey,
            json.toByteArray(Charsets.UTF_8),
            "dev-test-0001".toByteArray(Charsets.UTF_8),
            nonce = ByteArray(12) { 0x07 },
        )
        val whole = PushCrypto.keyId(noteKey) + sealed
        assertEquals(
            "riAr7gcHBwcHBwcHBwcHB5XtQB18k8wLkb6EI7GxAo+pJKgpKO/vLbTOXDSqgIbsR+P5sxa1pSOLV8Ub6F3zCst82T7z4RXapXOswQWO7V4f7Y+tDMP4evQUERsSDxUg05If2LCUEpATsir0/C6EWKXnKKkLpGOu8QO7KP20rSQF7pVmX7wOtt264A2pLfXCYd/voFRUlFYwiamZBh9iBcTQOXS66E+DqQxTtifc9S2Rq0XPHBI=",
            PushCrypto.b64Encode(whole),
        )
    }

    @Test
    fun `la boite d'appairage du greffon s'ouvre et se referme`() {
        val boxKey = hex(boxKeyHex)
        val boxB64u = "BwcHBwcHBwcHBwcHbUcsrX4qX7YAQONRQa866RdxGZ9XIMcq2b2M8GZOu3yE1Wry7tpE4H87VWuPWmBCMn8SJZs5Lcw-N2jSGmIHm1l31twhzlfKMflwHwxrkJE1"
        val sealed = PushCrypto.b64uDecode(boxB64u)!!
        val plain = PushCrypto.open(boxKey, sealed, "redde-push pairing".toByteArray(Charsets.UTF_8))
        assertNotNull(plain)
        // The plugin's JSON carries Python's separators (a space after ':' and ',').
        assertEquals(
            "{\"id\": \"dev-test-0001\", \"send\": \"send-key\", \"name\": \"Test phone\"}",
            String(plain!!, Charsets.UTF_8),
        )
        val resealed = PushCrypto.seal(
            boxKey,
            plain,
            "redde-push pairing".toByteArray(Charsets.UTF_8),
            nonce = ByteArray(12) { 0x07 },
        )
        assertEquals(boxB64u, PushCrypto.b64uEncode(resealed))
    }

    @Test
    fun `un mauvais aad ou une mauvaise cle n'ouvre rien`() {
        val noteKey = hex(noteKeyHex)
        val sealed = PushCrypto.seal(noteKey, "secret".toByteArray(), "dev-test-0001".toByteArray())
        assertNull(PushCrypto.open(noteKey, sealed, "dev-other".toByteArray()))
        assertNull(PushCrypto.open(hex(boxKeyHex), sealed, "dev-test-0001".toByteArray()))
        assertNotNull(PushCrypto.open(noteKey, sealed, "dev-test-0001".toByteArray()))
    }

    @Test
    fun `les resumes sont ceux du greffon`() {
        assertEquals("17f69ae2697b61fd", PushCrypto.digestOf("rm -rf build"))
        assertEquals("d20c97f7d0825f2f", PushCrypto.digestOf("git push --force origin main"))
        assertEquals("3d490b0dae41032b", PushCrypto.digestOf("echo \"héllo\" && rm -rf ~/tmp"))
        assertEquals("54e912433ad05e6b", PushCrypto.digestOf("Which branch should I deploy?"))
    }
}
