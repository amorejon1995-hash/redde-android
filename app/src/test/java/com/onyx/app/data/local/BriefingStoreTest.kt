package com.onyx.app.data.local

import com.onyx.app.data.model.AgentBriefing
import com.onyx.app.data.model.JobNoticeChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the phone keeps for Briefings (the store behind the reference's
 * `AgentBriefingsTests` cases): a briefing taken and read back whole, a hidden
 * job's run refused, a drawer note adopting its job's quietness here, choices kept
 * and cleared, and the sync's waiting lines — on an in-memory [TextStore], a second
 * store over the same support standing in for a relaunch.
 */
class BriefingStoreTest {

    private class MemoryText : TextStore {
        val values = mutableMapOf<String, String>()
        override fun get(key: String): String? = values[key]
        override fun put(key: String, value: String) {
            values[key] = value
        }
    }

    private val text = MemoryText()
    private val store = BriefingStore(text)
    private val scope = "server-1"

    private fun briefing(
        title: String,
        body: String,
        atSeconds: Long,
        job: String = "job1",
        note: String? = null,
    ) = AgentBriefing(
        id = AgentBriefing.id(job, atSeconds * 1000),
        title = title,
        agent = "Sol",
        text = body,
        at = atSeconds * 1000,
        failed = false,
        note = note,
        profile = "default",
        job = job,
    )

    @Test
    fun `a briefing is kept whole, and read when its note is cleared elsewhere`() {
        val t0 = 1_800_000_000_000L
        assertTrue(store.take(scope, briefing("Evening wrap-up", "Green.", 1_800_000_000, note = "a1b2c3d4e5f6"), drawer = false, now = t0))
        assertTrue(store.take(scope, briefing("Evening wrap-up", "Greener.", 1_800_000_100, note = "ffffffffffff"), drawer = false, now = t0 + 100_000))
        val kept = store.briefings(scope, t0 + 200_000)
        assertEquals(listOf("ffffffffffff", "a1b2c3d4e5f6"), kept.map { it.note })
        assertTrue(store.markReadNotes(scope, setOf("a1b2c3d4e5f6", "000000000000")))
        val after = store.briefings(scope, t0 + 200_000)
        assertTrue(after.first { it.note == "a1b2c3d4e5f6" }.read)
        assertFalse(after.first { it.note == "ffffffffffff" }.read)
        assertFalse(store.markReadNotes(scope, setOf("a1b2c3d4e5f6")))
        // A relaunch reads the same.
        assertEquals(2, BriefingStore(text).briefings(scope, t0 + 200_000).size)
        // Another connection's scope is empty.
        assertTrue(store.briefings("server-2", t0).isEmpty())
    }

    @Test
    fun `a hidden job's runs aren't kept, and the default choice isn't stored`() {
        val t0 = 1_800_000_000_000L
        val strata = briefing("Strata check", "No change.", 1_800_000_000, job = "strata")
        store.setChoice(scope, "default|strata", JobNoticeChoice.HIDDEN, "Strata check")
        assertFalse(store.take(scope, strata, drawer = false, now = t0))
        assertTrue(store.briefings(scope, t0).isEmpty())
        assertEquals(setOf("default|strata"), store.hidden(scope).keys)
        store.setChoice(scope, "default|strata", JobNoticeChoice.DRAWER_ONLY, "Strata check")
        assertTrue(store.take(scope, strata, drawer = false, now = t0))
        assertTrue(store.hidden(scope).isEmpty())
        assertEquals(JobNoticeChoice.DRAWER_ONLY, store.choiceFor(scope, "default|strata"))
        store.setChoice(scope, "default|strata", JobNoticeChoice.NOTIFY, "")
        assertTrue(store.choices(scope).isEmpty())
        assertEquals(JobNoticeChoice.NOTIFY, store.choiceFor(scope, "default|strata"))
    }

    @Test
    fun `a drawer-only note keeps its job to the drawer here`() {
        val t0 = 1_800_000_000_000L
        val note = briefing("Weather before your day", "Rain.", 1_800_000_000, job = "wx1")
        assertTrue(store.take(scope, note, drawer = true, now = t0))
        assertEquals(JobNoticeChoice.DRAWER_ONLY, store.choiceFor(scope, "default|wx1"))
        assertEquals("Weather before your day", store.choices(scope)["default|wx1"]?.title)
        // The person's own Notify stands until another drawer run lands: the
        // reference's rule is that the drawer note wins over the standing default.
        store.setChoice(scope, "default|wx1", JobNoticeChoice.NOTIFY, "")
        assertTrue(store.take(scope, briefing("Weather before your day", "Sun.", 1_800_000_100, job = "wx1"), drawer = false, now = t0 + 100_000))
        assertEquals(JobNoticeChoice.NOTIFY, store.choiceFor(scope, "default|wx1"))
        assertTrue(store.take(scope, briefing("Weather before your day", "Rain again.", 1_800_000_200, job = "wx1"), drawer = true, now = t0 + 200_000))
        assertEquals(JobNoticeChoice.DRAWER_ONLY, store.choiceFor(scope, "default|wx1"))
    }

    @Test
    fun `later puts a briefing off, and it comes back unread`() {
        val t0 = 1_800_000_000_000L
        val one = briefing("Morning brief", "Rain.", 1_800_000_000)
        store.take(scope, one, drawer = false, now = t0)
        store.markRead(scope, one.id)
        store.snooze(scope, one.id, t0 + 3600_000)
        assertTrue(store.briefings(scope, t0 + 1000).none { it.showing(t0 + 1000) })
        val back = store.briefings(scope, t0 + 3600_000).single()
        assertTrue(back.showing(t0 + 3600_000))
        assertFalse(back.read)
    }

    @Test
    fun `the sync's waiting lines are kept, capped, and cleared`() {
        store.savePendingChoices(scope, mapOf("default|job1" to listOf("hidden", "Evening wrap-up")))
        assertEquals(listOf("hidden", "Evening wrap-up"), store.pendingChoices(scope)["default|job1"])
        store.savePendingClears(scope, (1..100).map { "%012x".format(it) })
        assertEquals(64, store.pendingClears(scope).size)
        store.saveClearedSince(scope, 1_800_000_000)
        assertEquals(1_800_000_000L, store.clearedSince(scope))
        assertFalse(store.briefingTapsOpenRun(scope))
        store.setBriefingTapsOpenRun(scope, true)
        assertTrue(BriefingStore(text).briefingTapsOpenRun(scope))
    }
}
