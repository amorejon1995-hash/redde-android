package com.onyx.app.push

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A note: the sealed JSON a Hermes sends a paired phone through the relay (`PushNote` in the
 * plugin's `core.py`). The field names are the wire format — single letters, kept short because
 * a push payload is small: `k` kind, `s` session, `t` title, `b` body, `d` detail, `n` host name,
 * `at` epoch seconds, `h` digest of the text it waits on, `c` choices, `a` seconds it waits,
 * `m` the note's own id (how a later "clear" names it), `g` room, `w` who waits, `r` request id,
 * `x` reference, `p` profile.
 *
 * A briefing's own fields (plugin 1.9+): `i` the job it came from, `j` the session its run
 * was in, `e` where its weather is for, `u` when a heads-up's event starts (ISO 8601), `r`
 * where it is (the same letter a request id rides on for other kinds — a routine note's
 * `r` is its place), `z` "drawer" when another device keeps the job's runs quiet, and
 * `o` the goal a check-in belongs to (such a note is the goal's, never a briefing).
 * For a routine note, `d` is the agent's name and `w` is its state ("failed"), not who waits.
 *
 * An `ideas` note's own fields (plugin 1.9+, R5): `i` the offer's id, `d` the agent's
 * name, `p` its profile, and `y` the ideas themselves, each `{t, w, r}` — a heading,
 * why it would, and the request Do It sends. Its `z` is "drawer" or "away" (the push
 * was sealed for a device not in use); either way the note is a quiet one.
 */
data class PushNote(
    val version: Int,
    val kind: String,
    val session: String,
    val title: String,
    val body: String,
    val detail: String,
    val host: String,
    val at: Long,
    val digest: String?,
    val choices: List<String>,
    val waitSeconds: Int?,
    val id: String?,
    val room: String,
    val who: String,
    val requestId: String,
    val ref: String,
    val profile: String,
    /** A briefing's job (its `i`); empty for any other note. */
    val jobId: String = "",
    /** The session a briefing's run was in (its `j`). */
    val runSession: String = "",
    /** Where a briefing's weather is for (its `e`). */
    val weatherPlace: String = "",
    /** When a heads-up's event starts, ISO 8601 (its `u`). */
    val eventStart: String = "",
    /** A heads-up's place (its `r` on a routine note). */
    val place: String = "",
    /** Kept to the drawer on another of the person's devices (its `z` is "drawer"). */
    val drawer: Boolean = false,
    /** The goal a check-in belongs to (its `o`); empty unless the note is a goal's. */
    val goal: String = "",
    /** The ideas an `ideas` note offers (its `y`); empty for any other note. */
    val ideas: List<Idea> = emptyList(),
    /**
     * The plugin's own ask for how loudly this note comes (its `l`, plugin 1.57):
     * "now" needs the person, "look" is about today. Empty when the note carries
     * none — the person's own levels then decide (R6, `NoteLevels`).
     */
    val levelMark: String = "",
) {
    /** One offered idea on the wire: its heading, why the agent would, and the ask. */
    data class Idea(val title: String?, val why: String?, val request: String?)
    /** What a notification shows for this note: title, optional subtitle, body. */
    data class Filled(val title: String, val subtitle: String?, val body: String)

    /**
     * The notification's wording, kind by kind — the reference's rules, so both phones say the
     * same thing for the same note. Null when the kind has no wording of its own: the caller
     * then posts the generic line rather than guess.
     */
    fun filled(unnamedHost: String): Filled? = when (kind) {
        "reply" -> {
            val text = plain(body)
            if (text.isEmpty()) null
            else Filled(title.ifEmpty { "Redde" }, null, text)
        }
        "task" -> {
            val text = plain(body)
            if (text.isEmpty()) null
            else Filled("A task finished", title.ifEmpty { null }, text)
        }
        "failed" -> {
            val text = plain(body)
            Filled("Redde couldn't reply", title.ifEmpty { null }, text.ifEmpty { detail })
        }
        "approval" -> Filled(
            "Redde needs your approval",
            title.ifEmpty { null },
            listOf(detail, body).filter { it.isNotEmpty() }.joinToString("\n"),
        )
        "question" -> Filled(
            "Redde has a question",
            null,
            listOf(body, detail).filter { it.isNotEmpty() }.joinToString("\n"),
        )
        "sudo" -> Filled(
            "Redde needs a sudo password",
            null,
            body.ifEmpty { "Open Redde to enter it." },
        )
        "secret" -> Filled(
            "Redde needs a secret",
            null,
            listOf(body, detail).filter { it.isNotEmpty() }.joinToString("\n"),
        )
        "paired" -> Filled("Paired with ${host.ifEmpty { unnamedHost }}", null, body)
        "test" -> Filled("Redde · ${host.ifEmpty { unnamedHost }}", null, body)
        // The kinds whose wording is the note's own title and body, carried as-is.
        "widget", "group", "group_wait", "routine" ->
            Filled(title.ifEmpty { "Redde" }, null, plain(body).ifEmpty { body })
        // An agent's ideas (R5): its name and how many, the first few as bullets —
        // a quiet note, as the reference posts it (its passive level).
        "ideas" -> {
            val count = ideas.size
            val heading = if (detail.isNotEmpty()) "$detail has $count ideas for you"
            else "Your agent has $count ideas for you"
            val bullets = ideas.mapNotNull { it.title ?: it.request }.take(5)
                .joinToString("\n") { "• $it" }
            Filled(heading, null, bullets)
        }
        else -> null
    }

    /** The ids a "clear" note names: the notes it withdraws, comma-separated in its body. */
    val clearedIds: List<String>
        get() = if (kind == "clear") body.split(",").map { it.trim() }.filter { it.isNotEmpty() } else emptyList()

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Parses an opened note; null when the JSON is not a note at all. */
        fun parse(text: String): PushNote? {
            val root = try {
                json.parseToJsonElement(text).jsonObject
            } catch (error: Exception) {
                return null
            }
            val kind = root.str("k")
            if (kind.isEmpty()) return null
            return PushNote(
                version = root.int("v") ?: 1,
                kind = kind,
                session = root.str("s"),
                title = root.str("t"),
                body = root.str("b"),
                detail = root.str("d"),
                host = root.str("n"),
                at = root.long("at") ?: 0,
                digest = root.str("h").ifEmpty { null },
                choices = root.strList("c"),
                waitSeconds = root.int("a"),
                id = root.str("m").ifEmpty { null },
                room = root.str("g"),
                who = root.str("w"),
                requestId = root.str("r"),
                ref = root.str("x"),
                profile = root.str("p"),
                jobId = root.str("i"),
                runSession = root.str("j"),
                weatherPlace = root.str("e"),
                eventStart = root.str("u"),
                place = root.str("r"),
                drawer = root.str("z") == "drawer",
                goal = root.str("o"),
                ideas = root.ideas("y"),
                levelMark = root.str("l"),
            )
        }

        /**
         * The notification's collapse identity: the same derivation the plugin stamps on the
         * push, so a fresher note replaces the one it supersedes instead of stacking.
         * Kinds that end a turn collapse together; an approval is told apart by the command it
         * waits on, a room note by the room and the text, a routine by profile and title.
         */
        fun collapseId(noteKey: ByteArray, note: PushNote): String {
            val kind = if (note.kind in setOf("reply", "task", "failed")) "reply" else note.kind
            val about = when (note.kind) {
                "approval" -> note.body
                "group" -> "${note.room}|${note.at}|${PushCrypto.digestOf(note.body)}"
                "group_wait" -> "${note.room}|${note.who}|${note.digest ?: note.ref}"
                "routine" -> "${note.profile}|${note.title}|${note.at}"
                else -> ""
            }
            val material = noteKey + "$kind|${note.session}|$about".toByteArray(Charsets.UTF_8)
            return PushCrypto.sha256Hex(material).substring(0, 32)
        }

        /** The stable Int notification id a collapse identity maps to. */
        fun notificationId(collapseId: String): Int =
            collapseId.substring(0, 8).toLong(16).toInt()
    }
}

/** Markdown, lightly undone — the plugin's wording rules for what a notification can show. */
fun plain(markdown: String): String {
    var text = markdown
        .replace("**", "")
        .replace("`", "")
    text = text.lines().joinToString("\n") { line ->
        if (line.startsWith("- ")) "• " + line.substring(2) else line
    }
    return text.trim().take(300)
}

private fun JsonObject.str(key: String): String =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonObject.int(key: String): Int? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.intOrNull

private fun JsonObject.long(key: String): Long? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.toLongOrNull()

private fun JsonObject.strList(key: String): List<String> =
    (this[key] as? kotlinx.serialization.json.JsonArray)?.mapNotNull {
        (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    } ?: emptyList()

/** An `ideas` note's offered ideas (its `y`): each an object of `t`, `w`, `r`. */
private fun JsonObject.ideas(key: String): List<PushNote.Idea> =
    (this[key] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { element ->
        val row = element as? JsonObject ?: return@mapNotNull null
        PushNote.Idea(
            title = row.str("t").ifEmpty { null },
            why = row.str("w").ifEmpty { null },
            request = row.str("r").ifEmpty { null },
        )
    } ?: emptyList()
