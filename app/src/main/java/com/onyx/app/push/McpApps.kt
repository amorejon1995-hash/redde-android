package com.onyx.app.push

import androidx.compose.runtime.mutableStateMapOf
import com.onyx.app.data.model.ChatMessage
import com.onyx.app.data.model.McpApp
import com.onyx.app.data.model.PluginHermes
import com.onyx.app.data.model.Role
import com.onyx.app.data.model.ServerConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * **MCP Apps** (1.3.127): the plugin channel of the screens — the index of tools
 * that carry one, a chat's calls of them, and the screens themselves, all read
 * through `apps …` on the resolved Hermes (`PluginHermes`), as the reference
 * reads them. A page's own calls back (`tools/call`, `resources/read`) ride the
 * same channel, fenced to the screen's own server.
 */
class McpApps(private val commands: PluginCommands) {

    /** Why the last read failed, in words; null where it read fine. */
    var problem: String? = null
        private set

    private var indexCache: Pair<Long, List<McpApp.Tool>>? = null
    private var indexProfile: String? = null

    /** One `apps …` answer as its JSON object; null (and [problem] set) where it fails. */
    private suspend fun ask(arg: String): JsonObject? =
        when (val reply = commands.dispatchAuto(arg)) {
            is PluginReply.Output -> {
                val parsed = parse(reply.output)
                McpApp.error(parsed)?.let { problem = it }
                parsed
            }
            is PluginReply.Failed -> {
                problem = reply.message
                null
            }
            PluginReply.Missing -> {
                problem = NO_PLUGIN
                null
            }
            is PluginReply.Refused -> {
                problem = reply.reason
                null
            }
        }

    /** The tools with screens on a profile, kept five minutes, as the reference keeps them. */
    suspend fun tools(profile: String): List<McpApp.Tool>? {
        val now = System.currentTimeMillis()
        val cached = indexCache
        if (cached != null && indexProfile == profile && now - cached.first < INDEX_TTL_MS) {
            return cached.second
        }
        val reply = ask("apps index $profile") ?: return null
        if (McpApp.error(reply) != null) return null
        val tools = McpApp.tools(reply)
        indexCache = now to tools
        indexProfile = profile
        problem = null
        return tools
    }

    /** A chat's calls of those tools, newest kept by the plugin. */
    suspend fun calls(profile: String, session: String): List<McpApp.Call>? {
        val reply = ask("apps calls $profile $session") ?: return null
        if (McpApp.error(reply) != null) return null
        return McpApp.calls(reply)
    }

    /** One screen, whole: its page and the policy its server declared. */
    suspend fun screen(profile: String, server: String, uri: String): McpApp.Screen? {
        val payload = buildJsonObject {
            put("server", server)
            put("uri", uri)
        }
        val reply = ask("apps ui $profile ${McpApp.encoded(payload)}") ?: return null
        if (McpApp.error(reply) != null) return null
        return McpApp.screen(reply)
    }

    /** A page calling one of its own server's tools. Throws where the plugin refuses. */
    suspend fun call(profile: String, server: String, tool: String, arguments: JsonElement): JsonElement {
        val payload = buildJsonObject {
            put("server", server)
            put("tool", tool)
            put("arguments", arguments)
        }
        val reply = ask("apps call $profile ${McpApp.encoded(payload)}")
            ?: throw IllegalStateException(problem ?: NO_PLUGIN)
        McpApp.error(reply)?.let { throw IllegalStateException(it) }
        return reply["result"] ?: reply
    }

    /** A page reading one of its own server's resources. Throws where the plugin refuses. */
    suspend fun read(profile: String, server: String, uri: String): JsonElement {
        val payload = buildJsonObject {
            put("server", server)
            put("uri", uri)
        }
        val reply = ask("apps read $profile ${McpApp.encoded(payload)}")
            ?: throw IllegalStateException(problem ?: NO_PLUGIN)
        McpApp.error(reply)?.let { throw IllegalStateException(it) }
        return reply["result"] ?: reply
    }

    companion object {
        const val INDEX_TTL_MS: Long = 300_000L
        const val NO_PLUGIN = "Update Redde's plugin on the Hermes to see app screens."

        /** A plugin answer (`redde-push apps {…}`) as its object; bare JSON is taken too. */
        fun parse(output: String): JsonObject? {
            var text = output.trim()
            if (text.startsWith("redde-push apps ")) text = text.removePrefix("redde-push apps ").trim()
            return runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        }
    }
}

/**
 * What the screens of a conversation want the agent to know at the next message:
 * kept by the bridge (`ui/update-model-context`), taken **once** by the send
 * path (`ChatViewModel.sendText`), exactly as the reference takes it.
 */
object McpAppContexts {
    private val kept = mutableMapOf<String, String>()

    @Synchronized
    fun keep(conversationId: String, summary: String) {
        kept[conversationId] = summary
    }

    @Synchronized
    fun take(conversationId: String): String? = kept.remove(conversationId)
}

/**
 * The screens under a conversation's answers: which of the plugin's calls stand
 * under which message, worked out by [McpApp.attach]. Refreshed only when the
 * conversation gains `mcp__` steps it did not have at the last read — the
 * reference's rule, so an idle thread costs no calls.
 */
class McpAppsModel(
    val service: McpApps,
    /** The conversation this model serves (its kept context is filed under it). */
    val conversationKey: () -> String,
    /** Send words in the chat as the person (a page's `ui/message`). */
    val say: (String) -> Boolean,
) {
    /** Message id → the calls shown under it. Every call the plugin keeps carries a screen. */
    val attachments = mutableStateMapOf<String, List<McpApp.Call>>()

    /** The last index read: the tools the attached calls belong to (their titles, their fences). */
    var tools: List<McpApp.Tool> = emptyList()
        private set

    private var countedSteps: Int = -1
    private var countedSession: String? = null

    suspend fun refresh(messages: List<ChatMessage>, server: ServerConfig, session: String?, profile: String) {
        if (session == null || !PluginHermes.isHermes(server.transport)) return
        val mcpSteps = messages.sumOf { message -> message.tools.count { it.name.startsWith(McpApp.PREFIX) } }
        if (mcpSteps == countedSteps && session == countedSession) return
        if (mcpSteps == 0) {
            countedSteps = 0
            countedSession = session
            attachments.clear()
            return
        }
        val fetchedTools = service.tools(profile) ?: return
        val calls = service.calls(profile, session) ?: return
        tools = fetchedTools
        countedSteps = mcpSteps
        countedSession = session
        val shapes = messages.map { message ->
            McpApp.AttachMessage(
                id = message.id,
                isAssistant = message.role == Role.ASSISTANT,
                steps = message.tools.map { McpApp.Step(it.name, it.args) },
            )
        }
        val placed = McpApp.attach(shapes, calls)
        attachments.clear()
        placed.forEach { (id, under) ->
            if (under.isNotEmpty()) attachments[id] = under
        }
    }
}
