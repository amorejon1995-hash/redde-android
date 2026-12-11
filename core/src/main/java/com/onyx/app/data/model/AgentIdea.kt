package com.onyx.app.data.model

import java.security.MessageDigest
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray

/**
 * **Things an agent could do for the person, offered as cards** (`AgentIdea` in the
 * reference; the plugin's `suggest_to_user`, 1.9): taken with a swipe, the request
 * goes to that agent as the person's message; put away, it is gone. The follow-through
 * returns ride the same cards (the plugin offers them through `ideas.offer`), so this
 * deck is where what the agent brings up on its own lands. The newest offer's cards
 * come first; at most [MOST], and none older than three days.
 *
 * Pure rules over the kept list; the store on the phone keeps the list itself.
 * Times are epoch milliseconds here; the wire's are seconds.
 */
data class AgentIdea(
    /** The offer's id and the idea's place in it ("<offerId>/<index>"). */
    val id: String,
    /** The agent's profile ("default", the main agent) and what it is called. */
    val profile: String,
    val agent: String,
    val title: String,
    val why: String?,
    /** What goes to the agent when the card is taken, as the person would say it. */
    val request: String,
    val at: Long,
    /** Put off until then ("Later"): out of the deck till it comes round. */
    val snoozedUntil: Long? = null,
) {
    /** When it came, or came back from Later. */
    val shownAt: Long get() = maxOf(at, snoozedUntil ?: at)

    /** Showing now: not put off till later. */
    fun showing(now: Long): Boolean = (snoozedUntil ?: Long.MIN_VALUE) <= now

    /**
     * The card's id as a note id, the same on every device: what is told to the
     * plugin when it's taken or put away here, so it goes from the others too
     * (the `cleared` channel of R4).
     */
    val clearID: String get() = sha256Hex("idea:$id").substring(0, 12)

    companion object {
        const val MOST = 20
        const val KEPT_FOR = 3L * 86_400_000

        /** The kept ones: younger than three days by when they last showed. */
        fun kept(all: List<AgentIdea>, now: Long): List<AgentIdea> =
            all.filter { now - it.shownAt < KEPT_FOR }

        /**
         * The ones to show now: the ones back from Later first among them, by when
         * they came back; then the ones never put off, in the order they are kept.
         */
        fun showing(all: List<AgentIdea>, now: Long): List<AgentIdea> {
            val kept = kept(all, now)
            val back = kept.filter { it.snoozedUntil != null && it.showing(now) }
                .sortedByDescending { it.shownAt }
            return back + kept.filter { it.snoozedUntil == null }
        }

        /** When the next one put off comes back, for a reload then. */
        fun nextBack(all: List<AgentIdea>, now: Long): Long? =
            kept(all, now).mapNotNull { it.snoozedUntil }.filter { it > now }.minOrNull()

        /**
         * **A note of ideas arriving, kept**: the offered ones ahead of the ones
         * before, an older card of the same offer replaced, at most [MOST] in all.
         * Null when the note offered nothing that survived (an idea with no request
         * is no idea — the plugin drops those too, and the phone agrees).
         */
        fun takeInto(kept: List<AgentIdea>, offered: List<AgentIdea>, now: Long): List<AgentIdea>? {
            val fresh = offered.filter { it.request.isNotBlank() }
            if (fresh.isEmpty()) return null
            val before = kept(kept, now).filter { old -> fresh.none { it.id == old.id } }
            return (fresh + before).take(MOST)
        }

        /** Put off until [until] ("Later"); the list without it when it isn't there. */
        fun snoozed(all: List<AgentIdea>, id: String, until: Long): List<AgentIdea> =
            all.map { if (it.id == id) it.copy(snoozedUntil = until) else it }

        /** Taken or put away: off the list. */
        fun removed(all: List<AgentIdea>, id: String): List<AgentIdea> = all.filter { it.id != id }

        /**
         * Cards dealt with on another device, by their [clearID]s. The list left,
         * or null when none of them was here.
         */
        fun removedCleared(all: List<AgentIdea>, ids: Set<String>): List<AgentIdea>? {
            if (ids.isEmpty()) return null
            val left = all.filter { it.clearID !in ids }
            return if (left.size == all.size) null else left
        }

        /**
         * What goes to the agent when the card is taken: the request, and the reason
         * it gave, so it starts the new chat knowing why. Words to the model:
         * English, as the reference writes them.
         */
        fun message(idea: AgentIdea): String {
            val why = idea.why?.trim().orEmpty()
            if (why.isEmpty()) return idea.request
            val reason = if (why.last() in ".!?") why else "$why."
            return "${idea.request}\n\n(Your idea, \"${idea.title}\": $reason)"
        }

        /** The hex SHA-256 of a text — the clear ids' making (the plugin's own digest shape). */
        fun sha256Hex(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }
}

/**
 * **What the person said not to suggest** (Don't Suggest This on an idea, plugin
 * 1.36), kept on the Hermes for every agent: `ideas block|unblock <heading>` and
 * `ideas blocked`, the headings base64url. The plugin's answers are exact lines.
 */
object IdeasBlocked {

    fun line(verb: String, title: String): String =
        "ideas $verb ${Base64.getUrlEncoder().withoutPadding().encodeToString(title.toByteArray(Charsets.UTF_8))}"

    /** Said and done, for `block`: the plugin's exact answer. */
    fun blockedAnswer(reply: String): Boolean = reply.trim() == "redde-push ideas blocked"

    /** Said and done, for `unblock`: the plugin's exact answer. */
    fun unblockedAnswer(reply: String): Boolean = reply.trim() == "redde-push ideas unblocked"

    /** The headings kept, from an `ideas blocked` answer; null when it isn't one. */
    fun parse(reply: String): List<String>? {
        val prefix = "redde-push ideas blocked "
        val rest = reply.trim()
        if (!rest.startsWith(prefix)) return null
        val data = runCatching {
            Base64.getUrlDecoder().decode(rest.substring(prefix.length).trim())
        }.getOrNull() ?: return null
        return runCatching {
            Json.parseToJsonElement(String(data, Charsets.UTF_8)).jsonArray
                .mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { p -> p.isString }?.content }
        }.getOrNull()
    }

    /** The command that says one of an agent's cards was touched (plugin 1.36). */
    fun touchedLine(profile: String): String = "ideas touched ${profile.ifEmpty { "default" }}"
}
