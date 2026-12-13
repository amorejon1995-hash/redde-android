package com.onyx.app.data.model

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.3.127 — Up Next on Today (upstream `bef1df5`): the next event is the
 * first that hasn't ended, a long one under way is the day's background, and
 * the rest of the day waits behind a "more" row.
 */
class UpNext127Test {

    private val zone: ZoneId = ZoneId.of("UTC")
    // 2026-12-13 10:00 UTC.
    private val now = 1_765_620_000_000L
    private val hour = 3600_000L

    private fun event(id: String, start: Long, end: Long) =
        UpNext.Event(id = id, title = id, start = start, end = end)

    @Test
    fun `pick is the first event that has not ended`() {
        val events = listOf(
            event("past", now - 2 * hour, now - hour),
            event("later", now + 2 * hour, now + 3 * hour),
            event("next", now + hour, now + 2 * hour),
        )
        assertEquals("next", UpNext.pick(events, now)?.id)
    }

    @Test
    fun `an event under way for over three hours is background, not next`() {
        val workday = event("workday", now - 4 * hour, now + 4 * hour)
        val meeting = event("meeting", now + hour, now + 2 * hour)
        assertEquals("meeting", UpNext.pick(listOf(workday, meeting), now)?.id)
        // But it stays on the day's list, and shows when it is all there is.
        val (shown, later) = UpNext.upNext(listOf(workday), now, zone)
        assertEquals(listOf("workday"), shown.map { it.id })
        assertTrue(later.isEmpty())
    }

    @Test
    fun `up next shows what is on and the next to start, the rest apart`() {
        val on = event("on", now - 30 * 60_000L, now + 30 * 60_000L)
        val next = event("next", now + hour, now + 2 * hour)
        val last = event("last", now + 3 * hour, now + 4 * hour)
        val tomorrow = event("tomorrow", now + 20 * hour, now + 21 * hour)
        val (shown, later) = UpNext.upNext(listOf(on, next, last, tomorrow), now, zone)
        assertEquals(listOf("on", "next"), shown.map { it.id })
        assertEquals(listOf("last"), later.map { it.id })
    }

    @Test
    fun `the pill says until while it is on, in minutes within the hour, tomorrow after today`() {
        val on = event("on", now - 30 * 60_000L, now + 90 * 60_000L)
        assertTrue(UpNext.pill(on, now, zone).startsWith("until"))
        val soon = event("soon", now + 25 * 60_000L, now + hour)
        assertEquals("in 25 min", UpNext.when_(soon, now, zone))
        val later = event("later", now + 3 * hour, now + 4 * hour)
        assertEquals("in 3 hr", UpNext.pill(later, now, zone))
        val tomorrow = event("tomorrow", now + 20 * hour, now + 21 * hour)
        assertEquals("Tomorrow", UpNext.pill(tomorrow, now, zone))
    }

    @Test
    fun `nothing left means nothing picked`() {
        assertNull(UpNext.pick(listOf(event("past", now - 2 * hour, now - hour)), now))
        val (shown, later) = UpNext.upNext(emptyList(), now, zone)
        assertTrue(shown.isEmpty() && later.isEmpty())
    }
}
