package com.onyx.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Briefings kept on the phone (the reference's `AgentBriefingsTests`, ported): a run
 * kept whole, one card a job in the deck, five runs a job, a week kept — and a hidden
 * job's runs not kept at all. The reckonings are the pure ones (`takeInto`, `deck`,
 * `byJob`); the store that keeps them is held by `BriefingStoreTest` in the app.
 */
class BriefingTest {

    private fun briefing(
        title: String,
        text: String,
        atSeconds: Long,
        job: String = "job1",
        profile: String? = "default",
        note: String? = null,
        eventAt: Long? = null,
        runSession: String? = null,
    ) = AgentBriefing(
        id = AgentBriefing.id(job, atSeconds * 1000),
        title = title,
        agent = "Sol",
        text = text,
        at = atSeconds * 1000,
        failed = false,
        note = note,
        eventAt = eventAt,
        profile = profile,
        job = job,
        runSession = runSession,
    )

    private fun take(
        kept: List<AgentBriefing>,
        incoming: AgentBriefing,
        choice: JobNoticeChoice = JobNoticeChoice.NOTIFY,
        now: Long,
    ): List<AgentBriefing> = AgentBriefing.takeInto(kept, incoming, choice, now) ?: kept

    @Test
    fun `a briefing is kept whole, newest first, and a week then gone`() {
        val t0 = 1_800_000_000_000L
        var kept = emptyList<AgentBriefing>()
        kept = take(kept, briefing("Evening wrap-up", "Lots happened today. ".repeat(40), 1_800_000_000), now = t0 + 100_000)
        kept = take(kept, briefing("Heads-up: Dentist", "Bring the card.", 1_800_000_050, job = "dentist"), now = t0 + 100_000)
        assertEquals(listOf("Dentist", "Evening wrap-up"), kept.map { it.heading })
        assertEquals("Lots happened today. ".repeat(40), kept.last().text)
        assertTrue(kept.first().isHeadsUp)
        assertEquals("Sol", kept.first().agent)
        // The same run again adds nothing.
        kept = take(kept, briefing("Heads-up: Dentist", "Bring the card.", 1_800_000_050, job = "dentist"), now = t0 + 100_000)
        assertEquals(2, kept.size)
        // A week on, both are gone (takeInto sheds them as the next one lands).
        kept = take(kept, briefing("Backups", "All fine.", 1_800_000_000 + 8 * 86_400, job = "backups"), now = t0 + 8 * 86_400_000)
        assertEquals(listOf("Backups"), kept.map { it.title })
    }

    @Test
    fun `a briefing knows its run's session, and a bot's is not opened`() {
        val main = briefing("Evening wrap-up", "Green.", 1_800_000_000, runSession = "cron_job1_20270115_080000")
        assertEquals("cron_job1_20270115_080000", main.openableRun)
        val bots = briefing("Evening wrap-up", "Green.", 1_800_000_000, profile = "scout", runSession = "cron_job1_20270115_080000")
        assertNull(bots.openableRun)
        assertNull(briefing("Evening wrap-up", "Green.", 1_800_000_000).openableRun)
    }

    @Test
    fun `a job's runs are one card in the deck`() {
        val t0 = 1_800_000_000_000L
        var kept = emptyList<AgentBriefing>()
        for (hour in 0 until 3) {
            kept = take(kept, briefing("Strata check", "Run $hour.", 1_800_000_000L + hour * 3600, job = "strata"), now = t0)
        }
        kept = take(kept, briefing("Evening wrap-up", "Done: the vet.", 1_800_000_600, job = "wrap"), now = t0)
        val now = t0 + 3 * 3600_000
        val deck = AgentBriefing.deck(kept, now)
        assertEquals(listOf("Run 2.", "Done: the vet."), deck.map { it.briefing.text })
        assertEquals(listOf(2, 0), deck.map { it.earlier })
        val read = kept.map { if (it.jobKey == deck[0].briefing.jobKey) it.copy(read = true) else it }
        assertEquals(listOf("Done: the vet."), AgentBriefing.deck(read, now).map { it.briefing.text })
        assertEquals(4, read.size)
    }

    @Test
    fun `a job keeps its last five runs`() {
        val t0 = 1_800_000_000_000L
        var kept = emptyList<AgentBriefing>()
        for (run in 0 until 8) {
            kept = take(kept, briefing("Strata check", "Run $run.", 1_800_000_000L + run * 60, job = "strata"), now = t0)
        }
        kept = take(kept, briefing("Evening wrap-up", "Done.", 1_800_000_000, job = "wrap"), now = t0)
        assertEquals(
            listOf("Run 7.", "Run 6.", "Run 5.", "Run 4.", "Run 3."),
            kept.filter { it.job == "strata" }.map { it.text },
        )
        assertTrue(kept.any { it.job == "wrap" })
    }

    @Test
    fun `old cards leave the deck by themselves`() {
        val t0 = 1_800_000_000_000L
        val headsUp = briefing("Heads-up: Dentist", "Bring the card.", 1_800_000_000, job = "h", eventAt = t0 + 3600_000)
        val brief = briefing("Morning brief", "Three meetings.", 1_800_000_000, job = "b")
        val week = briefing("Week ahead", "A heavy Friday.", 1_800_000_000, job = "w")
        assertFalse(headsUp.isOver(t0 + (3600 + 29 * 60) * 1000L))
        assertTrue(headsUp.isOver(t0 + (3600 + 31 * 60) * 1000L))
        assertFalse(brief.isOver(t0 + 23 * 3600_000))
        assertTrue(brief.isOver(t0 + 25 * 3600_000))
        assertFalse(week.isOver(t0 + 3 * 86_400_000))
        val later = t0 + 25 * 3600_000
        assertEquals(listOf("w/1800000000"), AgentBriefing.deck(listOf(headsUp, brief, week), later).map { it.briefing.id })
    }

    @Test
    fun `a hidden job's runs aren't kept, a drawer-only job's are`() {
        val strata = briefing("Strata check", "No change.", 1_800_000_000, job = "strata")
        assertEquals("default|strata", strata.jobKey)
        assertNull(AgentBriefing.takeInto(emptyList(), strata, JobNoticeChoice.HIDDEN, 1_800_000_000_000L))
        assertEquals(
            listOf(strata),
            AgentBriefing.takeInto(emptyList(), strata, JobNoticeChoice.DRAWER_ONLY, 1_800_000_000_000L),
        )
        assertEquals("j:default|strata", JobNotices.muteKey("default|strata"))
    }

    @Test
    fun `the day's own are Today and checks are Updates`() {
        fun of(title: String) = briefing(title, "…", 1_800_000_000)
        for (title in listOf("Evening wrap-up", "Week ahead", "Heads-up: Dentist", "Daily meeting brief", "Morning check-in")) {
            assertTrue("$title is about the day", of(title).isAboutTheDay)
        }
        for (title in listOf("Strata Mac Qwen3.6 Monitor", "UniFi price check", "Backups")) {
            assertFalse("$title is an update", of(title).isAboutTheDay)
        }
    }

    @Test
    fun `note ids are twelve hex digits, and instants parse as the plugin writes them`() {
        assertTrue(AgentBriefing.isNoteId("a1b2c3d4e5f6"))
        assertFalse(AgentBriefing.isNoteId("a1b2c3d4e5f"))
        assertFalse(AgentBriefing.isNoteId("A1B2C3D4E5F6"))
        assertEquals(1_800_000_000_000L, AgentBriefing.parseInstant("2027-01-15T08:00:00Z"))
        assertNull(AgentBriefing.parseInstant("next Tuesday"))
        assertNull(AgentBriefing.parseInstant(null))
    }

    @Test
    fun `later lands where the reference puts it`() {
        // A Friday (2026-12-11) at noon in the device zone: the choices offered are
        // the soon ones, and the weekend is tomorrow's Saturday at nine.
        val zone = java.time.ZoneId.systemDefault()
        val friday = java.time.LocalDate.of(2026, 12, 11).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val choices = LaterChoice.choices(friday, zone)
        assertTrue(LaterChoice.IN_AN_HOUR in choices.map { it.first })
        assertTrue(LaterChoice.THIS_WEEKEND in choices.map { it.first })
        val weekend = LaterChoice.THIS_WEEKEND.date(friday, zone)!!
        val landed = java.time.Instant.ofEpochMilli(weekend).atZone(zone)
        assertEquals(java.time.DayOfWeek.SATURDAY, landed.dayOfWeek)
        assertEquals(9, landed.hour)
        // On the weekend itself, This Weekend makes no sense and isn't offered.
        val saturday = java.time.LocalDate.of(2026, 12, 12).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        assertTrue(LaterChoice.THIS_WEEKEND !in LaterChoice.choices(saturday, zone).map { it.first })
    }
}
