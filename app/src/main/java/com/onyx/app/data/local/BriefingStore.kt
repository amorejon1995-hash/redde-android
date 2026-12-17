package com.onyx.app.data.local

import android.content.Context
import com.onyx.app.data.model.AgentBriefing
import com.onyx.app.data.model.AgentFeedback
import com.onyx.app.data.model.JobNoticeChoice
import com.onyx.app.data.model.JobNoticeEntry
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * **What this phone keeps for Briefings, per connection**: the briefings themselves
 * (as notes arrive — the push service is their only writer), how each job's runs
 * reach the person ([JobNoticeEntry] by job key), what the person said of earlier
 * ones ([AgentFeedback]), and the plugin sync that rides along: the job choices not
 * yet said, the note clears not yet said, and when clears were last asked after.
 *
 * The scope is the connection's own id — the same key its pairing carries — so one
 * server's briefings never stand in for another's. The shapes are the wire's own
 * (the plugin's `jobs` answer is `{job: [choice, name]}`, kept as it comes).
 */
class BriefingStore(private val text: TextStore) {

    constructor(context: Context) : this(PreferencesTextStore(context, PREFERENCES))

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * How many times the kept briefings' JSON has actually been parsed (error #44):
     * reading the sheet's data must come from the ViewModel's in-memory copy, so
     * composing a sheet never raises this. Tests pin that.
     */
    var briefingsParseCount: Int = 0
        private set

    // -- Briefings ---------------------------------------------------------------

    /** The briefings kept for this connection, newest first, none older than a week. */
    fun briefings(scope: String, now: Long = System.currentTimeMillis()): List<AgentBriefing> {
        val raw = text.get("briefings:$scope") ?: return emptyList()
        briefingsParseCount++
        val rows = runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return rows.mapNotNull { element -> (element as? JsonObject)?.let { briefingFrom(it) } }
            .filter { now - it.shownAt < AgentBriefing.KEPT_FOR }
    }

    fun saveBriefings(scope: String, briefings: List<AgentBriefing>) {
        text.put("briefings:$scope", buildJsonArray { briefings.forEach { add(briefingTo(it)) } }.toString())
    }

    /**
     * **A briefing arriving, kept** — the intake the push service runs for every
     * `routine`/`brief` note: false for a note that is no briefing (a goal's
     * check-in among them), and for one whose job the person said not to show.
     * A run another device keeps to the drawer (`drawer` — plugin 1.34) makes its
     * job Drawer Only here too, where the person had not chosen themselves.
     */
    fun take(scope: String, incoming: AgentBriefing, drawer: Boolean, now: Long = System.currentTimeMillis()): Boolean {
        var choice = choiceFor(scope, incoming.jobKey)
        // A drawer run (plugin 1.34) makes its job Drawer Only here too, where the
        // person's standing choice is the default Notify — the reference's own rule
        // (`take`, AgentBriefings.swift): the other device's quieter word stands
        // until the person picks Notify again and a non-drawer run lands.
        if (drawer && choice == JobNoticeChoice.NOTIFY) {
            setChoice(scope, incoming.jobKey, JobNoticeChoice.DRAWER_ONLY, incoming.heading)
            choice = JobNoticeChoice.DRAWER_ONLY
        }
        val kept = AgentBriefing.takeInto(briefings(scope, now), incoming, choice, now) ?: return false
        saveBriefings(scope, kept)
        nameJob(scope, incoming.jobKey, incoming.heading)
        return true
    }

    /** One briefing read or gone: the kept copy follows. */
    fun update(scope: String, briefing: AgentBriefing) {
        val kept = briefings(scope).map { if (it.id == briefing.id) briefing else it }
        saveBriefings(scope, kept)
    }

    fun markRead(scope: String, id: String) {
        val kept = briefings(scope)
        val i = kept.indexOfFirst { it.id == id }
        if (i < 0 || kept[i].read) return
        saveBriefings(scope, kept.toMutableList().also { it[i] = it[i].copy(read = true) })
    }

    /** The briefings of these notes read (cleared on another of the person's devices). True when one was unread. */
    fun markReadNotes(scope: String, notes: Set<String>): Boolean {
        if (notes.isEmpty()) return false
        var changed = false
        val kept = briefings(scope).map { briefing ->
            if (!briefing.read && briefing.note != null && briefing.note in notes) {
                changed = true
                briefing.copy(read = true)
            } else briefing
        }
        if (changed) saveBriefings(scope, kept)
        return changed
    }

    /** Every run of that job read: its card leaves the deck whole. */
    fun markJobRead(scope: String, jobKey: String) {
        val kept = briefings(scope)
        if (kept.none { it.jobKey == jobKey && !it.read }) return
        saveBriefings(scope, kept.map { if (it.jobKey == jobKey && !it.read) it.copy(read = true) else it })
    }

    /** Every run of that job, gone. */
    fun removeJob(scope: String, jobKey: String) {
        saveBriefings(scope, briefings(scope).filter { it.jobKey != jobKey })
    }

    fun snooze(scope: String, id: String, until: Long?) {
        val kept = briefings(scope)
        val i = kept.indexOfFirst { it.id == id }
        if (i < 0) return
        saveBriefings(scope, kept.toMutableList().also {
            it[i] = it[i].copy(snoozedUntil = until, read = false)
        })
    }

    // -- Job choices ---------------------------------------------------------------

    fun choices(scope: String): Map<String, JobNoticeEntry> {
        val raw = text.get("notices:$scope") ?: return emptyMap()
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyMap()
        return obj.mapNotNull { (key, value) ->
            val entry = value as? JsonObject ?: return@mapNotNull null
            val choice = JobNoticeChoice.fromWire(entry["c"]?.jsonPrimitive?.contentOrNull)
                ?: return@mapNotNull null
            key to JobNoticeEntry(choice, entry["t"]?.jsonPrimitive?.contentOrNull.orEmpty())
        }.toMap()
    }

    fun choiceFor(scope: String, jobKey: String): JobNoticeChoice =
        choices(scope)[jobKey]?.choice ?: JobNoticeChoice.NOTIFY

    /** A choice kept for a job; Notify is the absence of an entry, as the reference keeps it. */
    fun setChoice(scope: String, jobKey: String, choice: JobNoticeChoice, title: String) {
        val entries = choices(scope).toMutableMap()
        if (choice == JobNoticeChoice.NOTIFY) entries.remove(jobKey)
        else entries[jobKey] = JobNoticeEntry(choice, title)
        saveChoices(scope, entries)
    }

    /** A job's newest name, where a choice is kept for it. */
    fun nameJob(scope: String, jobKey: String, title: String) {
        val entries = choices(scope)
        val entry = entries[jobKey] ?: return
        if (entry.title == title || title.isEmpty()) return
        saveChoices(scope, entries.toMutableMap().also { it[jobKey] = entry.copy(title = title) })
    }

    /** The jobs not shown, by key, for their mutes and the list to show them again. */
    fun hidden(scope: String): Map<String, JobNoticeEntry> =
        choices(scope).filter { it.value.choice == JobNoticeChoice.HIDDEN }

    private fun saveChoices(scope: String, entries: Map<String, JobNoticeEntry>) {
        text.put(
            "notices:$scope",
            buildJsonObject {
                entries.forEach { (key, entry) ->
                    put(key, buildJsonObject {
                        put("c", entry.choice.wire)
                        put("t", entry.title)
                    })
                }
            }.toString(),
        )
    }

    // -- Feedback -------------------------------------------------------------------

    fun feedback(scope: String): List<AgentFeedback> {
        val raw = text.get("feedback:$scope") ?: return emptyList()
        val rows = runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return rows.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val topic = AgentFeedback.Topic.fromWire(obj["topic"]?.jsonPrimitive?.contentOrNull)
                ?: return@mapNotNull null
            AgentFeedback(
                topic = topic,
                title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                agent = obj["agent"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                liked = obj["liked"]?.jsonPrimitive?.contentOrNull == "true",
                at = obj["at"]?.jsonPrimitive?.longOrNull ?: 0,
            )
        }
    }

    fun saveFeedback(scope: String, feedback: List<AgentFeedback>) {
        text.put(
            "feedback:$scope",
            buildJsonArray {
                feedback.forEach { item ->
                    add(buildJsonObject {
                        put("topic", item.topic.wire)
                        put("title", item.title)
                        put("agent", item.agent)
                        put("liked", item.liked)
                        put("at", item.at)
                    })
                }
            }.toString(),
        )
    }

    // -- Plugin sync queues -----------------------------------------------------------

    /** Job choices made here and not yet said to the plugin: job → [choice, name]. */
    fun pendingChoices(scope: String): Map<String, List<String>> {
        val raw = text.get("choicesPending:$scope") ?: return emptyMap()
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyMap()
        return obj.mapNotNull { (key, value) ->
            val row = (value as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }
                ?: return@mapNotNull null
            key to row
        }.toMap()
    }

    fun savePendingChoices(scope: String, pending: Map<String, List<String>>) {
        text.put(
            "choicesPending:$scope",
            buildJsonObject {
                pending.forEach { (key, row) ->
                    put(key, buildJsonArray { row.forEach { add(JsonPrimitive(it)) } })
                }
            }.toString(),
        )
    }

    /** Note ids cleared here and not yet said to the plugin (at most [CLEARS_KEPT]). */
    fun pendingClears(scope: String): List<String> {
        val raw = text.get("clearsPending:$scope") ?: return emptyList()
        val rows = runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return rows.mapNotNull { it.jsonPrimitive.contentOrNull }
    }

    fun savePendingClears(scope: String, ids: List<String>) {
        text.put(
            "clearsPending:$scope",
            buildJsonArray { ids.takeLast(CLEARS_KEPT).forEach { add(JsonPrimitive(it)) } }.toString(),
        )
    }

    /** When clears were last asked after on this connection (the plugin's clock, seconds). */
    fun clearedSince(scope: String): Long = text.get("clearedSince:$scope")?.toLongOrNull() ?: 0

    fun saveClearedSince(scope: String, seconds: Long) = text.put("clearedSince:$scope", seconds.toString())

    /** Feedback waiting to be folded into the daily jobs' prompts (FeedbackFold's debt). */
    fun feedbackOwed(scope: String): Boolean = text.get("feedbackOwed:$scope") == "1"

    fun setFeedbackOwed(scope: String, owed: Boolean) = text.put("feedbackOwed:$scope", if (owed) "1" else "")

    /** The prompt wording the daily jobs on the server were last folded with. */
    fun feedbackWording(scope: String): Int = text.get("feedbackWording:$scope")?.toIntOrNull() ?: 0

    fun setFeedbackWording(scope: String, wording: Int) = text.put("feedbackWording:$scope", wording.toString())

    // -- Your Day's own settings ---------------------------------------------------------

    /** A briefing's notification opens the run's chat instead of the briefing (Your Day's toggle). */
    fun briefingTapsOpenRun(scope: String): Boolean = text.get("tapsOpenRun:$scope") == "1"

    fun setBriefingTapsOpenRun(scope: String, on: Boolean) = text.put("tapsOpenRun:$scope", if (on) "1" else "")

    /** The calendars a daily job reads, picked on this device, by the job's name. */
    fun pickedCalendars(scope: String, jobName: String): List<String> {
        val raw = text.get("calendars:$scope:$jobName") ?: return emptyList()
        val rows = runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return rows.mapNotNull { it.jsonPrimitive.contentOrNull }
    }

    fun setPickedCalendars(scope: String, jobName: String, names: List<String>) {
        text.put(
            "calendars:$scope:$jobName",
            buildJsonArray { names.forEach { add(JsonPrimitive(it)) } }.toString(),
        )
    }

    // -- The briefing's shape on disk -------------------------------------------------------

    private fun briefingTo(briefing: AgentBriefing): JsonObject = buildJsonObject {
        put("id", briefing.id)
        put("title", briefing.title)
        put("agent", briefing.agent)
        put("text", briefing.text)
        put("at", briefing.at)
        put("failed", briefing.failed)
        put("read", briefing.read)
        briefing.note?.let { put("note", it) }
        briefing.eventAt?.let { put("eventAt", it) }
        briefing.place?.let { put("place", it) }
        briefing.snoozedUntil?.let { put("snoozedUntil", it) }
        briefing.profile?.let { put("profile", it) }
        briefing.job?.let { put("job", it) }
        briefing.runSession?.let { put("runSession", it) }
        briefing.weather?.let { put("weather", it) }
    }

    private fun briefingFrom(obj: JsonObject): AgentBriefing? {
        val id = obj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() } ?: return null
        fun str(key: String): String? = obj[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }
        fun num(key: String): Long? = obj[key]?.jsonPrimitive?.longOrNull
        return AgentBriefing(
            id = id,
            title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            agent = obj["agent"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            at = num("at") ?: 0,
            failed = obj["failed"]?.jsonPrimitive?.contentOrNull == "true",
            read = obj["read"]?.jsonPrimitive?.contentOrNull == "true",
            note = str("note"),
            eventAt = num("eventAt"),
            place = str("place"),
            snoozedUntil = num("snoozedUntil"),
            profile = str("profile"),
            job = str("job"),
            runSession = str("runSession"),
            weather = str("weather"),
        )
    }

    companion object {
        const val PREFERENCES = "onyx_briefings"
        const val CLEARS_KEPT = 64
    }
}
