package com.onyx.app.data.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * The **Work page**'s other two thirds (Redde 2.8; `work.py`, plugin 1.54):
 * work the person asked a bot for, kept by the plugin — **Planned** (still
 * open: starting, working, or waiting on the person) and **Made** (what was
 * made, last first), read with `work list <profile>`. The board between them
 * is the Kanban the app already has. Stopping or answering a stream goes by
 * its ref, the short id the list shows: `work stop <profile> <ref>`,
 * `work answer <profile> <ref> <choice>` (once / session / always / deny).
 */
object WorkStreams {

    data class Stream(
        /** The short ref its commands take ("W3"). */
        val id: String,
        val title: String,
        /** starting / working / needs_you / done / failed / stopped, as the plugin keeps it. */
        val status: String,
        /** Its own chat: the hidden session it runs in. */
        val session: String,
        val engine: String?,
        /** The chat that started it. */
        val chat: String?,
        /** Its latest answer, or what it waits on (600 characters at most). */
        val last: String,
        /** What it waits on the person for, while it needs them: the command to approve. */
        val asked: String?,
        val createdMillis: Long,
        val updatedMillis: Long,
        val endedMillis: Long?,
    ) {
        /** Planned: still open. */
        val planned: Boolean get() = status == "starting" || status == "working" || status == "needs_you"

        /** Made: finished, either way (a stopped one was made to stop). */
        val made: Boolean get() = status == "done" || status == "failed" || status == "stopped"

        val needsAnswer: Boolean get() = status == "needs_you" && !asked.isNullOrEmpty()

        /** Run by the Hermes API: its approval is answered from the Work page itself. */
        val viaAPI: Boolean get() = engine == "api"
    }

    data class Listing(val profile: String, val engine: String?, val streams: List<Stream>) {
        val planned: List<Stream> get() = streams.filter { it.planned }
        val made: List<Stream> get() = streams.filter { it.made }.sortedByDescending { it.endedMillis ?: it.updatedMillis }
    }

    private const val PREFIX = "redde-push work "

    /** The listing from the reply, or null when the reply isn't the plugin's. */
    fun parse(reply: String): Listing? {
        val line = reply.trim()
        if (!line.startsWith(PREFIX)) return null
        val root = runCatching { Json.parseToJsonElement(line.substring(PREFIX.length)).jsonObject }.getOrNull()
            ?: return null
        val rows = root["work"]?.jsonArray ?: return null
        val streams = rows.mapNotNull { row ->
            val obj = row as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id")?.ifEmpty { null } ?: return@mapNotNull null
            // A stream without its own chat can't be opened or answered: left out, as the reference leaves it.
            val session = obj.str("session")?.ifEmpty { null } ?: return@mapNotNull null
            Stream(
                id = id,
                title = obj.str("title") ?: "",
                // A state this build doesn't know reads as still working, as the
                // reference's parse falls back — never as neither Planned nor Made.
                status = obj.str("status")?.takeIf {
                    it in setOf("starting", "working", "needs_you", "done", "failed", "stopped")
                } ?: "working",
                session = session,
                engine = obj.str("engine")?.ifEmpty { null },
                chat = obj.str("chat")?.ifEmpty { null },
                last = obj.str("last") ?: "",
                asked = obj.str("asked")?.ifEmpty { null },
                createdMillis = (obj.num("created") ?: 0.0).toLong() * 1000,
                updatedMillis = (obj.num("updated") ?: 0.0).toLong() * 1000,
                endedMillis = obj.num("ended")?.let { it.toLong() * 1000 },
            )
        }
        return Listing(
            profile = root.str("profile") ?: "",
            engine = root.str("engine")?.ifEmpty { null },
            streams = streams,
        )
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

    private fun JsonObject.num(key: String): Double? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.let {
            it.contentOrNull?.toDoubleOrNull() ?: it.longOrNull?.toDouble()
        }
}
