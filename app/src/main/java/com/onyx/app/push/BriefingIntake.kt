package com.onyx.app.push

import com.onyx.app.data.model.AgentBriefing
import java.util.UUID

/**
 * **A note read as a briefing** — the field mapping of the reference's
 * `AgentBriefing.take`: a `routine` note the plugin marked `x` "brief", with no goal
 * on it (a goal's check-in is the goal's, on its card, not a briefing as well).
 * Everything else is no briefing, and the caller keeps the note's ordinary path.
 */
object BriefingIntake {

    /** Whether this note is a briefing at all (its job's choice still decides if it is kept). */
    fun isBriefing(note: PushNote): Boolean =
        note.kind == "routine" && note.ref == "brief" && note.goal.isEmpty()

    /** The briefing a note is kept as, or null when the note is no briefing. */
    fun briefingFrom(note: PushNote, nowMillis: Long = System.currentTimeMillis()): AgentBriefing? {
        if (!isBriefing(note)) return null
        val at = if (note.at > 0) note.at * 1000 else nowMillis
        val job = note.jobId.ifEmpty { null }
        return AgentBriefing(
            id = AgentBriefing.id(job ?: UUID.randomUUID().toString(), at),
            title = note.title,
            agent = note.detail,
            text = note.body,
            at = at,
            failed = note.who == "failed",
            note = note.id?.takeIf { AgentBriefing.isNoteId(it) },
            eventAt = AgentBriefing.parseInstant(note.eventStart),
            place = note.place.ifEmpty { null },
            profile = note.profile.ifEmpty { null },
            job = job,
            runSession = note.runSession.ifEmpty { null },
            weather = note.weatherPlace.ifEmpty { null }?.take(120),
        )
    }

    /**
     * The store id of the briefing a note makes, where it can be known ahead (its job
     * and its time both on the note): how a notification's tap names its briefing.
     */
    fun storeId(note: PushNote): String? {
        if (!isBriefing(note) || note.jobId.isEmpty() || note.at <= 0) return null
        return AgentBriefing.id(note.jobId, note.at * 1000)
    }
}
