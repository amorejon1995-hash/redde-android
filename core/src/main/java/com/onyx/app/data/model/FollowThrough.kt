package com.onyx.app.data.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * **Follow-through** (plugin 1.39, `followthrough.py` and `arrivals.py`): what the
 * person's mail says will happen is kept on their Hermes and checked when it should
 * have — promises they wrote, questions waiting on an answer, replies they owe,
 * deliveries, return windows and trials; bills, expiries, trips and meetings (1.40);
 * and what they mean to watch, when it can be. Only what didn't happen comes back,
 * as an idea card (the deck of [AgentIdea] is its surface). The engine is the
 * plugin's; the phone reads the state, flips the switches and drops items, all
 * through the plugin's commands: `follow list`, `follow set <name> on|off`,
 * `follow drop <id>`.
 */
data class FollowThrough(
    val mail: Boolean = true,
    val orders: Boolean = true,
    val trips: Boolean = true,
    val arrivals: Boolean = true,
    val habits: Boolean = true,
    val outings: Boolean = true,
    val appointments: Boolean = true,
    val security: Boolean = true,
    /** The profile whose settings hold Paperless's address and key; null when none has. */
    val paperless: String? = null,
    val items: List<Item> = emptyList(),
    /** The profile whose settings hold Jellyfin's address and key; null when none has. */
    val jellyfin: String? = null,
    val jellyfinFound: Boolean = false,
) {
    /** One thing being followed: its kind says how its words are made (below). */
    data class Item(
        val id: String,
        val kind: String,
        val name: String? = null,
        val subject: String? = null,
        val said: String? = null,
        val shop: String? = null,
        val what: String? = null,
        /** A day, "yyyy-MM-dd" on the wire, kept as the date it names. */
        val day: LocalDate? = null,
        val price: String? = null,
        /** When it is due, epoch milliseconds (the wire's are seconds). */
        val due: Long? = null,
        val amount: String? = null,
        val thing: String? = null,
        val place: String? = null,
        val flight: String? = null,
        val back: LocalDate? = null,
        val meetingTitle: String? = null,
        val start: Long? = null,
        /** A follow-up's draft waiting ("mailbox" or "redde"). */
        val draft: String? = null,
        val count: Int? = null,
        /** A bill's banking day to pay by, when its own day banks are shut. */
        val payBy: LocalDate? = null,
        /** A bill paid automatically: no reminder, and not due on Today. */
        val autopay: Boolean? = null,
    ) {
        /** The first word of a name, as the reference shortens it. */
        private val first: String get() = name?.split(" ")?.firstOrNull() ?: (name ?: "")

        /** Its heading, kind by kind — the reference's own formulas. */
        fun title(): String = when (kind) {
            "promise" -> "Send $first what you promised"
            "waiting" -> "Waiting on $first"
            "owed" -> "Reply to $first"
            "delivery" -> what ?: "An order"
            "return" -> "Return ${what ?: ""}"
            "trial" -> "${shop ?: ""} renews"
            "bill" -> "${shop ?: ""} bill"
            "expiry" -> what ?: thing ?: ""
            "trip" -> place?.let { "Trip to $it" } ?: "A trip"
            "meeting", "planned" -> meetingTitle ?: ""
            "security" -> "Was this you?"
            "bounce" -> "Bounced: $first"
            "followup" -> "$first is following up"
            else -> subject ?: ""
        }

        /** Its line under the heading, kind by kind — the reference's own formulas. */
        fun detail(zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.US): String {
            val date = day?.format(DAY_FORMAT.withLocale(locale)).orEmpty()
            return when (kind) {
                "promise" -> said ?: subject ?: ""
                "waiting", "owed" -> subject ?: ""
                "delivery" -> "From ${shop ?: ""}, due $date"
                "return" -> "${shop ?: ""}, by $date"
                "trial" -> date + (price?.let { " · $it" } ?: "")
                "bill" -> {
                    val owed = amount?.let { "$it · " } ?: ""
                    if (payBy != null) {
                        owed + "pay by ${payBy.format(DAY_FORMAT.withLocale(locale))}"
                    } else {
                        owed + "due $date"
                    }
                }
                "expiry" -> "Expires $date"
                "trip" -> {
                    val home = back?.let { " – " + it.format(DAY_FORMAT.withLocale(locale)) } ?: ""
                    listOfNotNull(flight, date + home).joinToString(" · ")
                }
                "planned" -> {
                    val at = due?.let { moment(it, zone, locale) } ?: date
                    what?.let { "For $it · $at" } ?: at
                }
                "meeting" -> start?.let { moment(it, zone, locale) } ?: date
                "security" -> shop ?: ""
                "bounce" -> subject ?: ""
                "followup" -> listOfNotNull(
                    subject,
                    if (draft != null) "Draft waiting" else null,
                ).joinToString(" · ")
                else -> ""
            }
        }

        private fun moment(millis: Long, zone: ZoneId, locale: Locale): String =
            Instant.ofEpochMilli(millis).atZone(zone).format(MOMENT_FORMAT.withLocale(locale))

        companion object {
            /** "Fri, Dec 12" — the day in a word, as the house writes it. */
            val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d")
            val MOMENT_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a")
        }
    }

    /** One switch of the eight, by its wire name. */
    fun switch(name: String): Boolean = when (name) {
        "mail" -> mail
        "orders" -> orders
        "trips" -> trips
        "arrivals" -> arrivals
        "habits" -> habits
        "outings" -> outings
        "appointments" -> appointments
        "security" -> security
        else -> true
    }

    fun withSwitch(name: String, on: Boolean): FollowThrough = when (name) {
        "mail" -> copy(mail = on)
        "orders" -> copy(orders = on)
        "trips" -> copy(trips = on)
        "arrivals" -> copy(arrivals = on)
        "habits" -> copy(habits = on)
        "outings" -> copy(outings = on)
        "appointments" -> copy(appointments = on)
        "security" -> copy(security = on)
        else -> this
    }

    companion object {
        /** The eight switches' wire names, in the page's order. */
        val SWITCHES = listOf("mail", "security", "orders", "trips", "habits", "outings", "appointments", "arrivals")

        const val LIST_LINE = "follow list"

        fun setLine(name: String, on: Boolean): String = "follow set $name ${if (on) "on" else "off"}"

        fun dropLine(id: String): String = "follow drop $id"

        /**
         * The plugin's answer to `follow list` (and to a set or a drop, which it
         * answers with the state again): `redde-push follow ` and the JSON.
         * Null when the line isn't one — an older plugin, or none.
         */
        fun parse(reply: String): FollowThrough? {
            val prefix = "redde-push follow "
            val rest = reply.trim()
            if (!rest.startsWith(prefix)) return null
            val root = runCatching {
                Json.parseToJsonElement(rest.substring(prefix.length)).jsonObject
            }.getOrNull() ?: return null
            val switches = (root["switches"] as? JsonObject) ?: JsonObject(emptyMap())
            fun on(name: String): Boolean =
                (switches[name]?.jsonPrimitive?.booleanOrNull) ?: true
            val paperlessFound = (root["paperless"] as? JsonObject)
            val jellyfinFound = (root["jellyfin"] as? JsonObject)
            val items = (root["items"] as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { element ->
                    val row = element as? JsonObject ?: return@mapNotNull null
                    itemFrom(row)
                } ?: emptyList()
            return FollowThrough(
                mail = on("mail"),
                orders = on("orders"),
                trips = on("trips"),
                arrivals = on("arrivals"),
                habits = on("habits"),
                outings = on("outings"),
                appointments = on("appointments"),
                security = on("security"),
                paperless = if (paperlessFound?.get("found")?.jsonPrimitive?.booleanOrNull == true) {
                    paperlessFound["profile"]?.jsonPrimitive?.contentOrNull
                } else {
                    null
                },
                items = items,
                jellyfin = jellyfinFound?.get("profile")?.jsonPrimitive?.contentOrNull,
                jellyfinFound = jellyfinFound?.get("found")?.jsonPrimitive?.booleanOrNull ?: false,
            )
        }

        private fun itemFrom(row: JsonObject): Item? {
            val id = row.str("id") ?: return null
            val kind = row.str("kind") ?: return null
            return Item(
                id = id,
                kind = kind,
                name = row.str("name"),
                subject = row.str("subject"),
                said = row.str("said"),
                shop = row.str("shop"),
                what = row.str("what"),
                day = row.str("day")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                price = row.str("price"),
                due = row.num("due")?.let { (it * 1000).toLong() },
                amount = row.str("amount"),
                thing = row.str("thing"),
                place = row.str("place"),
                flight = row.str("flight"),
                back = row.str("back")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                meetingTitle = row.str("title"),
                start = row.num("start")?.let { (it * 1000).toLong() },
                draft = row.str("draft"),
                count = row.num("count")?.toInt(),
                payBy = row.str("pay_by")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                autopay = row["autopay"]?.jsonPrimitive?.booleanOrNull,
            )
        }

        private fun JsonObject.str(key: String): String? =
            (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

        private fun JsonObject.num(key: String): Double? =
            (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.doubleOrNull
    }
}
