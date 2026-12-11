package com.onyx.app.data.model

import java.text.DateFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * **A briefing read as one day's calendar** (`DayBrief` in the reference): a daily brief
 * the agent set up, as a model writes one. Its day from a date in its title or headings
 * ("Saturday, October 31, 2026", "Sat Oct 31"), or "today" or "tomorrow" there, read
 * against when it came; else, with a title that names a calendar ("Daily meeting brief",
 * "Your agenda", "Today's schedule"), the day it came. And a schedule in it: a Markdown
 * table with a time column, or two lines or more that start with a time or "All day"
 * (one will do under such a title). Null otherwise, so the briefing shows as text: one
 * with no schedule, one about several days (the Week Ahead's is [WeekPlan]'s), and the
 * heads-up, the wrap-up and Morning Ideas, which the app leaves out by their titles.
 *
 * Its rows are kept too, deduplicated (a brief may list an event twice, in two tables),
 * for the card to draw when the phone's own calendar can't be read. Pure: no clock of its
 * own beyond the [at] it is given, no calendar store.
 */
data class DayBrief(
    /** The day, "2026-10-31". */
    val day: String,
    /** Its first moment, epoch millis in the zone it was read with. */
    val dateMillis: Long,
    /** All-day rows first, then by start. */
    val rows: List<Row>,
) {
    data class Row(
        val title: String,
        /** Minutes into the day it starts; null all day. */
        val start: Int? = null,
        /** Minutes into the day it ends, when written and after its start. */
        val end: Int? = null,
        /** Where, or its meeting link (a Zoom column's). */
        val place: String? = null,
    ) {
        val allDay: Boolean get() = start == null
    }

    val allDay: List<Row> get() = rows.filter { it.allDay }
    val timed: List<Row> get() = rows.filter { !it.allDay }

    companion object {
        /** Reads a briefing's text as one day's calendar, or null when it isn't one. */
        fun read(title: String, text: String, atMillis: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): DayBrief? {
            val lines = text.split('\n').map { it.trim() }
            val named = namesCalendar(title)
            val tabled = tableRows(lines)
            val listed = lineRows(lines)
            if (tabled.isEmpty() && listed.size < 2 && !(named && listed.isNotEmpty())) return null
            val date = day(title, lines, named, atMillis, zone, locale) ?: return null
            val dayText = "%04d-%02d-%02d".format(date.year, date.monthValue, date.dayOfMonth)
            val millis = date.atStartOfDay(zone).toInstant().toEpochMilli()
            return DayBrief(dayText, millis, dedupe(tabled + listed))
        }

        /** A title that says it is about the calendar. */
        fun namesCalendar(title: String): Boolean =
            Regex("""\b(?:meetings?|agenda|calendar|schedule|appointments?|events|your day|day ahead|daily brief(?:ing)?|morning brief(?:ing)?|today)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(title)

        // MARK: The day

        private fun day(title: String, lines: List<String>, named: Boolean, atMillis: Long, zone: ZoneId, locale: Locale): LocalDate? {
            val today = Instant.ofEpochMilli(atMillis).atZone(zone).toLocalDate()
            val dates = Dates(locale)
            val heads = listOf(title) + lines.filter { it.startsWith("#") || (it.startsWith("**") && it.endsWith("**")) }
            val headed = heads.mapNotNull { dates.dateIn(it, today) }.toSet()
            if (headed.size > 1) return null
            if (headed.size == 1) return headed.first()
            val opening = lines.filter { !it.startsWith("|") }.take(4)
            for (line in opening) {
                dates.dateIn(line, today)?.let { return it }
            }
            for (line in heads + opening) {
                if (Regex("""\btomorrow(?:'s|’s)?\b""", RegexOption.IGNORE_CASE).containsMatchIn(line)) return today.plusDays(1)
                if (Regex("""\b(?:today(?:'s|’s)?|tonight)\b""", RegexOption.IGNORE_CASE).containsMatchIn(line)) return today
            }
            return if (named) today else null
        }

        /** A date written with its month's name, in English or the phone's language. */
        fun dateIn(line: String, near: LocalDate, locale: Locale = Locale.getDefault()): LocalDate? =
            Dates(locale).dateIn(line, near)

        /**
         * What finds a date in a line: the months' names and the two orders they are
         * written in ("October 31", "31 October"), the year-less one nearest [near].
         */
        private class Dates(locale: Locale) {
            private val months: Map<String, Int>
            private val first: Regex?
            private val after: Regex?

            init {
                val map = mutableMapOf("sept" to 9)
                for (language in listOf(Locale.ENGLISH, locale)) {
                    val symbols = DateFormatSymbols(language)
                    val lists = listOf(
                        symbols.months.toList(), symbols.shortMonths.toList(),
                    )
                    for (list in lists) {
                        list.forEachIndexed { i, name ->
                            val key = name.lowercase(language).trimEnd('.')
                            if (key.length >= 3) map[key] = i + 1
                        }
                    }
                }
                months = map
                val names = months.keys.sortedByDescending { it.length }
                    .joinToString("|") { Regex.escape(it) }
                first = Regex("""\b($names)\.?\s+(\d{1,2})(?:st|nd|rd|th)?\b(?:,?\s+(\d{4}))?""")
                after = Regex("""\b(\d{1,2})(?:st|nd|rd|th|\.)?\s+(?:of\s+|de\s+)?($names)\b\.?(?:,?\s+(?:de\s+)?(\d{4}))?""")
            }

            fun dateIn(line: String, near: LocalDate): LocalDate? {
                val text = line.lowercase()
                var month: Int? = null
                var day: Int? = null
                var year: Int? = null
                val firstMatch = first?.find(text)
                if (firstMatch != null) {
                    month = months[firstMatch.groupValues[1]]
                    day = firstMatch.groupValues[2].toIntOrNull()
                    year = firstMatch.groupValues[3].toIntOrNull()
                } else {
                    val afterMatch = after?.find(text) ?: return null
                    month = months[afterMatch.groupValues[2]]
                    day = afterMatch.groupValues[1].toIntOrNull()
                    year = afterMatch.groupValues[3].toIntOrNull()
                }
                val m = month ?: return null
                val d = day ?: return null
                if (d !in 1..31) return null
                val candidates = (year?.let { listOf(it) } ?: listOf(near.year - 1, near.year, near.year + 1))
                    .mapNotNull { y -> runCatching { LocalDate.of(y, m, d) }.getOrNull() }
                return candidates.minByOrNull { kotlin.math.abs(it.toEpochDay() - near.toEpochDay()) }
            }
        }

        // MARK: Rows

        /**
         * The rows of each table with a time column: its title column ("Title", "Event",
         * "Meeting", else the first other), and a place ("Location", "Where") or else its
         * link ("Zoom Link").
         */
        fun tableRows(lines: List<String>): List<Row> {
            val rows = mutableListOf<Row>()
            var i = 0
            while (i < lines.size) {
                val columns = if (lines[i].startsWith("|") && i + 1 < lines.size && isDivider(lines[i + 1])) {
                    columns(cells(lines[i]).map { it.lowercase() })
                } else null
                if (columns == null) {
                    i += 1
                    continue
                }
                i += 2
                while (i < lines.size && lines[i].startsWith("|")) {
                    val raw = rawCells(lines[i])
                    fun cell(n: Int?): String? = n?.let { if (it < raw.size) raw[it] else null }
                    val title = cell(columns.what)?.let { WeekPlan.plain(it) } ?: ""
                    if (!isNone(title)) {
                        var whenText = cell(columns.time)?.let { WeekPlan.plain(it) } ?: ""
                        val finish = cell(columns.end)?.let { WeekPlan.plain(it) }
                        if (finish != null && !isNone(finish)) whenText += " – $finish"
                        val span = clock(whenText)
                        rows += Row(
                            title = title.take(160),
                            start = span?.start,
                            end = span?.end,
                            place = cell(columns.place)?.let { placeText(it) } ?: cell(columns.link)?.let { placeText(it) },
                        )
                    }
                    i += 1
                }
            }
            return rows
        }

        private data class Columns(val time: Int, val end: Int?, val what: Int, val place: Int?, val link: Int?)

        /** A table's columns by their headers; null without one for the time. */
        private fun columns(header: List<String>): Columns? {
            fun find(pattern: String, besides: List<Int?>): Int? =
                header.indices.firstOrNull { it !in besides && Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(header[it]) }
            val time = find("""\b(?:time|when|start|starts|hours?)\b""", emptyList()) ?: return null
            val end = header.indices.firstOrNull { it != time && header[it] in setOf("end", "ends", "end time", "until", "to") }
            val what = find("""\b(?:title|event|meeting|what|subject|name|item|activity|appointment|summary)s?\b""", listOf(time, end))
                ?: header.indices.firstOrNull { it != time && it != end } ?: return null
            val place = find("""\b(?:location|where|place|room|venue|address)\b""", listOf(time, end, what))
            val link = find("""\b(?:zoom|link|meet|call|url|join)\b""", listOf(time, end, what, place))
            return Columns(time, end, what, place, link)
        }

        /**
         * Lines that start with a time or "All day", with or without a list's mark:
         * "- 10:00 AM Bowling", "**9:30–10:00** · Stand-up @ Room 4", "All day: Halloween".
         */
        fun lineRows(lines: List<String>): List<Row> = lines.mapNotNull { line ->
            if (line.startsWith("|") || line.startsWith("#") || line.startsWith(">")) return@mapNotNull null
            var text = WeekPlan.plain(line)
            Regex("""^(?:[-*•–]|\d+[.)])\s+""").find(text)?.let { mark ->
                text = text.substring(mark.range.last + 1)
            }
            var start: Int? = null
            var end: Int? = null
            var rest: String
            val allDay = Regex("""^all[\s-]?day\b""", RegexOption.IGNORE_CASE).find(text)
            if (allDay != null) {
                rest = text.substring(allDay.range.last + 1)
            } else {
                val span = clock(text)
                if (span == null || span.length <= 0) return@mapNotNull null
                start = span.start
                end = span.end
                rest = text.drop(span.length)
            }
            // What's after the time: past a separator, without a "(…)" the time left behind.
            val what = rest.dropWhile { it in " :：—–-·,|)" }.trim()
            if (what.isEmpty() || what.length > 140) return@mapNotNull null
            var title = what
            var place: String? = null
            for (separator in listOf(" @ ", " · ", " 📍 ")) {
                val cut = title.indexOf(separator)
                if (cut >= 0) {
                    place = placeText(title.substring(cut + separator.length))
                    title = title.substring(0, cut)
                    break
                }
            }
            title = title.trim(' ', '.', ';')
            if (title.isEmpty()) null else Row(title = title, start = start, end = end, place = place)
        }

        /**
         * The same event twice (two tables, or a table and a list) once: the same title at
         * the same time, or with one of them untimed; the timed one kept, with what the
         * other adds. All day first, then by time, as found.
         */
        fun dedupe(rows: List<Row>): List<Row> {
            val kept = mutableListOf<Row>()
            for (row in rows) {
                val key = squeezed(row.title)
                val i = kept.indexOfFirst {
                    squeezed(it.title) == key && (it.start == row.start || it.start == null || row.start == null)
                }
                if (i >= 0) {
                    val timedNow = kept[i].start == null && row.start != null
                    var merged = if (timedNow) row else kept[i]
                    val other = if (timedNow) kept[i] else row
                    if (merged.end == null && merged.start == other.start) merged = merged.copy(end = other.end)
                    if (merged.place == null) merged = merged.copy(place = other.place)
                    kept[i] = merged
                } else {
                    kept += row
                }
            }
            return kept.withIndex().sortedWith { a, b ->
                val x = a.value.start
                val y = b.value.start
                when {
                    x == null && y == null -> a.index.compareTo(b.index)
                    x == null -> -1
                    y == null -> 1
                    x != y -> x.compareTo(y)
                    else -> a.index.compareTo(b.index)
                }
            }.map { it.value }
        }

        // MARK: Times

        data class ClockSpan(val start: Int, val end: Int?, val length: Int)

        /**
         * A time or a span at the start of [text], in minutes into the day, and how much
         * of the text it took: "10:00 AM", "10am", "Noon", "10:00 – 11:00", "9:30 AM–12 PM",
         * "11–1 PM", "14:00". A bare hour counts only as a span's start ("9–12"). With no
         * AM or PM, 1:00 to 6:59 are afternoon (a meeting brief's), unless written as
         * 01:00; a start without one takes the end's.
         */
        fun clock(text: String): ClockSpan? {
            val noon = Regex("""^(?:noon|midday)\b""", RegexOption.IGNORE_CASE).find(text)
            if (noon != null) return ClockSpan(12 * 60, null, noon.range.last + 1)
            val pattern = Regex("""^(\d{1,2})(?:[:.](\d{2}))?\s*([AaPp]\.?\s?[Mm]\b\.?)?(?:\s*(?:[–—-]|to|until)\s*(\d{1,2})(?:[:.](\d{2}))?\s*([AaPp]\.?\s?[Mm]\b\.?)?)?""")
            val found = pattern.find(text) ?: return null
            val g = found.groupValues
            val h1 = g[1]
            val m1 = g[2].ifEmpty { null }
            val p1 = g[3].ifEmpty { null }
            val h2 = g[4].ifEmpty { null }
            val m2 = g[5].ifEmpty { null }
            val p2 = g[6].ifEmpty { null }
            // "10:00", "10 AM", a span ("9–12"): a time. A number alone ("3 meetings", "2026"): not.
            if (m1 == null && p1 == null && h2 == null) return null
            fun hour(h: String, m: String?): Pair<Int, Int>? {
                val hh = h.toIntOrNull() ?: return null
                val mm = m?.toIntOrNull() ?: 0
                if (hh > 24 || mm >= 60) return null
                return hh to mm
            }
            fun pm(p: String?): Boolean? = p?.let { it.lowercase().startsWith("p") }
            fun minutes(h: Int, m: Int, afternoon: Boolean?, zero: Boolean): Int {
                if (afternoon != null) return (h % 12 + if (afternoon) 12 else 0) * 60 + m
                if (h in 1..6 && !zero) return (h + 12) * 60 + m
                return h * 60 + m
            }
            val first = hour(h1, m1) ?: return null
            val length = found.range.last + 1
            if (h2 == null) {
                return ClockSpan(minutes(first.first, first.second, pm(p1), h1.startsWith("0")), null, length)
            }
            val second = hour(h2, m2) ?: return ClockSpan(minutes(first.first, first.second, pm(p1), h1.startsWith("0")), null, length)
            val end = minutes(second.first, second.second, pm(p2), h2.startsWith("0"))
            var start = minutes(first.first, first.second, pm(p1) ?: pm(p2), h1.startsWith("0"))
            // "11–1 PM": the start in the morning, not at 11 at night.
            if (p1 == null && start > end && start - 12 * 60 >= 0 && start - 12 * 60 < end) start -= 12 * 60
            return ClockSpan(start, if (end > start) end else null, length)
        }

        // MARK: Pieces

        /** Whether a line is a table's divider: "|---|:---:|". */
        private fun isDivider(line: String): Boolean =
            line.contains("-") && line.all { it in "|-: " }

        /** A table row's cells, as written. */
        private fun rawCells(line: String): List<String> {
            var inner = line
            if (inner.startsWith("|")) inner = inner.drop(1)
            if (inner.endsWith("|")) inner = inner.dropLast(1)
            return inner.split("|").map { it.trim() }
        }

        private fun cells(line: String): List<String> = rawCells(line).map { WeekPlan.plain(it) }

        /** "—", "-", "n/a", "none", "TBD": nothing written there. */
        private fun isNone(text: String): Boolean {
            val key = text.trim(' ', '.', '*', '_').lowercase()
            return key in setOf("", "—", "–", "-", "--", "n/a", "na", "none", "no", "tbd", "tba", "null", "nil", "·")
        }

        /** A place or a link as written in a cell: a Markdown link's address, else its words. */
        private fun placeText(written: String): String? {
            val link = Regex("""\[[^\]]*\]\(([^)\s]+)\)""").find(written)
            if (link != null) return link.groupValues[1]
            val text = WeekPlan.plain(written)
            return if (isNone(text)) null else text.take(200)
        }

        /** A title to compare: its letters and digits, lowercased. */
        fun squeezed(title: String): String =
            title.lowercase().filter { it.isLetterOrDigit() }

        // MARK: The words under the card

        /**
         * A day's brief under its calendar card: without the schedule the card already
         * shows — its tables with a time column, its lines that start with a time or
         * "All day", and the headings over them, or naming the day, or left with nothing
         * under. What else it says (a conflict, what to prepare) stays. For showing only.
         */
        fun withoutSchedule(text: String, nowMillis: Long = System.currentTimeMillis()): String {
            val lines = text.split('\n')
            val trimmed = lines.map { it.trim() }
            val gone = mutableSetOf<Int>()
            var i = 0
            while (i < trimmed.size) {
                if (trimmed[i].startsWith("|") && i + 1 < trimmed.size && isDivider(trimmed[i + 1]) &&
                    columns(cells(trimmed[i]).map { it.lowercase() }) != null
                ) {
                    var end = i + 2
                    while (end < trimmed.size && trimmed[end].startsWith("|")) end += 1
                    for (n in i until end) gone += n
                    i = end
                    continue
                }
                if (lineRows(listOf(trimmed[i])).isNotEmpty()) gone += i
                i += 1
            }
            if (gone.isEmpty()) return text
            fun isHeading(line: String): Boolean =
                line.startsWith("#") || (line.startsWith("**") && line.endsWith("**") && line.length > 4)
            val near = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDate()
            for (h in trimmed.indices.reversed()) {
                if (!isHeading(trimmed[h])) continue
                val level = trimmed[h].takeWhile { it == '#' }.length
                var j = h + 1
                var empty = true
                while (j < trimmed.size) {
                    val line = trimmed[j]
                    if (isHeading(line)) {
                        val deeper = line.startsWith("#") && level > 0 && line.takeWhile { it == '#' }.length > level
                        if (!deeper) break
                    }
                    if (line.isNotEmpty() && j !in gone) {
                        empty = false
                        break
                    }
                    j += 1
                }
                val namesTheDay = dateIn(trimmed[h], near) != null
                val ledIn = trimmed.drop(h + 1).indexOfFirst { it.isNotEmpty() }
                    .let { if (it < 0) false else (h + 1 + it) in gone }
                if (empty || namesTheDay || ledIn) gone += h
            }
            val kept = mutableListOf<String>()
            for ((n, line) in lines.withIndex()) {
                if (n in gone) continue
                val blank = line.trim().isEmpty()
                if (blank && (kept.isEmpty() || kept.last().trim().isEmpty())) continue
                kept += line
            }
            return kept.joinToString("\n").trim()
        }

        // MARK: The model's own words before it

        /**
         * The text to show for a briefing: without the model's narration ahead of the
         * brief itself, when a rule comes within its first few short paragraphs and a
         * heading follows. Any other text as it is. For showing only.
         */
        fun withoutNarration(text: String): String = withoutAnnouncement(beforeRule(text))

        /**
         * A short first paragraph that ends by announcing the report, when more follows:
         * the model's working words. "Here's what changed:" leading into a list stays.
         */
        fun withoutAnnouncement(text: String): String {
            val trimmed = text.trim()
            val gap = Regex("""\n[ \t]*\n""").find(trimmed) ?: return text
            val first = trimmed.substring(0, gap.range.first).trim()
            val rest = trimmed.substring(gap.range.last + 1).trim()
            if (rest.isEmpty() || first.length > 300 || first.contains("\n")) return text
            val lastSentenceStart = Regex("""[.:!?]\s+""").findAll(first).lastOrNull()?.range?.last?.plus(1) ?: 0
            val tail = first.substring(lastSentenceStart)
            return if (ANNOUNCEMENT.containsMatchIn(tail)) rest else text
        }

        private val ANNOUNCEMENT = Regex(
            """^(?:(?:now|ok(?:ay)?|alright|good|great|perfect|right)[,.!]?\s+)?(?:let me|let['’]s|let us|i['’]ll|i will|i['’]m going to|time to)\s+(?:now\s+)?(?:report|summari[sz]e|compose|write|draft|put|share|give|send|present|lay|deliver|prepare)\b(?:(?:\W+\w+){0,5}?\W+(?:findings|results|report|summary|update|notification|brief|briefing|answer|status|everything)\b|\W*$)""" +
                """|^(?:here['’]s|here is|below is)\s+(?:the|your|today['’]s|tonight['’]s|this (?:morning|evening|week)['’]s)\s+(?:\w+\s+){0,2}?(?:wrap-?up|brief|briefing|summary|report|notification|digest|rundown)\W*$""",
            RegexOption.IGNORE_CASE,
        )

        private fun beforeRule(text: String): String {
            val lines = text.split('\n')
            var paragraphs = 0
            var characters = 0
            var inParagraph = false
            for ((i, raw) in lines.withIndex()) {
                val line = raw.trim()
                if (line.isEmpty()) {
                    inParagraph = false
                    continue
                }
                if (Regex("""([-*_])(?:\s*\1){2,}""").matches(line)) {
                    if (paragraphs == 0) return text
                    val rest = lines.drop(i + 1).dropWhile { it.trim().isEmpty() }
                    val next = rest.firstOrNull()?.trim() ?: return text
                    if (!(next.startsWith("#") || (next.startsWith("**") && next.endsWith("**") && next.length > 4))) return text
                    return rest.joinToString("\n").trim()
                }
                if (line.startsWith("#") || line.startsWith("|") || line.startsWith("```")) return text
                if (!inParagraph) {
                    paragraphs += 1
                    inParagraph = true
                }
                characters += line.length
                if (paragraphs > 3 || characters > 600) return text
            }
            return text
        }
    }
}

/**
 * **A Week Ahead briefing read as a calendar** (`WeekPlan` in the reference). The job
 * asks for a first line on the week, then each day as "## Friday, Oct 30" with
 * "- 11:30 AM Planning session" lines under it and "> " notes, then "Get ready: " lines.
 * Read leniently, since a model writes it: a day may be a bold "**Friday, Oct 30** —
 * Heavy day." line instead, any list mark will do, and a time is only one written as
 * one. Null when it isn't a week of days, so the briefing shows as text.
 */
data class WeekPlan(
    val intro: String,
    val days: List<Day>,
    /** After the days: what to get ready for. */
    val after: List<String>,
) {
    data class Item(val time: String?, val what: String)

    data class Day(
        /** As written: "Friday, Oct 30". */
        val title: String,
        /** "FRI", in the phone's language when the model wrote in it. */
        val weekday: String,
        /** "30", or null when the day has no date. */
        val number: String?,
        val items: List<Item> = emptyList(),
        val notes: List<String> = emptyList(),
    ) {
        val id: String get() = title
    }

    val count: Int get() = days.sumOf { it.items.size }

    companion object {
        fun parse(text: String, locale: Locale = Locale.getDefault()): WeekPlan? {
            val intro = mutableListOf<String>()
            val days = mutableListOf<Day>()
            val after = mutableListOf<String>()
            // Days are rebuilt as items arrive (the model's lines come one by one).
            val items = mutableListOf<MutableList<Item>>()
            val notes = mutableListOf<MutableList<String>>()
            fun appendDay(day: Day) {
                days.add(day)
                items.add(mutableListOf())
                notes.add(day.notes.toMutableList())
            }
            for (raw in text.split('\n')) {
                val line = raw.trim()
                if (line.isEmpty() || line.trim('-', '—', '_', '*', '=', ' ').isEmpty()) continue
                val found = dayIn(line, locale)
                if (found != null) {
                    appendDay(found.first)
                    if (found.second != null) notes[notes.size - 1].add(found.second!!)
                    continue
                }
                val ready = Regex("""^\**(?i:get ready|due)\**\s*[:：]\**\s*(.+)$""").find(line)
                if (ready != null) {
                    after += plain(ready.groupValues[1])
                    continue
                }
                if (days.isEmpty()) {
                    intro += plain(line)
                    continue
                }
                val mark = Regex("""^(?:[-*•–]|\d+\.)\s+(.+)$""").find(line)
                when {
                    mark != null -> items[items.size - 1].add(item(plain(mark.groupValues[1])))
                    line.startsWith(">") -> notes[notes.size - 1].add(plain(line.dropWhile { it == '>' || it == ' ' }))
                    after.isEmpty() -> notes[notes.size - 1].add(plain(line))
                    else -> after += plain(line)
                }
            }
            if (days.size < 2) return null
            val built = days.mapIndexed { i, day -> day.copy(items = items[i].toList(), notes = notes[i].toList()) }
            return WeekPlan(intro.joinToString(" "), built, after)
        }

        /** A day's heading: "## Friday, Oct 30", "**Friday, Oct 30** — Heavy day.", "Fri 30:". */
        private fun dayIn(line: String, locale: Locale): Pair<Day, String?>? {
            var head = line.dropWhile { it == '#' || it == ' ' }
            val hashed = head.length < line.length
            var rest: String? = null
            if (head.startsWith("**")) {
                val close = head.drop(2).indexOf("**")
                if (close < 0) return null
                rest = head.substring(2 + close + 2)
                head = head.substring(2, 2 + close)
            } else if (!hashed) {
                return null
            }
            val title = plain(head).trim(' ', ':', '：', '—', '–', '-')
            val weekday = weekdayStarting(title, locale) ?: return null
            val number = Regex("""\b(\d{1,2})\b""").find(title)?.groupValues?.get(1)
            val note = rest?.let { plain(it).trim(' ', ':', '：', '—', '–', '-') }
            return Day(title = title, weekday = weekday, number = number) to note?.takeIf { it.isNotEmpty() }
        }

        /** The short weekday a heading starts with, in the phone's language or English. */
        private fun weekdayStarting(title: String, locale: Locale): String? {
            val lowered = title.lowercase()
            for (language in listOf(locale, Locale.ENGLISH)) {
                val symbols = DateFormatSymbols(language)
                val full = symbols.weekdays // 1 = Sunday
                val short = symbols.shortWeekdays
                for (i in 1..7) {
                    val name = full[i].lowercase(language)
                    val brief = short[i].lowercase(language).trimEnd('.')
                    if (lowered.startsWith(name) || (brief.isNotEmpty() && lowered.startsWith(brief))) {
                        return short[i].trimEnd('.').uppercase(language)
                    }
                }
            }
            return null
        }

        /** "11:30 AM Planning session" → 11:30 AM, Planning session; "9–12 Morning blocks" too. */
        private fun item(text: String): Item {
            val timed = Regex("""^((?:\d{1,2}:\d{2}(?:\s?[AaPp]\.?[Mm]\.?)?|\d{1,2}\s?[AaPp]\.?[Mm]\.?|[Nn]oon|\d{1,2}(?=\s?[–-]\s?\d))(?:\s?[–-]\s?\d{1,2}(?::\d{2})?(?:\s?[AaPp]\.?[Mm]\.?)?)?)[\s:—–·,-]+(.+)$""")
            val found = timed.find(text) ?: return Item(null, text)
            return Item(found.groupValues[1], found.groupValues[2])
        }

        /** Markdown's marks off: bold, italics, code, links' brackets. */
        fun plain(text: String): String {
            var out = text.replace("**", "").replace("__", "").replace("`", "")
            out = out.replace(Regex("""\[([^\]]+)\]\([^)]*\)"""), "$1")
            return out.trim()
        }
    }
}

/** Markdown reduced to plain text for slots that can't render it (`PlainText.display`). */
object BriefingPlainText {
    private val rules: List<Pair<Regex, String>> = listOf(
        Regex("""```[\s\S]*?```""") to "[code]",
        Regex("""\$\$[\s\S]*?\$\$""") to "[formula]",
        Regex("""!\[[^\]]*\]\([^)]*\)""") to "",
        Regex("""`([^`]*)`""") to "$1",
        Regex("""\*\*([^*]+)\*\*""") to "$1",
        Regex("""\*([^*]+)\*""") to "$1",
        Regex("""~~([^~]+)~~""") to "$1",
        Regex("""(?m)^#{1,6}\s*""") to "",
        Regex("""(?m)^\s*[-*+]\s+""") to "• ",
        Regex("""\[([^\]]+)\]\([^)]*\)""") to "$1",
        Regex("""(?m)^\|.*\|$""") to "",
        Regex("""\n{3,}""") to "\n\n",
    )

    fun display(text: String): String {
        var out = text
        for ((regex, template) in rules) out = regex.replace(out, template)
        return out.trim()
    }
}

// MARK: - A briefing's readings (cached per briefing, as the reference reads them once)

private class BriefingReading(
    val text: String,
    val shown: String,
    val plain: String,
    val day: DayBrief?,
    val weatherLine: String?,
)

private val briefingReadings = ConcurrentHashMap<String, BriefingReading>()

private fun AgentBriefing.reading(): BriefingReading {
    briefingReadings[id]?.takeIf { it.text == text }?.let { return it }
    val (shown, weather) = withoutWeatherLine(DayBrief.withoutNarration(text))
    val reading = BriefingReading(
        text = text,
        shown = shown,
        plain = BriefingPlainText.display(shown),
        day = if (readsAsDay) DayBrief.read(title, shown, at) else null,
        weatherLine = weather,
    )
    briefingReadings[id] = reading
    return reading
}

/** Its words to show: without the model's narration ahead of the brief itself. */
val AgentBriefing.shownText: String get() = reading().shown

/** The same as plain words, as a deck card and a row show them. */
val AgentBriefing.plainText: String get() = reading().plain

/** One day's calendar, when it reads as one. */
val AgentBriefing.dayBrief: DayBrief? get() = reading().day

/** The week ahead as a calendar, when it reads as one (title "Week ahead" only). */
val AgentBriefing.week: WeekPlan?
    get() {
        if (title != AgentBriefing.WeekAheadTitle) return null
        return WeekPlan.parse(text)
    }

/**
 * Where its forecast is for: the place the run named (the note's `e`, or a `WEATHER:`
 * line the plugin left in), for a briefing that didn't fail and isn't a heads-up. The
 * forecast itself is looked up on the phone by the sheet, through the same
 * `CardLookup` the chat's weather cards use (Open-Meteo, as the reference's).
 */
val AgentBriefing.forecastPlace: String?
    get() {
        if (failed || isHeadsUp) return null
        val named = weather ?: reading().weatherLine
        // The reference stands the phone's own place in for a weather-named job that
        // named none; this app keeps no stand-in place, so only a named one counts.
        return named?.takeIf { it.isNotEmpty() }
    }

/** A job's name about the weather ("Weather before your day", "Morning forecast"). */
fun AgentBriefing.Companion.namesWeather(title: String): Boolean {
    val words = title.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }.toSet()
    return "weather" in words || "forecast" in words
}

/**
 * A first line `WEATHER: Orlando, FL` out of the words, and its place: as the plugin
 * asks a run to write it, bold or not, in capitals ("Weather: sunny" is a line of the
 * brief). The plugin takes it out itself; one that reaches the phone is taken out here.
 */
fun withoutWeatherLine(text: String): Pair<String, String?> {
    val trimmed = text.dropWhile { it.isWhitespace() }
    val line = trimmed.takeWhile { it != '\n' }
    val match = Regex("""\s*[*_]*\s*WEATHER\s*:\s*[*_]*\s*(.+?)\s*[*_]*\s*""").matchEntire(line)
        ?: return text to null
    val place = match.groupValues[1].trim('*', '_', ' ', '.')
    val rest = trimmed.drop(line.length).trim()
    return rest to place.takeIf { it.isNotEmpty() && it.length <= 120 }
}

/**
 * A briefing with a look of its own isn't read as a day: a heads-up (its event's card),
 * the Week Ahead, the wrap-up, Morning Ideas; nor one that failed.
 */
private val AgentBriefing.readsAsDay: Boolean
    get() = !failed && !isHeadsUp &&
        title != AgentBriefing.WeekAheadTitle && title != AgentBriefing.EveningWrapUpTitle &&
        !title.contains("morning ideas", ignoreCase = true)
