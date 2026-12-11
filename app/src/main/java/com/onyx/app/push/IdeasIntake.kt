package com.onyx.app.push

import com.onyx.app.data.model.AgentIdea
import java.util.UUID

/**
 * **A note read as ideas** — the field mapping of the reference's `AgentIdea.take`:
 * an `ideas` note with something in its `y`. An idea with no request is no idea
 * (the plugin's cleaner drops those too); a note of only those, and every other
 * kind of note — a briefing wearing an ideas-shaped payload among them — is no
 * ideas at all, and the caller keeps the note's ordinary path.
 */
object IdeasIntake {

    /** Whether this note carries ideas at all. */
    fun isIdeas(note: PushNote): Boolean = note.kind == "ideas" && note.ideas.isNotEmpty()

    /**
     * The ideas a note offers, as the deck keeps them: the offer's id (the note's
     * `i`, a fresh one where the note carries none) and the idea's place in it for
     * each id, the agent's name and profile off the note, a missing heading fallen
     * back to the request itself. Null when the note is no ideas note, or nothing
     * in it survives.
     */
    fun ideasFrom(note: PushNote, nowMillis: Long = System.currentTimeMillis()): List<AgentIdea>? {
        if (!isIdeas(note)) return null
        val offer = note.jobId.ifEmpty { UUID.randomUUID().toString() }
        val profile = note.profile.ifEmpty { "default" }
        val at = if (note.at > 0) note.at * 1000 else nowMillis
        val offered = note.ideas.mapIndexedNotNull { index, idea ->
            val request = idea.request?.trim().orEmpty()
            if (request.isEmpty()) null
            else AgentIdea(
                id = "$offer/$index",
                profile = profile,
                agent = note.detail,
                title = idea.title ?: request,
                why = idea.why?.ifEmpty { null },
                request = request,
                at = at,
            )
        }
        return offered.ifEmpty { null }
    }
}
