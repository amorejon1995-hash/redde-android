package com.onyx.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.3.127 — Coming Up: the next day of what the agents will do on their own,
 * soonest first, paused ones last; the skip mark in a job's name and what
 * Skip does for a run; cadences in words.
 */
class ComingUp127Test {

    private val now = 1_765_000_000_000L
    private val hour = 3600_000L

    private fun job(
        id: String,
        name: String,
        next: Long? = null,
        paused: Boolean = false,
        oneOff: Boolean = false,
        expr: String = "",
        state: String = "scheduled",
    ) = ComingUp.Job(
        id = id, name = name, state = state, paused = paused,
        nextRunAt = next, scheduleExpr = expr, oneOff = oneOff, profile = "default",
    )

    @Test
    fun `the plan is the window's runs soonest first, then the paused`() {
        val plan = ComingUp.plan(
            listOf(
                job("late", "Evening thing", next = now + 5 * hour),
                job("soon", "[redde-notify] Heads-up: Dentist", next = now + hour, oneOff = true),
                job("far", "Far away", next = now + 30 * hour),
                job("done", "Finished", next = now + hour, state = "completed"),
                job("held", "Held routine", paused = true),
            ),
            now,
        )
        assertEquals(listOf("soon", "late", "held"), plan.map { it.job!!.id })
        assertEquals(ComingUp.Kind.HEADS_UP, plan[0].kind)
        assertEquals("Dentist", plan[0].title)
        assertTrue(plan[2].paused)
    }

    @Test
    fun `kinds are read off the tags in a job's name`() {
        assertEquals(ComingUp.Kind.WATCH, ComingUp.describe(job("w", "[redde-watch:ab12] The kettle's price")).first)
        assertEquals("The kettle's price", ComingUp.describe(job("w", "[redde-watch:ab12] The kettle's price")).second)
        assertEquals(ComingUp.Kind.FOLLOW_UP, ComingUp.describe(job("f", "[redde-followup:zz] Call the bank")).first)
        assertEquals(ComingUp.Kind.GOAL, ComingUp.describe(job("g", "[redde-goal:g1] Save more")).first)
        assertEquals(ComingUp.Kind.DAILY, ComingUp.describe(job("d", "[redde-notify] Evening wrap-up")).first)
        assertEquals(ComingUp.Kind.ROUTINE, ComingUp.describe(job("r", "Water the plants")).first)
    }

    @Test
    fun `the skip mark round-trips through a job's name`() {
        val marked = ComingUp.marked("Water the plants", now + hour)
        assertTrue(marked.endsWith("[redde-skip:${(now + hour) / 1000}]"))
        val (name, skipping) = ComingUp.unmarked(marked)
        assertEquals("Water the plants", name)
        assertEquals(now + hour, skipping)
        assertEquals("Plain name" to null, ComingUp.unmarked("Plain name"))
        // A job whose marked run is the one coming reads as skipping.
        val plan = ComingUp.plan(listOf(job("j", marked, next = now + hour)), now)
        assertTrue(plan.single().skipping)
    }

    @Test
    fun `a mark nothing took up is unheard after its run or two minutes`() {
        val marked = job("j", ComingUp.marked("Routine", now + hour), next = now + hour)
        assertFalse(ComingUp.markUnheard(marked, askedMs = now, nowMs = now + 60_000L))
        assertTrue(ComingUp.markUnheard(marked, askedMs = now, nowMs = now + 121_000L))
        assertTrue(ComingUp.markUnheard(marked, askedMs = null, nowMs = now + 2 * hour))
        assertFalse(ComingUp.markUnheard(job("j", "Routine", next = now + hour), askedMs = now, nowMs = now + hour))
        assertTrue(ComingUp.pluginSkipped("Skipped the 3:00 PM run."))
        assertFalse(ComingUp.pluginSkipped("The job was renamed."))
    }

    @Test
    fun `skip cancels a one-off, marks a repeating run, and pauses one too near`() {
        val oneOff = ComingUp.plan(listOf(job("o", "Once", next = now + 3 * hour, oneOff = true)), now).single()
        assertEquals(ComingUp.SkipWay.CANCEL, ComingUp.skipWay(oneOff, now))
        val repeating = ComingUp.plan(listOf(job("r", "Again", next = now + 3 * hour, expr = "0 9 * * *")), now).single()
        assertEquals(ComingUp.SkipWay.MARK, ComingUp.skipWay(repeating, now))
        val near = ComingUp.plan(listOf(job("n", "Near", next = now + 60_000L, expr = "0 9 * * *")), now).single()
        assertEquals(ComingUp.SkipWay.PAUSE_INSTEAD, ComingUp.skipWay(near, now))
    }

    @Test
    fun `cadences are read in words`() {
        assertEquals("Every 15 minutes", ComingUp.cadence("every 15m"))
        assertEquals("Every hour", ComingUp.cadence("every 1h"))
        assertEquals("Every 2 days", ComingUp.cadence("every 2d"))
        assertEquals("Every day", ComingUp.cadence("30 7 * * *"))
        assertEquals("Weekdays", ComingUp.cadence("0 9 * * 1-5"))
        assertEquals("Every 5 minutes", ComingUp.cadence("*/5 * * * *"))
        assertNull(ComingUp.cadence("0 9 1 * *"))
        assertNull(ComingUp.cadence("whenever"))
    }

    @Test
    fun `counts and next up read the plan`() {
        val plan = ComingUp.plan(
            listOf(
                job("a", "Alpha", next = now + hour),
                job("b", "Beta", next = now + 2 * hour),
                job("h", "Held", paused = true),
            ),
            now,
        )
        val counts = ComingUp.counts(plan, now)
        assertEquals(2, counts.ahead)
        assertEquals(1, counts.paused)
        assertEquals(3, counts.jobs)
        assertEquals("Alpha", ComingUp.nextUp(plan, now)?.title)
        assertNull(ComingUp.nextUp(plan.filter { it.paused }, now))
    }
}
