package com.onyx.app.push

import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.net.ServeRpc
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** What a `command.dispatch` to the plugin came back with. */
sealed interface PluginReply {
    /** The plugin answered; [output] is its line (`redde-push paired …`, `redde-push offer …`). */
    data class Output(val output: String) : PluginReply

    /** The plugin is not on that Hermes (the gateway's 4018, or no plugin output at all). */
    data object Missing : PluginReply

    /** The dispatch itself failed (the server is away, the session was refused…). */
    data class Failed(val message: String) : PluginReply
}

/**
 * Talks to the `redde-push` plugin on a Hermes over the Dashboard connection the app already
 * holds — the same `command.dispatch` the call bridge uses for its plugin. One short-lived
 * channel per call batch: pairing and its follow-ups are rare, deliberate actions.
 */
class PluginCommands(private val server: ServerConfig) {

    /**
     * Sends one plugin command line (the argument after `redde-push`). [sessionId] is a live
     * session of that server when one is open; the plugin's pairing commands do not need one.
     */
    suspend fun dispatch(arg: String, sessionId: String = ""): PluginReply {
        val rpc = ServeRpc(server)
        return try {
            val result = rpc.call(
                "command.dispatch",
                buildJsonObject {
                    put("session_id", sessionId)
                    put("name", PLUGIN_NAME)
                    put("arg", arg)
                },
                timeoutMillis = 30_000,
            ) as? JsonObject ?: return PluginReply.Failed("the server's answer could not be read")
            val type = result["type"]?.jsonPrimitive?.contentOrNull
            val output = result["output"]?.jsonPrimitive?.contentOrNull
            when {
                type == "plugin" && output != null -> PluginReply.Output(output)
                isPluginMissing(result) -> PluginReply.Missing
                type == "plugin" -> PluginReply.Missing
                else -> PluginReply.Failed(output ?: "the server did not answer the plugin command")
            }
        } catch (error: Exception) {
            if (isPluginMissing(error)) PluginReply.Missing
            else PluginReply.Failed("the plugin command did not go through")
        } finally {
            rpc.close()
        }
    }

    private fun isPluginMissing(result: JsonObject): Boolean {
        val error = result["error"] as? JsonObject ?: return false
        return error["code"]?.jsonPrimitive?.contentOrNull == "4018"
    }

    private fun isPluginMissing(cause: Exception): Boolean {
        val text = cause.message ?: return false
        return text.contains("4018") || text.contains("unknown command", ignoreCase = true)
    }

    companion object {
        const val PLUGIN_NAME = "redde-push"

        /** The reason in a `redde-push refused: …` line, when the line is one. */
        fun refusal(output: String): String? =
            output.trim().takeIf { it.startsWith("redde-push refused") }
                ?.substringAfter(":", "")?.trim()?.ifEmpty { null }

        /** The host name in a `redde-push paired <host>` line, when the line is one. */
        fun pairedHost(output: String): String? =
            output.trim().takeIf { it.startsWith("redde-push paired") }
                ?.removePrefix("redde-push paired")?.trim()?.ifEmpty { null }
    }
}
