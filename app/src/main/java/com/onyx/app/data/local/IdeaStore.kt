package com.onyx.app.data.local

import android.content.Context
import com.onyx.app.data.model.AgentIdea
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * **What this phone keeps for Ideas, per connection**: the agents' offered cards
 * (as notes arrive — the push service is their only writer), in the wire's own
 * shape. The scope is the connection's own id — the same key its pairing carries —
 * so one server's ideas never stand in for another's. What a card's actions say
 * back (its clear, its feedback) rides the Briefings store's queues, which the
 * briefings' sync already says to the plugin; this store is the deck itself.
 */
class IdeaStore(private val text: TextStore) {

    constructor(context: Context) : this(PreferencesTextStore(context, PREFERENCES))

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** The ideas kept for this connection, as kept (newest offer first), none older than three days. */
    fun ideas(scope: String, now: Long = System.currentTimeMillis()): List<AgentIdea> {
        val raw = text.get("ideas:$scope") ?: return emptyList()
        val rows = runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return AgentIdea.kept(
            rows.mapNotNull { element -> (element as? JsonObject)?.let { ideaFrom(it) } },
            now,
        )
    }

    fun saveIdeas(scope: String, ideas: List<AgentIdea>) {
        text.put("ideas:$scope", buildJsonArray { ideas.forEach { add(ideaTo(it)) } }.toString())
    }

    /**
     * **A note of ideas arriving, kept** — the intake the push service runs for
     * every `ideas` note: false for a note that offered nothing that survived.
     */
    fun take(scope: String, offered: List<AgentIdea>, now: Long = System.currentTimeMillis()): Boolean {
        val kept = AgentIdea.takeInto(ideas(scope, now), offered, now) ?: return false
        saveIdeas(scope, kept)
        return true
    }

    /** One idea put off until [until]; its card is out of the deck till then. */
    fun snooze(scope: String, id: String, until: Long) {
        saveIdeas(scope, AgentIdea.snoozed(ideas(scope), id, until))
    }

    /** One idea taken or put away: gone. True when it was here. */
    fun remove(scope: String, id: String): Boolean {
        val kept = ideas(scope)
        if (kept.none { it.id == id }) return false
        saveIdeas(scope, AgentIdea.removed(kept, id))
        return true
    }

    /**
     * Ideas dealt with on another of the person's devices, by their clear ids
     * (a `clear` note's business here). True when one was here.
     */
    fun removeCleared(scope: String, ids: Set<String>): Boolean {
        val left = AgentIdea.removedCleared(ideas(scope), ids) ?: return false
        saveIdeas(scope, left)
        return true
    }

    // -- The idea's shape on disk ---------------------------------------------------

    private fun ideaTo(idea: AgentIdea): JsonObject = buildJsonObject {
        put("id", idea.id)
        put("profile", idea.profile)
        put("agent", idea.agent)
        put("title", idea.title)
        idea.why?.let { put("why", it) }
        put("request", idea.request)
        put("at", idea.at)
        idea.snoozedUntil?.let { put("snoozedUntil", it) }
    }

    private fun ideaFrom(obj: JsonObject): AgentIdea? {
        val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() } ?: return null
        fun str(key: String): String? = obj[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }
        return AgentIdea(
            id = id,
            profile = str("profile") ?: "default",
            agent = obj["agent"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            why = str("why"),
            request = obj["request"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            at = obj["at"]?.jsonPrimitive?.longOrNull ?: 0,
            snoozedUntil = obj["snoozedUntil"]?.jsonPrimitive?.longOrNull,
        )
    }

    companion object {
        const val PREFERENCES = "onyx_ideas"
    }
}
