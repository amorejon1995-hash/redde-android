package com.onyx.app.data.model

import com.onyx.app.data.model.serve.CronJob
import com.onyx.app.data.model.serve.RoutineWhen
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * **A cron job's time, in the zone it actually fires in** (1.3.119 — the time
 * family behind #20's sister row and #26's date marks).
 *
 * A job's expression is a **wall time in a zone**: the job's own `timezone`
 * when it carries one, **UTC when it carries none** — that is how Hermes's
 * scheduler reads it (verified live: Redde's jobs are stored with no zone and
 * fire on the UTC reading, so the Evening Wrap-up's `0 2 * * *` fires at
 * 21:00 in New York). The app used to read the raw fields as if they were the
 * phone's own wall time, so the row painted "2:00 AM" and the pickers opened
 * on 2:00. Every read and write of a job's time goes through here now:
 *
 *  - [localTimeOf] / [localSchedule] turn the stored expression into the
 *    phone's wall time (and weekday) for display and for the pickers;
 *  - a job **set** from this phone is stamped with the phone's zone
 *    ([DailyJob.set] passes [localZoneId]), so the expression the person
 *    picked is the expression that fires, in their zone.
 */
object CronTime {

    /** The zone a job's expression is a wall time in: its own, else UTC. */
    fun effectiveZone(job: CronJob): ZoneId =
        job.timezone?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { name -> runCatching { ZoneId.of(name) }.getOrNull() }
            ?: ZoneId.of("UTC")

    /** This phone's zone id, the stamp a job set here carries. */
    fun localZoneId(): String = ZoneId.systemDefault().id

    /** The expression's fields, or null when it isn't a five-field cron line. */
    private fun fieldsOf(job: CronJob): List<String>? {
        val parts = job.scheduleExpr.trim().split(Regex("\\s+"))
        return if (parts.size == 5) parts else null
    }

    /**
     * The job's time as this phone's wall time (hour, minute), or null when the
     * expression carries no daily time. The conversion goes through a real
     * instant — today in the job's zone at its wall time, read back in the
     * phone's zone — so a zone difference of any size lands right.
     */
    fun localTimeOf(job: CronJob, phoneZone: ZoneId = ZoneId.systemDefault()): Pair<Int, Int>? {
        val parts = fieldsOf(job) ?: return null
        val minute = parts[0].toIntOrNull() ?: return null
        val hour = parts[1].toIntOrNull() ?: return null
        val zone = effectiveZone(job)
        if (zone == phoneZone) return hour to minute
        val there = ZonedDateTime.of(LocalDate.now(zone), java.time.LocalTime.of(hour, minute), zone)
        val here = there.withZoneSameInstant(phoneZone)
        return here.hour to here.minute
    }

    /** The cron weekdays a day field names ("*", "0", "1-5", "0,6"), Sunday = 0; null when unreadable. */
    private fun cronDays(field: String): Set<Int>? {
        val text = field.trim()
        if (text == "*") return (0..6).toSet()
        val out = mutableSetOf<Int>()
        for (piece in text.split(",")) {
            val part = piece.trim()
            if (part.contains("-")) {
                val bounds = part.split("-").map { it.trim().toIntOrNull() }
                if (bounds.size != 2 || bounds.any { it == null || it !in 0..6 }) return null
                for (day in bounds[0]!!..bounds[1]!!) out += day
            } else {
                val day = part.toIntOrNull() ?: return null
                if (day !in 0..6) return null
                out += day
            }
        }
        return out.ifEmpty { null }
    }

    /**
     * The whole daily/weekly schedule in the phone's terms: (hour, minute,
     * cron day field) — the day field converted too, since a job near
     * midnight lands on the neighbouring weekday in the phone's zone
     * (Mon–Fri at 02:00 UTC is Sun–Thu at 21:00 in New York). A "*" day
     * field stays "*"; a converted set is written back as a plain list.
     */
    fun localSchedule(job: CronJob, phoneZone: ZoneId = ZoneId.systemDefault()): Triple<Int, Int, String>? {
        val parts = fieldsOf(job) ?: return null
        val minute = parts[0].toIntOrNull() ?: return null
        val hour = parts[1].toIntOrNull() ?: return null
        val daysField = parts[4].trim()
        val zone = effectiveZone(job)
        if (zone == phoneZone) return Triple(hour, minute, daysField)
        val wanted = cronDays(daysField) ?: return Triple(hour, minute, daysField)
        val today = LocalDate.now(zone)
        fun converted(dayWanted: Int?): ZonedDateTime {
            var date = today
            if (dayWanted != null) {
                var guard = 0
                while ((date.dayOfWeek.value % 7) != dayWanted && guard < 8) {
                    date = date.plusDays(1)
                    guard++
                }
            }
            return ZonedDateTime.of(date, java.time.LocalTime.of(hour, minute), zone)
                .withZoneSameInstant(phoneZone)
        }
        val first = converted(if (daysField == "*") null else wanted.first())
        val localDays = if (daysField == "*") {
            "*"
        } else {
            wanted.map { day -> converted(day).dayOfWeek.value % 7 }.toSet().sorted().joinToString(",")
        }
        return Triple(first.hour, first.minute, localDays)
    }

    /**
     * A parsed [RoutineWhen] of this job, in the phone's wall time: the
     * briefing sheet's editor speaks local, so the value it opens with (and
     * compares against, in `editsOf`) is the converted one — never the raw
     * fields of a job whose zone is not the phone's (1.3.119). Interval and
     * one-off forms carry no daily wall time to convert and pass through.
     */
    fun localWhen(job: CronJob, parsed: RoutineWhen, phoneZone: ZoneId = ZoneId.systemDefault()): RoutineWhen {
        if (parsed.repeats == RoutineWhen.Repeat.HOURS || parsed.repeats == RoutineWhen.Repeat.ONCE) return parsed
        val local = localSchedule(job, phoneZone) ?: return parsed
        val (hour, minute, daysField) = local
        if (daysField == "*") return parsed.copy(hour = hour, minute = minute)
        val days = daysField.split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()
        if (days.isEmpty()) return parsed.copy(hour = hour, minute = minute)
        // The converted set keeps its kind when it still is one (weekdays stay
        // weekdays); a set shifted across midnight becomes a plain weekly set.
        val repeats = when {
            days == setOf(1, 2, 3, 4, 5) -> RoutineWhen.Repeat.WEEKDAYS
            days == setOf(0, 6) -> RoutineWhen.Repeat.WEEKENDS
            days.size == 7 -> RoutineWhen.Repeat.DAILY
            else -> RoutineWhen.Repeat.WEEKLY
        }
        return parsed.copy(hour = hour, minute = minute, days = days, repeats = repeats)
    }
}
