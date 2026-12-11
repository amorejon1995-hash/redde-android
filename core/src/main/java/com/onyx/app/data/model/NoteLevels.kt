package com.onyx.app.data.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** How a kind of notification comes (Redde 2.8, plugin 1.57; `Shared/QuietHours.swift`). */
enum class NoteLevel(val wire: String) {
    /** A banner and a sound. */
    SOUND("sound"),

    /** A banner, no sound. */
    SILENT("silent"),

    /** No banner and no sound: into the list, and told of together at the next summary time. */
    SUMMARY("summary");

    val label: String
        get() = when (this) {
            SOUND -> "Sound and Banner"
            SILENT -> "Banner Only"
            SUMMARY -> "In the Summary"
        }

    companion object {
        fun fromWire(raw: String?): NoteLevel? = entries.firstOrNull { it.wire == raw }
    }
}

/** A family of notes, for how loudly each comes (the reference's `NoteGroup`). */
enum class NoteGroup(val wire: String) {
    /** An approval, a question, a password or key asked for, a call, a bot waiting, a
     * Leave-By Alert; and what the plugin marks "now" (`PushNote.levelMark`). */
    NEEDS_YOU("needsYou"),

    /** A reply, a handed-off task back, a turn that failed. */
    REPLIES("replies"),

    /** A bot's message in a group chat the device follows. */
    GROUPS("groups"),

    /** A watch's find, a mail rule, a workstream's end, a heads-up before an event. */
    FINDS("finds"),

    /** Briefings, ideas and Follow-Through cards, goal check-ins, schedules' answers. */
    BACKGROUND("background");

    /** As Redde starts: only what needs the person sounds; what agents do on their own waits. */
    val standard: NoteLevel
        get() = when (this) {
            NEEDS_YOU -> NoteLevel.SOUND
            REPLIES, GROUPS, FINDS -> NoteLevel.SILENT
            BACKGROUND -> NoteLevel.SUMMARY
        }

    /** What needs the person always shows: a sound or not, never only in a summary. */
    val levels: List<NoteLevel>
        get() = if (this == NEEDS_YOU) listOf(NoteLevel.SOUND, NoteLevel.SILENT) else NoteLevel.entries

    val label: String
        get() = when (this) {
            NEEDS_YOU -> "Needs You"
            REPLIES -> "Replies"
            GROUPS -> "Group Chats"
            FINDS -> "Watches & Mail"
            BACKGROUND -> "Briefings & Ideas"
        }

    val about: String
        get() = when (this) {
            NEEDS_YOU -> "Approvals, questions, calls, reminders you set, urgent finds"
            REPLIES -> "Answers to what you asked"
            GROUPS -> "Bots' messages in group chats"
            FINDS -> "What a watch found, mail rules, heads-ups, finished work"
            BACKGROUND -> "Briefings, ideas, goal check-ins, schedules"
        }

    companion object {
        /**
         * The group a note is in, from its wire fields; null for one that is never
         * shown as a notification of its own (a widget's words, notes cleared
         * elsewhere), or a kind this build doesn't know. [kind] is `PushNote.kind`,
         * [levelMark] its `l`, [workState] its `w`, [eventStart] its `u` (a
         * heads-up's event, non-empty when set).
         */
        fun of(kind: String, levelMark: String?, workState: String?, eventStart: String?): NoteGroup? {
            if (levelMark == "now") return NEEDS_YOU
            return when (kind) {
                "approval", "question", "sudo", "secret", "key", "group_wait",
                "call", "leave", "paired", "test" -> NEEDS_YOU
                "reply", "task", "failed" -> REPLIES
                "group" -> GROUPS
                "watch", "mail" -> FINDS
                "work" -> if (workState == "needs") NEEDS_YOU else FINDS
                "routine" -> if (levelMark == "look" || !eventStart.isNullOrEmpty()) FINDS else BACKGROUND
                "ideas" -> if (levelMark == "look") FINDS else BACKGROUND
                else -> null
            }
        }
    }
}

/**
 * **How Notifications Come** (Redde 2.8): the level chosen for each group of
 * notes, and the times the summary is told at. Kept as JSON text, the
 * reference's own shape (`{"chosen":{"replies":"sound"},"summaries":[480]}`),
 * so the words mean the same on every device. The plugin stamps a note's own
 * ask on it (`l`: "now" needs the person, "look" is about today); without one,
 * these levels decide.
 */
data class NoteLevels(
    val chosen: Map<String, NoteLevel> = emptyMap(),
    /** Minutes after midnight; the standard times when none are kept. */
    val summaries: List<Int> = STANDARD_TIMES,
) {
    fun level(group: NoteGroup): NoteLevel {
        val picked = chosen[group.wire] ?: group.standard
        return if (picked in group.levels) picked else group.standard
    }

    /** The level for a note, by its wire fields; null when the note is never shown alone. */
    fun levelOf(kind: String, levelMark: String?, workState: String?, eventStart: String?): NoteLevel? =
        NoteGroup.of(kind, levelMark, workState, eventStart)?.let { level(it) }

    /** The summary times in order, the standard ones if none. */
    val times: List<Int>
        get() {
            val kept = summaries.filter { it in 0 until 1440 }.distinct().sorted()
            return kept.ifEmpty { STANDARD_TIMES }
        }

    /**
     * The first summary time after [after]. (The reference also skips times in
     * the quiet hours and falls back to the quiet's end; this app keeps no
     * notification quiet hours of its own, so the next time stands.)
     */
    fun nextSummary(after: Instant, zone: ZoneId): Instant {
        val zoned = after.atZone(zone)
        for (day in 0..1) {
            val date: LocalDate = zoned.toLocalDate().plusDays(day.toLong())
            for (minutes in times) {
                val at = date.atTime(LocalTime.of(minutes / 60, minutes % 60)).atZone(zone).toInstant()
                if (at.isAfter(after)) return at
            }
        }
        return after
    }

    /** As Settings keeps it. */
    val text: String
        get() = buildJsonObject {
            put("chosen", buildJsonObject { for ((k, v) in chosen) put(k, v.wire) })
            put("summaries", buildJsonArray { for (t in summaries) add(kotlinx.serialization.json.JsonPrimitive(t)) })
        }.toString()

    companion object {
        val STANDARD_TIMES: List<Int> = listOf(8 * 60, 12 * 60, 18 * 60)
        const val MOST_TIMES: Int = 4

        /** Read from what Settings keeps (JSON); the standard levels from anything else. */
        fun fromText(text: String): NoteLevels {
            val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                ?: return NoteLevels()
            val chosen = (root["chosen"] as? JsonObject)?.mapNotNull { (k, v) ->
                val level = NoteLevel.fromWire(v.jsonPrimitive.contentOrNull) ?: return@mapNotNull null
                k to level
            }?.toMap() ?: emptyMap()
            val summaries = (root["summaries"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull {
                it.jsonPrimitive.intOrNull
            } ?: STANDARD_TIMES
            return NoteLevels(chosen, summaries)
        }
    }
}

/** What was held for a summary, for the notification that says what waited. */
data class HeldNote(val kind: Kind, val title: String, val atMillis: Long) {
    enum class Kind(val wire: String) {
        IDEAS("ideas"), BRIEFING("briefing"), WATCH("watch"), SCHEDULE("schedule"),
        REPLY("reply"), GROUP("group"), MAIL("mail"), WORK("work"), CHECKIN("checkin");

        companion object {
            fun fromWire(raw: String?): Kind? = entries.firstOrNull { it.wire == raw }
        }
    }

    companion object {
        /** The held kind of a note, from its wire fields (the reference's `HeldNote.kind(of:)`). */
        fun kindOf(kind: String, goal: String?, ref: String?): Kind = when (kind) {
            "ideas" -> Kind.IDEAS
            "watch" -> Kind.WATCH
            "reply", "task", "failed" -> Kind.REPLY
            "group" -> Kind.GROUP
            "mail" -> Kind.MAIL
            "work" -> Kind.WORK
            else -> if (!goal.isNullOrEmpty()) Kind.CHECKIN else if (ref == "brief") Kind.BRIEFING else Kind.SCHEDULE
        }
    }
}
