package com.onyx.app.data.model

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64

/**
 * The lists channel of the `redde-push` plugin (R3): reading `lists list`, the `said` of a
 * `lists do`, the base64url argument, and the grouping by when — against the wire shape
 * the plugin serves (verified live against the owner's Hermes, plugin 1.62.0).
 */
class TodayListTest {

    private val listing = """
        redde-push lists {"lists":[
          {"id":"l1","title":"Movie Night","kind":"watch","emoji":"🎬","color":"purple","items":[
            {"id":"i1","text":"Home Alone (1990)","done":false,"poster":"https://image.tmdb.org/p.jpg","year":1990,
             "when":"2026-11-26T19:30-05:00","with":"Robin","plot":"A kid defends his house.","page":"https://www.themoviedb.org/movie/771"},
            {"id":"i2","text":"Elf","done":true,"year":2003}
          ]},
          {"id":"l2","title":"Errands","kind":"todo","items":[
            {"id":"i3","text":"Buy milk","done":false},
            {"id":"i4","text":"Call the bank","done":false,"help":"I can draft the questions"}
          ]}
        ],"can":["help"],"said":{}}
    """.trimIndent()

    @Test
    fun parseReadsThePluginListing() {
        val parsed = TodayListsParse.parse(listing)
        assertEquals(2, parsed?.lists?.size)
        assertTrue(parsed!!.canHelp)
        val films = parsed.lists.first()
        assertEquals(TodayList.Kind.WATCH, films.kind)
        assertEquals("🎬", films.emoji)
        assertEquals(TodayList.Hue.PURPLE, films.hue)
        val homeAlone = films.items.first()
        assertEquals("Home Alone", homeAlone.name)
        assertEquals(1990, homeAlone.year)
        assertEquals("https://image.tmdb.org/p.jpg", homeAlone.poster)
        assertEquals("Robin", homeAlone.company)
        assertTrue(homeAlone.plan!!.endsWith("· with Robin"))
        assertEquals(listOf("Elf"), films.finished.map { it.text })
        assertEquals(listOf("Home Alone (1990)"), films.open.map { it.text })
        val errands = parsed.lists[1]
        assertEquals("I can draft the questions", errands.items[1].help)
        assertTrue(errands.groupsByWhen)
    }

    @Test
    fun parseRefusesProseAndReadsSaid() {
        assertNull(TodayListsParse.parse("Lists are not available."))
        assertNull(TodayListsParse.saidError(listing))
        val failed = """redde-push lists {"lists":[],"can":[],"said":{"error":"Unknown action"}}"""
        assertEquals("Unknown action", TodayListsParse.saidError(failed))
    }

    @Test
    fun encodeIsBase64UrlOfTheJson() {
        val args = buildJsonObject {
            put("action", "check")
            put("list", "l1")
        }
        val encoded = TodayListsParse.encode(args)
        val decoded = String(Base64.getUrlDecoder().decode(encoded), Charsets.UTF_8)
        assertEquals(args.toString(), decoded)
        assertTrue(!encoded.contains("+") && !encoded.contains("/") && !encoded.contains("="))
    }

    @Test
    fun watchOpenPutsPlannedFirstSoonestFirst() {
        val zone = ZoneId.systemDefault()
        fun at(day: LocalDate, hour: Int): Long = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        val today = LocalDate.of(2026, 12, 10)
        val list = TodayList(
            id = "w", title = "Films", kind = TodayList.Kind.WATCH,
            items = listOf(
                TodayList.Item(id = "a", text = "Unplanned"),
                TodayList.Item(id = "b", text = "Later", whenMillis = at(today.plusDays(3), 20)),
                TodayList.Item(id = "c", text = "Sooner", whenMillis = at(today.plusDays(1), 20)),
                TodayList.Item(id = "d", text = "Seen", done = true),
            ),
        )
        assertEquals(listOf("Sooner", "Later", "Unplanned"), list.open.map { it.text })
    }

    @Test
    fun openByWhenBucketsAndOrders() {
        val zone = ZoneId.systemDefault()
        fun at(day: LocalDate, hour: Int): Long = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        val today = LocalDate.of(2026, 12, 10)
        val now = at(today, 12)
        val list = TodayList(
            id = "t", title = "To-Do", kind = TodayList.Kind.TODO,
            items = listOf(
                TodayList.Item(id = "1", text = "Anytime one"),
                TodayList.Item(id = "2", text = "Late today", whenMillis = at(today, 18)),
                TodayList.Item(id = "3", text = "Early today", whenMillis = at(today, 8)),
                TodayList.Item(id = "4", text = "Yesterday", whenMillis = at(today.minusDays(1), 9)),
                TodayList.Item(id = "5", text = "Saturday", whenMillis = at(today.plusDays(2), 9)),
                TodayList.Item(id = "6", text = "Next month", whenMillis = at(today.plusDays(30), 9)),
                TodayList.Item(id = "7", text = "Done one", done = true, whenMillis = at(today, 9)),
            ),
        )
        val groups = list.openByWhen(now)
        assertEquals(
            listOf(ListWhen.OVERDUE, ListWhen.TODAY, ListWhen.THIS_WEEK, ListWhen.LATER, ListWhen.ANYTIME),
            groups.map { it.bucket },
        )
        assertEquals(listOf("Yesterday"), groups[0].items.map { it.text })
        // Within a day, soonest first.
        assertEquals(listOf("Early today", "Late today"), groups[1].items.map { it.text })
        assertEquals(listOf("Anytime one"), groups[4].items.map { it.text })
    }

    @Test
    fun planWordsAndRangeFollowThePlugin() {
        val zone = ZoneId.systemDefault()
        val at = LocalDate.of(2026, 11, 26).atTime(19, 30).atZone(zone).toInstant().toEpochMilli()
        val text = TodayList.planText(at)
        assertTrue(text.startsWith("2026-11-26T19:30"))
        assertEquals("2026-11-26", TodayList.planDay(at))
        val range = TodayList.planRange(at)
        assertTrue(at in range)
        assertTrue(at + 61L * 24 * 3600 * 1000 !in range)
        // A dateless item is suggested for tomorrow at seven in the evening.
        val item = TodayList.Item(id = "x", text = "Thing")
        val suggested = TodayList.suggestedDate(item, at)
        val zoned = java.time.Instant.ofEpochMilli(suggested).atZone(zone)
        assertEquals(LocalDate.of(2026, 11, 27), zoned.toLocalDate())
        assertEquals(19, zoned.hour)
    }

    @Test
    fun tmdbPageIsCheckedByHostNotByName() {
        // TMDb itself, and its subdomains, are TMDb (Redde 1.3.113, audit).
        assertTrue(FilmLookUp.isTmdbPage("https://www.themoviedb.org/movie/123-dune"))
        assertTrue(FilmLookUp.isTmdbPage("https://themoviedb.org/movie/123"))
        assertTrue(FilmLookUp.isTmdbPage("https://api.themoviedb.org/3/movie/123"))
        // The name appearing in an address is not the host being TMDb.
        assertFalse(FilmLookUp.isTmdbPage("https://themoviedb.org.evil.example/movie/123"))
        assertFalse(FilmLookUp.isTmdbPage("https://evil.example/themoviedb.org"))
        assertFalse(FilmLookUp.isTmdbPage("https://evil.example/?next=themoviedb.org"))
        assertFalse(FilmLookUp.isTmdbPage("https://notthemoviedb.org/movie/123"))
        assertFalse(FilmLookUp.isTmdbPage("not a url"))
        assertFalse(FilmLookUp.isTmdbPage(""))
    }

    @Test
    fun filmNameDropsItsYearOnlyAtTheEnd() {
        assertEquals("Elf", TodayList.Item(id = "1", text = "Elf", year = 2003).name)
        assertEquals("2012", TodayList.Item(id = "2", text = "2012", year = 2012).name)
        assertEquals("Home Alone", TodayList.Item(id = "3", text = "Home Alone · 1990", year = 1990).name)
        assertEquals("No year", TodayList.Item(id = "4", text = "No year").name)
    }
}
