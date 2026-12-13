package com.onyx.app.data.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * **Waiting on you** (Redde 2.8, plugin 1.60; `waiting.py` + `pending.py`, read
 * with the one command `waiting`): everything the person's agents wait on them
 * for, the same on every device, because the server lists it — what each bot
 * waits for from its own file (`waiting`), and what every conversation waits
 * for (an approval, a question, a password, a key: `asks`). A wait answered
 * anywhere is gone from all of them: the list is re-asked, never kept.
 *
 * The parsers are the reference's (`NewDrawer.BotWait.parse`, `NewDrawer.asks`):
 * a malformed entry is left out, never guessed at; a reply that isn't the
 * plugin's (an older plugin, a Hermes that can't say) parses to null, which
 * the page shows as "this server can't say", not as an empty list.
 */
object Waiting {

    /** What a bot waits on the person for, as its profile listed it. */
    data class BotWait(
        val id: String,
        val profile: String,
        val title: String,
        /** What saying it in the bot's chat brings back: "go", or "put it in". */
        val word: String,
        val detail: String,
        /** When it was asked, epoch seconds. */
        val at: Long,
    )

    /** What one conversation waits on the person for (the reference's `WaitingRequest`). */
    data class Ask(
        /** The Hermes session's id: one entry a conversation, the newest ask. */
        val id: String,
        val kind: Kind,
        val title: String?,
        /** The command, or the question (clipped to 300, as the reference clips). */
        val text: String,
        val session: String,
        /** When it started waiting, epoch seconds. */
        val since: Long,
        /** When Hermes gives up waiting, epoch seconds. */
        val until: Long,
        val profile: String?,
        /**
         * Hermes's own id for this wait (the pending entry's `id`), when the
         * plugin's reply carries it (1.3.122, #37). The reference's parser
         * drops it; this port keeps it, because answering from the Waiting
         * surface — not from inside a conversation this phone may not even
         * list — needs to name the very wait it answers. Empty when an older
         * plugin doesn't say.
         */
        val requestId: String = "",
        /** The platform the waiting session lives on ("mattermost", "api_server"…), when said. */
        val platform: String? = null,
    ) {
        enum class Kind(val wire: String) {
            APPROVAL("approval"), QUESTION("question"), SUDO("sudo"), SECRET("secret");

            companion object {
                fun fromWire(raw: String?): Kind? = entries.firstOrNull { it.wire == raw }
            }
        }

        /** The drawer's words for what waits, kind by kind (the reference's own). */
        fun what(): String = when (kind) {
            Kind.APPROVAL -> "Wants to run a command"
            Kind.SUDO -> "Needs your password to run"
            Kind.QUESTION -> text
            Kind.SECRET -> "Needs a key: $text"
        }

        /** An approval or a password shows its text in the monospaced box. */
        val showsCommand: Boolean get() = (kind == Kind.APPROVAL || kind == Kind.SUDO) && text.isNotEmpty()
    }

    /** The whole answer: bot waits (newest first) and conversation asks (oldest first). */
    data class Listing(val waits: List<BotWait>, val asks: List<Ask>?)

    private const val PREFIX = "redde-push waiting "

    /** A bot's waits from the reply, or null when the reply isn't the plugin's. */
    fun parseWaits(reply: String): List<BotWait>? {
        val root = root(reply) ?: return null
        val rows = root["waiting"]?.jsonArray ?: return null
        return rows.mapNotNull { row ->
            val obj = row as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id") ?: return@mapNotNull null
            val title = obj.str("title") ?: return@mapNotNull null
            BotWait(
                id = id,
                profile = obj.str("profile") ?: "",
                title = title,
                word = obj.str("word")?.ifEmpty { null } ?: "go",
                detail = obj.str("detail") ?: "",
                at = obj.num("at")?.toLong() ?: 0L,
            )
        }.sortedByDescending { it.at }
    }

    /**
     * The conversations' asks from the reply: one entry a conversation, the
     * newest ask when it has more. Null when the server can't say (the `asks`
     * half absent) — the page then shows only the bots' waits.
     */
    fun parseAsks(reply: String): List<Ask>? {
        val root = root(reply) ?: return null
        val rows = root["asks"]?.jsonArray ?: return null
        val found = LinkedHashMap<String, Ask>()
        for (row in rows) {
            val obj = row as? JsonObject ?: continue
            val kind = Ask.Kind.fromWire(obj.str("kind")) ?: continue
            val session = obj.str("session")?.ifEmpty { null } ?: continue
            val at = obj.num("at") ?: continue
            val until = obj.num("until") ?: continue
            if (until <= at) continue
            val ask = Ask(
                id = session,
                kind = kind,
                title = obj.str("title")?.ifEmpty { null },
                text = (obj.str("text") ?: "").take(300),
                session = session,
                since = at.toLong(),
                until = until.toLong(),
                profile = obj.str("profile")?.ifEmpty { null },
                requestId = obj.str("id") ?: "",
                platform = obj.str("platform")?.ifEmpty { null },
            )
            val kept = found[session]
            if (kept != null && kept.since > ask.since) continue
            found[session] = ask
        }
        return found.values.sortedBy { it.since }
    }

    fun parse(reply: String): Listing? {
        val waits = parseWaits(reply) ?: return null
        return Listing(waits, parseAsks(reply))
    }

    private fun root(reply: String): JsonObject? {
        val line = reply.trim()
        if (!line.startsWith(PREFIX)) return null
        return runCatching { Json.parseToJsonElement(line.substring(PREFIX.length)).jsonObject }.getOrNull()
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

    private fun JsonObject.num(key: String): Double? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.doubleOrNull
}
