package com.onyx.app.push

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The pairings' home: the list, sealed with a key that lives in the Android Keystore and
 * never leaves it (the reference keeps them in the Keychain; this is Android's counterpart).
 *
 * The sealed blob sits in a private preferences file; everything else in the file is plain
 * bookkeeping (which notification a note took, the presence choice) that reveals nothing.
 * A blob that no longer opens — a restored backup on another phone, a rotated key — reads as
 * "no pairings" rather than crashing: the person pairs again, as they would there.
 */
class PushVault(context: Context) {

    private val preferences: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private val json = Json { ignoreUnknownKeys = true }

    // -- Pairings -----------------------------------------------------------------

    @Synchronized
    fun pairings(): List<PushPairing> {
        val blob = preferences.getString(KEY_PAIRINGS, null) ?: return emptyList()
        val plain = open(blob) ?: return emptyList()
        return try {
            json.decodeFromString(ListSerializer(PushPairing.serializer()), plain)
        } catch (error: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun save(pairings: List<PushPairing>) {
        val plain = json.encodeToString(ListSerializer(PushPairing.serializer()), pairings)
        preferences.edit().putString(KEY_PAIRINGS, seal(plain)).apply()
    }

    /** One pairing by its relay device id. */
    fun pairing(id: String): PushPairing? = pairings().firstOrNull { it.id == id }

    /** A pairing that opens notes with this 4-byte key id — how an incoming push finds its pairing. */
    fun pairingForKeyId(keyId: ByteArray): PushPairing? = pairings().firstOrNull { pairing ->
        val key = pairing.keyBytes() ?: return@firstOrNull false
        PushCrypto.keyId(key).contentEquals(keyId)
    }

    // -- Note bookkeeping -----------------------------------------------------------

    /** Remembers which notification (tag + id) a note took, so a later "clear" withdraws exactly it. */
    @Synchronized
    fun noteNotification(noteId: String, tag: String, notificationId: Int) {
        preferences.edit().putString(noteKey(noteId), "$tag#$notificationId").apply()
    }

    /** The notification a note took, forgetting the mapping as it is read (a clear is final). */
    @Synchronized
    fun takeNoteNotification(noteId: String): Pair<String, Int>? {
        val key = noteKey(noteId)
        val stored = preferences.getString(key, null) ?: return null
        preferences.edit().remove(key).apply()
        val tag = stored.substringBefore('#')
        val id = stored.substringAfter('#').toIntOrNull() ?: return null
        return tag to id
    }

    private fun noteKey(noteId: String) = "note.$noteId"

    // -- Plain choices ---------------------------------------------------------------

    /** "Only where you are": the presence heartbeat, on unless the person turns it off. */
    var onlyWhereYouAre: Boolean
        get() = preferences.getBoolean(KEY_ONLY_WHERE_YOU_ARE, true)
        set(value) = preferences.edit().putBoolean(KEY_ONLY_WHERE_YOU_ARE, value).apply()

    // -- Repair memory (1.3.122, #36's minor from Claude's counter-review) -----------

    /**
     * The servers whose automatic registration repair already failed **because the
     * plugin is not there** — remembered across launches, so opening the app does not
     * re-run the same doomed repair every time (the in-launch guard alone let every
     * cold start try again). A plain set of server ids: nothing here is a secret. The
     * memory is cleared when a pairing for the server lands with its token filed —
     * from then on the repair is not owed at all.
     */
    fun repairMissed(serverId: String): Boolean =
        serverId in (preferences.getStringSet(KEY_REPAIR_MISSED, emptySet()) ?: emptySet())

    /** Records that this server's repair found no plugin to repair with. */
    fun rememberRepairMiss(serverId: String) {
        val kept = (preferences.getStringSet(KEY_REPAIR_MISSED, emptySet()) ?: emptySet()).toMutableSet()
        if (kept.add(serverId)) {
            preferences.edit().putStringSet(KEY_REPAIR_MISSED, kept).apply()
        }
    }

    /** Forgets every remembered repair miss for this server (its registration is whole now). */
    fun forgetRepairMiss(serverId: String) {
        val kept = (preferences.getStringSet(KEY_REPAIR_MISSED, emptySet()) ?: emptySet()).toMutableSet()
        if (kept.remove(serverId)) {
            preferences.edit().putStringSet(KEY_REPAIR_MISSED, kept).apply()
        }
    }

    // -- Sealing -----------------------------------------------------------------------

    private fun seal(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return PushCrypto.b64Encode(sealed)
    }

    private fun open(blob: String): String? {
        val sealed = PushCrypto.b64Decode(blob) ?: return null
        if (sealed.size <= IV_BYTES) return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(),
                GCMParameterSpec(TAG_BITS, sealed.copyOfRange(0, IV_BYTES)),
            )
            String(cipher.doFinal(sealed.copyOfRange(IV_BYTES, sealed.size)), Charsets.UTF_8)
        } catch (error: Exception) {
            null
        }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    companion object {
        private const val FILE = "onyx.push"
        private const val KEY_PAIRINGS = "pairings.sealed"
        private const val KEY_ONLY_WHERE_YOU_ARE = "onlyWhereYouAre"
        private const val KEY_REPAIR_MISSED = "repairMissed"
        private const val KEY_ALIAS = "onyx.push.vault"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128

        /** Reads the pairings without a service instance (workers, receivers); empty on any failure. */
        fun peek(context: Context): List<PushPairing> = try {
            PushVault(context).pairings()
        } catch (error: Exception) {
            emptyList()
        }
    }
}
