package com.onyx.app.data.model

import com.onyx.app.data.net.asArray
import com.onyx.app.data.net.asBool
import com.onyx.app.data.net.asObject
import com.onyx.app.data.net.asString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale

/**
 * One of the person's lists on their Hermes, as the `redde-push` plugin keeps it
 * (`lists list` / `lists do`).
 *
 * Port of the reference's `TodayList` (`Shared/TodayList.swift`) and of the reading and
 * writing in `Echo/Services/TodayLists.swift`: the same wire shape, the same plan words,
 * the same grouping by when — so a list reads the same on both apps.
 */
data class TodayList(
    val id: String,
    val title: String,
    val kind: Kind? = null,
    /** Its emoji: a single one, as the plugin validates it. */
    val emoji: String? = null,
    val hue: Hue? = null,
    val items: List<Item> = emptyList(),
) {
    enum class Kind(val wire: String, val label: String) {
        WATCH("watch", "Films & Shows"),
        TODO("todo", "To-Do"),
        SHOPPING("shopping", "Shopping"),
        READING("reading", "Reading"),
        PACKING("packing", "Packing"),
        GIFTS("gifts", "Gifts"),
        OTHER("other", "Other"),
        ;

        companion object {
            fun fromWire(raw: String?): Kind? = entries.firstOrNull { it.wire == raw }
        }
    }

    enum class Hue(val wire: String, val label: String) {
        RED("red", "Red"), ORANGE("orange", "Orange"), YELLOW("yellow", "Yellow"),
        GREEN("green", "Green"), MINT("mint", "Mint"), TEAL("teal", "Teal"),
        BLUE("blue", "Blue"), INDIGO("indigo", "Indigo"), PURPLE("purple", "Purple"),
        PINK("pink", "Pink"), BROWN("brown", "Brown"), GRAY("gray", "Gray"),
        ;

        companion object {
            fun fromWire(raw: String?): Hue? = entries.firstOrNull { it.wire == raw }
        }
    }

    data class Item(
        val id: String,
        val text: String,
        val done: Boolean = false,
        /** A watch list's poster, where the plugin found one. */
        val poster: String? = null,
        val year: Int? = null,
        /** The day and time it is planned for, epoch milliseconds. */
        val whenMillis: Long? = null,
        /** Who it is with, where it says. */
        val company: String? = null,
        /** What the agent offered to do towards it, where it offered. */
        val help: String? = null,
        /** What a film or series is about, where the plugin found it. */
        val plot: String? = null,
        /** Its own page out on the web (a film's TMDb page), where the plugin found it. */
        val page: String? = null,
    ) {
        /** A film's name without its year: "Home Alone (1990)" reads as "Home Alone". */
        val name: String
            get() {
                if (year == null) return text
                var trimmed = text.trim()
                for (suffix in listOf("($year)", "· $year", "- $year", " $year")) {
                    if (trimmed.endsWith(suffix)) {
                        trimmed = trimmed.dropLast(suffix.length).trim()
                        break
                    }
                }
                return trimmed.ifEmpty { text }
            }

        /** "Thu, Nov 26, 7:30 PM", and who it is with after it. */
        val plan: String?
            get() {
                val at = whenMillis ?: return null
                val words = PLAN_FORMAT.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))
                val with = company?.takeIf { it.isNotEmpty() }
                return if (with != null) "$words · with $with" else words
            }

        /** "7:30 PM · with Robin", the day itself carried by its group or badge. */
        val timeAndCompany: String?
            get() {
                val at = whenMillis ?: return null
                val words = TIME_FORMAT.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))
                val with = company?.takeIf { it.isNotEmpty() }
                return if (with != null) "$words · with $with" else words
            }
    }

    val open: List<Item>
        get() = if (kind == Kind.WATCH) {
            // What is planned comes first, soonest first; the rest keep their order.
            val planned = items.filter { !it.done && it.whenMillis != null }.sortedBy { it.whenMillis }
            val rest = items.filter { !it.done && it.whenMillis == null }
            planned + rest
        } else {
            items.filter { !it.done }
        }

    val finished: List<Item> get() = items.filter { it.done }

    /** A to-do list is the kind whose items take a day: it groups by when and takes the layouts. */
    val groupsByWhen: Boolean get() = kind == null || kind == Kind.TODO || kind == Kind.OTHER

    /** Its planned day and time in the plugin's own format ("2026-11-26T19:30-05:00"). */
    companion object {
        private val PLAN_FORMAT = DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a", Locale.ENGLISH)
        private val TIME_FORMAT = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
        private val DAY_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd")

        fun planText(millis: Long): String {
            val zoned = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
            val offset = DateTimeFormatter.ofPattern("XXX").format(zoned)
            return DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm").format(zoned) + offset
        }

        fun planDay(millis: Long): String =
            DAY_FORMAT.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

        /** What the plugin can plan: from today to sixty days out. */
        fun planRange(nowMillis: Long): LongRange {
            val zone = ZoneId.systemDefault()
            val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
            val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = today.plusDays(60).atTime(23, 59, 59).atZone(zone).toInstant().toEpochMilli()
            return start..end
        }

        /** A new item's suggested day: its own, or tomorrow at seven in the evening. */
        fun suggestedDate(item: Item, nowMillis: Long): Long {
            item.whenMillis?.let { return it }
            val zone = ZoneId.systemDefault()
            val tomorrow = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate().plusDays(1)
            return tomorrow.atTime(19, 0).atZone(zone).toInstant().toEpochMilli()
        }
    }
}

/** When a to-do falls, for the grouping (`TodayList.When` on the reference). */
enum class ListWhen(val label: String) {
    OVERDUE("Overdue"), TODAY("Today"), THIS_WEEK("This week"), LATER("Later"), ANYTIME("Anytime"),
}

data class ListWhenGroup(val bucket: ListWhen, val items: List<TodayList.Item>)

/** The open to-dos in the order the layouts walk them: by when, then by day within it. */
fun TodayList.openByWhen(nowMillis: Long): List<ListWhenGroup> {
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val weekEnd = today.plusDays(6)
    val buckets = mutableMapOf<ListWhen, MutableList<TodayList.Item>>()
    for (item in open) {
        val at = item.whenMillis
        val bucket = when {
            at == null -> ListWhen.ANYTIME
            else -> {
                val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
                when {
                    day.isBefore(today) -> ListWhen.OVERDUE
                    day.isEqual(today) -> ListWhen.TODAY
                    !day.isAfter(weekEnd) -> ListWhen.THIS_WEEK
                    else -> ListWhen.LATER
                }
            }
        }
        buckets.getOrPut(bucket) { mutableListOf() } += item
    }
    return ListWhen.entries.mapNotNull { whenGroup ->
        val items = buckets[whenGroup] ?: return@mapNotNull null
        val sorted = if (whenGroup == ListWhen.ANYTIME) items else items.sortedBy { it.whenMillis }
        ListWhenGroup(whenGroup, sorted)
    }
}

/** What a `lists list` / `lists do` answer carried. */
data class ParsedLists(
    val lists: List<TodayList>,
    /** The plugin serves help lines (1.46 or later). */
    val canHelp: Boolean,
)

/** Reading and writing the lists channel, the reference's way. */
object TodayListsParse {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** The lists in a plugin answer, or null where the answer is not one (an older plugin's prose). */
    fun parse(output: String): ParsedLists? {
        var text = output.trim()
        if (text.startsWith("redde-push lists ")) text = text.removePrefix("redde-push lists ").trim()
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull().asObject() ?: return null
        val rows = root["lists"].asArray() ?: return null
        val lists = rows.mapNotNull { row -> list(row.asObject() ?: return@mapNotNull null) }
        val can = root["can"].asArray().orEmpty().mapNotNull { it.asString() }
        return ParsedLists(lists, canHelp = "help" in can)
    }

    /** The `said` of a `lists do` answer: what the write did, or the reason it did not. */
    fun saidError(output: String): String? {
        var text = output.trim()
        if (text.startsWith("redde-push lists ")) text = text.removePrefix("redde-push lists ").trim()
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull().asObject() ?: return null
        val said = root["said"].asObject() ?: return null
        return said["error"].asString()?.takeIf { it.isNotEmpty() }
    }

    private fun list(obj: JsonObject): TodayList? {
        val id = obj["id"].asString()?.takeIf { it.isNotEmpty() } ?: return null
        val items = obj["items"].asArray().orEmpty().mapNotNull { element ->
            val item = element.asObject() ?: return@mapNotNull null
            val itemId = item["id"].asString()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val text = item["text"].asString()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            TodayList.Item(
                id = itemId,
                text = text,
                done = item["done"].asBool() == true,
                poster = item["poster"].asString()?.takeIf { it.startsWith("http") },
                year = (item["year"] as? JsonPrimitive)?.content?.toIntOrNull(),
                whenMillis = item["when"].asString()?.let { GoalDates.parseString(it) },
                company = item["with"].asString()?.takeIf { it.isNotEmpty() },
                help = item["help"].asString()?.takeIf { it.isNotEmpty() },
                plot = item["plot"].asString()?.takeIf { it.isNotEmpty() },
                page = item["page"].asString()?.takeIf { it.startsWith("https") },
            )
        }
        return TodayList(
            id = id,
            title = obj["title"].asString()?.takeIf { it.isNotEmpty() } ?: "List",
            kind = TodayList.Kind.fromWire(obj["kind"].asString()),
            emoji = obj["emoji"].asString()?.takeIf { it.isNotEmpty() },
            hue = TodayList.Hue.fromWire(obj["color"].asString()),
            items = items,
        )
    }

    /** A `lists do` argument: the JSON in base64url, as the plugin takes it. */
    fun encode(args: JsonObject): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(args.toString().toByteArray(Charsets.UTF_8))
}

/** A film's pages out on the web, from its long press (`FilmLookUp` on the reference). */
object FilmLookUp {
    data class Site(val title: String, val url: String)

    fun sites(item: TodayList.Item, language: String = "en"): List<Site> {
        val named = listOfNotNull(item.name, item.year?.toString()).joinToString(" ")
        val tmdb = item.page?.takeIf { isTmdbPage(it) }
            ?: "https://www.themoviedb.org/search?query=${urlEncode(named)}"
        val site = language.takeIf { it.isNotEmpty() && it.all { c -> c.isLetter() } } ?: "en"
        return listOf(
            Site("TMDb", tmdb),
            Site("Wikipedia", "https://$site.wikipedia.org/w/index.php?search=${urlEncode(named)}"),
            Site("Where can I watch it?", "https://tv.apple.com/search?term=${urlEncode(item.name)}"),
        )
    }

    private fun urlEncode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /**
     * TMDb's own page, checked by **host** — never by a name appearing in the address
     * (Redde 1.3.113, audit): `themoviedb.org.evil.example` and `evil.example/themoviedb.org`
     * both *contain* the name and neither is TMDb. The host must be `themoviedb.org` itself
     * or one of its subdomains (`www.themoviedb.org` is the canonical one). Anything else
     * falls back to a TMDb search for the film, which is always TMDb.
     */
    fun isTmdbPage(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host }.getOrNull()
            ?.lowercase()?.trimEnd('.') ?: return false
        return host == "themoviedb.org" || host.endsWith(".themoviedb.org")
    }
}
