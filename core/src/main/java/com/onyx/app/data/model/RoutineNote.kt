package com.onyx.app.data.model

import java.text.Normalizer

/**
 * **Make This a Routine** (Redde 2.8 on a message, 2.5 from a chat's menu;
 * `Echo/Models/AsideNote.swift`): the note on the message that asks the agent
 * to keep what it did in the chat as a Hermes skill, to do again on its own.
 * Words to the model: English, as the reference's other notes are. Other
 * clients see it; Redde hides it ([strip]). The scheduled half is a
 * `[redde-notify]` job whose prompt is [jobPrompt], created through the same
 * jobs backend as Your Day's.
 */
object RoutineNote {
    /** The name every routine's job carries, the plugin's own mark for them. */
    const val JOB_PREFIX: String = "[redde-notify] "

    const val OPENING: String = "\n\n[Redde: the user wants this to become a routine named "

    /** A skill's name for a routine's ("Morning Report" → "morning-report"). */
    fun slug(name: String): String {
        val folded = Normalizer.normalize(name, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
        val slug = folded.replace(Regex("[^a-z0-9]+"), "-").trim('-')
        return (if (slug.isEmpty()) "routine" else slug).take(64).trim('-')
    }

    /**
     * The note itself. [when]: how often it will run, in words ("every day at
     * 07:30"), or null for only when asked. [asked]: from a message's menu, what
     * the user asked for that reply; the routine is what was done for it, not
     * the whole conversation.
     */
    fun note(name: String, skill: String, when_: String?, asked: String? = null): String {
        val what = asked?.let { "what you did to answer their request \"$it\"" }
            ?: "what you did in this conversation"
        return OPENING + "\"$name\". Save $what as a skill named \"$skill\" with your skill tool " +
            "(skill_manage; find it with tool_search if it isn't among your tools): the steps to do it again on your own, " +
            "which tools and sources you used, and what to give back at the end; leave out the details that change each time. " +
            "Don't do the task again now. Then say in one line that it is saved" +
            (when_?.let { " and that it will run $it, its answer coming to them as a notification" } ?: "") + ".]"
    }

    /** A loaded message's own words, without the note Redde put on it. */
    fun strip(text: String): String {
        if (!text.endsWith(".]")) return text
        val range = text.lastIndexOf(OPENING)
        if (range < 0) return text
        return text.substring(0, range)
    }

    /** What its scheduled job asks each time. */
    fun jobPrompt(name: String, skill: String): String =
        "Routine \"$name\": use your skill \"$skill\" (open it with skill_view first) and do what it says, for now. " +
            "Your answer is what the user reads, as a notification: keep it short. If the skill isn't there, say so in one line."

    /** The message the chat sends when a routine is made: `Make this a routine: "<name>".` */
    fun message(name: String): String = "Make this a routine: \u201C$name\u201D."

    /**
     * A name from a request: its first line, cut within 40 characters at the end
     * of a clause when one is well in ("What's on my calendar tomorrow, and
     * remind me…" → "What's on my calendar tomorrow"), otherwise at a word.
     */
    fun nameFrom(asked: String): String {
        val line = asked.split("\n").firstOrNull() ?: asked
        if (line.length <= 40) return line
        val cut = line.substring(0, 40)
        val clause = cut.lastIndexOfAny(charArrayOf(',', ';', ':')).takeIf { it >= 12 }
        val end = clause ?: cut.lastIndexOf(' ').takeIf { it > 0 } ?: cut.length
        return cut.substring(0, end).trim { it.isWhitespace() || it in ".,;:!?\"'«»" }
    }

    /** The cron schedule for a "Run It" choice, and how it reads to the agent. */
    fun schedule(often: Often, hour: Int, minute: Int, weekday: Int): Pair<String, String>? {
        val at = "%02d:%02d".format(hour, minute)
        return when (often) {
            Often.ASKED -> null
            Often.DAILY -> "$minute $hour * * *" to "every day at $at"
            Often.WEEKDAYS -> "$minute $hour * * 1-5" to "on weekdays at $at"
            Often.WEEKLY -> {
                // Cron's day of week: 0 is Sunday; the picker counts 1 = Sunday, as the reference's does.
                val day = weekday - 1
                "$minute $hour * * $day" to "every ${WEEKDAYS_EN[day]} at $at"
            }
        }
    }

    enum class Often(val label: String) {
        ASKED("Only when I ask"),
        DAILY("Every day"),
        WEEKDAYS("Weekdays"),
        WEEKLY("Every week"),
    }

    private val WEEKDAYS_EN = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
}
