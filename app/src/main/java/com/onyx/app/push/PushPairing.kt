package com.onyx.app.push

import kotlinx.serialization.Serializable

/**
 * A pairing with one Hermes, as the reference keeps it (`PushPairing`): everything the phone
 * needs to open that server's notes and to stay registered at the relay, and nothing else.
 *
 * [id] is the device id the relay gave this phone for this server; [send] is the secret that
 * proves the registration is ours; [noteKey] (base64) opens the sealed notes. [accepted] is
 * the plugin's word that it took the pairing; [confirmed] is the first opened note's — the
 * pairing only counts as working once a note has actually arrived and opened.
 *
 * [tokenFiled] is this build's word (1.3.120, #28) that the plugin's own copy of this
 * registration carries the phone's push token and its real platform: pairings made before
 * it say false, and opening the app repairs one of those in place rather than believing it.
 */
@Serializable
data class PushPairing(
    val id: String,
    val send: String,
    val noteKey: String,
    val relay: String,
    val host: String = "",
    val serverId: String = "",
    val accepted: Boolean = false,
    val confirmed: Boolean = false,
    val pairedAt: Long = 0,
    val tokenFiled: Boolean = false,
) {
    /** The note key as bytes, or null when the stored form is damaged. */
    fun keyBytes(): ByteArray? = PushCrypto.b64Decode(noteKey)

    /** The relay's own host, for display: where this pairing's notes pass. */
    val relayHost: String
        get() = relay.substringAfter("://").substringBefore("/").ifEmpty { relay }
}

/**
 * A pairing code/link, parsed: the plugin's public key (base64url) and the relay to answer at.
 *
 * The relay defaults to this deployment's own. A link naming the reference's public relay is
 * answered at our own instead: this build never registers a phone with a third party's relay.
 */
data class PairingLink(val publicKeyB64u: String, val relay: String) {
    companion object {
        /** This deployment's relay: the one the server side of this build is paired with. */
        const val DEFAULT_RELAY = "https://redde-push.tucasa-solar.xyz"

        private const val FOREIGN_RELAY_HOST = "goosehouse.org"

        /**
         * Reads a pasted or scanned pairing link: a `…/connect#push=<key>[&relay=<url>]` URL,
         * a `redde://connect?push=…` deep link, or a bare key. Null when no usable key is in it.
         */
        fun parse(raw: String): PairingLink? {
            val text = raw.trim()
            if (text.isEmpty()) return null
            val key = queryValue(text, "push") ?: text.takeIf { looksLikeKey(it) } ?: return null
            if (!looksLikeKey(key)) return null
            var relay = queryValue(text, "relay")?.let { urlDecode(it) } ?: DEFAULT_RELAY
            if (relay.contains(FOREIGN_RELAY_HOST)) relay = DEFAULT_RELAY
            if (!relay.startsWith("http")) relay = DEFAULT_RELAY
            return PairingLink(key, relay.trimEnd('/'))
        }

        private fun looksLikeKey(text: String): Boolean {
            val decoded = PushCrypto.b64uDecode(text) ?: return false
            return decoded.size == 32
        }

        /** A `name=value` pair out of a link's query or fragment, whichever carries it. */
        private fun queryValue(text: String, name: String): String? {
            val marker = "$name="
            val start = text.indexOf(marker)
            if (start < 0) return null
            val rest = text.substring(start + marker.length)
            return rest.substringBefore('&').substringBefore('#').substringBefore(' ').ifEmpty { null }
        }

        private fun urlDecode(text: String): String = try {
            java.net.URLDecoder.decode(text, "UTF-8")
        } catch (error: Exception) {
            text
        }
    }
}

/** The plugin's answer to an `offer`: its public key and its relay (the slot derives from the key). */
data class PluginOffer(val publicKeyB64u: String, val rendezvous: String, val relay: String) {
    companion object {
        /** Parses `redde-push offer <pub> <relay>`; null on any other shape. */
        fun parse(output: String): PluginOffer? {
            val parts = output.trim().split(Regex("\\s+"))
            if (parts.size != 4 || parts[0] != "redde-push" || parts[1] != "offer") return null
            val pub = PushCrypto.b64uDecode(parts[2]) ?: return null
            if (pub.size != 32) return null
            return PluginOffer(parts[2], PushCrypto.rendezvousId(pub), parts[3].trimEnd('/'))
        }
    }
}
