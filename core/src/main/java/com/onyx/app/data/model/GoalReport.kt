package com.onyx.app.data.model

import com.onyx.app.data.model.serve.KanbanCard
import com.onyx.app.data.model.serve.KanbanStatus
import com.onyx.app.data.net.asArray
import com.onyx.app.data.net.asBool
import com.onyx.app.data.net.asObject
import com.onyx.app.data.net.asString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A goal and how it stands, as the Hermes `redde-push` plugin reports it (`goals list`).
 *
 * Port of the reference's `GoalReport` (`Shared/AgentGoals.swift`) and of the reading in
 * `Goals.parse` (`Echo/Services/Goals.swift`): the same fields, the same fallbacks — the steps
 * count when there are steps, the last check-in's report otherwise — so both apps read one
 * Hermes the same way.
 */
data class GoalReport(
    val id: String,
    val title: String,
    val steps: List<Step> = emptyList(),
    val checkins: List<CheckIn> = emptyList(),
    val notes: List<Note> = emptyList(),
    val question: Question? = null,
    /** The bot whose goal it is (its Hermes profile); "" for the main profile. */
    val profile: String = "",
    /** The day it is aimed at, as epoch milliseconds (the day's end, as the reference keeps it). */
    val targetMillis: Long? = null,
    /** The check-in job's id, where the goal still has one. */
    val jobId: String? = null,
    /** Days since anything happened, once the plugin has asked after it (0 = not asked). */
    val quietDays: Int = 0,
    /** Its check-ins were paused for going quiet. */
    val faded: Boolean = false,
    /** The check-in cadence word the plugin kept (`daily`, `other_day`, `weekly`, `cron`). */
    val every: String? = null,
    /** The check-in job is paused, as the plugin's listing itself reports it. */
    val jobPaused: Boolean = false,
    /** The next check-in, epoch milliseconds, as the plugin's listing reports it. */
    val nextRunMillis: Long? = null,
    /** The last word on how it stands, where a check-in left one apart from the log. */
    val progress: Progress? = null,
) {
    data class Step(
        val title: String,
        val cardId: String? = null,
        val done: Boolean = false,
        /** "you" or "agent", where the plugin has settled whose it is. */
        val who: String? = null,
        val atMillis: Long? = null,
    ) {
        /** Whose step it is, by the reference's rule: yours where it says so, or where it is no card of the agent's. */
        val isYours: Boolean get() = who == "you" || (who == null && cardId == null)
    }

    data class CheckIn(
        val atMillis: Long? = null,
        val done: Int = 0,
        val total: Int = 0,
        val headline: String? = null,
        val next: String? = null,
        val details: String? = null,
    )

    data class Note(
        val atMillis: Long? = null,
        val text: String,
        /** The check-in's question this answers, where it answers one. */
        val question: String? = null,
    )

    data class Question(val text: String, val choices: List<String>)

    data class Progress(
        val done: Int = 0,
        val total: Int = 0,
        val headline: String? = null,
        val next: String? = null,
        val details: String? = null,
        val atMillis: Long? = null,
    )

    /** The last check-in's word on how it stands, where there is one. */
    val lastCheckIn: CheckIn? get() = checkins.lastOrNull()

    val doneCount: Int
        get() = if (steps.isNotEmpty()) steps.count { it.done }
        else progress?.done ?: lastCheckIn?.done ?: 0

    val totalCount: Int
        get() = if (steps.isNotEmpty()) steps.size
        else progress?.total ?: lastCheckIn?.total ?: 0

    val headline: String? get() = progress?.headline ?: lastCheckIn?.headline
    val next: String? get() = progress?.next ?: lastCheckIn?.next
    val details: String? get() = progress?.details ?: lastCheckIn?.details

    /** The person's first step still to do: what the goal asks of them next. */
    val nextForYou: Step? get() = if (steps.isEmpty()) null else steps.firstOrNull { !it.done && it.isYours }

    /** Nothing heard for days, or its check-ins paused for the quiet: worth a word on its page. */
    fun goneQuiet(): Boolean = faded || quietDays >= 3

    /** The Kanban tenant its cards live under (`redde-goal-<id>`). */
    val tenant: String get() = "redde-goal-$id"

    /** The profile its plugin commands name: the main profile is "default" in the plugin's words. */
    val profileName: String get() = profile.ifEmpty { "default" }
}

/** The plugin's dates: a day ("2026-12-22"), an ISO moment, or epoch seconds. */
object GoalDates {
    private val dayFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /** A kept moment: epoch seconds as a number, an ISO string, or a bare day (its end, as the reference reads a target day). */
    fun millis(element: JsonElement?): Long? {
        val primitive = element as? JsonPrimitive ?: return null
        if (primitive.isString) return parseString(primitive.content)
        return primitive.content.toDoubleOrNull()?.let { (it * 1000).toLong() }
    }

    fun parseString(raw: String): Long? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        // A bare day: its end, so "by Friday" lasts the whole of Friday.
        if (text.length == 10 && text[4] == '-') {
            return runCatching {
                LocalDate.parse(text, dayFormat).atTime(23, 59, 59)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull()
        }
        runCatching { return OffsetDateTime.parse(text).toInstant().toEpochMilli() }
        runCatching { return Instant.parse(text).toEpochMilli() }
        runCatching {
            return LocalDateTime.parse(text.replace(" ", "T"))
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
        return null
    }
}

/** Reading `goals list` output, the reference's way (`Goals.parse`). */
object GoalsParse {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * The goals in a plugin answer, or null where the answer is not one — an older plugin
     * answers in prose, and prose is not a list of no goals.
     */
    fun parse(output: String): List<GoalReport>? {
        var text = output.trim()
        if (text.startsWith("redde-push goals ")) text = text.removePrefix("redde-push goals ").trim()
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return null
        // The plugin serves a bare array (verified live, 1.62.0); anything else is not a listing.
        val rows = root.asArray() ?: return null
        return rows.mapNotNull { row -> goal(row.asObject() ?: return@mapNotNull null) }
    }

    private fun goal(obj: JsonObject): GoalReport? {
        val id = obj["id"].asString()?.takeIf { it.isNotEmpty() } ?: return null
        val steps = obj["steps"].asArray().orEmpty().mapNotNull { element ->
            val step = element.asObject() ?: return@mapNotNull null
            val title = step["title"].asString()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            GoalReport.Step(
                title = title,
                cardId = step["card"].asString()?.takeIf { it.isNotEmpty() }
                    ?: step["card_id"].asString()?.takeIf { it.isNotEmpty() },
                done = step["done"].asBool() == true,
                who = step["who"].asString()?.takeIf { it.isNotEmpty() },
                atMillis = GoalDates.millis(step["at"]),
            )
        }
        val checkins = obj["checkins"].asArray().orEmpty().mapNotNull { element ->
            val entry = element.asObject() ?: return@mapNotNull null
            GoalReport.CheckIn(
                atMillis = GoalDates.millis(entry["at"]),
                done = entry["done"].asCount(),
                total = entry["total"].asCount(),
                headline = entry["headline"].asString()?.takeIf { it.isNotEmpty() },
                next = entry["next"].asString()?.takeIf { it.isNotEmpty() },
                details = entry["details"].asString()?.takeIf { it.isNotEmpty() },
            )
        }
        val notes = obj["notes"].asArray().orEmpty().mapNotNull { element ->
            val note = element.asObject() ?: return@mapNotNull null
            val text = note["text"].asString()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            GoalReport.Note(
                atMillis = GoalDates.millis(note["at"]),
                text = text,
                question = note["q"].asString()?.takeIf { it.isNotEmpty() },
            )
        }
        val question = obj["question"].asObject()?.let { asked ->
            val text = asked["q"].asString()?.takeIf { it.isNotEmpty() } ?: return@let null
            val choices = asked["choices"].asArray().orEmpty()
                .mapNotNull { it.asString()?.takeIf { choice -> choice.isNotEmpty() } }
            if (choices.size >= 2) GoalReport.Question(text, choices) else null
        }
        val progress = obj["progress"].asObject()?.let { kept ->
            GoalReport.Progress(
                done = kept["done"].asCount(),
                total = kept["total"].asCount(),
                headline = kept["headline"].asString()?.takeIf { it.isNotEmpty() },
                next = kept["next"].asString()?.takeIf { it.isNotEmpty() },
                details = kept["details"].asString()?.takeIf { it.isNotEmpty() },
                atMillis = GoalDates.millis(kept["at"]),
            )
        }
        return GoalReport(
            id = id,
            title = obj["title"].asString()?.takeIf { it.isNotEmpty() } ?: "Goal",
            steps = steps,
            checkins = checkins,
            notes = notes,
            question = question,
            profile = obj["profile"].asString() ?: obj["agent"].asString() ?: "",
            targetMillis = GoalDates.millis(obj["by"]) ?: GoalDates.millis(obj["target"]),
            jobId = obj["job"].asString()?.takeIf { it.isNotEmpty() },
            quietDays = obj["quiet"].asCount(),
            faded = obj["faded"].asBool() == true,
            every = obj["every"].asString()?.takeIf { it.isNotEmpty() },
            jobPaused = obj["paused"].asBool() == true,
            nextRunMillis = GoalDates.millis(obj["next"]),
            progress = progress,
        )
    }

    private fun JsonElement?.asCount(): Int =
        (this as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() ?: 0
}

/** How often a goal's check-ins run: the picker's four, with their cron and their spoken form. */
enum class GoalSchedule(val cron: String, val label: String, val spoken: String) {
    DAILY("0 9 * * *", "Every morning", "every morning"),
    EVERY_OTHER_DAY("0 9 */2 * *", "Every other morning", "every other morning"),
    TWICE_A_WEEK("0 9 * * 1,4", "Mondays and Thursdays", "on Monday and Thursday mornings"),
    WEEKLY("0 9 * * 1", "Every Monday", "every Monday morning"),
    ;

    companion object {
        fun fromCron(cron: String?): GoalSchedule? = entries.firstOrNull { it.cron == cron }

        /** The offered default: a near target wants frequent word, a far one a weekly. */
        fun suggested(targetMillis: Long?, nowMillis: Long): GoalSchedule =
            if (targetMillis != null && targetMillis - nowMillis < 14L * 24 * 3600 * 1000) EVERY_OTHER_DAY else WEEKLY
    }
}

/** The words that start a goal: the New Goal sheet's message to the agent (`Goals.ask`). */
object GoalsAsk {
    private val byFormat = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH)

    fun build(goal: String, targetMillis: Long?, schedule: GoalSchedule): String {
        var words = "New goal: ${goal.trim()}"
        if (targetMillis != null) {
            val day = Instant.ofEpochMilli(targetMillis).atZone(ZoneId.systemDefault())
            words += "\nBy ${byFormat.format(day)}."
        }
        words += "\nSet it up as a goal with redde_goal: make a plan of steps, saying which are mine to do " +
            "and which are yours, and check in with me ${schedule.spoken} on how it's going. Show me the plan first."
        return words
    }
}

/** A goal's card on the board, and why it waits, where the board says. */
data class WaitingCard(val card: KanbanCard, val reason: String? = null)

/**
 * A goal's plan as its Kanban cards sort it (`GoalPlan` on the reference): what waits on the
 * person, what is still to do, what is done, and the agent's cards the plan never named.
 */
data class GoalPlan(
    val waiting: List<WaitingCard> = emptyList(),
    val open: List<KanbanCard> = emptyList(),
    val done: List<KanbanCard> = emptyList(),
    val extra: List<KanbanCard> = emptyList(),
) {
    /** How much of the plan stands done: its own steps done, or its cards where it has none. */
    fun count(goal: GoalReport): Pair<Int, Int> {
        if (goal.steps.isNotEmpty()) return goal.steps.count { it.done } to goal.steps.size
        val total = open.size + waiting.size + done.size
        return if (total > 0) done.size to total else goal.doneCount to goal.totalCount
    }

    companion object {
        /** Statuses whose card waits on the person: it cannot go on until they answer. */
        private val WAITING = setOf(KanbanStatus.BLOCKED, KanbanStatus.REVIEW, KanbanStatus.TRIAGE)

        fun build(goal: GoalReport, cards: List<KanbanCard>, reasons: Map<String, String> = emptyMap()): GoalPlan {
            val mine = cards.filter { it.tenant == goal.tenant }
            val named = goal.steps.mapNotNull { it.cardId }.toSet()
            var waiting = mutableListOf<WaitingCard>()
            var open = mutableListOf<KanbanCard>()
            var done = mutableListOf<KanbanCard>()
            var extra = mutableListOf<KanbanCard>()
            for (card in mine) {
                val status = KanbanStatus.fromId(card.status)
                when {
                    status in WAITING -> waiting += WaitingCard(card, reasons[card.id])
                    status == KanbanStatus.DONE || status == KanbanStatus.ARCHIVED -> done += card
                    card.id in named -> open += card
                    else -> extra += card
                }
            }
            // A step's card the board did not return is not lost: it stands with the open ones,
            // titled by the step, as the reference keeps it.
            val returned = mine.map { it.id }.toSet()
            for (step in goal.steps) {
                val cardId = step.cardId ?: continue
                if (cardId in returned) continue
                val card = KanbanCard(
                    id = cardId,
                    title = step.title,
                    status = if (step.done) KanbanStatus.DONE.id else KanbanStatus.TODO.id,
                )
                if (step.done) done += card else open += card
            }
            // What waits comes first by when it was made; the rest keep the board's order.
            waiting = waiting.sortedBy { it.card.createdAtMillis ?: Long.MAX_VALUE }.toMutableList()
            return GoalPlan(waiting, open, done, extra)
        }

        /** The approve the reference gives a waiting card: the status it moves to. */
        fun approvalStatus(card: KanbanCard): KanbanStatus? = when (KanbanStatus.fromId(card.status)) {
            KanbanStatus.REVIEW -> KanbanStatus.DONE
            KanbanStatus.BLOCKED -> KanbanStatus.READY
            KanbanStatus.TRIAGE -> if (card.assignee.isNullOrBlank()) KanbanStatus.TODO else KanbanStatus.READY
            else -> null
        }
    }
}

/** One entry of a goal's log: a check-in's report or a note of the person's. */
data class GoalLogEntry(
    val atMillis: Long?,
    val isNote: Boolean,
    val headline: String,
    val body: String?,
    val question: String? = null,
)

object GoalLog {
    /** The goal's log, newest first: its check-ins and its notes in the order they happened. */
    fun entries(goal: GoalReport): List<GoalLogEntry> {
        val found = mutableListOf<GoalLogEntry>()
        for (checkIn in goal.checkins) {
            val headline = checkIn.headline ?: continue
            found += GoalLogEntry(
                atMillis = checkIn.atMillis,
                isNote = false,
                headline = headline,
                body = listOfNotNull(checkIn.next, checkIn.details).joinToString("\n").ifEmpty { null },
            )
        }
        for (note in goal.notes) {
            found += GoalLogEntry(
                atMillis = note.atMillis,
                isNote = true,
                headline = note.text,
                body = null,
                question = note.question,
            )
        }
        return found.sortedByDescending { it.atMillis ?: Long.MIN_VALUE }
    }
}

/** One stop on a goal's trail: a step of the person's, a card of the agent's, or a check-in. */
data class GoalTrailNode(
    val title: String,
    val atMillis: Long?,
    val kind: Kind,
    val done: Boolean,
    /** The plan step this node is, where it is one (its tick is the person's to give). */
    val stepIndex: Int? = null,
    /** The board card this node is, where it is one. */
    val card: KanbanCard? = null,
) {
    enum class Kind { YOURS, AGENT, CHECK_IN }
}

/**
 * A goal drawn as one line of what happened (`GoalTrail` on the reference): the person's steps,
 * the agent's cards and its check-ins in the order they were made or done, what is still to
 * come standing open at the end.
 */
object GoalTrail {
    fun build(goal: GoalReport, cards: List<KanbanCard>): List<GoalTrailNode> {
        val mine = cards.filter { it.tenant == goal.tenant }
        val byId = mine.associateBy { it.id }
        val nodes = mutableListOf<GoalTrailNode>()
        val claimed = mutableSetOf<String>()
        goal.steps.forEachIndexed { index, step ->
            val card = step.cardId?.let { byId[it] }
            if (card != null) claimed += card.id
            val at = step.atMillis ?: card?.completedAtMillis()
            if (step.isYours) {
                nodes += GoalTrailNode(step.title, at, GoalTrailNode.Kind.YOURS, step.done, stepIndex = index, card = card)
            } else if (card != null) {
                nodes += GoalTrailNode(
                    title = card.title,
                    atMillis = at,
                    kind = GoalTrailNode.Kind.AGENT,
                    done = KanbanStatus.fromId(card.status) == KanbanStatus.DONE,
                    card = card,
                )
            } else if (step.done) {
                nodes += GoalTrailNode(step.title, at, GoalTrailNode.Kind.AGENT, done = true)
            }
        }
        for (card in mine) {
            if (card.id in claimed) continue
            val status = KanbanStatus.fromId(card.status)
            if (status == KanbanStatus.DONE || status == KanbanStatus.ARCHIVED) {
                nodes += GoalTrailNode(card.title, card.completedAtMillis(), GoalTrailNode.Kind.AGENT, done = true, card = card)
            }
        }
        for (checkIn in goal.checkins) {
            val headline = checkIn.headline ?: continue
            nodes += GoalTrailNode(headline, checkIn.atMillis, GoalTrailNode.Kind.CHECK_IN, done = true)
        }
        val happened = nodes.filter { it.atMillis != null }.sortedBy { it.atMillis }
        val open = mutableListOf<GoalTrailNode>()
        goal.steps.forEachIndexed { index, step ->
            if (step.done) return@forEachIndexed
            val card = step.cardId?.let { byId[it] }
            if (step.isYours) {
                open += GoalTrailNode(step.title, null, GoalTrailNode.Kind.YOURS, done = false, stepIndex = index, card = card)
            } else if (card != null && KanbanStatus.fromId(card.status) != KanbanStatus.DONE) {
                open += GoalTrailNode(card.title, null, GoalTrailNode.Kind.AGENT, done = false, card = card)
            }
        }
        return happened + open
    }

    private fun KanbanCard.completedAtMillis(): Long? =
        completedAt?.let { GoalDates.parseString(it) }
}
