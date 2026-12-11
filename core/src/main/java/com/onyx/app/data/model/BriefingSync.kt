package com.onyx.app.data.model

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * **The plugin lines Briefings sync by** (`JobChoiceSync` and `NoteClears` in the
 * reference): how a job's choice is said (`job <choice> <profile>|<job id> [name]`),
 * how all of them are read back (`jobs` → `redde-push jobs <base64url JSON>`), and
 * how clears are asked after (`cleared since` → `redde-push cleared-since <now> <ids>`).
 * Pure: the same lines, read and written, that the tests hold against the plugin's
 * own shapes (redde-push 1.62).
 */
object JobChoiceProtocol {

    /** The plugin's command for a choice; null for a job key it wouldn't take. */
    fun commandLine(choice: JobNoticeChoice, jobKey: String, title: String): String? {
        if (!jobKey.contains("|") || jobKey.any { it.isWhitespace() } || jobKey.length > 200) return null
        val name = title.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        return listOf("job", choice.wire, jobKey, name.take(80))
            .filter { it.isNotEmpty() }
            .joinToString(" ")
    }

    /**
     * The plugin's answer to `jobs`: job → its choice and name. Null for any other
     * answer (an older plugin's, which doesn't keep choices).
     */
    fun choices(reply: String): Map<String, JobNoticeEntry>? {
        val words = reply.trim().split(" ")
        if (words.size != 3 || words[0] != "redde-push" || words[1] != "jobs") return null
        val data = decodeBase64Url(words[2]) ?: return null
        val found = runCatching {
            Json.parseToJsonElement(String(data, Charsets.UTF_8)).jsonObject
        }.getOrNull() ?: return null
        val out = mutableMapOf<String, JobNoticeEntry>()
        for ((job, value) in found) {
            val row = value as? JsonArray ?: continue
            val raw = row.getOrNull(0)?.jsonPrimitive?.contentOrNull ?: continue
            val choice = JobNoticeChoice.fromWire(raw) ?: continue
            out[job] = JobNoticeEntry(choice, row.getOrNull(1)?.jsonPrimitive?.contentOrNull.orEmpty())
        }
        return out
    }

    /** The `mutes` line for the jobs hidden here: their keys, each until shown again. */
    fun mutesLine(deviceIds: List<String>, hiddenJobKeys: Collection<String>): String? {
        if (deviceIds.isEmpty()) return null
        val pairs = hiddenJobKeys.sorted().joinToString(",") { key ->
            "${JobNotices.muteKey(key)}=${JobNotices.MUTE_UNTIL}"
        }
        return if (pairs.isEmpty()) "mutes ${deviceIds.joinToString(",")}"
        else "mutes ${deviceIds.joinToString(",")} $pairs"
    }

    private fun decodeBase64Url(value: String): ByteArray? =
        runCatching { Base64.getUrlDecoder().decode(value) }.getOrNull()
}

/** The clears half of the sync: what was cleared elsewhere, asked after by time. */
object ClearedProtocol {

    /** The plugin's answer to `cleared since`: its clock now, and the notes cleared since. */
    fun clearedSince(reply: String): Pair<Long, List<String>>? {
        val words = reply.trim().split(" ")
        if (words.size != 4 || words[0] != "redde-push" || words[1] != "cleared-since") return null
        val now = words[2].toLongOrNull() ?: return null
        val ids = if (words[3] == "-") emptyList()
        else words[3].split(",").filter { AgentBriefing.isNoteId(it) }
        return now to ids
    }

    /** The `cleared` line: this device's ids (so it isn't told of its own), then the notes'. */
    fun clearedLine(deviceIds: List<String>, noteIds: List<String>): String =
        "cleared ${deviceIds.joinToString(",").ifEmpty { "-" }} ${noteIds.joinToString(",")}"
}
