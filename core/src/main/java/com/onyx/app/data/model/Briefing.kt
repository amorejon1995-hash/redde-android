package com.onyx.app.data.model

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * **A briefing** (`AgentBriefing` in the reference): what a job whose answer has no chat to
 * be in came up with — a `[redde-notify]` job's run, whose note the plugin marks `x`
 * "brief": the Evening Wrap-up, a heads-up before an event, a daily brief the agent set up.
 * Kept on this phone as notes arrive, so the app shows the whole of one, not only the
 * notification's lines. The newest first; at most [most], and none older than a week.
 *
 * A goal's check-in is **not** a briefing: its note carries the goal's id (`o`), and it
 * belongs to the goal's own card (R3).
 */
data class AgentBriefing(
    /** The job's id and when it ran: each run is a briefing of its own ("<jobId>/<epochSeconds>"). */
    val id: String,
    val title: String,
    /** The agent's name (the note's `d`). */
    val agent: String,
    val text: String,
    /** When the run happened, epoch millis. */
    val at: Long,
    /** It didn't finish, and [text] says why (the note's `w` is "failed"). */
    val failed: Boolean = false,
    val read: Boolean = false,
    /** Its note's id, the same on all the person's devices (the note's `m`, plugin 1.33). */
    val note: String? = null,
    /** A heads-up's event: when it starts (the note's `u`, ISO 8601) and where (its `r`). */
    val eventAt: Long? = null,
    val place: String? = null,
    /** Put off until then ("Later"): out of the deck till it comes round, epoch millis. */
    val snoozedUntil: Long? = null,
    /** Whose it is ("default", the main agent), for its face on the card (the note's `p`). */
    val profile: String? = null,
    /** The job it came from (the note's `i`): its runs are one card in the deck. */
    val job: String? = null,
    /** The session its run was in (the note's `j`, plugin 1.21.1), to ask on in it. */
    val runSession: String? = null,
    /** Where its weather is for (the note's `e`, plugin 1.26.0). */
    val weather: String? = null,
) {
    /** Which job's runs these are: whose, and the job's id ("default|1a2b3c"). */
    val jobKey: String
        get() {
            val id = job ?: id.substringBeforeLast("/", missingDelimiterValue = id)
            return "${profile ?: "default"}|$id"
        }

    /** When it came, or came back from Later: the list's order. */
    val shownAt: Long get() = maxOf(at, snoozedUntil ?: at)

    /** Showing now: not put off till later. */
    fun showing(now: Long): Boolean = (snoozedUntil ?: Long.MIN_VALUE) <= now

    /**
     * Out of the deck by now, left to All Briefings: a heads-up once its event is under way
     * (half an hour after it starts), the week ahead after its week, any other after a day.
     */
    fun isOver(now: Long): Boolean {
        eventAt?.let { return now > it + HEADS_UP_AFTER_START }
        if (title == "Week ahead" || title == "Week Ahead") return now - shownAt > KEPT_FOR
        return now - shownAt > IN_DECK_FOR
    }

    /** A heads-up's event; anything else's own name. */
    val heading: String get() = if (isHeadsUp) title.drop(HEADS_UP_PREFIX.length) else title

    val isHeadsUp: Boolean get() = title.startsWith(HEADS_UP_PREFIX)

    /**
     * The run's session, where the app can open it: the main agent's (a bot's is in its own
     * profile, which a session id alone doesn't reach).
     */
    val openableRun: String?
        get() = runSession?.takeIf { it.isNotEmpty() && (profile ?: "default") == "default" }

    /**
     * About the person's day (Today in the deck): a heads-up, a daily brief, the wrap-up,
     * the week ahead, or a job named for a day's look; anything else (a check, a monitor,
     * a goal's) is one of the Updates.
     */
    val isAboutTheDay: Boolean
        get() {
            if (isHeadsUp || dayBrief != null || week != null ||
                title == EveningWrapUpTitle || title == WeekAheadTitle
            ) return true
            val words = title.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }.toSet()
            return words.any { it in DAY_WORDS }
        }

    /** What the person's word on it is about, for the jobs that make them: a heads-up's
     * event, or the wrap-up and the week ahead; null for another job's answer. */
    val feedbackTopic: AgentFeedback.Topic?
        get() = when {
            isHeadsUp -> AgentFeedback.Topic.HEADS_UP
            title == EveningWrapUpTitle || title == WeekAheadTitle -> AgentFeedback.Topic.BRIEFING
            else -> null
        }

    companion object {
        const val MOST = 40
        const val KEPT_FOR = 7L * 86_400_000
        /** The runs of one job kept: a job that runs every few hours doesn't push the others out. */
        const val RUNS_KEPT = 5
        /** How long a briefing stays in the deck when nothing newer replaces it: a day. */
        const val IN_DECK_FOR = 86_400_000L
        const val HEADS_UP_AFTER_START = 30L * 60_000
        const val HEADS_UP_PREFIX = "Heads-up: "
        const val EveningWrapUpTitle = "Evening wrap-up"
        const val WeekAheadTitle = "Week ahead"

        private val DAY_WORDS = setOf(
            "brief", "briefing", "morning", "evening", "daily", "today", "tonight",
            "agenda", "wrap", "schedule", "calendar", "weather", "forecast",
        )

        /** One run's id: its job's, and when it ran, to the second. */
        fun id(job: String, atMillis: Long): String = "$job/${atMillis / 1000}"

        /**
         * The deck: the newest run of each job not read yet and not over, newest first,
         * with how many earlier runs of it are unread under it. Pure, as the reference's.
         */
        fun deck(briefings: List<AgentBriefing>, now: Long): List<DeckCard> {
            val seen = mutableMapOf<String, Int>()
            val out = mutableListOf<DeckCard>()
            for (briefing in briefings.sortedByDescending { it.shownAt }) {
                if (briefing.read || !briefing.showing(now)) continue
                val at = seen[briefing.jobKey]
                if (at != null) {
                    if (at >= 0) out[at] = out[at].copy(earlier = out[at].earlier + 1)
                } else if (!briefing.isOver(now)) {
                    seen[briefing.jobKey] = out.size
                    out += DeckCard(briefing, 0)
                } else {
                    seen[briefing.jobKey] = -1 // its newest is over: so are the earlier ones
                }
            }
            return out
        }

        /** The list's rows: each job once, its newest run, with how many runs it has. */
        fun byJob(briefings: List<AgentBriefing>): List<JobRuns> {
            val at = mutableMapOf<String, Int>()
            val out = mutableListOf<JobRuns>()
            for (briefing in briefings) {
                val i = at[briefing.jobKey]
                if (i != null) out[i] = out[i].copy(runs = out[i].runs + 1)
                else {
                    at[briefing.jobKey] = out.size
                    out += JobRuns(briefing, 1)
                }
            }
            return out
        }

        /**
         * **A briefing arriving, kept** (`AgentBriefing.take` in the reference): the
         * kept list with this run at its head, or null when its job is one the person
         * said not to show ([JobNoticeChoice.HIDDEN] — not kept at all). At most
         * [RUNS_KEPT] of one job (its oldest go), at most [MOST] in all, none older
         * than a week. The caller keeps the job's name fresh for its key, and adopts a
         * "drawer" run's quietness (the note's `z`, plugin 1.34) as the job's choice
         * where the person had not chosen themselves.
         */
        fun takeInto(
            kept: List<AgentBriefing>,
            incoming: AgentBriefing,
            choice: JobNoticeChoice,
            now: Long,
        ): List<AgentBriefing>? {
            if (choice == JobNoticeChoice.HIDDEN) return null
            var before = kept.filter { now - it.shownAt < KEPT_FOR && it.id != incoming.id }
            val same = before.filter { it.jobKey == incoming.jobKey }.sortedByDescending { it.at }
            val dropped = same.drop(RUNS_KEPT - 1).map { it.id }.toSet()
            before = before.filter { it.id !in dropped }
            return (listOf(incoming) + before).take(MOST)
        }

        /** A note id as the plugin stamps them: twelve hex digits (plugin 1.33). */
        fun isNoteId(value: String): Boolean = value.matches(Regex("^[0-9a-f]{12}$"))

        /** An ISO 8601 instant as the plugin writes one (a heads-up's `u`), or null. */
        fun parseInstant(text: String?): Long? {
            val raw = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
                .recoverCatching { Instant.parse(raw).toEpochMilli() }
                .getOrNull()
        }
    }

    /** One card of the deck: a job's newest unread run, and its earlier unread runs' count. */
    data class DeckCard(val briefing: AgentBriefing, val earlier: Int)

    /** One row of All Briefings: a job's newest run, and how many runs of it are kept. */
    data class JobRuns(val briefing: AgentBriefing, val runs: Int) {
        val jobKey: String get() = briefing.jobKey
    }
}

/** The day of a briefing, in the phone's zone: a heads-up's "Leave by" line and the like. */
fun AgentBriefing.startsAt(zone: ZoneId = ZoneId.systemDefault()): ZonedDateTime? =
    eventAt?.let { Instant.ofEpochMilli(it).atZone(zone) }

/**
 * **How one job's runs reach the person** (a briefing's menu, Your Day): with a
 * notification (the default), in the drawer only (its notification delivered quietly),
 * or not at all: not kept, and the plugin told to send nothing for it (a `j:<job key>`
 * mute). Kept on this phone by the job's key ([AgentBriefing.jobKey]), and said to the
 * plugin, which keeps one choice per job for all the person's devices (plugin 1.34).
 */
enum class JobNoticeChoice(val wire: String) {
    NOTIFY("notify"),
    DRAWER_ONLY("drawerOnly"),
    HIDDEN("hidden");

    companion object {
        fun fromWire(value: String?): JobNoticeChoice? = entries.firstOrNull { it.wire == value }
    }
}

/** A job's kept choice: how its runs reach the person, and its name for the lists. */
data class JobNoticeEntry(val choice: JobNoticeChoice, val title: String)

/** Job choices as a whole, the pure rules over the kept map. */
object JobNotices {
    /** The plugin's name for a hidden job's mute. */
    fun muteKey(jobKey: String): String = "j:$jobKey"

    /** The until of a job's mute: until it is shown again (the reference's distant future, year 4001). */
    const val MUTE_UNTIL: Long = 64_092_211_200L

    /** The key a note's job has, or null when the note is no briefing of a job. */
    fun jobKeyOf(isBrief: Boolean, job: String?, profile: String?): String? {
        if (!isBrief || job.isNullOrEmpty()) return null
        return "${profile ?: "default"}|$job"
    }
}

/**
 * "Later": the times an idea or a briefing can be put off to, from now (the reference's
 * `Later`, in [AgentFeedback]'s file there). Each choice only where it makes sense.
 */
enum class LaterChoice(val label: String) {
    IN_AN_HOUR("In an Hour"),
    THIS_EVENING("This Evening"),
    TOMORROW_MORNING("Tomorrow Morning"),
    THIS_WEEKEND("This Weekend");

    /** When, from [now]; null where it makes no sense (this evening, in the evening). */
    fun date(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val here = Instant.ofEpochMilli(now).atZone(zone)
        val day = here.toLocalDate().atStartOfDay(zone)
        return when (this) {
            IN_AN_HOUR -> now + 3_600_000L
            THIS_EVENING -> if (here.hour < 17) day.withHour(18).toInstant().toEpochMilli() else null
            TOMORROW_MORNING -> day.plusDays(1).withHour(8).toInstant().toEpochMilli()
            THIS_WEEKEND -> {
                // Saturday of this week, or of next when the weekend is already here.
                val dow = here.dayOfWeek.value // 1 Mon … 7 Sun
                if (dow >= 6) null
                else day.plusDays((6 - dow).toLong()).withHour(9).toInstant().toEpochMilli()
            }
        }
    }

    companion object {
        /** The choices that make sense now, each with its moment. */
        fun choices(now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LaterChoice, Long>> =
            entries.mapNotNull { choice -> choice.date(now, zone)?.let { choice to it } }

        /** A swipe's Later: this evening, in the day; else tomorrow morning. */
        fun soon(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
            THIS_EVENING.date(now, zone) ?: TOMORROW_MORNING.date(now, zone) ?: (now + 3 * 3_600_000L)
    }
}
