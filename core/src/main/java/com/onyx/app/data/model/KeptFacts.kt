package com.onyx.app.data.model

import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray

/**
 * **Things to keep in mind** (plugin 1.36, `facts.py`): what is always true for the
 * person, kept on their Hermes for every agent. Heads-Ups, Morning Ideas and the
 * Week Ahead check each one against the days around every event, and say when
 * something is missing or runs out. The agent adds them too, when the person tells
 * it one. The wire: `facts list` answered by `redde-push facts <base64url JSON>`,
 * `facts add|remove <base64url text>` answered by `redde-push facts added|removed`,
 * or refused with its reason.
 */
object KeptFacts {

    const val LIST_LINE = "facts list"

    /** The shortest fact the page takes (the reference's own floor). */
    const val MIN_LENGTH = 4

    fun line(verb: String, text: String): String =
        "facts $verb ${Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray(Charsets.UTF_8))}"

    /** The facts kept, from a `facts list` answer; null when it isn't one. */
    fun parse(reply: String): List<String>? {
        val prefix = "redde-push facts "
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

    /**
     * What an add or a remove came back with: null when it was done, else why not —
     * the plugin's refusal in its own words, or the too-old line where the answer
     * is none of the plugin's (the reference's wording).
     */
    fun changeProblem(reply: String, verb: String): String? {
        val rest = reply.trim()
        val done = if (verb == "add") "redde-push facts added" else "redde-push facts removed"
        if (rest == done) return null
        val refused = "redde-push facts refused "
        if (rest.startsWith(refused)) return rest.substring(refused.length)
        return "Things to Keep in Mind takes the Redde plugin 1.36: update it in Settings › Redde Plugin."
    }
}

/**
 * **Agents Bring Up** (plugin 1.58, `proactive.py`): one dial for what every agent
 * brings up on its own, kept on the server, so every device shows the same. What
 * the person asked for (replies, reminders, briefings, Heads-Ups, watches) is never
 * held back. The wire: `proactive` and `proactive set <level>`, each answered by
 * exactly `redde-push proactive <level>`.
 */
enum class ProactiveLevel(val wire: String, val title: String, val about: String) {
    OFF(
        "off", "Off",
        "Agents bring up nothing on their own: no ideas or Follow-Through cards, and Morning Ideas and When You've Gone Quiet don't run. A sign-in that may not be you, and plans you made, still come.",
    ),
    LESS(
        "less", "Less Often",
        "Only what matters soon: bills, trips, dates and what's due today or tomorrow, and at most one set of ideas a day from each agent.",
    ),
    NORMAL(
        "normal", "Normal",
        "Ideas, Follow-Through cards and check-ins as they come up.",
    ),
    MORE(
        "more", "More Often",
        "More ideas, nice-to-know ones too. Ideas you leave alone take longer to go quiet.",
    );

    companion object {
        const val READ_LINE = "proactive"

        fun setLine(level: ProactiveLevel): String = "proactive set ${level.wire}"

        /** The level in a `redde-push proactive <level>` answer; null when it isn't one. */
        fun parse(reply: String): ProactiveLevel? {
            val words = reply.trim().split(" ")
            if (words.size != 3 || words[0] != "redde-push" || words[1] != "proactive") return null
            return entries.firstOrNull { it.wire == words[2] }
        }
    }
}
