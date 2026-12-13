package com.onyx.app.desktop

import com.onyx.app.data.model.ChatRequest
import com.onyx.app.data.model.ChatTurn
import com.onyx.app.data.model.Role
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.serve.CronJob
import com.onyx.app.data.model.serve.FileEntry
import com.onyx.app.data.model.serve.GatewayStatus
import com.onyx.app.data.model.serve.KanbanCard
import com.onyx.app.data.model.serve.McpServer
import com.onyx.app.data.model.serve.ServeLogLine
import com.onyx.app.data.net.ChatCompletionsClient
import com.onyx.app.data.net.DashboardSkill
import com.onyx.app.data.net.GatewayToolset
import com.onyx.app.data.net.HermesServeChat
import com.onyx.app.data.net.KanbanBoard
import com.onyx.app.data.net.ServeClient
import com.onyx.app.data.net.ServeCronApi
import com.onyx.app.data.net.ServeFilesApi
import com.onyx.app.data.net.ServeGatewayApi
import com.onyx.app.data.net.ServeKanbanApi
import com.onyx.app.data.net.ServeSessionMessages
import com.onyx.app.data.net.ServeSessionsApi
import com.onyx.app.data.net.SessionSummary
import com.onyx.app.data.net.ServeSkillsApi
import com.onyx.app.data.net.ServeToolsetsApi
import com.onyx.app.data.net.TurnEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request

/** Un mensaje del hilo, tal como la UI de escritorio lo pinta. */
data class UiMessage(val role: String, val text: String)

/** Una conversación del servidor (Dashboard) o un hilo local (API). */
data class UiConversation(val id: String, val title: String, val preview: String = "")

/**
 * Cliente de chat por el transporte API (`/v1/chat/completions`), reutilizando el
 * `ChatCompletionsClient` PURO de `:core` (compilado desde sus fuentes en este módulo):
 * el mismo SSE, los mismos eventos y la misma semántica de sesión que la app Android.
 */
class ApiChatClient(
    private val server: StoredServer,
    private val apiKey: String,
    private val conversationKey: String = "redde-linux-1.0",
) {

    private val config = ServerConfig(
        id = server.id,
        name = server.name,
        baseUrl = server.baseUrl.trimEnd('/'),
        apiKey = apiKey,
        model = server.model,
    )
    private val client = ChatCompletionsClient(config)

    /** El texto de la respuesta, delta a delta. Cancelar la colecta cancela el HTTP (Stop). */
    fun streamReply(history: List<UiMessage>, modelOverride: String? = null): Flow<String> {
        val turns = history.map { message ->
            ChatTurn(
                role = if (message.role.equals("user", true)) Role.USER else Role.ASSISTANT,
                text = message.text,
            )
        }
        val request = ChatRequest(
            history = turns,
            model = modelOverride?.trim()?.takeIf { it.isNotEmpty() }
                ?: server.model.trim().takeIf { it.isNotEmpty() },
            conversationKey = conversationKey,
        )
        return client.stream(request).mapNotNull { event ->
            when (event) {
                is TurnEvent.TextDelta -> event.text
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
 * La puerta al Dashboard Hermes para la 1.0: envuelve el `ServeClient` PURO de `:core`
 * — el mismo cliente, con el mismo estado de autenticación y las mismas rutas, que la
 * app Android usa contra el Dashboard — y sus APIs de superficie (sesiones, mensajes,
 * kanban, cron, skills, toolsets, archivos, gateway) más el chat del Dashboard por
 * WebSocket (`HermesServeChat`). Nada de protocolo propio: lo que Android probó.
 *
 * El [ServerConfig] se construye desde el servidor guardado: `serveBaseUrl` = la raíz,
 * usuario/contraseña del Dashboard y, si la hay, la clave API (`<id>:api`) como
 * credencial secundaria del mismo origen.
 */
class DashboardGateway(
    val server: StoredServer,
    password: String,
    apiKey: String,
) {
    val config = ServerConfig(
        id = server.id,
        name = server.name,
        baseUrl = server.baseUrl.trimEnd('/'),
        apiKey = apiKey,
        model = server.model,
        serveBaseUrl = server.baseUrl.trimEnd('/'),
        serveUsername = server.username,
        servePassword = password,
    )

    val client = ServeClient(config)
    private val sessionsApi = ServeSessionsApi(client)
    private val messagesApi = ServeSessionMessages(config)
    private val kanbanApi = ServeKanbanApi(client)
    private val cronApi = ServeCronApi(client)
    private val skillsApi = ServeSkillsApi(client)
    private val toolsetsApi = ServeToolsetsApi(client)
    private val filesApi = ServeFilesApi(client)
    private val gatewayApi = ServeGatewayApi(client)
    private val serveChat = HermesServeChat(config)

    /** Fuerza el login (lanza si el servidor rechaza las credenciales). */
    suspend fun login() = client.login(force = true)

    suspend fun sessions(limit: Int = 100): List<SessionSummary> = sessionsApi.summaries(limit)

    suspend fun sessionMessages(sessionId: String): List<UiMessage> =
        messagesApi.rows(sessionId).map { UiMessage(it.role, it.text) }

    /**
     * Un turno de chat DENTRO de la sesión del servidor (WebSocket del Dashboard):
     * la misma sesión sigue en el servidor para todos los clientes. [sessionId] null =
     * sesión nueva (el servidor la anuncia en el flujo y quien llama la guarda).
     */
    fun streamServeReply(
        history: List<UiMessage>,
        sessionId: String?,
        modelOverride: String? = null,
    ): Flow<TurnEvent> {
        val turns = history.map { message ->
            ChatTurn(
                role = if (message.role.equals("user", true)) Role.USER else Role.ASSISTANT,
                text = message.text,
            )
        }
        val request = ChatRequest(
            history = turns,
            model = modelOverride?.trim()?.takeIf { it.isNotEmpty() }
                ?: server.model.trim().takeIf { it.isNotEmpty() },
        )
        return serveChat.stream(request, storedSessionId = sessionId)
    }

    /** Alta de sesión en el servidor (`POST api/sessions`), como SessionMint de Android. */
    suspend fun mintSession(): String? {
        val payload = client.request("api/sessions", method = "POST", body = buildJsonObject { })
        val obj = payload as? JsonObject ?: return null
        val session = obj["session"] as? JsonObject ?: obj
        return (session["id"] ?: session["session_id"])
            ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
            ?.takeIf { it.isNotBlank() }
    }

    /**
     * La cerca de mutación que el backend actual exige para tocar una sesión
     * (verificado en el servidor de Alfredo, `web_server_sessions.py`): sin
     * `request_id` + `expected_revision` la respuesta es 409
     * `client_upgrade_required`. La revisión vigente sale de la propia fila de la
     * sesión (`runtime_revision` / `runtime_generation` de `GET api/sessions/{id}`).
     */
    private suspend fun sessionFence(id: String): Pair<Int, Int?> {
        val payload = client.request("api/sessions/$id")
        val obj = payload as? JsonObject ?: return 0 to null
        val row = (obj["session"] as? JsonObject) ?: obj
        fun intOf(key: String): Int? =
            (row[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.toIntOrNull()
        return (intOf("runtime_revision") ?: 0) to intOf("runtime_generation")
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putFence(fence: Pair<Int, Int?>) {
        put("request_id", java.util.UUID.randomUUID().toString())
        put("expected_revision", fence.first)
        fence.second?.let { put("expected_generation", it) }
    }

    /** Renombrar (`PATCH api/sessions/{id}` con `title` + la cerca de mutación). */
    suspend fun renameSession(id: String, title: String) {
        val fence = sessionFence(id)
        client.request(
            "api/sessions/$id", method = "PATCH",
            body = buildJsonObject {
                putFence(fence)
                put("title", title)
            },
        )
    }

    /** Fijar/desfijar (`PATCH api/sessions/{id}` con `pinned` + cerca). */
    suspend fun pinSession(id: String, pinned: Boolean) {
        val fence = sessionFence(id)
        client.request(
            "api/sessions/$id", method = "PATCH",
            body = buildJsonObject {
                putFence(fence)
                put("pinned", pinned)
            },
        )
    }

    /** Archivar/desarchivar (`PATCH api/sessions/{id}` con `archived` + cerca). */
    suspend fun archiveSession(id: String, archived: Boolean = true) {
        val fence = sessionFence(id)
        client.request(
            "api/sessions/$id", method = "PATCH",
            body = buildJsonObject {
                putFence(fence)
                put("archived", archived)
            },
        )
    }

    /** Borrar la sesión del registro (`DELETE api/sessions/{id}` con la cerca en la query). */
    suspend fun deleteSession(id: String) {
        val fence = sessionFence(id)
        val query = buildMap {
            put("request_id", java.util.UUID.randomUUID().toString())
            put("expected_revision", fence.first.toString())
            fence.second?.let { put("expected_generation", it.toString()) }
        }
        client.request("api/sessions/$id", method = "DELETE", query = query)
    }

    suspend fun kanban(): KanbanBoard = kanbanApi.board()

    suspend fun moveCard(card: KanbanCard, statusId: String) {
        kanbanApi.update(id = card.id, status = com.onyx.app.data.model.serve.KanbanStatus.fromId(statusId))
    }

    suspend fun createCard(title: String) {
        kanbanApi.create(title = title, body = null, priority = 0, assignee = null, startReady = false)
    }

    suspend fun deleteCard(id: String) = kanbanApi.delete(id)

    suspend fun cronJobs(): List<CronJob> = cronApi.jobs()
    suspend fun cronPause(id: String) = cronApi.pause(id)
    suspend fun cronResume(id: String) = cronApi.resume(id)
    suspend fun cronTrigger(id: String) = cronApi.trigger(id)
    suspend fun cronDelete(id: String) = cronApi.delete(id)
    suspend fun cronCreate(title: String, schedule: String, prompt: String) =
        cronApi.create(title = title, schedule = schedule, prompt = prompt, deliverTo = null)

    suspend fun skills(): List<DashboardSkill> = skillsApi.skills()
    suspend fun skillContent(name: String): String = skillsApi.content(name)
    suspend fun skillToggle(name: String, enabled: Boolean) {
        skillsApi.toggle(name, enabled)
    }

    suspend fun toolsets(): List<GatewayToolset> = toolsetsApi.toolsets()
    suspend fun toolsetToggle(name: String, enabled: Boolean) = toolsetsApi.setEnabled(name, enabled)

    suspend fun gatewayStatus(): GatewayStatus = gatewayApi.status()
    suspend fun mcpServers(): List<McpServer> = gatewayApi.mcpServers()
    suspend fun mcpTest(name: String) = gatewayApi.testMcp(name)
    suspend fun mcpToggle(name: String, enabled: Boolean) = gatewayApi.setMcpEnabled(name, enabled)
    suspend fun logs(lines: Int = 300): List<ServeLogLine> = gatewayApi.logs(lines = lines)
    suspend fun restartGateway() = gatewayApi.restartGateway()

    suspend fun filesHome(): String? = filesApi.home()
    suspend fun filesList(path: String?): List<FileEntry> = filesApi.list(path)
    suspend fun fileRead(path: String): String = filesApi.readText(path).text
    suspend fun fileWrite(path: String, content: String) = filesApi.writeText(path, content)
    suspend fun fileDelete(entry: FileEntry) = filesApi.delete(entry)
    suspend fun folderCreate(path: String) = filesApi.makeFolder(path)

    // Nota: HermesServeChat (constructor simple) posee su WebSocket; no expone cierre
    // público en esta versión de :core — el socket muere con el proceso o al cancelar
    // la colecta del flujo (Stop), igual que en el arranque de Android.
}
