package com.onyx.app.data.model

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * A daily brief read as one day's calendar (the reference's `DayBriefTests`, ported),
 * and every briefing shown without the model's narration ahead. The zone and locale
 * are the reference tests' own: America/New_York, English.
 */
class DayBriefTest {

    private val zone: ZoneId = ZoneId.of("America/New_York")
    private val english: Locale = Locale.US

    private fun at(year: Int, month: Int, day: Int, hour: Int = 7): Long =
        LocalDate.of(year, month, day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private val tabled = """
        No attendees or Zoom link on the Climbing event. Now let me compile the morning meeting brief.

        ---

        ## Morning Meeting Brief — Saturday, October 31, 2026

        ### Meetings from 9:00 AM onwards:

        | Time | Title | Attendees | Zoom Link |
        |---|---|---|---|
        | All day | Priya PTO (through Nov 3) | 3 | — |
        | All day | Halloween | — | — |
        | All day | Fill Out Time Allocations | 2 | — |
        | 10:00 – 11:00 | Climbing | — | — |

        **Scheduling conflicts:** None — all-day events overlap by nature, but there is one scheduled time-block: **Climbing** at 10:00–11:00 AM.

        ### Zoom Links

        | Time | Title | Zoom Link |
        |---|---|---|
        | 10:00 – 11:00 | Climbing | — |
        | 2:00 – 2:30 PM | Design review | [Join](https://zoom.us/j/5550100) |

        No Zoom links are associated with today's events. Have a good weekend, Alex.
        """.trimIndent()

    @Test
    fun `the table shape reads as its day, deduplicated`() {
        val shown = DayBrief.withoutNarration(tabled)
        val brief = DayBrief.read("Daily meeting brief", shown, at(2026, 10, 31), zone, english)!!
        assertEquals("2026-10-31", brief.day)
        assertEquals(
            listOf("Priya PTO (through Nov 3)", "Halloween", "Fill Out Time Allocations"),
            brief.allDay.map { it.title },
        )
        assertEquals(listOf("Climbing", "Design review"), brief.timed.map { it.title })
        assertEquals(600, brief.timed.first().start)
        assertEquals(660, brief.timed.first().end)
        assertEquals(14 * 60, brief.timed.last().start)
        assertEquals(14 * 60 + 30, brief.timed.last().end)
        assertEquals("https://zoom.us/j/5550100", brief.timed.last().place)
        assertNull(brief.rows.first().place)
    }

    @Test
    fun `the words under the card leave out its schedule`() {
        val brief = """
            ## Today, Friday, November 6

            | Time | Title | Attendees | Zoom |
            |---|---|---|---|
            | All day | Sam PTO | 2 | — |
            | 12:30 – 1:00 PM | Stand-up | 4 | — |
            | 5:00 – 6:00 PM | Weekly Review | 33 | [Join](https://zoom.us/j/5550100) |

            **Conflict:** Dentist and Weekly Review, 5:00–6:00 PM (overlap).
            """.trimIndent()
        assertEquals(
            "**Conflict:** Dentist and Weekly Review, 5:00–6:00 PM (overlap).",
            DayBrief.withoutSchedule(brief),
        )
        val shown = DayBrief.withoutSchedule(DayBrief.withoutNarration(tabled))
        assertFalse(shown.contains("| Climbing |"))
        assertFalse(shown.contains("Design review"))
        assertTrue(shown.contains("**Scheduling conflicts:**"))
        assertTrue(shown.contains("Have a good weekend"))
        assertFalse(shown.contains("Morning Meeting Brief"))
        assertFalse(shown.contains("Meetings from 9:00 AM"))
        assertEquals("", DayBrief.withoutSchedule("- 9:00 AM Stand-up\n- All day: Rent"))
        assertEquals("Bring the slides.", DayBrief.withoutSchedule("Bring the slides."))
    }

    @Test
    fun `a bullet list under a calendar title reads as tomorrow`() {
        val text = """
            Here's what's on tomorrow.

            - 9:00 AM Stand-up
            - **12:30 PM** · Lunch with Dana @ Rossio Roasters
            - All day: Pay the rent
            - 9:00 AM Stand-up
            """.trimIndent()
        val brief = DayBrief.read("Your agenda", text, at(2026, 10, 30, 20), zone, english)!!
        assertEquals("2026-10-31", brief.day)
        assertEquals(listOf("Pay the rent", "Stand-up", "Lunch with Dana"), brief.rows.map { it.title })
        assertEquals(12 * 60 + 30, brief.rows[2].start)
        assertEquals("Rossio Roasters", brief.rows[2].place)
        val dated = "## Sat Oct 31\n- 8:00 AM Run\n- 6:00 PM Dinner at Lucia's"
        assertEquals(
            "2026-10-31",
            DayBrief.read("Morning note", dated, at(2026, 10, 30), zone, english)?.day,
        )
    }

    @Test
    fun `a heads-up, a week and a wrap-up are not a day`() {
        val headsUp = AgentBriefing(
            id = "h/1", title = "Heads-up: Dentist", agent = "Sol",
            text = "- 7:30 AM Dentist\n- 8:30 AM Back home", at = at(2026, 10, 31), failed = false,
        )
        assertNull(headsUp.dayBrief)
        assertNull(DayBrief.read("Heads-up: Dentist", "Dentist at 7:30, in 30 minutes. Bring your card.", at(2026, 10, 31), zone, english))
        val week = "A heavy Friday.\n\n## Friday, Oct 30\n- 9:00 AM Morning blocks\n- 11:30 AM Planning\n\n## Saturday, Oct 31\n- 10:00 AM Climbing\n- 1:00 PM Lunch"
        assertNull(DayBrief.read("Morning schedule", week, at(2026, 10, 29), zone, english))
        val wrapUp = "### Tomorrow\n- 9:00 AM The plumber\n- 3:30 PM Pickles at the vet"
        assertNull(
            AgentBriefing(id = "e/1", title = "Evening wrap-up", agent = "Sol", text = wrapUp, at = at(2026, 10, 31), failed = false).dayBrief,
        )
        assertNull(
            AgentBriefing(id = "m/1", title = "Morning Ideas", agent = "Sol", text = wrapUp, at = at(2026, 10, 31), failed = false).dayBrief,
        )
        assertNull(DayBrief.read("Daily brief", "**Done:** the vet booked.\n\n**Tomorrow:** call the plumber.", at(2026, 10, 31), zone, english))
        assertNull(DayBrief.read("Daily news", "Markets opened up today. Rain at 3.", at(2026, 10, 31), zone, english))
    }

    @Test
    fun `times as models write them`() {
        fun span(text: String): List<Int?>? = DayBrief.clock(text)?.let { listOf(it.start, it.end) }
        assertEquals(listOf(600, 660), span("10:00 – 11:00"))
        assertEquals(listOf(660, 780), span("11–1 PM"))
        assertEquals(listOf(570, 720), span("9:30 AM–12 PM"))
        assertEquals(listOf(780, 825), span("1:00 – 1:45 PM"))
        assertEquals(listOf(840, 900), span("2:00 – 3:00"))
        assertEquals(listOf(840, null), span("14:00"))
        assertEquals(listOf(450, null), span("07:30"))
        assertEquals(listOf(600, null), span("10am"))
        assertEquals(listOf(720, null), span("Noon"))
        assertEquals(listOf(540, 720), span("9–12"))
        assertNull(span("3 meetings"))
        assertNull(span("2026"))
    }

    @Test
    fun `dates with and without a year`() {
        val near = LocalDate.of(2026, 12, 30)
        assertEquals(2027, DayBrief.dateIn("Fri, Jan 1", near, english)?.year)
        assertEquals(30, DayBrief.dateIn("## Wednesday, December 30th", near, english)?.dayOfMonth)
        assertEquals(12, DayBrief.dateIn("30 December 2026", near, english)?.monthValue)
        assertNull(DayBrief.dateIn("Nothing dated here", near, english))
    }

    @Test
    fun `the narration before the brief isn't shown`() {
        val shown = DayBrief.withoutNarration(tabled)
        assertTrue(shown.startsWith("## Morning Meeting Brief"))
        assertTrue(shown.contains("Have a good weekend"))
        val noHeading = "Let me check.\n\n---\n\nYou have nothing on today."
        assertEquals(noHeading, DayBrief.withoutNarration(noHeading))
        val long = (1..5).joinToString("\n\n") { "A long paragraph of the answer itself, not narration at all." } +
            "\n\n---\n\n## More"
        assertEquals(long, DayBrief.withoutNarration(long))
        val ruleFirst = "---\n\n## Brief"
        assertEquals(ruleFirst, DayBrief.withoutNarration(ruleFirst))
        val headed = "## Brief\n\nText.\n\n---\n\n## Second"
        assertEquals(headed, DayBrief.withoutNarration(headed))
        val briefing = AgentBriefing(
            id = "n/1", title = "Daily meeting brief", agent = "Sol",
            text = tabled, at = at(2026, 10, 31), failed = false,
        )
        assertTrue(briefing.shownText.startsWith("## Morning"))
        assertEquals(tabled, briefing.text)
    }

    @Test
    fun `a weather briefing names its forecast's place`() {
        var sent = AgentBriefing(
            id = "wx/2", title = "Morning", agent = "Sol",
            text = "**WEATHER: Paris**\n\nRain by noon.", at = at(2026, 10, 31), failed = false,
            weather = null,
        )
        assertEquals("Paris", sent.forecastPlace)
        assertEquals("Rain by noon.", sent.shownText)
        sent = sent.copy(failed = true)
        assertNull(sent.forecastPlace)
        val plain = AgentBriefing(
            id = "b/1", title = "Morning", agent = "Sol",
            text = "Weather: sunny, 84°.\nThe vet at 3.", at = at(2026, 10, 31), failed = false,
        )
        assertNull(plain.forecastPlace)
        assertTrue(plain.shownText.startsWith("Weather: sunny"))
        assertTrue(AgentBriefing.namesWeather("Morning forecast"))
        assertFalse(AgentBriefing.namesWeather("Evening wrap-up"))
    }
}
