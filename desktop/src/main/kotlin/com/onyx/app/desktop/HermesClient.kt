package com.onyx.app.desktop

import com.onyx.app.data.model.ChatRequest
import com.onyx.app.data.model.ChatTurn
import com.onyx.app.data.model.Role
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.net.ChatCompletionsClient
import com.onyx.app.data.net.TurnEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** Un mensaje del hilo, tal como la UI de escritorio lo pinta. */
data class UiMessage(val role: String, val text: String)

/** Una conversación del servidor (Dashboard) o un hilo local (API). */
data class UiConversation(val id: String, val title: String, val preview: String = "")

/**
 * Cliente de chat por el transporte API (`/v1/chat/completions`), reutilizando el
 * `ChatCompletionsClient` PURO de `:core` (compilado desde sus fuentes en este módulo):
 * el mismo SSE, los mismos eventos y la misma semántica de sesión que la app Android.
 */
class ApiChatClient(private val server: StoredServer, private val apiKey: String) {

    private val config = ServerConfig(
        id = server.id,
        name = server.name,
        baseUrl = server.baseUrl.trimEnd('/'),
        apiKey = apiKey,
        model = server.model,
    )
    private val client = ChatCompletionsClient(config)

    /** El texto de la respuesta, delta a delta. Cancelar la colecta cancela el HTTP (Stop). */
    fun streamReply(history: List<UiMessage>): Flow<String> {
        val turns = history.map { message ->
            ChatTurn(
                role = if (message.role.equals("user", true)) Role.USER else Role.ASSISTANT,
                text = message.text,
            )
        }
        val request = ChatRequest(
            history = turns,
            model = server.model.trim().takeIf { it.isNotEmpty() },
            conversationKey = "redde-linux-r0",
        )
        return client.stream(request).mapNotNull { event ->
            when (event) {
                is TurnEvent.TextDelta -> event.text
                is TurnEvent.TextFinal -> null // el texto final sustituye en Android; aquí los deltas ya lo forman
                else -> null
            }
        }
    }

    suspend fun models(): List<String> = withContext(Dispatchers.IO) {
        val url = server.baseUrl.trimEnd('/') + "/v1/models"
        val request = Request.Builder().url(url).get()
            .header("Authorization", "Bearer $apiKey")
            .build()
        OkHttpClient().newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use emptyList()
            val body = response.body?.string().orEmpty()
            runCatching {
                val data = Json.parseToJsonElement(body).jsonObject["data"]?.jsonArray
                data?.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull } ?: emptyList()
            }.getOrDefault(emptyList())
        }
    }
}

/**
 * Cliente del Dashboard Hermes (`hermes serve`), con el protocolo exacto del cliente
 * Android (`ServeClient` / `ServeSessionsApi` / `ServeSessionMessages` de `:core`):
 * login `POST /auth/password-login` {provider:"basic", username, password} que deja la
 * cookie de sesión, `GET /api/sessions` para la lista y
 * `GET /api/sessions/{id}/messages` para abrir una conversación.
 */
class DashboardClient(private val server: StoredServer, private val password: String) {

    private val base = server.baseUrl.trimEnd('/')
    private val cookies = mutableMapOf<String, List<Cookie>>()
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, jar: List<Cookie>) {
                cookies[url.host] = jar
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> =
                cookies[url.host].orEmpty().filter { it.expiresAt > System.currentTimeMillis() }
        })
        .build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    @Volatile private var loggedIn = false

    suspend fun login(): Boolean = withContext(Dispatchers.IO) {
        if (loggedIn) return@withContext true
        val payload = kotlinx.serialization.json.buildJsonObject {
            put("provider", kotlinx.serialization.json.JsonPrimitive("basic"))
            put("username", kotlinx.serialization.json.JsonPrimitive(server.username))
            put("password", kotlinx.serialization.json.JsonPrimitive(password))
        }.toString()
        val request = Request.Builder()
            .url("$base/auth/password-login")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Content-Type", "application/json")
            .build()
        http.newCall(request).execute().use { response ->
            loggedIn = response.isSuccessful
            loggedIn
        }
    }

    suspend fun conversations(limit: Int = 100): List<UiConversation> {
        if (!login()) return emptyList()
        return withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("$base/api/sessions?limit=$limit&offset=0&order=recent")
                .get()
                .header("Accept", "application/json")
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val body = response.body?.string().orEmpty()
                runCatching {
                    val root = Json.parseToJsonElement(body)
                    val rows: JsonArray = when (root) {
                        is JsonArray -> root
                        is JsonObject -> (root["sessions"] ?: root["data"]) as? JsonArray ?: JsonArray(emptyList())
                        else -> JsonArray(emptyList())
                    }
                    rows.mapNotNull { element ->
                        val row = element as? JsonObject ?: return@mapNotNull null
                        val id = row["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                        val title = row["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                            ?: row["preview"]?.jsonPrimitive?.contentOrNull?.take(80)
                            ?: id
                        UiConversation(
                            id = id,
                            title = title,
                            preview = row["preview"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        )
                    }
                }.getOrDefault(emptyList())
            }
        }
    }

    suspend fun messages(sessionId: String): List<UiMessage> {
        if (!login()) return emptyList()
        return withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("$base/api/sessions/$sessionId/messages")
                .get()
                .header("Accept", "application/json")
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val body = response.body?.string().orEmpty()
                runCatching { parseMessages(body) }.getOrDefault(emptyList())
            }
        }
    }

    private fun parseMessages(body: String): List<UiMessage> {
        val root = Json.parseToJsonElement(body)
        val rows: JsonArray = when (root) {
            is JsonArray -> root
            is JsonObject -> (root["messages"] ?: root["data"]) as? JsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return rows.mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val role = row["role"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val text = when (val content = row["content"]) {
                is kotlinx.serialization.json.JsonPrimitive -> content.contentOrNull.orEmpty()
                is JsonArray -> content.mapNotNull { part ->
                    (part as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
                }.joinToString("")
                else -> ""
            }
            if (text.isBlank()) null else UiMessage(role = role, text = text)
        }
    }
}
