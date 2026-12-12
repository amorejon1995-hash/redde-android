package com.onyx.app.data.model

import com.onyx.app.data.model.serve.CronJob
import com.onyx.app.data.net.CronJobsBackend
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.contentOrNull

/**
 * **A daily job** (`DailyJob` in the reference): a job on the person's Hermes that
 * Redde sets up and finds again by its name, run once a day at the time they pick:
 * Morning Ideas, the Evening Wrap-up, the morning's heads-ups… A Hermes job like any
 * other (Scheduled lists it); on either connection, as scheduled jobs are.
 *
 * The prompts are the reference's own words, character for character (one recorded
 * divergence: "my iPhone" in Routine Suggestions reads "my phone" here). What the
 * person said of earlier ones ([AgentFeedback]) is folded into the prompt each time
 * the job is set, by the caller, through [fullPrompt].
 */
class DailyJob(
    /** The job's name on the server, Redde's tag included: it is how the job is found again. */
    val name: String,
    /** What the agent is asked each day, given the page's option (a heads-up's lead, in minutes). */
    val prompt: (Int) -> String,
    val hour: Int,
    val minute: Int,
    val title: String,
    val toggle: String,
    val timeLabel: String = "Time",
    val footer: String,
    /** The symbol's key; the screens map it to the house's drawn symbols. */
    val symbol: String,
    val runNow: String,
    val asked: String,
    /** A choice kept in the prompt ([optionIn] reads it back), and its picker. */
    val options: List<Int> = emptyList(),
    val optionLabel: String = "",
    val defaultOption: Int = 0,
    /** The cron schedule's days of the week: "*" every day, "0" Sundays. */
    val days: String = "*",
    /** Heads-ups: how the person gets about, for when to leave (the leave-by engine's page section). */
    val travel: Boolean = false,
    /** What the person said of what it made, put in its prompt ([AgentFeedback]). */
    val heard: Set<AgentFeedback.Topic> = emptySet(),
    /** Its page offers which calendars it reads (Heads-Ups); none picked is every one the agent may read. */
    val calendars: Boolean = false,
    /** Its page lists the ideas the person said not to suggest (Morning Ideas, plugin 1.36). */
    val notSuggested: Boolean = false,
    /**
     * Runs every hour, its option a number of hours (When You've Gone Quiet, plugin
     * 1.36): no time to pick, the plugin lets a run through only once the person has
     * been quiet that long.
     */
    val hourly: Boolean = false,
) {
    /**
     * The prompt as set: the job's, then the calendars it reads when only some, then
     * what the person said of earlier ones. (The reference also folds the day's health
     * summary here for the jobs that hear it; this app reads no health on the device,
     * so that line has no source here — see the slice record.)
     */
    fun fullPrompt(option: Int, calendarsPicked: List<String> = emptyList(), feedbackNote: String? = null): String {
        val only = if (calendars && calendarsPicked.isNotEmpty()) calendarsLine(calendarsPicked) else null
        val more = listOfNotNull(only, feedbackNote)
        return (listOf(prompt(option)) + more).joinToString("\n\n")
    }

    /** The job on the server with this name, or null. */
    suspend fun find(backend: CronJobsBackend): CronJob? =
        backend.list().firstOrNull { it.title == name }

    /**
     * Sets the job: created when [replacing] is null, updated in place otherwise —
     * always delivered "local", as the reference sets them. A Run On choice still on
     * the job (its name's `[redde-model:…]` mark) is kept.
     *
     * [calendarsPicked]: the ones it reads, for a job that offers them; null for those
     * it reads now (as its prompt says, or as picked on this device), so a job set
     * again elsewhere keeps them.
     */
    suspend fun set(
        backend: CronJobsBackend,
        hour: Int,
        minute: Int,
        option: Int,
        calendarsPicked: List<String>? = null,
        feedbackNote: String? = null,
        replacing: CronJob?,
    ) {
        val picked = calendarsPicked
            ?: replacing?.let { calendarsIn(it.prompt) }
            ?: emptyList()
        val prompt = fullPrompt(option, picked, feedbackNote)
        val schedule = if (hourly) "$minute * * * *" else "$minute $hour * * $days"
        // **The zone is stamped with the time (1.3.119).** The hour and minute
        // arrive as this phone's wall time (the pickers speak local); without a
        // zone the server reads the expression in UTC and the job fires hours
        // away from the time picked — the "2:00 AM" family (#20's sister, #26).
        val zone = CronTime.localZoneId()
        if (replacing != null) {
            val named = runOnMark(replacing.title)?.let { mark -> "$name $mark" } ?: name
            backend.update(replacing.id, named, schedule, prompt, "local", replacing.botName, zone)
        } else {
            backend.create(name, schedule, prompt, "local", null, zone)
        }
    }

    /**
     * The option a job's prompt was made with: its opening says it ("Heads-ups, 30
     * minutes before."), so a list that sends only the prompt's first lines still has it.
     */
    fun optionIn(job: CronJob): Int {
        if (hourly) {
            val found = Regex("""\[redde-quiet:(\d+)h\]""").find(job.prompt.take(40))
            val hours = found?.groupValues?.get(1)?.toIntOrNull()
            return if (hours != null && hours in options) hours else defaultOption
        }
        val found = Regex("""(\d+) minutes before""").find(job.prompt.take(80))
        val minutes = found?.groupValues?.get(1)?.toIntOrNull()
        return if (minutes != null && minutes in options) minutes else defaultOption
    }

    companion object {
        /** How the prompt names the calendars to read: for the agent, and as JSON the page reads back. */
        fun calendarsLine(names: List<String>): String {
            val list = buildJsonArray { names.forEach { add(JsonPrimitive(it)) } }.toString()
            return "Only events in these calendars count: $list. Give the calendar tool \"calendars\": $list so it reads only those."
        }

        /** The calendars a job's prompt names; null when it names none (or was cut short of them). */
        fun calendarsIn(prompt: String): List<String>? {
            val found = Regex("""Only events in these calendars count: (\[[^\]]*\])\.""").find(prompt) ?: return null
            val parsed = runCatching { Json.parseToJsonElement(found.groupValues[1]) }.getOrNull() as? JsonArray
                ?: return null
            return parsed.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        }

        /**
         * How to read the calendar, for a job that does: one plain call, never batched
         * (the reference's wording, after its jobs guessed at arguments and stopped).
         */
        fun calendarCall(what: String, arguments: String): String =
            "Read the calendar with one call to your calendar tool for $what (a list_events tool takes $arguments), giving " +
                "only the arguments its description lists. Call each tool on its own, never several batched in one tool_call, " +
                "and don't use manage_connections: if the calendar can't be read, go on without it."

        /**
         * A job's time from its schedule ("30 7 * * *"), in **this phone's**
         * wall time — the expression lives in the job's zone ([CronTime]: its
         * own `timezone`, else UTC), never read raw (1.3.119).
         */
        fun timeOf(job: CronJob): Pair<Int, Int>? = CronTime.localTimeOf(job)

        /** A job name's Run On mark ("[redde-model:<model>|<provider>]"), kept when the job is set again. */
        fun runOnMark(name: String): String? =
            Regex("""\[redde-model:[^\]]*\]""").find(name)?.value
    }
}

/** Morning Ideas: each morning the main agent looks at the day and offers what it could do, as cards. */
object MorningIdeas {
    const val NAME = "[redde] Morning ideas"
    val PROMPT: String =
        "Morning ideas. Look at the user's day: today's calendar and reminders, anything waiting on the kanban " +
            "board, and what they have asked you about lately. ${DailyJob.calendarCall("today's events", "{\"date\": \"today\", \"days\": 1}")} " +
            "Think of up to five things you could do for them today " +
            "that would save them time or that they would likely want done, the most useful first, each with a short " +
            "reason why now. Don't do any of them yet, and don't offer what they have already asked you to do. Write " +
            "them as your answer, one per line, exactly \"IDEA: <title> | <why now> | <the request, as they would say it>\", " +
            "and nothing else: Redde turns those lines into the cards. Don't call suggest_to_user for these. If nothing is " +
            "worth offering, answer NOTHING NEW."

    val job = DailyJob(
        name = NAME, prompt = { PROMPT }, hour = 7, minute = 30, title = "Morning Ideas", toggle = "Morning Ideas",
        footer = "Each morning your agent looks at your day (your calendar, reminders, the board, what you asked it lately) and offers up to five things it could do, as cards at the top of your chats and a notification. Swipe one right to have it done, left to put it away. Nothing is done until you take one. Needs Redde's plugin 1.10 on your Hermes, and notifications from it turned on.",
        symbol = "lightbulb", runNow = "Send Ideas Now", asked = "Asked. The ideas come as a notification when your agent is done.",
        heard = setOf(AgentFeedback.Topic.IDEA), notSuggested = true,
    )
}

/**
 * When You've Gone Quiet: once the person hasn't written to any agent for so many
 * hours, the main agent looks at what may need them and says so only if something
 * does. Runs every hour; the plugin answers each run that isn't due without the model.
 */
object GoneQuiet {
    const val NAME = "[redde-notify] When you've gone quiet"
    fun prompt(hours: Int): String =
        "[redde-quiet:${hours}h] The user hasn't written to you for over $hours hours. Look at what may need them: " +
            "approvals and questions waiting, kanban cards waiting on them, follow-ups and reminders coming due, tomorrow's " +
            "calendar, and anything you were doing for them. Only if something is worth their attention now, tell them in " +
            "two or three short lines, the most important first. Don't ask how they are or say you noticed they were quiet. " +
            "If nothing is worth it, answer exactly [SILENT]."

    val job = DailyJob(
        name = NAME, prompt = { prompt(it) }, hour = 0, minute = 7, title = "When You've Gone Quiet", toggle = "When You've Gone Quiet",
        footer = "When you haven't written to any of your agents for a while, your agent looks at what may need you (approvals waiting, things coming due, tomorrow) and tells you only if something does. Once each time you go quiet. The hourly checks don't use your model. Needs Redde's plugin 1.36 on your Hermes.",
        symbol = "moon.zzz", runNow = "Send Ideas Now", asked = "Asked. The ideas come as a notification when your agent is done.",
        options = listOf(12, 24, 48, 72), optionLabel = "After", defaultOption = 24, hourly = true,
    )
}

/** The Evening Wrap-up: what got done today, what waits on the person, what carries over, as a briefing. */
object EveningWrapUp {
    const val TITLE = "Evening wrap-up"
    const val NAME = "[redde-notify] $TITLE"
    val PROMPT: String =
        "Evening wrap-up for the user. Look back at today with the tools you have: what they asked you and what got " +
            "done (today's conversations, the kanban board, scheduled jobs that ran), what is waiting on them (approvals, " +
            "blocked cards, questions you asked them), and what carries over to tomorrow. Answer in at most 120 words, in " +
            "three short parts headed Done, Waiting on you and Tomorrow; leave out a part with nothing in it. For anything " +
            "that carries over that you could help with in the morning, set a follow-up for tomorrow morning with " +
            "follow_up_later (find it with tool_search if it isn't among your tools). Your answer is what they read. If " +
            "the day had nothing in it, say so in one line."

    val job = DailyJob(
        name = NAME, prompt = { PROMPT }, hour = 21, minute = 0, title = TITLE, toggle = "Evening Wrap-up",
        footer = "Each evening your agent sums up your day: what got done, what's waiting on you, and what carries over. It comes as a notification and stays in Briefings, at the top of your chats. What carries over it can bring back tomorrow morning as idea cards. Needs Redde's plugin 1.10 on your Hermes.",
        symbol = "moon.stars", runNow = "Send a Wrap-up Now", asked = "Asked. The wrap-up comes as a notification when your agent is done.",
        heard = setOf(AgentFeedback.Topic.BRIEFING),
    )
}

/**
 * Heads-ups before events: each morning the main agent looks at the day's calendar
 * and sets a heads-up before each event worth one, which comes the chosen minutes
 * before it starts. This job's own answer goes nowhere.
 */
object HeadsUps {
    const val NAME = "[redde] Heads-ups"
    fun prompt(minutes: Int): String =
        "Heads-ups, $minutes minutes before. Look at the user's calendar for the rest of today. " +
            "${DailyJob.calendarCall("today's events", "{\"date\": \"today\", \"days\": 1}")} " +
            "For each event worth a heads-up (one with a " +
            "place, other people, or something to bring or prepare; not all-day, not already started), call " +
            "heads_up_before with the event's title, when it starts (ISO 8601 with its UTC offset), minutes $minutes, " +
            "where (its address, when it has one), and a few words on what to check then. Don't tell the user anything now: your answer here is not sent. If " +
            "nothing is worth one, stop. If heads_up_before isn't among your tools, find it with tool_search first."

    val job = DailyJob(
        name = NAME, prompt = { prompt(it) }, hour = 6, minute = 30, title = "Heads-Ups", toggle = "Heads-Ups Before Events",
        timeLabel = "Plan the Day At",
        footer = "Each morning your agent looks at the day's calendar and, before each event that needs it, sends you a heads-up: where it is, who's coming, what to bring, the weather if it's outdoors. They come as notifications and stay in Briefings. Events added later in the day are picked up the next time it plans. Needs Redde's plugin 1.10 on your Hermes and a calendar your agent can read.",
        symbol = "bell.badge", runNow = "Plan Today Now", asked = "Asked. Heads-ups come before each event.",
        options = listOf(10, 15, 30, 45, 60), optionLabel = "How Long Before", defaultOption = 45, travel = true,
        heard = setOf(AgentFeedback.Topic.HEADS_UP), calendars = true,
    )
}

/**
 * Routine Suggestions: once a week the main agent looks for what the person asks
 * again and again, on a rhythm, and offers each as an idea card.
 */
object RoutineSuggestions {
    const val NAME = "[redde] Routine suggestions"
    val PROMPT: String =
        "Routine suggestions. Look over the user's conversations from the last two weeks (search them with your session " +
            "search tool) for things they asked you more than once on a rhythm: each morning, before a run, on Mondays, after " +
            "work. For up to three that aren't scheduled already (look at your scheduled jobs), offer each as a line of your " +
            "answer: the title saying what and when (\"Weather before your run, weekdays 6:30\"), why saying how often " +
            "they asked (\"You asked on four mornings\"), and the request: \"Make this a routine: <what to do>, <when>. Set it up " +
            "as a scheduled job with cronjob_manage, its name starting [redde-notify] and delivered local, so its answer " +
            "reaches my phone.\" Write each exactly \"IDEA: <title> | <why> | <the request>\", one per line and nothing else: Redde turns those lines into the cards. Don't call suggest_to_user for these, and don't set anything up now. If " +
            "nothing repeats, answer NOTHING NEW and stop."

    val job = DailyJob(
        name = NAME, prompt = { PROMPT }, hour = 17, minute = 0, title = "Routine Suggestions", toggle = "Routine Suggestions",
        timeLabel = "Sundays At",
        footer = "Once a week your agent looks for things you ask it again and again (the weather before a run, the board on Mondays) and offers each as an idea card. Take one and it becomes a routine that runs by itself and tells you. Needs Redde's plugin 1.10 on your Hermes.",
        symbol = "repeat", runNow = "Look Now", asked = "Asked. Suggestions come as idea cards when your agent is done.", days = "0",
        heard = setOf(AgentFeedback.Topic.IDEA),
    )
}

/** The Week Ahead: on Sunday evening, the coming week as a briefing. */
object WeekAhead {
    const val TITLE = "Week ahead"
    const val NAME = "[redde-notify] $TITLE"
    val PROMPT: String =
        "Week ahead for the user. Look at the coming week with the tools you have: their calendar for the seven days from " +
            "tomorrow, reminders and tasks coming due, kanban cards waiting on them, and anything they said they would do. " +
            "${DailyJob.calendarCall("the seven days from tomorrow", "{\"date\": \"tomorrow\", \"days\": 7}")} " +
            "Your answer is what they read, drawn by Redde as a calendar, so write it in exactly this shape. First one line " +
            "on the week as a whole. Then, for each day with something on it, a line \"## <weekday>, <month> <day>\" " +
            "(\"## Friday, Oct 30\") and under it one line per thing, \"- <start time> <what>\" (\"- 11:30 AM Planning " +
            "session\") or \"- <what>\" for something all day or due that day, a few words each; a day's own note " +
            "(\"Payday\", \"Jackie is off\") on a line starting \"> \". Leave out empty days and the routine blocks they have " +
            "every day. Last, for what is due or to get ready for (a trip, a deadline, a dinner), a line or two starting " +
            "\"Get ready: \". At most 40 lines in all. If the week is empty, say so in one line."

    val job = DailyJob(
        name = NAME, prompt = { PROMPT }, hour = 18, minute = 0, title = TITLE, toggle = "Week Ahead",
        timeLabel = "Sundays At",
        footer = "Each Sunday evening your agent looks at the week to come (your calendar, what's due, what's waiting on you) and sends you a short briefing. It stays in Briefings, at the top of your chats. Needs Redde's plugin 1.10 on your Hermes.",
        symbol = "calendar", runNow = "Send It Now", asked = "Asked. The week ahead comes as a notification when your agent is done.", days = "0",
        heard = setOf(AgentFeedback.Topic.BRIEFING),
    )
}

/** The six daily jobs, in the order Your Day lists them (`DailyJobsView.jobs`). */
object DailyJobs {
    val all: List<DailyJob> = listOf(
        MorningIdeas.job, HeadsUps.job, EveningWrapUp.job, WeekAhead.job, RoutineSuggestions.job, GoneQuiet.job,
    )

    fun byName(name: String): DailyJob? = all.firstOrNull { it.name == name }
}

/**
 * **What a job is, and its name as the person knows it** (`ComingUp.describe`): the
 * daily jobs by their page's title, a heads-up by its event, a tagged job by what
 * follows its tag, anything else a routine under its untagged name.
 */
object JobDescribe {
    enum class Kind { DAILY, HEADS_UP, WATCH, FOLLOW_UP, GOAL, ROUTINE }

    const val HEADS_UP_TAG = "[redde-notify] Heads-up: "
    const val WATCH_TAG = "[redde-watch:"
    const val FOLLOW_UP_TAG = "[redde-followup:"
    const val GOAL_TAG = "[redde-goal:"

    /** The daily jobs Redde makes, by name — Gone Quiet is not among them there. */
    private val dailyNames = setOf(
        MorningIdeas.NAME, HeadsUps.NAME, RoutineSuggestions.NAME, EveningWrapUp.NAME, WeekAhead.NAME,
    )

    fun describe(job: CronJob): Pair<Kind, String> = describe(job.title)

    fun describe(name: String): Pair<Kind, String> {
        if (name in dailyNames) {
            return Kind.DAILY to (DailyJobs.byName(name)?.title ?: untagged(name))
        }
        if (name.startsWith(HEADS_UP_TAG)) return Kind.HEADS_UP to name.drop(HEADS_UP_TAG.length)
        if (name.startsWith(WATCH_TAG)) return Kind.WATCH to afterTag(name)
        if (name.startsWith(FOLLOW_UP_TAG)) return Kind.FOLLOW_UP to afterTag(name)
        if (name.startsWith(GOAL_TAG)) return Kind.GOAL to afterTag(name)
        return Kind.ROUTINE to untagged(name)
    }

    /** A tagged job's name less its tag ("[redde-watch:ab12] The kettle's price" → "The kettle's price"). */
    fun afterTag(name: String): String {
        val close = name.indexOf(']')
        if (close < 0) return name
        return name.substring(close + 1).trim()
    }

    /** A name less Redde's leading tag, as a briefing's title already comes from the plugin. */
    fun untagged(name: String): String {
        if (!name.startsWith("[")) return name
        val close = name.indexOf(']')
        if (close < 0) return name
        return name.substring(close + 1).trim()
    }

    /** A job's prompt may be edited from a briefing only when it is the person's own routine. */
    fun asksEditable(job: CronJob): Boolean = describe(job).first == Kind.ROUTINE
}
