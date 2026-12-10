package com.onyx.app.data.model

import com.onyx.app.data.model.serve.KanbanCard
import com.onyx.app.data.model.serve.KanbanStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * The goals channel of the `redde-push` plugin (R3): reading `goals list`, the plan its
 * Kanban cards make, the trail, and the words that start a goal — against the wire shape
 * the plugin serves (verified live against the owner's Hermes, plugin 1.62.0).
 */
class GoalReportTest {

    private val listing = """
        redde-push goals [{"id":"g1","profile":"","title":"Ship the deck","by":"2026-12-22",
        "every":"weekly","job":"job-9","next":1766000000,"paused":false,"quiet":0,"faded":false,
        "steps":[
          {"title":"Draft the outline","card":"c1","who":"agent","done":true,"at":"2026-12-08T10:00:00-05:00"},
          {"title":"Book the venue","card":null,"who":"you","done":false},
          {"title":"Send invites","card":"c2","who":null,"done":false}
        ],
        "progress":{"done":1,"total":3,"headline":"Outline done","next":"Book the venue","details":"Two left","at":"2026-12-08T11:00:00-05:00"},
        "checkins":[{"at":"2026-12-08T11:00:00-05:00","done":1,"total":3,"headline":"Outline done","next":"Book the venue","details":null}],
        "notes":[{"at":"2026-12-09T09:00:00-05:00","text":"Venue is booked","q":"Where?"}],
        "question":{"q":"Which venue?","choices":["Hall A","Hall B"]}}]
    """.trimIndent()

    @Test
    fun parseReadsThePluginListing() {
        val goals = GoalsParse.parse(listing)
        assertEquals(1, goals?.size)
        val goal = goals!!.single()
        assertEquals("g1", goal.id)
        assertEquals("Ship the deck", goal.title)
        assertEquals("", goal.profile)
        assertEquals("default", goal.profileName)
        assertEquals("job-9", goal.jobId)
        assertEquals("weekly", goal.every)
        assertFalse(goal.jobPaused)
        assertEquals(1766000000000L, goal.nextRunMillis)
        assertEquals(3, goal.steps.size)
        // The bare target day is read to its end, so "by Dec 22" lasts the whole day.
        val endOfDay = LocalDate.of(2026, 12, 22).atTime(23, 59, 59)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(endOfDay, goal.targetMillis)
    }

    @Test
    fun parseCountsStepsAndWhoseTheyAre() {
        val goal = GoalsParse.parse(listing)!!.single()
        assertEquals(1, goal.doneCount)
        assertEquals(3, goal.totalCount)
        assertEquals("Outline done", goal.headline)
        assertEquals("Book the venue", goal.next)
        // who says whose; a step with no card and no word is the person's.
        assertFalse(goal.steps[0].isYours)
        assertTrue(goal.steps[1].isYours)
        assertFalse(goal.steps[2].isYours) // it carries the agent's card c2
        assertEquals("Book the venue", goal.nextForYou?.title)
        assertEquals("redde-goal-g1", goal.tenant)
    }

    @Test
    fun parseKeepsQuestionOnlyWithTwoChoices() {
        val goal = GoalsParse.parse(listing)!!.single()
        assertEquals("Which venue?", goal.question?.text)
        assertEquals(listOf("Hall A", "Hall B"), goal.question?.choices)
        val thin = GoalsParse.parse("""redde-push goals [{"id":"g2","title":"X","question":{"q":"One?","choices":["Only"]}}]""")
        assertNull(thin!!.single().question)
    }

    @Test
    fun parseRefusesProse() {
        assertNull(GoalsParse.parse("Goals are not available on this Hermes."))
        assertNull(GoalsParse.parse(""))
        assertEquals(emptyList<GoalReport>(), GoalsParse.parse("redde-push goals []"))
    }

    @Test
    fun planSortsCardsByTenantAndStanding() {
        val goal = GoalsParse.parse(listing)!!.single()
        val cards = listOf(
            KanbanCard(id = "c1", title = "Draft the outline", status = "done", tenant = "redde-goal-g1"),
            KanbanCard(id = "c2", title = "Send invites", status = "blocked", tenant = "redde-goal-g1"),
            KanbanCard(id = "c3", title = "Agent extra", status = "ready", tenant = "redde-goal-g1"),
            KanbanCard(id = "c9", title = "Another goal's", status = "blocked", tenant = "redde-goal-other"),
        )
        val plan = GoalPlan.build(goal, cards, reasons = mapOf("c2" to "Needs the date"))
        assertEquals(listOf("c2"), plan.waiting.map { it.card.id })
        assertEquals("Needs the date", plan.waiting.single().reason)
        assertEquals(listOf("c1"), plan.done.map { it.id })
        assertEquals(listOf("c3"), plan.extra.map { it.id })
        assertTrue(plan.open.isEmpty())
        assertEquals(1 to 3, plan.count(goal))
    }

    @Test
    fun planStandsInForAStepsCardTheBoardDidNotReturn() {
        val goal = GoalsParse.parse(listing)!!.single()
        val plan = GoalPlan.build(goal, emptyList())
        // c1's step is done, c2's is open: both stand in, titled by their steps.
        assertEquals(listOf("Draft the outline"), plan.done.map { it.title })
        assertEquals(listOf("Send invites"), plan.open.map { it.title })
    }

    @Test
    fun approvalMovesAWaitingCardOn() {
        assertEquals(KanbanStatus.DONE, GoalPlan.approvalStatus(KanbanCard(id = "a", title = "t", status = "review")))
        assertEquals(KanbanStatus.READY, GoalPlan.approvalStatus(KanbanCard(id = "a", title = "t", status = "blocked")))
        assertEquals(KanbanStatus.TODO, GoalPlan.approvalStatus(KanbanCard(id = "a", title = "t", status = "triage")))
        assertEquals(KanbanStatus.READY, GoalPlan.approvalStatus(KanbanCard(id = "a", title = "t", status = "triage", assignee = "scout")))
        assertNull(GoalPlan.approvalStatus(KanbanCard(id = "a", title = "t", status = "ready")))
    }

    @Test
    fun trailOrdersWhatHappenedThenWhatIsOpen() {
        val goal = GoalsParse.parse(listing)!!.single()
        val cards = listOf(
            KanbanCard(id = "c1", title = "Draft the outline", status = "done", tenant = "redde-goal-g1", completedAt = "2026-12-08T10:05:00-05:00"),
            KanbanCard(id = "c2", title = "Send invites", status = "blocked", tenant = "redde-goal-g1"),
        )
        val trail = GoalTrail.build(goal, cards)
        val happened = trail.filter { it.atMillis != null }
        val open = trail.filter { it.atMillis == null }
        // The finished card and the check-in happened, oldest first.
        assertEquals(listOf("Draft the outline", "Outline done"), happened.map { it.title })
        // The person's open step and the agent's blocked card stand open at the end.
        assertEquals(setOf("Book the venue", "Send invites"), open.map { it.title }.toSet())
        assertEquals(GoalTrailNode.Kind.YOURS, open.first { it.title == "Book the venue" }.kind)
        assertEquals(1, open.first { it.title == "Book the venue" }.stepIndex)
    }

    @Test
    fun logMergesCheckInsAndNotesNewestFirst() {
        val goal = GoalsParse.parse(listing)!!.single()
        val entries = GoalLog.entries(goal)
        assertEquals(2, entries.size)
        assertTrue(entries.first().isNote)
        assertEquals("Venue is booked", entries.first().headline)
        assertEquals("Where?", entries.first().question)
        assertFalse(entries.last().isNote)
        assertEquals("Outline done", entries.last().headline)
    }

    @Test
    fun askComposesTheReferencesWords() {
        val words = GoalsAsk.build("  Ship the deck ", null, GoalSchedule.WEEKLY)
        assertTrue(words.startsWith("New goal: Ship the deck"))
        assertTrue(words.contains("check in with me every Monday morning"))
        assertTrue(words.contains("redde_goal"))
        assertTrue(words.endsWith("Show me the plan first."))
        val dated = GoalsAsk.build("Ship the deck", 1766440800000L, GoalSchedule.EVERY_OTHER_DAY)
        assertTrue(dated.contains("\nBy "))
        assertTrue(dated.contains("every other morning"))
    }

    @Test
    fun scheduleSuggestionFollowsTheTarget() {
        val now = 1765500000000L
        assertEquals(GoalSchedule.EVERY_OTHER_DAY, GoalSchedule.suggested(now + 5L * 24 * 3600 * 1000, now))
        assertEquals(GoalSchedule.WEEKLY, GoalSchedule.suggested(now + 40L * 24 * 3600 * 1000, now))
        assertEquals(GoalSchedule.WEEKLY, GoalSchedule.suggested(null, now))
        assertEquals(GoalSchedule.DAILY, GoalSchedule.fromCron("0 9 * * *"))
        assertNull(GoalSchedule.fromCron("17 3 * * *"))
    }

    @Test
    fun quietGoalIsWorthAWord() {
        val faded = GoalsParse.parse("""redde-push goals [{"id":"g3","title":"Old","quiet":5,"faded":true}]""")!!.single()
        assertTrue(faded.goneQuiet())
        val fresh = GoalsParse.parse(listing)!!.single()
        assertFalse(fresh.goneQuiet())
    }
}
