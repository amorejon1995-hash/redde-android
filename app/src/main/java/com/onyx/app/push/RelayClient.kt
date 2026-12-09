package com.onyx.app.push

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** The relay answered in a way the pairing flow cannot use; [status] is its HTTP code, [words] says it plainly. */
class RelayException(val status: Int, val words: String) : Exception(words)

/**
 * The relay's device API (see the relay's README, "App-side registration contract"):
 * a phone registers its push token under a fresh random secret, refreshes the registration
 * whenever the token changes, and leaves a pairing answer in a rendezvous slot.
 * The secret itself never travels — only its SHA-256 at registration, and the secret as a
 * Bearer token afterwards.
 */
class RelayClient(private val http: OkHttpClient = defaultClient()) {

    /** POST /v1/devices — returns the relay's device id for this phone and server. */
    suspend fun register(relay: String, token: String, secret: String, packageName: String): String {
        val body = registrationBody(token, secret, packageName)
        val request = Request.Builder()
            .url("$relay/v1/devices")
            .post(body.toRequestBody(JSON_MEDIA))
            .build()
        return execute(request) { code, text ->
            if (code != 201) throw RelayException(code, "the relay would not register this phone (HTTP $code)")
            val id = try {
                (Json.parseToJsonElement(text) as? JsonObject)
                    ?.get("id")
                    ?.let { (it as? JsonPrimitive)?.contentOrNull }
            } catch (error: Exception) {
                null
            }
            id?.ifEmpty { null } ?: throw RelayException(code, "the relay's answer carried no device id")
        }
    }

    /**
     * PUT /v1/devices/<id> — the same body, under the secret. False when the relay has
     * forgotten the registration (404): the pairing it belonged to is over.
     */
    suspend fun refresh(relay: String, id: String, secret: String, token: String, packageName: String): Boolean {
        val body = registrationBody(token, secret, packageName)
        val request = Request.Builder()
            .url("$relay/v1/devices/$id")
            .put(body.toRequestBody(JSON_MEDIA))
            .header("Authorization", "Bearer $secret")
            .build()
        return execute(request) { code, _ ->
            when (code) {
                200 -> true
                404 -> false
                else -> throw RelayException(code, "the relay would not refresh the registration (HTTP $code)")
            }
        }
    }

    /** DELETE /v1/devices/<id> — best effort: unpairing must not fail because the relay is away. */
    suspend fun unregister(relay: String, id: String, secret: String) {
        val request = Request.Builder()
            .url("$relay/v1/devices/$id")
            .delete()
            .header("Authorization", "Bearer $secret")
            .build()
        runCatching { execute(request) { _, _ -> Unit } }
    }

    /** PUT /v1/pairings/<rendezvous> — the sealed answer a pairing code waits for. */
    suspend fun putPairingAnswer(
        relay: String,
        rendezvous: String,
        deviceId: String,
        secret: String,
        publicKeyB64u: String,
        boxB64u: String,
    ) {
        val body = pairingAnswerBody(publicKeyB64u, boxB64u)
        val request = Request.Builder()
            .url("$relay/v1/pairings/$rendezvous")
            .put(body.toRequestBody(JSON_MEDIA))
            .header("Authorization", "Bearer $secret")
            .header("X-Redde-Device", deviceId)
            .build()
        execute(request) { code, _ ->
            if (code !in 200..299) throw RelayException(code, "the relay would not take the pairing answer (HTTP $code)")
        }
    }

    private suspend fun <T> execute(request: Request, handle: (Int, String) -> T): T =
        withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { response ->
                handle(response.code, response.body?.string().orEmpty())
            }
        }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        /** The registration body, exactly as the relay's contract spells it. */
        fun registrationBody(token: String, secret: String, packageName: String): String =
            buildJsonObject {
                put("token", token)
                put("platform", "android")
                put("env", "prod")
                put("topic", packageName)
                put("auth", PushCrypto.sha256Hex(secret.toByteArray(Charsets.UTF_8)))
            }.toString()

        /** The pairing answer body: our public key and the sealed box, both base64url. */
        fun pairingAnswerBody(publicKeyB64u: String, boxB64u: String): String =
            buildJsonObject {
                put("pub", publicKeyB64u)
                put("box", boxB64u)
            }.toString()

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
