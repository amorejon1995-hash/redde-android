package com.onyx.app.data.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * **Side chats** (Redde 2.8, plugin 1.58; `Echo/Services/SideChats.swift`): a
 * new chat started from one message of another, about it, so the first keeps
 * its thread. It goes by the same connection and agent; the message it is
 * about stands quoted over its composer, and the first message sent carries
 * the quote with it. Kept apart from the chat list, a side chat is reached
 * from the chat it came from, and has a way back to it.
 *
 * Not a fork of the server's session: which chat is whose side chat is kept
 * on this device, by connection and session — this file is that keeping,
 * as pure logic; the store in the app persists [Links] as JSON.
 */
object SideChats {
    const val MOST: Int = 200
    const val LONGEST_QUOTE: Int = 1_200

    /** A side chat's link back: the chat it came from, and what it's about. */
    data class Link(
        /** The parent chat's session. */
        val parent: String,
        /** The parent chat's title then. */
        val title: String,
        /** What it's about: the start of the message it quotes. */
        val about: String,
        /** When it was started, epoch milliseconds. */
        val at: Long,
    )

    /** Every link kept, by `"<connection>|<session>"`. */
    data class Links(val byKey: Map<String, Link> = emptyMap()) {
        fun linkOf(session: String?, connection: String): Link? =
            session?.let { byKey[key(it, connection)] }

        fun isSide(session: String, connection: String): Boolean = byKey.containsKey(key(session, connection))

        /** This chat's side chats, newest first: (session, link). */
        fun sidesOf(parent: String?, connection: String): List<Pair<String, Link>> {
            if (parent == null) return emptyList()
            val prefix = connection + "|"
            return byKey.entries.mapNotNull { (k, link) ->
                if (k.startsWith(prefix) && link.parent == parent) {
                    k.substring(prefix.length) to link
                } else {
                    null
                }
            }.sortedByDescending { it.second.at }
        }

        /** The sessions that are side chats on this connection: kept out of the chat list. */
        fun sideSessions(connection: String): Set<String> {
            val prefix = connection + "|"
            return byKey.keys.filter { it.startsWith(prefix) }.map { it.substring(prefix.length) }.toSet()
        }

        fun add(session: String, connection: String, link: Link): Links {
            var next = byKey + (key(session, connection) to link)
            if (next.size > MOST) {
                val drop = next.entries.sortedBy { it.value.at }.take(next.size - MOST).map { it.key }
                next = next - drop
            }
            return Links(next)
        }

        fun remove(session: String, connection: String): Links = Links(byKey - key(session, connection))

        val text: String
            get() = buildString {
                append('{')
                var first = true
                for ((k, v) in byKey) {
                    if (!first) append(',')
                    first = false
                    append(Json.encodeToString(k))
                    append(':')
                    append('{')
                    append("\"parent\":").append(Json.encodeToString(v.parent))
                    append(",\"title\":").append(Json.encodeToString(v.title))
                    append(",\"about\":").append(Json.encodeToString(v.about))
                    append(",\"at\":").append(v.at)
                    append('}')
                }
                append('}')
            }

        companion object {
            fun fromText(text: String): Links {
                val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                    ?: return Links()
                val out = LinkedHashMap<String, Link>()
                for ((k, v) in root) {
                    val obj = v as? JsonObject ?: continue
                    val parent = obj["parent"]?.jsonPrimitive?.contentOrNull ?: continue
                    out[k] = Link(
                        parent = parent,
                        title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "",
                        about = obj["about"]?.jsonPrimitive?.contentOrNull ?: "",
                        at = obj["at"]?.jsonPrimitive?.longOrNull ?: 0L,
                    )
                }
                return Links(out)
            }
        }
    }

    private fun key(session: String, connection: String): String = "$connection|$session"

    /** A message's words as the side chat quotes them: plain, clipped. */
    fun quote(text: String): String {
        val plain = text.trim()
        return if (plain.length > LONGEST_QUOTE) plain.substring(0, LONGEST_QUOTE) + "…" else plain
    }

    /** What it's about: the quote's first line, clipped to a line of the strip. */
    fun about(text: String): String {
        val line = quote(text).split("\n").firstOrNull() ?: ""
        return if (line.length > 60) line.substring(0, 60) + "…" else line
    }

    /**
     * The first message of a side chat, as it is sent: the quote standing over
     * it, then the person's words. (The reference carries the quote as its own
     * part of the message; here it rides as a quotation block in the text, so
     * any client shows what the chat is about.)
     */
    fun firstMessage(quote: String, words: String): String {
        val quoted = quote.lines().joinToString("\n") { "> $it" }
        return if (words.isBlank()) quoted else "$quoted\n\n$words"
    }
}
