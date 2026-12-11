package com.onyx.app.data.net

import com.onyx.app.data.model.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * **Une session neuve, frappée avant le premier tour** (`POST /api/sessions`).
 *
 * Sans identifiant, le gateway dérive la session d'une conversation de l'empreinte de
 * son premier message (`_derive_chat_session_id` : `api-<sha256(prompt système +
 * premier message)>`). Deux conversations qui commencent par le même mot tombent donc
 * sur la **même** session — vérifié en banco le 2026-12-11 : un « Hola » neuf a rejoint
 * une session de la veille, forte de 83 messages. Une conversation neuve ne tournait
 * donc pas toujours. Une session frappée d'avance, elle, est vide et unique : le
 * premier tour la reprend par `X-Hermes-Session-Id`, et l'app l'adopte comme
 * l'identifiant de la conversation.
 *
 * La frappe part sur la **base API**, avec la clé de l'entrée — pas par le client du
 * Dashboard ([ServeClient]) : la route appartient à l'api_server, et c'est la clé
 * qu'elle accepte. Par l'adresse du webapp, la même demande reçoit `401`
 * (`session_expired` : elle y veut le cookie du Dashboard) — mesuré le 2026-12-11 sur
 * les trois bases du même gateway (8890 relais : 201, 8642 : 201, 9120 : 401).
 *
 * Un échec rend `null`, jamais une exception qui bloquerait l'envoi : l'appelant
 * retombe alors sur le comportement historique (aucun en-tête, la dérivation du
 * gateway). Et la lecture de la réponse exige l'enveloppe du gateway
 * (`{"object":"hermes.session","session":{…}}`) : un serveur générique qui répondrait
 * autre chose à cette route ne peut pas fabriquer un identifiant.
 */
class SessionMint(
    private val config: ServerConfig,
    private val httpClient: OkHttpClient = OnyxHttp.clientFor(config),
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** L'identifiant de la session frappée, ou `null` si le serveur n'en donne pas. */
    suspend fun mint(): String? = withContext(Dispatchers.IO) {
        val base = config.apiBaseUrl.trimEnd('/')
        if (base.isEmpty()) return@withContext null
        val key = config.effectiveApiKey.trim()
        val request = Request.Builder()
            .url("$base/api/sessions")
            .post("{}".toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json")
            .header("User-Agent", OnyxHttp.USER_AGENT)
            .apply { if (key.isNotEmpty()) header("Authorization", "Bearer $key") }
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            val body = response.body?.string() ?: return@withContext null
            val root = runCatching { json.parseToJsonElement(body) }.getOrNull()?.asObject()
                ?: return@withContext null
            val session = root.obj("session") ?: return@withContext null
            session.firstString("id", "session_id")?.takeIf { it.isNotBlank() }
        }
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
