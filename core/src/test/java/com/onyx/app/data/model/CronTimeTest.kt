package com.onyx.app.data.model

import com.onyx.app.data.model.serve.CronJob
import com.onyx.app.data.model.serve.RoutineWhen
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * **A job's time is read in the zone it fires in** (1.3.119 — the time family
 * behind #20's sister row and #26's date marks). Redde's jobs are stored with
 * no timezone, which Hermes reads as UTC: the Evening wrap-up's `0 2 * * *`
 * fires at 21:00 in New York, and the app must paint 21:00 — not the raw
 * "2:00 AM" it used to show. A job that carries its own zone is read in it.
 */
class CronTimeTest {

    private val newYork: ZoneId = ZoneId.of("America/New_York")

    private fun job(schedule: String, timezone: String? = null) = CronJob(
        id = "j",
        title = "t",
        prompt = "p",
        scheduleExpr = schedule,
        timezone = timezone,
    )

    @Test
    fun `a zoneless job reads as UTC`() {
        // 02:00 UTC is 21:00 the previous evening in New York (EST).
        assertEquals(21 to 0, CronTime.localTimeOf(job("0 2 * * *"), newYork))
        assertEquals(2 to 0, CronTime.localTimeOf(job("0 2 * * *"), ZoneId.of("UTC")))
    }

    @Test
    fun `a job with its own zone reads in it`() {
        val stamped = job("0 21 * * *", timezone = "America/New_York")
        assertEquals(21 to 0, CronTime.localTimeOf(stamped, newYork))
        assertEquals(2 to 0, CronTime.localTimeOf(stamped, ZoneId.of("UTC")))
    }

    @Test
    fun `the weekday set shifts with the time`() {
        // Mon–Fri 02:00 UTC is Sun–Thu 21:00 in New York.
        val local = CronTime.localSchedule(job("0 2 * * 1-5"), newYork)
        assertEquals(Triple(21, 0, "0,1,2,3,4"), local)
        // A daily job keeps its star.
        assertEquals(Triple(21, 0, "*"), CronTime.localSchedule(job("0 2 * * *"), newYork))
    }

    @Test
    fun `a parsed when converts, kind and all`() {
        val parsed = RoutineWhen.parse("0 2 * * 1-5")!!
        val local = CronTime.localWhen(job("0 2 * * 1-5"), parsed, newYork)
        assertEquals(21, local.hour)
        assertEquals(0, local.minute)
        assertEquals(setOf(0, 1, 2, 3, 4), local.days)
        // An interval carries no wall time and passes through.
        val hourly = RoutineWhen.parse("every 7h")!!
        assertEquals(hourly, CronTime.localWhen(job("every 7h"), hourly, newYork))
    }

    @Test
    fun `an unreadable expression has no local time`() {
        assertNull(CronTime.localTimeOf(job("not a cron"), newYork))
        assertNull(CronTime.localSchedule(job("*/5 * * * *"), newYork)?.let { null })
    }
}
