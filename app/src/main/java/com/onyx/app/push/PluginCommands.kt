package com.onyx.app.push

import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.net.ServeRpc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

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

    /**
     * One plugin command over whichever connection this server entry offers, the reference's
     * choice (`PushService.command(over:)`): the Dashboard's dispatch where the entry signs in
     * to the Dashboard, the plugin's own route on the API server (`/v1/redde/command`,
     * plugin 1.23+) where it holds only the key — with the other route as the fallback when
     * the first cannot serve it, so a key-only entry still reaches the plugin's goals and
     * lists, which live on neither the chat nor the Dashboard alone.
     *
     * **The fallback is for reads only** (Redde 1.3.113, audit): a command that changes
     * something — `lists do`, `goals step/keep/note/answer/end` — is sent **once**, over the
     * preferred route, and its result is whatever that route said. A first attempt that
     * timed out may well have executed on the server with only its answer lost; sending the
     * same command over the other connection would execute it a second time (an item added
     * twice, a check-in answered twice). Reading twice changes nothing, so reads keep the
     * crossover.
     */
    suspend fun dispatchAuto(arg: String, sessionId: String = ""): PluginReply {
        val dashboardFirst = server.hasServePassword
        val first = if (dashboardFirst) dispatch(arg, sessionId) else dispatchOverApi(arg)
        if (first is PluginReply.Output) return first
        if (!isRead(arg)) return first
        val second = if (dashboardFirst) dispatchOverApi(arg) else dispatch(arg, sessionId)
        if (second is PluginReply.Output) return second
        // Neither served it: a plugin missing on both is missing; else the first failure speaks.
        if (first is PluginReply.Missing && second is PluginReply.Missing) return PluginReply.Missing
        return if (first is PluginReply.Missing) second else first
    }

    /**
     * The plugin's route on the Hermes API server: `POST /v1/redde/command` with the main
     * profile's key (the plugin's commands name the profile they are about). An older plugin
     * has no such route: 404, read as [PluginReply.Missing].
     */
    private suspend fun dispatchOverApi(arg: String): PluginReply = withContext(Dispatchers.IO) {
        val base = server.apiBaseUrl
        val key = server.apiKey.ifBlank { server.effectiveApiKey }
        if (base.isBlank() || key.isBlank()) {
            return@withContext PluginReply.Failed("the server has no API key for the plugin's route")
        }
        val body = buildJsonObject { put("command", arg) }.toString()
        val builder = Request.Builder()
            .url("$base/v1/redde/command")
            .post(body.toRequestBody(JSON_MEDIA))
            .header("Authorization", "Bearer $key")
            .header("Content-Type", "application/json")
        for (header in server.customHeaders) {
            if (header.isUsable) builder.header(header.name.trim(), header.value)
        }
        try {
            API_CLIENT.newCall(builder.build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                when {
                    response.code == 404 -> PluginReply.Missing
                    !response.isSuccessful -> PluginReply.Failed("the server answered ${response.code}")
                    else -> {
                        val output = runCatching {
                            Json.parseToJsonElement(text).let { it as? JsonObject }
                                ?.get("output")?.jsonPrimitive?.contentOrNull
                        }.getOrNull()
                        if (output != null) PluginReply.Output(output) else PluginReply.Missing
                    }
                }
            }
        } catch (error: Exception) {
            PluginReply.Failed("the plugin's route did not answer")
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

        /**
         * The plugin commands that only **read**: the list dumps (`goals list`,
         * `lists list`, and R5's `follow list`, `facts list`, `ideas blocked`), the
         * job choices (`jobs`), the clears asked after (`cleared since`), and the
         * proactivity dial (`proactive`). Everything else in the grammar changes
         * state on the server, so [dispatchAuto] treats anything that is not a
         * known read as a write — a new command verb defaults to the safe side
         * (sent once), never to the retrying side.
         */
        fun isRead(arg: String): Boolean {
            val words = arg.trim().split(Regex("\\s+"))
            if (words.isEmpty()) return false
            // `jobs` alone reads every job's choice (R4); it changes nothing.
            if (words == listOf("jobs")) return true
            // `proactive` alone reads the Agents Bring Up dial (R5); it changes nothing.
            if (words == listOf("proactive")) return true
            // `waiting` alone reads what every agent waits on the person for (R6); it changes nothing.
            if (words == listOf("waiting")) return true
            if (words.size < 2) return false
            val head = words[0] + " " + words[1]
            return head == "goals list" || head == "lists list" || head == "cleared since" ||
                // R5's reads: the follow-through state, the kept facts, the blocked headings.
                head == "follow list" || head == "facts list" || head == "ideas blocked" ||
                // R6's reads: the workstreams a bot keeps, and what a topic search finds.
                head == "work list" || head == "memory find"
        }

        private val JSON_MEDIA = "application/json".toMediaType()

        /** The plugin route's client: the same patience as the dispatch's thirty seconds. */
        private val API_CLIENT: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()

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
