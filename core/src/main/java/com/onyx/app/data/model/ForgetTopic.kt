package com.onyx.app.data.model

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * **Forget a Topic** (Redde 2.8; `memorytopics.py`, plugin 1.59): what the
 * person's agents keep about a topic, found by `memory find <topic>`, and
 * forgotten by `memory forget <request>` — the request names each kept line
 * word for word, and the plugin strikes only the lines that still read so.
 * Blocking the topic too keeps the agents from writing it down again.
 */
object ForgetTopic {

    /** One agent's kept words about the topic: its standing notes and its memory. */
    data class Agent(
        val profile: String,
        val name: String,
        val user: List<String>,
        val memory: List<String>,
    ) {
        val lines: Int get() = user.size + memory.size
    }

    /** What the topic search found, from the reply. */
    data class Found(
        val topic: String,
        val agents: List<Agent>,
        /** Facts about the topic the memory search keeps. */
        val facts: List<String>,
        val provider: String?,
    ) {
        val totalLines: Int get() = agents.sumOf { it.lines } + facts.size
        val isEmpty: Boolean get() = totalLines == 0
    }

    private const val PREFIX = "redde-push memory found "

    /** The findings from the reply, or null when the reply isn't the plugin's. */
    fun parse(reply: String): Found? {
        val line = reply.trim()
        if (!line.startsWith(PREFIX)) return null
        val root = runCatching { Json.parseToJsonElement(line.substring(PREFIX.length)).jsonObject }.getOrNull()
            ?: return null
        val topic = root.str("topic") ?: return null
        val agents = (root["agents"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { row ->
            val obj = row as? JsonObject ?: return@mapNotNull null
            val profile = obj.str("profile") ?: return@mapNotNull null
            Agent(
                profile = profile,
                name = obj.str("name") ?: profile,
                user = obj.lines("user"),
                memory = obj.lines("memory"),
            )
        } ?: emptyList()
        return Found(
            topic = topic,
            agents = agents,
            facts = (root["facts"] as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList(),
            provider = root.str("provider")?.ifEmpty { null },
        )
    }

    /**
     * The forget request for [found], whole or in part: [agents] and [facts]
     * are what stays selected. Encoded for the command, as the plugin reads it
     * (base64url of the JSON, no padding).
     */
    fun request(found: Found, agents: List<Agent>, facts: List<String>, block: Boolean): String {
        val json = buildJsonObject {
            put("agents", buildJsonArray {
                for (agent in agents) {
                    add(buildJsonObject {
                        put("profile", agent.profile)
                        put("user", buildJsonArray { for (line in agent.user) add(kotlinx.serialization.json.JsonPrimitive(line)) })
                        put("memory", buildJsonArray { for (line in agent.memory) add(kotlinx.serialization.json.JsonPrimitive(line)) })
                    })
                }
            })
            put("facts", buildJsonArray { for (fact in facts) add(kotlinx.serialization.json.JsonPrimitive(fact)) })
            put("block", block)
            put("topic", found.topic)
        }.toString()
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray(Charsets.UTF_8))
    }

    /** The topic itself, encoded for the `memory find` command. */
    fun encodeTopic(topic: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(topic.toByteArray(Charsets.UTF_8))

    /** What the forget reply says was struck: (removed, missed, blocked). */
    fun parseForgot(reply: String): Triple<Int, Int, Boolean>? {
        val line = reply.trim()
        val prefix = "redde-push memory forgot "
        if (!line.startsWith(prefix)) return null
        val root = runCatching { Json.parseToJsonElement(line.substring(prefix.length)).jsonObject }.getOrNull()
            ?: return null
        val removed = (root["removed"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.toIntOrNull()
            ?: return null
        val missed = (root["missed"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
        val blocked = (root["blocked"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull == "true"
        return Triple(removed, missed, blocked)
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

    private fun JsonObject.lines(key: String): List<String> =
        (this[key] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?: emptyList()
}
