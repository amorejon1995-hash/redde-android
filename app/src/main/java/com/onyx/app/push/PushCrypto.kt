package com.onyx.app.push

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The redde-push cryptography, byte for byte the plugin's (`core.py` of the `redde-push`
 * companion plugin): X25519 key agreement, HKDF-SHA256 key derivation, AES-256-GCM sealing.
 *
 * X25519 is implemented over [BigInteger] (RFC 7748 Montgomery ladder) instead of a JCA
 * provider: Android only ships an XDH provider from API 29 and this app still runs on 26,
 * and a provider-free ladder behaves identically on the phone and in the JVM unit tests —
 * the plugin's own test vectors (see `PushCryptoTest`) pin every step.
 */
object PushCrypto {

    // -- X25519 (RFC 7748) -----------------------------------------------------

    private val FIELD: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A24: BigInteger = BigInteger.valueOf(121665)
    private val BASE_POINT: ByteArray = ByteArray(32).also { it[0] = 9 }

    /** A fresh 32-byte private key (clamping happens inside the ladder, as in the plugin). */
    fun generatePrivateKey(random: SecureRandom = SecureRandom()): ByteArray =
        ByteArray(32).also { random.nextBytes(it) }

    /** The public key belonging to [privateKey]. */
    fun publicKey(privateKey: ByteArray): ByteArray = x25519(privateKey, BASE_POINT)

    /** The shared secret with the peer's [publicKey]. */
    fun sharedSecret(privateKey: ByteArray, publicKey: ByteArray): ByteArray =
        x25519(privateKey, publicKey)

    private fun x25519(scalarBytes: ByteArray, uBytes: ByteArray): ByteArray {
        val k = decodeScalar(scalarBytes)
        val x1 = decodeU(uBytes)
        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = x1
        var z3 = BigInteger.ONE
        var swap = 0
        for (t in 254 downTo 0) {
            val bit = if (k.testBit(t)) 1 else 0
            swap = swap xor bit
            if (swap == 1) {
                val tx = x2; x2 = x3; x3 = tx
                val tz = z2; z2 = z3; z3 = tz
            }
            swap = bit
            val a = (x2 + z2).mod(FIELD)
            val aa = a.multiply(a).mod(FIELD)
            val b = (x2 - z2).mod(FIELD)
            val bb = b.multiply(b).mod(FIELD)
            val e = (aa - bb).mod(FIELD)
            val c = (x3 + z3).mod(FIELD)
            val d = (x3 - z3).mod(FIELD)
            val da = d.multiply(a).mod(FIELD)
            val cb = c.multiply(b).mod(FIELD)
            val sum = (da + cb).mod(FIELD)
            val diff = (da - cb).mod(FIELD)
            x3 = sum.multiply(sum).mod(FIELD)
            z3 = x1.multiply(diff.multiply(diff).mod(FIELD)).mod(FIELD)
            x2 = aa.multiply(bb).mod(FIELD)
            z2 = e.multiply((aa + A24.multiply(e)).mod(FIELD)).mod(FIELD)
        }
        if (swap == 1) {
            val tx = x2; x2 = x3; x3 = tx
            val tz = z2; z2 = z3; z3 = tz
        }
        // z2^(p-2): the inverse, and 0 when z2 is 0 (a degenerate peer key) instead of a throw —
        // the seal/open steps then fail on their own, as the plugin's zero-check makes them.
        val result = x2.multiply(z2.modPow(FIELD.subtract(BigInteger.TWO), FIELD)).mod(FIELD)
        return encodeU(result)
    }

    /** The scalar with RFC 7748 clamping applied, read little-endian. */
    private fun decodeScalar(bytes: ByteArray): BigInteger {
        val k = bytes.copyOf(32)
        k[0] = (k[0].toInt() and 248).toByte()
        k[31] = (k[31].toInt() and 127).toByte()
        k[31] = (k[31].toInt() or 64).toByte()
        return littleEndian(k)
    }

    /** A field element read little-endian, the top bit masked off as the RFC requires. */
    private fun decodeU(bytes: ByteArray): BigInteger {
        val u = bytes.copyOf(32)
        u[31] = (u[31].toInt() and 127).toByte()
        return littleEndian(u)
    }

    private fun littleEndian(bytes: ByteArray): BigInteger {
        var value = BigInteger.ZERO
        for (i in bytes.indices) {
            value = value.or(BigInteger.valueOf(bytes[i].toLong() and 0xFF).shiftLeft(8 * i))
        }
        return value
    }

    private fun encodeU(value: BigInteger): ByteArray {
        val out = ByteArray(32)
        var rest = value
        for (i in out.indices) {
            out[i] = rest.and(BigInteger.valueOf(0xFF)).toInt().toByte()
            rest = rest.shiftRight(8)
        }
        return out
    }

    // -- Hashing and derivation (the plugin's exact constructions) --------------

    fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    fun sha256Hex(data: ByteArray): String = sha256(data).toHex()

    /** `digest(text)` in the plugin: the first 16 hex digits of the text's SHA-256. */
    fun digestOf(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8)).substring(0, 16)

    /** The rendezvous slot a pairing code names: where a phone leaves its answer. */
    fun rendezvousId(publicKey: ByteArray): String =
        sha256Hex("redde-push rendezvous v1".toByteArray(Charsets.UTF_8) + publicKey).substring(0, 32)

    /** The 4-byte key id stamped on every sealed note, so a phone finds its key. */
    fun keyId(key: ByteArray): ByteArray =
        sha256("redde-push key id".toByteArray(Charsets.UTF_8) + key).copyOf(4)

    /** HKDF-SHA256 (RFC 5869), extract then expand. */
    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val realSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val prk = hmacSha256(realSalt, ikm)
        val out = ByteArray(length)
        var previous = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            previous = hmacSha256(prk, previous + info + byteArrayOf(counter.toByte()))
            val take = minOf(previous.size, length - offset)
            previous.copyInto(out, offset, 0, take)
            offset += take
            counter++
        }
        return out
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    /** The two keys a pairing derives: (note key, box key), 32 bytes each. */
    fun deriveKeys(shared: ByteArray, offered: ByteArray, answered: ByteArray): Pair<ByteArray, ByteArray> {
        val okm = hkdfSha256(
            ikm = shared,
            salt = offered + answered,
            info = "redde-push v1".toByteArray(Charsets.UTF_8),
            length = 64,
        )
        return okm.copyOfRange(0, 32) to okm.copyOfRange(32, 64)
    }

    // -- AES-256-GCM sealing -----------------------------------------------------

    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128

    /** `nonce ‖ ciphertext‖tag`, the plugin's `seal`. The nonce is random unless pinned (tests). */
    fun seal(key: ByteArray, plaintext: ByteArray, aad: ByteArray, nonce: ByteArray? = null): ByteArray {
        val realNonce = nonce ?: ByteArray(NONCE_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, realNonce))
        cipher.updateAAD(aad)
        return realNonce + cipher.doFinal(plaintext)
    }

    /** Opens a sealed blob; null when the key, the AAD or the bytes do not agree. */
    fun open(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray? {
        if (sealed.size <= NONCE_BYTES) return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key, "AES"),
                GCMParameterSpec(TAG_BITS, sealed.copyOfRange(0, NONCE_BYTES)),
            )
            cipher.updateAAD(aad)
            cipher.doFinal(sealed.copyOfRange(NONCE_BYTES, sealed.size))
        } catch (error: Exception) {
            null
        }
    }

    // -- Encodings ----------------------------------------------------------------

    /** Base64url without padding — the form keys and boxes travel in. */
    fun b64uEncode(data: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(data)

    /** Base64url, padded or not. Null when the text is not base64url at all. */
    fun b64uDecode(text: String): ByteArray? = try {
        Base64.getUrlDecoder().decode(text.trim())
    } catch (error: IllegalArgumentException) {
        null
    }

    /** Plain base64 — the form sealed notes travel in. */
    fun b64Encode(data: ByteArray): String = Base64.getEncoder().encodeToString(data)

    fun b64Decode(text: String): ByteArray? = try {
        Base64.getDecoder().decode(text.trim())
    } catch (error: IllegalArgumentException) {
        null
    }
}

/** Lowercase hex, the plugin's spelling for digests and rendezvous ids. */
fun ByteArray.toHex(): String {
    val digits = "0123456789abcdef"
    val out = StringBuilder(size * 2)
    for (byte in this) {
        out.append(digits[(byte.toInt() shr 4) and 0xF])
        out.append(digits[byte.toInt() and 0xF])
    }
    return out.toString()
}
