package com.onyx.app.data.model

import com.onyx.app.data.model.serve.CronJob
import com.onyx.app.data.net.CronJobsBackend
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The six daily jobs (the reference's own definitions, and its `AgentBriefingsTests`
 * cases for them, ported): a choice kept in its job's prompt and read back from it,
 * the calendars line, a job set on a Hermes that had none — and said again, whole,
 * when it had one, its model mark kept.
 */
class DailyJobTest {

    /** A Hermes in memory: jobs by id, and every word said to it kept. */
    private class FakeHermes(var jobs: List<CronJob> = emptyList()) : CronJobsBackend {
        val said = mutableListOf<String>()
        override suspend fun list(): List<CronJob> = jobs
        override suspend fun create(name: String, schedule: String, prompt: String, deliver: String?, profile: String?, timezone: String?) {
            said += "create $name $schedule tz=$timezone"
            jobs = jobs + CronJob(id = "new-${jobs.size}", title = name, prompt = prompt, scheduleExpr = schedule, timezone = timezone)
        }
        override suspend fun update(id: String, name: String, schedule: String, prompt: String, deliver: String?, profile: String?, timezone: String?) {
            said += "update $id $name $schedule tz=$timezone"
            jobs = jobs.map { if (it.id == id) it.copy(title = name, prompt = prompt, scheduleExpr = schedule, timezone = timezone) else it }
        }
        override suspend fun editPartial(id: String, schedule: String?, prompt: String?, profile: String?, timezone: String?) {
            said += "edit $id $schedule $prompt tz=$timezone"
        }
        override suspend fun setPaused(id: String, paused: Boolean, profile: String?) {
            said += "pause $id $paused"
        }
        override suspend fun delete(id: String, profile: String?) {
            said += "delete $id"
            jobs = jobs.filter { it.id != id }
        }
        override suspend fun runNow(id: String, profile: String?) {
            said += "run $id"
        }
    }

    private fun listed(prompt: String, name: String = HeadsUps.NAME, schedule: String = "30 6 * * *") =
        CronJob(id = "j", title = name, prompt = prompt, scheduleExpr = schedule)

    @Test
    fun `a heads-up's lead is read back from its job`() {
        val daily = HeadsUps.job
        val job = listed(daily.fullPrompt(15).take(100))
        assertEquals(15, daily.optionIn(job))
        assertEquals(45, daily.optionIn(listed("Something else")))
        assertEquals(6 to 30, DailyJob.timeOf(job))
        assertTrue(daily.fullPrompt(45).contains("minutes 45"))
        assertTrue(EveningWrapUp.NAME.startsWith("[redde-notify] "))
        assertFalse(HeadsUps.NAME.startsWith("[redde-notify]"))
    }

    @Test
    fun `heads-ups name their calendars and read them back`() {
        val prompt = HeadsUps.job.fullPrompt(30, calendarsPicked = listOf("Work", "Family \"Home\""))
        assertTrue(prompt.startsWith("Heads-ups, 30 minutes before."))
        assertTrue(prompt.contains("Give the calendar tool \"calendars\": [\"Work\",\"Family \\\"Home\\\"\"]"))
        assertEquals(listOf("Work", "Family \"Home\""), DailyJob.calendarsIn(prompt))
        assertEquals(30, HeadsUps.job.optionIn(listed(prompt)))
        val all = HeadsUps.job.fullPrompt(30, calendarsPicked = emptyList())
        assertNull(DailyJob.calendarsIn(all))
        assertFalse(all.contains("Only events in these calendars"))
        assertFalse(MorningIdeas.job.fullPrompt(0, calendarsPicked = listOf("Work")).contains("Only events in these calendars"))
    }

    @Test
    fun `set creates the job on a Hermes that had none, with its note folded in`() = runBlocking {
        val hermes = FakeHermes()
        EveningWrapUp.job.set(hermes, 21, 0, 0, feedbackNote = "## What landed\n\nThe evening wrap-up landed.", replacing = null)
        assertEquals(listOf("create [redde-notify] Evening wrap-up 0 21 * * * tz=${CronTime.localZoneId()}"), hermes.said)
        val job = hermes.jobs.single()
        assertTrue(job.prompt.contains("The evening wrap-up landed."))
        assertEquals(21 to 0, DailyJob.timeOf(job))
    }

    @Test
    fun `set again says the job whole, and keeps its model mark`() = runBlocking {
        val marked = CronJob(
            id = "w1",
            title = "[redde-notify] Week ahead [redde-model:opus|anthropic]",
            prompt = WeekAhead.job.fullPrompt(0),
            scheduleExpr = "0 18 * * 0",
        )
        val hermes = FakeHermes(listOf(marked))
        WeekAhead.job.set(hermes, 18, 30, 0, replacing = marked)
        assertEquals(
            listOf("update w1 [redde-notify] Week ahead [redde-model:opus|anthropic] 30 18 * * 0 tz=${CronTime.localZoneId()}"),
            hermes.said,
        )
    }

    @Test
    fun `gone quiet reads its hours from its mark, and sets them in it`() = runBlocking {
        val job = listed(
            GoneQuiet.job.fullPrompt(48),
            name = GoneQuiet.NAME,
            schedule = "7 * * * *",
        )
        assertEquals(48, GoneQuiet.job.optionIn(job))
        assertTrue(GoneQuiet.job.fullPrompt(48).contains("[redde-quiet:48h]"))
        val hermes = FakeHermes()
        GoneQuiet.job.set(hermes, 7, 7, 72, replacing = null)
        assertEquals(listOf("create [redde-notify] When you've gone quiet 7 * * * * tz=${CronTime.localZoneId()}"), hermes.said)
    }

    @Test
    fun `what a job is, for its Edit sheet`() {
        val routine = listed("Remind me about the plants.", name = "[redde] Water plants", schedule = "0 9 * * 1")
        assertEquals(JobDescribe.Kind.ROUTINE, JobDescribe.describe(routine).first)
        assertTrue(JobDescribe.asksEditable(routine))
        assertEquals(JobDescribe.Kind.DAILY, JobDescribe.describe(listed(HeadsUps.job.fullPrompt(45))).first)
        assertFalse(JobDescribe.asksEditable(listed(HeadsUps.job.fullPrompt(45))))
        assertEquals(
            JobDescribe.Kind.HEADS_UP,
            JobDescribe.describe(listed("Dentist at 3.", name = "[redde-notify] Heads-up: Dentist")).first,
        )
        assertEquals(
            JobDescribe.Kind.DAILY,
            JobDescribe.describe(listed(EveningWrapUp.job.fullPrompt(0), name = EveningWrapUp.NAME)).first,
        )
    }

    @Test
    fun `feedback is kept thirty days, the last word on a thing wins`() {
        val now = 1_800_000_000_000L
        var said = AgentFeedback.record(emptyList(), AgentFeedback.Topic.BRIEFING, "Evening wrap-up", "Sol", true, now)
        said = AgentFeedback.record(said, AgentFeedback.Topic.BRIEFING, "Evening wrap-up", "Sol", false, now + 1000)
        assertEquals(1, said.size)
        assertFalse(said.single().liked)
        val note = AgentFeedback.note(setOf(AgentFeedback.Topic.BRIEFING), said, now + 2000)
        assertTrue(note!!.contains("didn't find useful"))
        assertNull(AgentFeedback.note(setOf(AgentFeedback.Topic.BRIEFING), said, now + 31L * 86_400_000))
        assertNull(AgentFeedback.note(setOf(AgentFeedback.Topic.IDEA), said, now + 2000))
    }
}
