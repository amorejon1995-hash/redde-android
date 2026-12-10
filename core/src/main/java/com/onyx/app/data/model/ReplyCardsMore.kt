package com.onyx.app.data.model

import com.onyx.app.localization.OnyxLanguage
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * La seconde moitié du miroir de `ReplyCards` : les cartes du 2026-10-30/31 (agenda, achats,
 * maison, rappels, comparaisons, scores, recettes, colis, vols, spectacles, conversions, cours,
 * boîte de réception, et les cartes à réponse), leurs lectures tolérantes et les petits calculs
 * qu'elles partagent (`ReplyCards.swift` fin, `ReplyCardsMore.swift`).
 *
 * Les lectures vivent ici en fonctions du paquet, appelées par le dispatch de
 * [ReplyCards.card] ; les aides de lecture (`text`, `number`, `bool`) restent celles de
 * [ReplyCards], pour qu'une carte se lise partout de la même indulgence.
 */

// MARK: - Bornes et nombres sûrs

internal const val MAX_EVENTS = 50
internal const val MAX_PRODUCTS = 6
internal const val MAX_FIELDS = 8
internal const val MAX_OPTIONS = 8
internal const val MAX_ITEMS = 100
internal const val MAX_DEVICES = 12
internal const val MAX_COMPARED = 4
internal const val MAX_CRITERIA = 12
internal const val MAX_GAMES = 6
internal const val MAX_INGREDIENTS = 40
internal const val MAX_STEPS = 30
internal const val MAX_SCANS = 6
internal const val MAX_LEGS = 6
internal const val MAX_TITLES = 6
internal const val MAX_QUOTES = 4
internal const val MAX_POINTS = 120

/** La plus longue durée qu'une carte lit (un minuteur, un temps de recette) : dix ans. */
internal const val LONGEST_SPAN = 10.0 * 366 * 86_400

/** Une durée en secondes qu'une carte peut utiliser : positive, finie, pas plus longue que [LONGEST_SPAN]. */
internal fun spanOf(seconds: Double): Double? =
    if (seconds > 0 && seconds <= LONGEST_SPAN) seconds else null

/** L'entier le plus proche ; null quand ce n'est pas fini ou que ça dépasse ce qu'un Int tient. */
internal fun nearestInt(value: Double): Int? {
    if (!value.isFinite()) return null
    val whole = Math.round(value)
    return if (whole > -9.2e18 && whole < 9.2e18) whole.toInt() else null
}

/** L'entier le plus proche, tenu dans `range` ; null quand ce n'est pas fini. */
internal fun nearestIntIn(value: Double, range: IntRange): Int? {
    if (!value.isFinite()) return null
    return Math.round(value).coerceIn(range.first.toLong(), range.last.toLong()).toInt()
}

/** Les chiffres d'un nombre entier, sans exposant (« 100000000000000000000 » pour 1e20). */
internal fun wholeFigures(value: Double): String =
    nearestInt(value)?.toString() ?: String.format(Locale.US, "%.0f", value)

/** Un nombre JSON, ou null : les aides de [ReplyCards] lisent déjà texte et nombre. */
private fun JsonElement?.asObject(): JsonObject? = this as? JsonObject
private fun JsonElement?.asArray(): JsonArray? = this as? JsonArray
private fun JsonElement?.asString(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private fun text(value: JsonElement?): String? = ReplyCards.text(value)
private fun number(value: JsonElement?): Double? = ReplyCards.number(value)
private fun bool(value: JsonElement?): Boolean? = ReplyCards.bool(value)

// MARK: - Les dates telles que les agents les écrivent (`Agenda.when`)

internal data class AgendaWhen(val date: Long, val day: String, val allDay: Boolean)

private val DAY_HEAD = Regex("""\d{4}-\d{2}-\d{2}""")
private val OFFSET_TAIL = Regex("""(Z|[+-]\d{2}:?\d{2})$""")

/**
 * Un début ou une fin comme un agent l'écrit : « 2026-10-30T09:30:00-04:00 » (ou avec Z, ou des
 * fractions de seconde), « 2026-10-30T09:30 » ou « 2026-10-30 09:30 » (l'heure de ce téléphone),
 * ou « 2026-10-30 », toute la journée. Le jour est celui du téléphone, pour une heure donnée
 * dans un autre fuseau.
 */
internal fun agendaWhen(written: String, zone: ZoneId = ZoneId.systemDefault()): AgendaWhen? {
    val text = written.trim()
    if (text.length < 10 || !DAY_HEAD.matches(text.substring(0, 10))) return null
    val dayOnly = text.substring(0, 10)
    if (text.length == 10) {
        val parts = dayOnly.split("-").mapNotNull { it.toIntOrNull() }
        if (parts.size != 3) return null
        val date = runCatching { LocalDate.of(parts[0], parts[1], parts[2]) }.getOrNull() ?: return null
        return AgendaWhen(date.atStartOfDay(zone).toInstant().toEpochMilli(), dayOnly, allDay = true)
    }
    val iso = text.substring(0, 10) + "T" + text.substring(11)
    val instant: Instant? = if (OFFSET_TAIL.containsMatchIn(iso)) {
        val fixed = if (iso.last() != 'Z' && iso[iso.length - 3] != ':') {
            // « -0400 » : java.time veut le deux-points de « -04:00 ».
            iso.substring(0, iso.length - 2) + ":" + iso.substring(iso.length - 2)
        } else {
            iso
        }
        runCatching { OffsetDateTime.parse(fixed).toInstant() }.getOrNull()
            ?: runCatching { Instant.parse(fixed) }.getOrNull()
    } else {
        val formats = listOf("yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd'T'HH:mm:ss.SSS")
        var found: LocalDateTime? = null
        for (format in formats) {
            found = runCatching {
                LocalDateTime.parse(iso, DateTimeFormatter.ofPattern(format, Locale.US))
            }.getOrNull()
            if (found != null) break
        }
        found?.atZone(zone)?.toInstant()
    }
    instant ?: return null
    val zoned = instant.atZone(zone)
    val day = String.format(Locale.US, "%04d-%02d-%02d", zoned.year, zoned.monthValue, zoned.dayOfMonth)
    return AgendaWhen(instant.toEpochMilli(), day, allDay = false)
}

/** Une couleur de calendrier comme un outil l'écrit, « #F7C204 » ou « F7C204 », en majuscules. */
internal fun hexColor(written: String): String? {
    val digits = written.trim().uppercase()
    val hex = if (digits.startsWith("#")) digits.drop(1) else digits
    if (hex.length != 6 || !hex.all { it in '0'..'9' || it in 'A'..'F' }) return null
    return "#$hex"
}

/** Un instant ISO complet (« 2026-10-23T17:45:00-04:00 »), ou null. */
internal fun isoInstant(written: String?): Long? {
    val text = written?.trim().orEmpty()
    if (text.isEmpty()) return null
    return runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
}

// MARK: - L'argent, les étoiles, les comptes (`money`, `stars`, `count`, `signed`, `big`, `pair`)

/** La monnaie de la personne, pour un prix qui n'en nomme aucune. */
fun ReplyCards.homeCurrency(locale: Locale = OnyxLanguage.preferred): String =
    runCatching { Currency.getInstance(locale)?.currencyCode }.getOrNull() ?: "USD"

/** Un code de monnaie ISO, en toute casse ; null pour tout autre chose. */
fun ReplyCards.currencyCode(text: String?): String? {
    val code = text?.trim()?.uppercase(Locale.US) ?: return null
    if (code.length != 3) return null
    val known = runCatching { Currency.getAvailableCurrencies().map { it.currencyCode }.toSet() }.getOrNull() ?: return null
    return if (code in known) code else null
}

/** Un « $ » est le dollar de la personne là où elle en utilise un, sinon celui des États-Unis. */
private fun dollarFor(locale: Locale): String {
    val home = ReplyCards.homeCurrency(locale)
    return if (home in setOf("USD", "CAD", "AUD", "NZD", "MXN", "SGD", "HKD")) home else "USD"
}

private val MONEY_SIGNS: List<Pair<String, String?>> = listOf(
    "US$" to "USD", "CA$" to "CAD", "AU$" to "AUD", "NZ$" to "NZD", "HK$" to "HKD", "R$" to "BRL",
    "C$" to "CAD", "A$" to "AUD", "$" to null, "€" to "EUR", "£" to "GBP", "¥" to "JPY",
    "₹" to "INR", "₩" to "KRW", "₺" to "TRY", "₽" to "RUB", "zł" to "PLN",
)

internal data class MoneyParts(val amount: Double?, val currency: String?, val words: String?)

/**
 * Un prix comme un agent l'écrit : 279, « 279 », « $279.99 », « 1.299,00 € », « USD 279 »,
 * « £1,299 » : le montant, et la monnaie que son signe ou son code dit. Des mots autour
 * (« From $199 ») sont gardés tels quels, sans montant.
 */
internal fun moneyOf(value: JsonElement?, locale: Locale = OnyxLanguage.preferred): MoneyParts {
    (value as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.let { n ->
        return if (n.isFinite() && n >= 0) MoneyParts(n, null, null) else MoneyParts(null, null, null)
    }
    val written = text(value) ?: return MoneyParts(null, null, null)
    var rest = written
    var currency: String? = null
    val codeMatch = Regex("""\b([A-Za-z]{3})\b""").find(rest)
    if (codeMatch != null) {
        ReplyCards.currencyCode(codeMatch.groupValues[1])?.let { known ->
            currency = known
            rest = rest.removeRange(codeMatch.range)
        }
    }
    for ((sign, code) in MONEY_SIGNS) {
        if (rest.contains(sign)) {
            rest = rest.replace(sign, "")
            currency = currency ?: code ?: dollarFor(locale)
            break
        }
    }
    val digits = rest.trim { it.isWhitespace() || it == '\u00A0' }
    if (!Regex("""\d[\d.,'\s\u00A0]*""").matches(digits)) return MoneyParts(null, null, written.take(24))
    val amount = amountOf(digits) ?: return MoneyParts(null, null, written.take(24))
    return MoneyParts(amount, currency, null)
}

/**
 * « 1,299.99 », « 1.299,99 », « 1 299 », « 12,50 » : la marque écrite en dernier est la
 * décimale, sauf si trois chiffres la suivent seule (une marque de milliers).
 */
internal fun amountOf(digits: String): Double? {
    var s = digits.filter { it.isDigit() || it == '.' || it == ',' }
    val comma = s.lastIndexOf(',')
    val dot = s.lastIndexOf('.')
    when {
        comma >= 0 && dot >= 0 -> {
            s = if (comma > dot) s.replace(".", "").replace(",", ".") else s.replace(",", "")
        }
        comma >= 0 -> {
            val after = s.length - comma - 1
            s = if (after == 3 || s.count { it == ',' } > 1) s.replace(",", "") else s.replace(",", ".")
        }
        dot >= 0 -> {
            if (s.count { it == '.' } > 1) s = s.replace(".", "")
        }
    }
    return s.toDoubleOrNull()?.takeIf { it.isFinite() }
}

/** Une note sur cinq : 4.6, « 4.6 », « 4.6/5 », « 4.6 out of 5 », « 9.2/10 », « 92% ». */
internal fun starsOf(value: JsonElement?): Double? {
    var found: Double? = null
    val n = (value as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
    if (n != null) {
        found = if (n <= 5) n else if (n <= 10) n / 2 else if (n <= 100) n / 20 else null
    } else {
        val written = text(value)?.replace(",", ".")
        if (written != null) {
            val ratio = Regex("""(\d+(?:\.\d+)?)\s*(?:/|out of|of)\s*(\d+(?:\.\d+)?)""").find(written)
            if (ratio != null) {
                val a = ratio.groupValues[1].toDoubleOrNull()
                val b = ratio.groupValues[2].toDoubleOrNull()
                if (a != null && b != null && b > 0) found = a / b * 5
            }
            if (found == null) {
                val first = Regex("""\d+(?:\.\d+)?""").find(written)?.value?.toDoubleOrNull()
                if (first != null) {
                    found = if (written.contains("%")) first / 20
                    else if (first <= 5) first else if (first <= 10) first / 2 else if (first <= 100) first / 20 else null
                }
            }
        }
    }
    val value = found ?: return null
    if (!value.isFinite() || value < 0) return null
    return Math.round(minOf(5.0, value) * 10) / 10.0
}

/** Combien d'avis : 12480, « 12,480 », « 12.4k », « 1.2M », « (3,201 reviews) ». */
internal fun countOf(value: JsonElement?): Int? {
    val n = (value as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
    if (n != null) return if (n.isFinite() && n >= 0) nearestInt(n) else null
    val written = text(value)?.lowercase() ?: return null
    val match = Regex("""(\d[\d,.]*)\s*([km])?""").find(written) ?: return null
    val figures = match.groupValues[1]
    val scaled = match.groupValues[2].isNotEmpty()
    // « 12,480 » vaut douze mille ; « 12.4k » douze mille quatre cents.
    val parsed = if (scaled) figures.replace(",", ".").toDoubleOrNull()
    else figures.filter { it.isDigit() }.toDoubleOrNull()
    parsed ?: return null
    val total = parsed * when (match.groupValues[2]) {
        "k" -> 1_000.0
        "m" -> 1_000_000.0
        else -> 1.0
    }
    return nearestInt(total)
}

/** Un changement avec son signe : -1.23, « +1.23 », « −0.5 », « +1.2% », « (0.4%) ». */
internal fun signedOf(value: JsonElement?): Double? {
    val n = (value as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
    if (n != null) return if (n.isFinite()) n else null
    var said = text(value) ?: return null
    said = said.replace("−", "-").replace("–", "-")
    val negative = said.contains("-") || (said.startsWith("(") && said.endsWith(")"))
    val match = Regex("""\d[\d,]*(?:\.\d+)?""").find(said) ?: return null
    val parsed = match.value.replace(",", "").toDoubleOrNull() ?: return null
    if (!parsed.isFinite()) return null
    return if (negative) -parsed else parsed
}

/** Deux nombres, comme « 187.20 - 191.05 » ou [187.2, 191.05]. */
internal fun pairOf(value: JsonElement?): Pair<Double, Double>? {
    val list = value.asArray()
    if (list != null && list.size == 2) {
        val a = number(list[0])
        val b = number(list[1])
        if (a != null && b != null) return a to b
    }
    val said = text(value) ?: return null
    val found = Regex("""\d[\d,]*(?:\.\d+)?""").findAll(said)
        .mapNotNull { it.value.replace(",", "").toDoubleOrNull() }
        .filter { it.isFinite() }.toList()
    return if (found.size == 2) found[0] to found[1] else null
}

/** Un grand nombre comme écrit : 2.71e12, « 2.71T », « $512.3B », « 45.2M », « 1,234,567 ». */
internal fun bigOf(value: JsonElement?): Double? {
    val n = (value as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
    if (n != null) return if (n.isFinite() && n >= 0) n else null
    val said = text(value)?.lowercase() ?: return null
    val match = Regex("""(\d[\d,]*(?:\.\d+)?)\s*(trillion|billion|million|thousand|bn|mn|t|b|m|k)?\b""").find(said) ?: return null
    val parsed = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
    val scale = when (match.groupValues[2]) {
        "t", "trillion" -> 1e12
        "b", "bn", "billion" -> 1e9
        "m", "mn", "million" -> 1e6
        "k", "thousand" -> 1e3
        else -> 1.0
    }
    val total = parsed * scale
    return if (total.isFinite()) total else null
}

/** Pour ou contre : une liste, ou une ligne coupée à ses points-virgules. */
internal fun linesOf(value: JsonElement?): List<String> {
    val found = value.asArray()?.mapNotNull { text(it) }
        ?: text(value)?.split(';', '\n')?.map { it.trim() } ?: emptyList()
    return found.filter { it.isNotEmpty() }.take(5).map { it.take(120) }
}

/** Quelques caractéristiques : {« Battery »: « 30 h »}, ou [{name, value}], ou [« Battery: 30 h »]. */
internal fun specsOf(value: JsonElement?): List<ReplyCard.Purchase.Spec> {
    fun shown(v: JsonElement?): String? {
        bool(v)?.let { return if (it) "Yes" else "No" }
        return text(v)
    }
    val out = mutableListOf<ReplyCard.Purchase.Spec>()
    val obj = value.asObject()
    if (obj != null) {
        for (key in obj.keys.sorted()) {
            val name = key.trim().takeIf { it.isNotEmpty() } ?: continue
            val said = shown(obj[key]) ?: continue
            out.add(ReplyCard.Purchase.Spec(name, said))
        }
    } else {
        for (row in value.asArray().orEmpty()) {
            val line = row.asString()
            if (line != null && line.contains(':')) {
                val colon = line.indexOf(':')
                val name = line.substring(0, colon).trim()
                val said = line.substring(colon + 1).trim()
                if (name.isNotEmpty() && said.isNotEmpty()) out.add(ReplyCard.Purchase.Spec(name, said))
            } else {
                val body = row.asObject() ?: continue
                val name = text(body["name"] ?: body["label"] ?: body["key"]) ?: continue
                val said = shown(body["value"]) ?: continue
                out.add(ReplyCard.Purchase.Spec(name, said))
            }
        }
    }
    return out.take(6).map { ReplyCard.Purchase.Spec(it.name.take(30), it.value.take(60)) }
}

/** Une adresse à ouvrir dans le navigateur : http ou https. */
internal fun webOf(value: JsonElement?): String? =
    text(value)?.takeIf {
        it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
    }

/** L'adresse d'une image : https seulement. */
internal fun httpsOf(value: JsonElement?): String? =
    text(value)?.takeIf { it.startsWith("https://", ignoreCase = true) }

/**
 * L'adresse est-elle sur le réseau de la personne (un serveur Jellyfin ou Plex à la maison ou
 * sur le tailnet) : une adresse privée, Tailscale ou lien-local, localhost, ou un nom qu'un
 * réseau de maison répond (.local, .lan, .ts.net, .internal, .home.arpa, un seul mot).
 */
internal fun ownNetworkOf(url: String): Boolean {
    val lower = url.lowercase()
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
    val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase() ?: return false
    if (host == "localhost") return true
    if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".ts.net") ||
        host.endsWith(".internal") || host.endsWith(".home.arpa") || !host.contains('.')
    ) {
        return true
    }
    val parts = host.split(".").mapNotNull { it.toIntOrNull() }
    if (parts.size == 4) {
        val (a, b) = parts
        return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) ||
            (a == 100 && b in 64..127) || (a == 169 && b == 254)
    }
    return host == "::1"
}

/** Des secondes : 1200, « 20 min », « 1h 30m », « 00:20:00 ». */
internal fun durationOf(value: JsonElement?): Double? {
    val n = (value as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
    if (n != null) return spanOf(n)
    val said = text(value)?.lowercase() ?: return null
    if (said.contains(":")) {
        val parts = said.split(":").mapNotNull { it.trim().toDoubleOrNull() }
        if (parts.size in 2..3) return spanOf(parts.fold(0.0) { acc, part -> acc * 60 + part })
    }
    var total = 0.0
    val regex = Regex("""(\d+(?:\.\d+)?)\s*(h|hr|hours?|m|min|minutes?|s|sec|seconds?)""")
    for (match in regex.findAll(said)) {
        val parsed = match.groupValues[1].toDoubleOrNull() ?: continue
        total += parsed * when (match.groupValues[2].first()) {
            'h' -> 3600.0
            'm' -> 60.0
            else -> 1.0
        }
    }
    return spanOf(total)
}

/** Une durée où un nombre nu vaut des minutes : 25, « 25 », « 25 min », « 1h 30m », « PT1H30M ». */
internal fun minutesOf(value: JsonElement?): Double? {
    val n = (value as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
    if (n != null) return if (n.isFinite()) spanOf(n * 60) else null
    val said = text(value) ?: return null
    said.toDoubleOrNull()?.let { return if (it.isFinite()) spanOf(it * 60) else null }
    val stripped = if (said.uppercase().startsWith("PT")) said.drop(2) else said
    return durationOf(JsonPrimitive(stripped))
}

// MARK: - L'agenda

internal fun agendaCard(body: JsonObject): ReplyCard.Agenda? {
    val events = (body["events"].asArray() ?: body["items"].asArray()).orEmpty()
        .take(MAX_EVENTS).mapNotNull { element ->
            val e = element.asObject() ?: return@mapNotNull null
            val title = text(e["title"] ?: e["summary"] ?: e["name"]) ?: return@mapNotNull null
            val written = text(e["start"] ?: e["starts"] ?: e["start_time"] ?: e["when"] ?: e["date"])
                ?: return@mapNotNull null
            val start = agendaWhen(written) ?: return@mapNotNull null
            val allDay = bool(e["all_day"] ?: e["allDay"]) ?: start.allDay
            val end = text(e["end"] ?: e["ends"] ?: e["end_time"])?.let { agendaWhen(it)?.date }
            ReplyCard.Agenda.Event(
                title = title.take(160),
                start = start.date,
                end = end?.takeIf { it > start.date },
                allDay = allDay,
                day = start.day,
                location = text(e["location"] ?: e["where"] ?: e["place"])?.take(200),
                calendar = text(e["calendar"] ?: e["calendar_name"])?.take(60),
                notes = text(e["notes"] ?: e["description"])?.take(600),
                color = text(e["color"] ?: e["calendar_color"])?.let { hexColor(it) },
            )
        }
    val days = mutableListOf<String>()
    val dayValues = listOfNotNull(body["date"]) + (body["dates"].asArray().orEmpty())
    for (written in dayValues) {
        val day = text(written)?.let { agendaWhen(it.take(10))?.day } ?: continue
        if (day !in days) days.add(day)
    }
    val title = text(body["title"])?.take(80)
    if (events.isEmpty() && days.isEmpty() && title == null) return null
    return ReplyCard.Agenda(
        title = title,
        events = events,
        days = days.take(14),
        source = text(body["source"])?.take(80),
    )
}

// MARK: - Les achats

internal fun purchaseCard(body: JsonObject): ReplyCard.Purchase? {
    val listed = (body["items"].asArray() ?: body["products"].asArray() ?: body["options"].asArray()).orEmpty()
    var products = listed.mapNotNull { productOf(it) }.take(MAX_PRODUCTS)
    if (products.isEmpty()) return null
    // Un produit qui ne nomme aucune monnaie prend celle de la carte, sinon celle que ses
    // produits donnent le plus ; avec rien nulle part, celle de la personne (au dessin).
    val shared = ReplyCards.currencyCode(text(body["currency"])) ?: mostGiven(products.mapNotNull { it.currency })
    if (shared != null) {
        products = products.map { if (it.currency == null) it.copy(currency = shared) else it }
    }
    val firstPick = products.indexOfFirst { it.pick }
    if (firstPick >= 0) {
        products = products.mapIndexed { index, product -> if (index != firstPick && product.pick) product.copy(pick = false) else product }
    } else {
        val named = products.indexOfFirst { product -> product.badge?.let { namesPick(it) } == true }
        if (named >= 0) products = products.mapIndexed { index, product -> if (index == named) product.copy(pick = true) else product }
    }
    val usual = moneyOf(body["usual_price"] ?: body["usualPrice"] ?: body["usual"] ?: body["typical_price"]).amount
    return ReplyCard.Purchase(
        title = text(body["title"])?.take(120),
        items = products,
        note = text(body["note"] ?: body["subtitle"])?.take(200),
        usual = usual?.takeIf { it > 0 },
    )
}

/** Le code donné le plus, le premier donné à égalité ; null pour aucun. */
private fun mostGiven(codes: List<String>): String? {
    val counts = codes.groupingBy { it }.eachCount()
    return codes.reduceOrNull { best, code -> if ((counts[code] ?: 0) > (counts[best] ?: 0)) code else best }
}

/** Un badge qui fait d'un produit le choix (« Best overall », « Top pick ») ; un « Budget pick » non. */
private fun namesPick(badge: String): Boolean {
    val said = badge.lowercase()
    return listOf("best overall", "top pick", "our pick", "my pick", "best pick", "editor's choice", "editor’s choice", "recommended")
        .any { said.contains(it) } || said.trim() == "pick"
}

private fun productOf(value: JsonElement): ReplyCard.Purchase.Product? {
    value.asString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
        return ReplyCard.Purchase.Product(name = it.take(120))
    }
    val body = value.asObject() ?: return null
    val name = text(body["name"] ?: body["title"]) ?: return null
    val price = moneyOf(body["price"])
    val was = moneyOf(body["was_price"] ?: body["wasPrice"] ?: body["list_price"] ?: body["original_price"]).amount
    // « pick » : vrai, ou son badge à sa place (« pick » : « Best overall »).
    var pick = false
    var badge: String? = null
    val pickValue = body["pick"] ?: body["best"] ?: body["recommended"]
    val flag = bool(pickValue)
    if (flag != null) {
        pick = flag
    } else {
        val words = pickValue.asString()?.trim()?.takeIf { it.isNotEmpty() }
        if (words != null) {
            val plain = words.lowercase()
            pick = plain !in setOf("false", "no", "0")
            if (pick && plain !in setOf("true", "yes", "1")) badge = words.take(28)
        }
    }
    badge = text(body["badge"] ?: body["label"] ?: body["tag"])?.take(28) ?: badge
    val stock = body["availability"] ?: body["in_stock"] ?: body["stock"]
    return ReplyCard.Purchase.Product(
        name = name.take(120),
        brand = text(body["brand"] ?: body["maker"])?.take(60),
        price = price.amount,
        priceWords = price.words,
        currency = ReplyCards.currencyCode(text(body["currency"])) ?: price.currency,
        wasPrice = was?.takeIf { price.amount != null && it > price.amount },
        rating = starsOf(body["rating"] ?: body["stars"]),
        reviews = countOf(body["reviews"] ?: body["review_count"] ?: body["reviewCount"] ?: body["ratings"]),
        retailer = text(body["retailer"] ?: body["store"] ?: body["seller"] ?: body["shop"])?.take(40),
        url = webOf(body["url"] ?: body["link"]),
        image = httpsOf(body["image"] ?: body["picture"] ?: body["thumbnail"]),
        pick = pick,
        badge = badge,
        why = text(body["why"] ?: body["note"] ?: body["summary"] ?: body["description"])?.take(240),
        pros = linesOf(body["pros"]),
        cons = linesOf(body["cons"]),
        specs = specsOf(body["specs"] ?: body["features"]),
        availability = bool(stock)?.let { if (it) ReplyCard.Purchase.Availability.IN_STOCK else ReplyCard.Purchase.Availability.OUT_OF_STOCK }
            ?: text(stock)?.let { ReplyCard.Purchase.Availability.fromSaid(it) },
        checked = text(body["checked"])?.let { agendaWhen(it)?.date },
    )
}

// MARK: - La maison

internal fun homeCard(body: JsonObject): ReplyCard.Home? {
    val devices = (body["devices"].asArray() ?: body["items"].asArray()).orEmpty()
        .take(MAX_DEVICES).mapNotNull { element ->
            val d = element.asObject() ?: return@mapNotNull null
            val entity = text(d["entity"] ?: d["entity_id"] ?: d["id"])?.take(80)
            val name = text(d["name"] ?: d["friendly_name"]) ?: entity ?: return@mapNotNull null
            val kind = ReplyCard.Home.Device.Kind.kind(text(d["kind"] ?: d["type"] ?: d["domain"]), entity)
            var brightness = number(d["brightness"])?.let { if (it > 100) it / 2.55 else it }
                ?.let { nearestIntIn(it, 0..100) }
            val state = bool(d["state"])?.let { if (it) "on" else "off" }
                ?: text(d["state"] ?: d["status"])?.take(40)
            if ((state ?: "").lowercase() == "off") brightness = null
            ReplyCard.Home.Device(
                name = name.take(60),
                area = text(d["area"] ?: d["room"])?.take(40),
                kind = kind,
                state = state,
                brightness = brightness,
                temperature = number(d["temperature"] ?: d["current_temperature"] ?: d["current"] ?: d["value"]),
                target = number(d["target"] ?: d["target_temperature"] ?: d["setpoint"]),
                unit = text(d["unit"] ?: d["unit_of_measurement"])?.take(8),
                entity = entity,
            )
        }
    if (devices.isEmpty()) return null
    return ReplyCard.Home(title = text(body["title"])?.take(80), devices = devices)
}

// MARK: - Les rappels

internal fun reminderCard(body: JsonObject): ReplyCard.Reminder? {
    val title = text(body["title"] ?: body["what"] ?: body["text"] ?: body["name"]) ?: return null
    val said = (text(body["kind"]) ?: text(body["type"]))?.lowercase()
    val kind = ReplyCard.Reminder.Kind.entries.firstOrNull { it.name.lowercase() == said }
        ?: if (said == "scheduled" || said == "schedule_message") ReplyCard.Reminder.Kind.SCHEDULE else ReplyCard.Reminder.Kind.REMINDER
    val written = text(body["at"] ?: body["when"] ?: body["time"] ?: body["due"])
    var at = written?.let { agendaWhen(it) }?.takeIf { !it.allDay }?.date
    val durationElement = body["duration"] ?: body["seconds"]
        ?: body["minutes"]?.let { number(it)?.let { minutes -> JsonPrimitive(minutes * 60) } }
    val duration = durationOf(durationElement)
    if (at == null && kind == ReplyCard.Reminder.Kind.TIMER && duration != null) {
        at = System.currentTimeMillis() + (duration * 1000).toLong()
    }
    return ReplyCard.Reminder(
        title = title.take(120),
        kind = kind,
        at = at,
        when_ = if (at == null) written?.take(80) else null,
        repeats = text(body["repeat"] ?: body["repeats"] ?: body["recurrence"])?.take(80),
        place = text(body["where"] ?: body["place"] ?: body["location"])?.take(60),
        id = text(body["job"] ?: body["id"] ?: body["job_id"])?.take(80),
        duration = duration,
    )
}

// MARK: - Les comparaisons

internal fun comparisonCard(body: JsonObject): ReplyCard.Comparison? {
    val options = (body["options"].asArray() ?: body["items"].asArray()).orEmpty()
        .take(MAX_COMPARED).mapNotNull { element ->
            element.asString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
                return@mapNotNull ReplyCard.Comparison.Option(name = it.take(40))
            }
            val o = element.asObject() ?: return@mapNotNull null
            val name = text(o["name"] ?: o["title"]) ?: return@mapNotNull null
            ReplyCard.Comparison.Option(
                name = name.take(40),
                pros = linesOf(o["pros"]).take(4),
                cons = linesOf(o["cons"]).take(4),
            )
        }
    if (options.size < 2) return null
    fun place(v: JsonElement?): Int? {
        val n = (v as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
        if (n != null && n == Math.floor(n)) {
            nearestInt(n)?.let { if (it in options.indices) return it }
        }
        val said = text(v)?.lowercase() ?: return null
        return options.indexOfFirst { it.name.lowercase() == said }.takeIf { it >= 0 }
    }
    val rows = (body["rows"].asArray() ?: body["criteria"].asArray()).orEmpty()
        .take(MAX_CRITERIA).mapNotNull { element ->
            val r = element.asObject() ?: return@mapNotNull null
            val criterion = text(r["criterion"] ?: r["name"] ?: r["label"]) ?: return@mapNotNull null
            val given = (r["values"].asArray().orEmpty()).map { text(it)?.take(60) ?: "" }
            val values = options.indices.map { if (it < given.size) given[it] else "" }
            if (values.none { it.isNotEmpty() }) return@mapNotNull null
            ReplyCard.Comparison.Row(
                criterion = criterion.take(40),
                values = values,
                best = place(r["best"] ?: r["winner"]),
            )
        }
    val verdict = text(body["verdict"] ?: body["note"])?.take(200)
    if (rows.isEmpty() && verdict == null) return null
    return ReplyCard.Comparison(
        title = text(body["title"])?.take(80),
        options = options,
        rows = rows,
        verdict = verdict,
        pick = place(body["pick"]),
    )
}

// MARK: - Les scores

internal fun scoresCard(body: JsonObject): ReplyCard.Scores? {
    fun team(v: JsonElement?): ReplyCard.Scores.Team? {
        v.asString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            return ReplyCard.Scores.Team(name = it.take(40))
        }
        val obj = v.asObject() ?: return null
        val name = text(obj["name"] ?: obj["team"]) ?: return null
        val color = text(obj["color"] ?: obj["colour"])?.let { written ->
            if (Regex("""#?[0-9A-Fa-f]{6}""").matches(written)) {
                if (written.startsWith("#")) written else "#$written"
            } else {
                null
            }
        }
        return ReplyCard.Scores.Team(
            name = name.take(40),
            short = text(obj["short"] ?: obj["abbreviation"] ?: obj["abbr"])?.take(4),
            color = color,
            score = number(obj["score"])?.let { nearestInt(it) },
            record = text(obj["record"])?.take(16),
        )
    }
    val listed = body["games"].asArray() ?: if (body["home"] != null) listOf(body) else emptyList()
    val games = listed.take(MAX_GAMES).mapNotNull { element ->
        val g = element.asObject() ?: return@mapNotNull null
        val home = team(g["home"]) ?: return@mapNotNull null
        val away = team(g["away"]) ?: return@mapNotNull null
        val start = text(g["start"] ?: g["date"] ?: g["time"])?.let { agendaWhen(it)?.date }
        val said = (text(g["status"]) ?: "").lowercase()
        val status = when (said) {
            "final", "ended", "finished", "ft", "full time", "post" -> ReplyCard.Scores.Game.Status.FINAL
            "live", "in progress", "in_progress", "playing", "halftime", "half time" -> ReplyCard.Scores.Game.Status.LIVE
            "upcoming", "scheduled", "pre", "not started" -> ReplyCard.Scores.Game.Status.UPCOMING
            else -> if (home.score != null && away.score != null) ReplyCard.Scores.Game.Status.FINAL else ReplyCard.Scores.Game.Status.UPCOMING
        }
        ReplyCard.Scores.Game(
            league = text(g["league"])?.take(30),
            home = home,
            away = away,
            status = status,
            period = text(g["period"])?.take(20) ?: if (said.contains("half")) "Halftime" else null,
            clock = text(g["clock"])?.take(10),
            start = start,
            venue = text(g["venue"])?.take(60),
            broadcast = text(g["broadcast"] ?: g["tv"])?.take(30),
        )
    }
    if (games.isEmpty()) return null
    return ReplyCard.Scores(games = games, note = text(body["note"])?.take(200))
}

// MARK: - Les recettes

private val FRACTION_GLYPHS: Map<Char, Double> = mapOf(
    '½' to 0.5, '⅓' to 1.0 / 3, '⅔' to 2.0 / 3, '¼' to 0.25, '¾' to 0.75,
    '⅛' to 0.125, '⅜' to 0.375, '⅝' to 0.625, '⅞' to 0.875,
)

private val KITCHEN_UNITS: Set<String> = setOf(
    "cup", "cups", "tbsp", "tbsps", "tablespoon", "tablespoons", "tbs", "tsp", "tsps", "teaspoon", "teaspoons",
    "g", "gram", "grams", "kg", "kilogram", "kilograms", "mg", "ml", "milliliter", "milliliters", "millilitre", "millilitres",
    "l", "liter", "liters", "litre", "litres", "dl", "cl", "oz", "ounce", "ounces", "lb", "lbs", "pound", "pounds",
    "pinch", "pinches", "dash", "dashes", "clove", "cloves", "can", "cans", "tin", "tins", "jar", "jars", "slice", "slices",
    "stick", "sticks", "sprig", "sprigs", "bunch", "bunches", "handful", "handfuls", "package", "packages", "pkg",
    "quart", "quarts", "qt", "pint", "pints", "pt", "gallon", "gallons", "piece", "pieces", "head", "heads",
    "stalk", "stalks", "fillet", "fillets", "sheet", "sheets", "knob", "knobs", "bag", "bags", "box", "boxes",
)

private val METRIC_UNITS: Set<String> = setOf(
    "g", "gram", "grams", "kg", "kilogram", "kilograms", "mg", "ml", "milliliter", "milliliters",
    "millilitre", "millilitres", "l", "liter", "liters", "litre", "litres", "dl", "cl",
)

private fun plainUnit(unit: String): String = unit.lowercase().trim { it == '.' }

private fun quantityValue(written: String): Double? {
    val s = written.trim()
    if (s.isEmpty()) return null
    FRACTION_GLYPHS[s.last()]?.let { part ->
        return (s.dropLast(1).toDoubleOrNull() ?: 0.0) + part
    }
    val words = s.split(" ")
    if (words.size == 2) {
        val whole = words[0].toDoubleOrNull()
        val part = quantityValue(words[1])
        if (whole != null && part != null) return whole + part
    }
    val slash = s.indexOf('/')
    if (slash >= 0) {
        val a = s.substring(0, slash).toDoubleOrNull()
        val b = s.substring(slash + 1).toDoubleOrNull()
        if (a != null && b != null && b > 0) return a / b
    }
    return s.replace(",", ".").toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
}

private data class QuantityFound(val amount: Double, val upTo: Double?, val rest: String)

private val QUANTITY_PATTERN = """(?:\d+\s+\d+/\d+|\d+/\d+|\d*[½⅓⅔¼¾⅛⅜⅝⅞]|\d+(?:[.,]\d+)?)"""
private val QUANTITY_HEAD = Regex("^" + QUANTITY_PATTERN)
private val QUANTITY_RANGE = Regex("""^\s*(?:-|–|—|to)\s*""" + QUANTITY_PATTERN)

/** La quantité par laquelle une ligne commence : « 2 », « 1.5 », « 1/2 », « 1 1/2 », « ½ », « 2-3 ». */
private fun quantityOf(text: String): QuantityFound? {
    val match = QUANTITY_HEAD.find(text) ?: return null
    val amount = quantityValue(match.value) ?: return null
    var rest = text.substring(match.range.last + 1)
    var upTo: Double? = null
    val range = QUANTITY_RANGE.find(rest)
    if (range != null) {
        val topText = rest.substring(range.range.first, range.range.last + 1)
            .replace(Regex("""^\s*(?:-|–|—|to)\s*"""), "")
        val top = quantityValue(topText)
        if (top != null && top > amount) upTo = top
        rest = rest.substring(range.range.last + 1)
    }
    return QuantityFound(amount, upTo, rest.trim())
}

/** Une unité de cuisine, là où le reste d'une ligne en commence par une : l'unité, et le reste (« of » tombé). */
private fun kitchenUnit(rest: String): Pair<String?, String> {
    val words = rest.split(" ").filter { it.isNotEmpty() }
    val first = words.firstOrNull() ?: return null to rest
    fun after(n: Int): String {
        var tail = words.drop(n).joinToString(" ")
        if (tail.lowercase().startsWith("of ")) tail = tail.drop(3)
        return tail
    }
    if (words.size >= 2 && first.lowercase() in setOf("fl", "fl.", "fluid") &&
        words[1].lowercase() in setOf("oz", "oz.", "ounce", "ounces")
    ) {
        return (first + " " + words[1]) to after(2)
    }
    return if (plainUnit(first) in KITCHEN_UNITS && words.size > 1) first to after(1) else null to rest
}

/** Un ingrédient comme une ligne (« 1 1/2 cups flour », « ½ tsp salt », « Salt to taste »). */
internal fun recipeIngredient(line: String, section: String? = null): ReplyCard.Recipe.Ingredient {
    val text = line.trim()
    val found = quantityOf(text)
    if (found == null || found.rest.isEmpty()) return ReplyCard.Recipe.Ingredient(name = text, section = section)
    val (unit, name) = kitchenUnit(found.rest)
    return ReplyCard.Recipe.Ingredient(
        amount = found.amount,
        upTo = found.upTo,
        unit = unit,
        name = if (name.isEmpty()) found.rest else name,
        section = section,
    )
}

/** Un nombre formaté à la manière de la référence : groupé, avec au plus `maxFraction` décimales. */
internal fun cardFigures(x: Double, maxFraction: Int = 2, minFraction: Int = 0): String {
    if (!x.isFinite()) return "–"
    val format = java.text.NumberFormat.getNumberInstance(OnyxLanguage.preferred)
    format.minimumFractionDigits = minFraction
    format.maximumFractionDigits = maxFraction
    format.roundingMode = java.math.RoundingMode.HALF_UP
    return format.format(x)
}

/**
 * Une quantité comme un cuisinier l'écrit : « 1½ », « ¾ », « ⅓ », « 2 » ; en décimales pour ce
 * qui se pèse (« 250 g », « 1.5 kg »), et là où aucune fraction n'est proche.
 */
internal fun recipeQuantity(x: Double, unit: String? = null): String {
    if (unit != null && plainUnit(unit) in METRIC_UNITS) {
        return cardFigures(x, maxFraction = if (x >= 10) 0 else 1)
    }
    if (x >= 10) return cardFigures(Math.round(x).toDouble(), maxFraction = 0)
    var whole = Math.floor(x)
    val part = x - whole
    val glyphs = listOf(
        0.0 to "", 0.125 to "⅛", 0.25 to "¼", 1.0 / 3 to "⅓", 0.375 to "⅜", 0.5 to "½",
        0.625 to "⅝", 2.0 / 3 to "⅔", 0.75 to "¾", 0.875 to "⅞", 1.0 to "",
    )
    val near = glyphs.minByOrNull { Math.abs(it.first - part) } ?: return cardFigures(x)
    if (Math.abs(near.first - part) > 0.04) return cardFigures(x, maxFraction = 2)
    if (near.first == 1.0) whole += 1
    if (whole == 0.0) return if (near.second.isEmpty()) "0" else near.second
    return cardFigures(whole, maxFraction = 0) + (if (near.first == 1.0) "" else near.second)
}

/** Un ingrédient pour `factor` fois la recette : sa quantité montrée, et le reste (unité accordée). */
internal fun recipeScaled(ingredient: ReplyCard.Recipe.Ingredient, factor: Double): Pair<String?, String> {
    val amount = ingredient.amount ?: return null to ingredient.name
    var shown = recipeQuantity(amount * factor, ingredient.unit)
    ingredient.upTo?.let { shown += "–" + recipeQuantity(it * factor, ingredient.unit) }
    var unit = ingredient.unit ?: return shown to ingredient.name
    val lower = unit.lowercase()
    val short = setOf("tbsp", "tbsps", "tbs", "tsp", "tsps", "oz", "lb", "lbs", "g", "kg", "mg", "ml", "l", "dl", "cl", "qt", "pt", "pkg")
    if (plainUnit(lower) in short) {
        if (lower == "tbsps" || lower == "tsps") unit = unit.dropLast(1)
    } else if ((ingredient.upTo ?: amount) * factor > 1) {
        if (!lower.endsWith("s") && (lower + "s") in KITCHEN_UNITS) unit += "s"
        else if (!lower.endsWith("s") && (lower + "es") in KITCHEN_UNITS) unit += "es"
    } else if (lower.endsWith("es") && lower.dropLast(2) in KITCHEN_UNITS && lower.dropLast(1) !in KITCHEN_UNITS) {
        unit = unit.dropLast(2)
    } else if (lower.endsWith("s") && lower.length > 2 && lower.dropLast(1) in KITCHEN_UNITS) {
        unit = unit.dropLast(1)
    }
    return shown to (unit + " " + ingredient.name)
}

internal fun recipeCard(body: JsonObject): ReplyCard.Recipe? {
    val title = text(body["title"] ?: body["name"]) ?: return null
    val ingredients = mutableListOf<ReplyCard.Recipe.Ingredient>()
    fun add(list: List<JsonElement>, section: String?) {
        for (element in list) {
            if (ingredients.size >= MAX_INGREDIENTS) break
            val line = element.asString()?.trim()
            if (!line.isNullOrEmpty()) {
                ingredients.add(recipeIngredient(line.take(160), section))
                continue
            }
            val obj = element.asObject() ?: continue
            val name = text(obj["name"] ?: obj["item"] ?: obj["ingredient"] ?: obj["text"]) ?: continue
            val shelf = text(obj["section"] ?: obj["group"])?.take(60) ?: section
            var made = ReplyCard.Recipe.Ingredient(name = name.take(120), section = shelf)
            val numericAmount = (obj["amount"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
                ?: (obj["quantity"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
                ?: (obj["qty"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
            if (numericAmount != null) {
                if (numericAmount.isFinite() && numericAmount >= 0) made = made.copy(amount = numericAmount)
            } else {
                val said = text(obj["amount"] ?: obj["quantity"] ?: obj["qty"])
                if (said != null) {
                    val found = quantityOf(said)
                    if (found != null && found.rest.isEmpty()) {
                        made = made.copy(amount = found.amount, upTo = found.upTo)
                    } else {
                        made = made.copy(name = (said + " " + made.name).take(140))
                    }
                }
            }
            made = made.copy(unit = text(obj["unit"])?.take(16))
            text(obj["note"] ?: obj["prep"] ?: obj["preparation"])?.let { note ->
                made = made.copy(name = made.name + ", " + note.take(60))
            }
            ingredients.add(made)
        }
    }
    (body["ingredients"].asArray() ?: body["items"].asArray())?.let { add(it, null) }
    for (group in (body["sections"].asArray() ?: body["groups"].asArray()).orEmpty()) {
        val obj = group.asObject() ?: continue
        val section = text(obj["title"] ?: obj["name"])?.take(60)
        add((obj["ingredients"].asArray() ?: obj["items"].asArray()).orEmpty(), section)
    }
    val written = body["steps"] ?: body["instructions"] ?: body["method"] ?: body["directions"]
    var steps = (written.asArray().orEmpty()).mapNotNull { element ->
        text(element) ?: element.asObject()?.let { text(it["text"] ?: it["step"] ?: it["description"]) }
    }
    if (steps.isEmpty()) text(written)?.let { one -> steps = one.split('\n').map { it } }
    steps = steps.map {
        it.replace(Regex("""^\s*(?:step\s*)?\d+\s*[.):-]\s*""", RegexOption.IGNORE_CASE), "").trim()
    }.filter { it.isNotEmpty() }.take(MAX_STEPS).map { it.take(600) }
    if (ingredients.isEmpty() && steps.isEmpty()) return null
    val serves = body["servings"] ?: body["serves"] ?: body["yield"]
    val servings = ((serves as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.let { nearestInt(it) }
        ?: text(serves)?.let { Regex("""\d+""").find(it)?.value?.toIntOrNull() })
        ?.takeIf { it in 1..100 }
    return ReplyCard.Recipe(
        title = title.take(120),
        summary = text(body["summary"] ?: body["description"])?.take(200),
        image = httpsOf(body["image"] ?: body["picture"] ?: body["photo"]),
        source = text(body["source"] ?: body["site"] ?: body["author"])?.take(40),
        url = webOf(body["url"] ?: body["link"]),
        prep = minutesOf(body["prep"] ?: body["prep_time"] ?: body["prepTime"]),
        cook = minutesOf(body["cook"] ?: body["cook_time"] ?: body["cookTime"]),
        total = minutesOf(body["total"] ?: body["total_time"] ?: body["totalTime"] ?: body["time"]),
        servings = servings,
        ingredients = ingredients,
        steps = steps,
        note = text(body["note"])?.take(200),
    )
}

// MARK: - Les colis

/** Où un colis en est, depuis les mots du transporteur, et s'il est bloqué. */
internal fun deliveryStage(words: String?): Pair<ReplyCard.Delivery.Stage, Boolean>? {
    val said = words?.lowercase()?.replace("_", " ")?.takeIf { it.isNotEmpty() } ?: return null
    if (said.contains("delivered") && !said.contains("not delivered") && !said.contains("undelivered")) {
        return ReplyCard.Delivery.Stage.DELIVERED to false
    }
    val problem = listOf(
        "exception", "delay", "failed", "attempt", "held", "customs", "return", "lost", "damaged",
        "problem", "issue", "undeliverable", "missed",
    ).any { said.contains(it) }
    if (said.contains("out for delivery") || said.contains("with courier") || said.contains("with driver")) {
        return ReplyCard.Delivery.Stage.OUT_FOR_DELIVERY to problem
    }
    if (problem || listOf(
            "transit", "shipped", "on the way", "on its way", "departed", "arrived", "picked up",
            "moving", "dispatched", "sent", "en route", "processed at", "sorting",
        ).any { said.contains(it) }
    ) {
        return ReplyCard.Delivery.Stage.SHIPPED to problem
    }
    if (listOf(
            "order", "label", "pre", "processing", "info", "created", "preparing", "confirmed",
            "pending", "not yet", "placed", "awaiting",
        ).any { said.contains(it) }
    ) {
        return ReplyCard.Delivery.Stage.ORDERED to false
    }
    return ReplyCard.Delivery.Stage.SHIPPED to false
}

/** La page de suivi du transporteur pour un numéro, pour ceux dont la page en prend un. */
internal fun deliveryTrackingPage(carrier: String?, number: String?): String? {
    val cleaned = number?.filter { !it.isWhitespace() } ?: return null
    if (cleaned.length < 6 || !cleaned.all { it.code < 128 && (it.isLetterOrDigit()) }) return null
    val said = (carrier ?: "").lowercase()
    val page = when {
        said.contains("ups") -> "https://www.ups.com/track?tracknum="
        said.contains("usps") || said.contains("postal service") -> "https://tools.usps.com/go/TrackConfirmAction?tLabels="
        said.contains("fedex") -> "https://www.fedex.com/fedextrack/?trknbr="
        said.contains("dhl") -> "https://www.dhl.com/global-en/home/tracking/tracking-express.html?submit=1&tracking-id="
        else -> ""
    }
    return if (page.isEmpty()) null else page + cleaned
}

private fun scanOf(value: JsonElement): ReplyCard.Delivery.Scan? {
    value.asString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
        return ReplyCard.Delivery.Scan(text = it.take(80))
    }
    val obj = value.asObject() ?: return null
    val words = text(obj["text"] ?: obj["status"] ?: obj["description"] ?: obj["event"]) ?: return null
    return ReplyCard.Delivery.Scan(
        text = words.take(80),
        place = text(obj["place"] ?: obj["location"] ?: obj["where"])?.take(60),
        at = text(obj["at"] ?: obj["time"] ?: obj["when"] ?: obj["date"])?.let { agendaWhen(it)?.date },
    )
}

internal fun deliveryCard(body: JsonObject): ReplyCard.Delivery? {
    val title = text(body["title"] ?: body["item"] ?: body["what"] ?: body["contents"])?.take(120)
    val carrier = text(body["carrier"] ?: body["shipper"] ?: body["courier"])?.take(40)
    val tracking = text(body["tracking"] ?: body["tracking_number"] ?: body["trackingNumber"] ?: body["number"])?.take(40)
    val status = text(body["status"] ?: body["state"])?.take(60)
    val expectedText = text(body["expected"] ?: body["eta"] ?: body["arrives"] ?: body["estimated_delivery"] ?: body["delivery_date"])
    val expected = expectedText?.let { agendaWhen(it) }
    if (title == null && carrier == null && tracking == null) return null
    if (status == null && expectedText == null && body["stage"] == null) return null
    var events = (body["events"].asArray() ?: body["history"].asArray() ?: body["scans"].asArray())
        .orEmpty().mapNotNull { scanOf(it) }.toMutableList()
    val last = (body["last"] ?: body["last_scan"] ?: body["latest"])?.let { scanOf(it) }
    if (last != null && last !in events) events.add(0, last)
    if (events.all { it.at != null }) events.sortByDescending { it.at ?: Long.MIN_VALUE }
    val given = text(body["stage"])?.let { written ->
        ReplyCard.Delivery.Stage.entries.firstOrNull {
            it.name.lowercase() == written.lowercase().replace(" ", "_")
        }
    }
    val read = deliveryStage(status) ?: deliveryStage(text(body["stage"]))
    var delivery = ReplyCard.Delivery(
        title = title,
        from = text(body["from"] ?: body["merchant"] ?: body["store"] ?: body["retailer"])?.take(40),
        carrier = carrier,
        tracking = tracking,
        url = webOf(body["url"] ?: body["link"]),
        stage = given ?: read?.first ?: ReplyCard.Delivery.Stage.SHIPPED,
        status = status,
        problem = read?.second ?: false,
        expected = expected?.date,
        expectedAllDay = expected?.allDay ?: true,
        expectedWords = if (expected == null) expectedText?.take(40) else null,
        window = text(body["window"])?.take(30),
        deliveredAt = text(body["delivered"] ?: body["delivered_at"])?.let { agendaWhen(it) }
            ?.takeIf { !it.allDay }?.date,
        events = events.take(MAX_SCANS),
        note = text(body["note"])?.take(200),
    )
    if (delivery.stage == ReplyCard.Delivery.Stage.DELIVERED && delivery.deliveredAt == null) {
        val newest = delivery.events.firstOrNull()
        if (newest != null && newest.text.lowercase().contains("deliver")) {
            delivery = delivery.copy(deliveredAt = newest.at)
        }
    }
    return delivery
}

// MARK: - Les vols

internal fun flightStatus(words: String?): ReplyCard.Trip.Flight.Status? {
    val said = words?.lowercase()?.replace("_", " ")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return when {
        said.contains("cancel") -> ReplyCard.Trip.Flight.Status.CANCELLED
        said.contains("divert") -> ReplyCard.Trip.Flight.Status.DIVERTED
        said.contains("delay") || said.contains("late") -> ReplyCard.Trip.Flight.Status.DELAYED
        said.contains("board") || said.contains("gate open") || said.contains("final call") || said.contains("gate closing") ->
            ReplyCard.Trip.Flight.Status.BOARDING
        said.contains("landed") || said.contains("arrived") -> ReplyCard.Trip.Flight.Status.LANDED
        listOf("departed", "en route", "en-route", "in air", "in flight", "airborne", "took off", "active", "in the air")
            .any { said.contains(it) } -> ReplyCard.Trip.Flight.Status.DEPARTED
        said.contains("on time") || said == "ontime" || said.contains("on schedule") -> ReplyCard.Trip.Flight.Status.ON_TIME
        said.contains("scheduled") -> ReplyCard.Trip.Flight.Status.SCHEDULED
        else -> null
    }
}

/** Un aéroport : « LIS », « Lisbon (LIS) », ou {code, city, name, terminal, gate}. Une heure n'en est pas un. */
private fun airportOf(value: JsonElement?): ReplyCard.Trip.Airport? {
    if (value == null || value is JsonNull) return null
    val said = value.asString()?.trim()
    if (!said.isNullOrEmpty()) {
        if (Regex("""^\d{4}-\d{2}""").containsMatchIn(said)) return null
        if (Regex("""[A-Za-z]{3}""").matches(said)) return ReplyCard.Trip.Airport(code = said.uppercase())
        val named = Regex("""(.+?)\s*\(([A-Za-z]{3})\)""").matchEntire(said)
        if (named != null) {
            return ReplyCard.Trip.Airport(code = named.groupValues[2].uppercase(), city = named.groupValues[1].take(40))
        }
        return ReplyCard.Trip.Airport(city = said.take(40))
    }
    val obj = value.asObject() ?: return null
    val code = text(obj["code"] ?: obj["iata"] ?: obj["airport_code"])
        ?.takeIf { Regex("""[A-Za-z]{3,4}""").matches(it) }?.uppercase()
    val city = text(obj["city"])?.take(40)
    val name = text(obj["name"] ?: obj["airport"])?.take(60)
    if (code == null && city == null && name == null) return null
    return ReplyCard.Trip.Airport(
        code = code, city = city, name = name,
        terminal = text(obj["terminal"])?.take(8),
        gate = text(obj["gate"])?.take(8),
        latitude = number(obj["latitude"] ?: obj["lat"]),
        longitude = number(obj["longitude"] ?: obj["lon"] ?: obj["lng"]),
    )
}

/** Un moment et le fuseau dans lequel il a été écrit : son décalage, sinon celui nommé, sinon le téléphone. */
private fun momentOf(written: String, zone: String?): ReplyCard.Trip.Time? {
    val named = zone?.let { runCatching { ZoneId.of(it) }.getOrNull() }
    val found = agendaWhen(written, named ?: ZoneId.systemDefault()) ?: return null
    if (found.allDay) return null
    val said = written.trim()
    var offset: Int? = null
    if (said.length > 16) {
        val tail = Regex("""(?:[Zz]|([+-])(\d{2}):?(\d{2}))$""").find(said)
        if (tail != null) {
            val sign = tail.groupValues[1]
            offset = if (sign.isEmpty()) {
                0
            } else {
                val hours = tail.groupValues[2].toIntOrNull()
                val minutes = tail.groupValues[3].toIntOrNull()
                if (hours != null && minutes != null) (if (sign == "-") -1 else 1) * (hours * 3600 + minutes * 60) else null
            }
        }
    }
    return ReplyCard.Trip.Time(date = found.date, offsetSeconds = offset, zone = named?.id)
}

private fun flightOf(value: JsonElement): ReplyCard.Trip.Flight? {
    val body = value.asObject() ?: return null
    val fromValue = body["from"] ?: body["origin"] ?: body["departure"]?.takeIf { it is JsonObject }
    val toValue = body["to"] ?: body["destination"] ?: body["arrival"]?.takeIf { it is JsonObject }
    val from = airportOf(fromValue) ?: return null
    val to = airportOf(toValue) ?: return null
    val fromZone = fromValue.asObject()?.let { text(it["timezone"] ?: it["tz"]) }
    val toZone = toValue.asObject()?.let { text(it["timezone"] ?: it["tz"]) }
    fun time(v: JsonElement?, zone: String?): ReplyCard.Trip.Time? = text(v)?.let { momentOf(it, zone) }
    val departs = time(
        fromValue.asObject()?.get("time") ?: fromValue.asObject()?.get("scheduled")
            ?: body["departs"] ?: body["departure_time"] ?: body["depart"]
            ?: body["departure"]?.takeIf { it.asString() != null },
        fromZone,
    )
    val arrives = time(
        toValue.asObject()?.get("time") ?: toValue.asObject()?.get("scheduled")
            ?: body["arrives"] ?: body["arrival_time"] ?: body["arrive"]
            ?: body["arrival"]?.takeIf { it.asString() != null },
        toZone,
    )
    var departsNew = time(
        fromValue.asObject()?.get("new_time") ?: fromValue.asObject()?.get("estimated") ?: fromValue.asObject()?.get("actual")
            ?: body["departs_new"] ?: body["estimated_departure"] ?: body["actual_departure"],
        fromZone,
    )
    var arrivesNew = time(
        toValue.asObject()?.get("new_time") ?: toValue.asObject()?.get("estimated") ?: toValue.asObject()?.get("actual")
            ?: body["arrives_new"] ?: body["estimated_arrival"] ?: body["actual_arrival"],
        toZone,
    )
    if (departsNew?.date == departs?.date) departsNew = null
    if (arrivesNew?.date == arrives?.date) arrivesNew = null
    val words = text(body["status"])?.take(40)
    fun late(new: ReplyCard.Trip.Time?, old: ReplyCard.Trip.Time?): Boolean =
        new != null && old != null && new.date - old.date >= 5 * 60_000
    val status = flightStatus(words)
        ?: if (late(departsNew, departs) || late(arrivesNew, arrives)) ReplyCard.Trip.Flight.Status.DELAYED
        else ReplyCard.Trip.Flight.Status.SCHEDULED
    var airline = text(body["airline"] ?: body["carrier"])?.take(40)
    var number = text(body["number"] ?: body["flight"] ?: body["flight_number"])?.take(12)
    // « TP238 » comme « TP 238 ».
    number?.uppercase()?.let { upper ->
        val match = Regex("""([A-Z][A-Z0-9]|[0-9][A-Z]|[A-Z]{3})\s*(\d{1,4}[A-Z]?)""").matchEntire(upper)
        if (match != null) number = match.groupValues[1] + " " + match.groupValues[2]
    }
    if (airline == number) airline = null
    return ReplyCard.Trip.Flight(
        airline = airline,
        number = number,
        from = from,
        to = to,
        departs = departs,
        arrives = arrives,
        departsNew = departsNew,
        arrivesNew = arrivesNew,
        status = status,
        statusWords = words?.takeIf { flightStatus(it) == null },
        seat = text(body["seat"])?.take(8),
        duration = minutesOf(body["duration"]),
        aircraft = text(body["aircraft"] ?: body["plane"])?.take(40),
    )
}

internal fun tripCard(body: JsonObject): ReplyCard.Trip? {
    val listed = (body["legs"].asArray() ?: body["flights"].asArray())
        ?: if (body["from"] != null || body["origin"] != null) listOf(body) else emptyList()
    val legs = listed.take(MAX_LEGS).mapNotNull { flightOf(it) }
    if (legs.isEmpty()) return null
    return ReplyCard.Trip(
        title = text(body["title"])?.take(80),
        legs = legs,
        confirmation = text(body["confirmation"] ?: body["booking"] ?: body["pnr"] ?: body["record_locator"])?.take(12),
        note = text(body["note"])?.take(200),
    )
}

// MARK: - Les spectacles

/** Des noms comme une liste, ou une ligne coupée à ses virgules, ou chacun comme {name}. */
private fun namesOf(value: JsonElement?): List<String> {
    val list = value.asArray()
    if (list != null) {
        return list.mapNotNull { element ->
            text(element) ?: element.asObject()?.let { text(it["name"] ?: it["service"] ?: it["title"]) }
        }
    }
    return text(value)?.split(',', ';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
}

private fun ratingsOf(value: JsonObject): List<ReplyCard.Shows.Rating> {
    val out = mutableListOf<ReplyCard.Shows.Rating>()
    val list = value["ratings"].asArray()
    if (list != null) {
        for (element in list) {
            val line = text(element)
            if (line != null) {
                val match = Regex("""(.*?[A-Za-z].*?)[:\s]+(\d[\d.,]*\s*(?:/\s*\d+|%)?)""").matchEntire(line)
                if (match != null) out.add(ReplyCard.Shows.Rating(match.groupValues[1], match.groupValues[2]))
                else out.add(ReplyCard.Shows.Rating(value = line))
            } else {
                val obj = element.asObject() ?: continue
                val said = text(obj["value"] ?: obj["score"] ?: obj["rating"]) ?: continue
                out.add(ReplyCard.Shows.Rating(text(obj["source"] ?: obj["name"] ?: obj["site"]), said))
            }
        }
    } else {
        value["ratings"].asObject()?.let { obj ->
            for (key in obj.keys.sorted()) {
                text(obj[key])?.let { out.add(ReplyCard.Shows.Rating(key, it)) }
            }
        }
    }
    if (out.isEmpty()) {
        text(value["rating"] ?: value["score"])?.let {
            out.add(ReplyCard.Shows.Rating(text(value["rating_source"]), it))
        }
    }
    return out.take(3).map {
        ReplyCard.Shows.Rating(it.source?.take(20), it.value.take(12))
    }
}

private fun showTitleOf(value: JsonElement): ReplyCard.Shows.Title? {
    value.asString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
        return ReplyCard.Shows.Title(name = it.take(100))
    }
    val body = value.asObject() ?: return null
    val name = text(body["title"] ?: body["name"]) ?: return null
    var year: Int? = null
    var endYear: Int? = null
    val years = text(body["year"] ?: body["years"] ?: body["released"])
    if (years != null) {
        val match = Regex("""(\d{4})(?:\s*[–—-]\s*(\d{4})?)?""").find(years)
        if (match != null) {
            year = match.groupValues[1].toIntOrNull()
            val end = match.groupValues[2].toIntOrNull()
            endYear = if (end != null && year != null && end > year) end else null
        }
    }
    val formatWords = (text(body["format"] ?: body["kind"] ?: body["media_type"] ?: body["media"]) ?: "").lowercase()
    val seasons = ((body["seasons"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull?.let { nearestInt(it) }
        ?: text(body["seasons"])?.let { Regex("""\d+""").find(it)?.value?.toIntOrNull() })
        ?.takeIf { it > 0 }
    val runtime = minutesOf(body["runtime"] ?: body["length"] ?: body["duration"])
    val format = when {
        listOf("movie", "film").any { formatWords.contains(it) } -> ReplyCard.Shows.Title.Format.MOVIE
        listOf("series", "tv", "show", "season").any { formatWords.contains(it) } -> ReplyCard.Shows.Title.Format.SERIES
        seasons != null -> ReplyCard.Shows.Title.Format.SERIES
        runtime != null -> ReplyCard.Shows.Title.Format.MOVIE
        else -> null
    }
    // Le serveur de la personne d'abord, à côté d'une affiche trouvée dehors.
    val own = listOf(body["own_poster"], body["poster"], body["image"], body["picture"])
        .mapNotNull { text(it) }.firstOrNull { ownNetworkOf(it) }
    val found = httpsOf(body["poster"] ?: body["image"] ?: body["picture"])
    return ReplyCard.Shows.Title(
        name = name.take(100),
        year = year,
        endYear = endYear,
        format = format,
        poster = own ?: found,
        backupPoster = if (own != null && own != found) found else null,
        ratings = ratingsOf(body),
        runtime = runtime,
        seasons = seasons,
        genres = namesOf(body["genres"] ?: body["genre"]).take(4).map { it.take(24) },
        overview = text(body["overview"] ?: body["summary"] ?: body["plot"] ?: body["description"] ?: body["why"])?.take(400),
        watch = namesOf(body["watch"] ?: body["where"] ?: body["streaming"] ?: body["services"] ?: body["providers"])
            .take(6).map { it.take(30) },
        url = webOf(body["url"] ?: body["link"] ?: body["info"]),
        trailer = webOf(body["trailer"]),
        by = text(body["director"] ?: body["creator"] ?: body["by"])?.take(60),
        cast = namesOf(body["cast"] ?: body["starring"]).take(4).map { it.take(40) },
        pick = bool(body["pick"] ?: body["best"] ?: body["recommended"]) == true,
    )
}

internal fun showsCard(body: JsonObject): ReplyCard.Shows? {
    val list = body["items"].asArray() ?: body["titles"].asArray() ?: body["shows"].asArray() ?: body["movies"].asArray()
    var items = (list ?: listOf(body)).take(MAX_TITLES).mapNotNull { showTitleOf(it) }
    if (items.isEmpty()) return null
    val firstPick = items.indexOfFirst { it.pick }
    if (firstPick >= 0) {
        items = items.mapIndexed { index, item -> if (index != firstPick && item.pick) item.copy(pick = false) else item }
    }
    return ReplyCard.Shows(
        title = if (list == null) null else text(body["title"])?.take(80),
        items = items,
        note = text(body["note"])?.take(200),
    )
}

// MARK: - Les conversions

internal fun conversionCard(body: JsonObject): ReplyCard.Conversion? {
    var amount = number(body["amount"] ?: body["value"] ?: body["quantity"])
    var from = text(body["from"] ?: body["from_unit"] ?: body["unit"])
    var to = text(body["to"] ?: body["to_unit"])
    var result = number(body["result"] ?: body["answer"] ?: body["converted"])
    // « from » : « 5 mi », « to » : « 8.05 km ».
    from?.let { f ->
        val match = Regex("""\s*(\d[\d,.]*)\s*(.+)""").matchEntire(f)
        if (match != null) {
            if (amount == null) amount = amountOf(match.groupValues[1])
            from = match.groupValues[2]
        }
    }
    to?.let { t ->
        val match = Regex("""\s*(\d[\d,.]*)\s*(.+)""").matchEntire(t)
        if (match != null) {
            if (result == null) result = amountOf(match.groupValues[1])
            to = match.groupValues[2]
        }
    }
    val fromClean = from?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val toClean = to?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val given = amount ?: 1.0
    if (!given.isFinite() || Math.abs(given) >= 1e15) return null
    var card = ReplyCard.Conversion(
        title = text(body["title"])?.take(80),
        amount = given,
        from = ReplyCards.currencyCode(fromClean) ?: fromClean.take(24),
        to = ReplyCards.currencyCode(toClean) ?: toClean.take(24),
        result = result?.takeIf { it.isFinite() },
    )
    if (card.isCurrency) {
        val rate = number(body["rate"])?.takeIf { it > 0 && it.isFinite() }
            ?: card.result?.takeIf { given != 0.0 && it > 0 }?.let { it / given }
        rate ?: return null
        card = card.copy(rate = rate, result = null)
    } else if (card.units == null && card.result == null) {
        return null
    }
    val whenText = text(body["as_of"] ?: body["asOf"] ?: body["updated"] ?: body["time"] ?: body["date"])
    val asOf = whenText?.let { agendaWhen(it)?.date }
    val rows = (body["rows"].asArray() ?: body["related"].asArray()).orEmpty().take(8).mapNotNull { element ->
        val line = text(element)
        if (line != null) {
            val mark = line.indexOfFirst { it == ':' || it == '=' }
            if (mark < 0) return@mapNotNull null
            val label = line.substring(0, mark).trim()
            val said = line.substring(mark + 1).trim()
            if (label.isEmpty() || said.isEmpty()) return@mapNotNull null
            return@mapNotNull ReplyCard.Conversion.Row(label.take(30), said.take(40))
        }
        val obj = element.asObject() ?: return@mapNotNull null
        val label = text(obj["label"] ?: obj["name"] ?: obj["from"]) ?: return@mapNotNull null
        val said = text(obj["value"] ?: obj["to"]) ?: return@mapNotNull null
        ReplyCard.Conversion.Row(label.take(30), said.take(40))
    }
    return card.copy(
        asOf = asOf,
        asOfWords = if (asOf == null) whenText?.take(40) else null,
        source = text(body["source"])?.take(40),
        rows = rows,
        note = text(body["note"])?.take(200),
    )
}

// MARK: - Les cours

private fun quoteOf(value: JsonElement): ReplyCard.Quotes.Quote? {
    val body = value.asObject() ?: return null
    val symbol = text(body["symbol"] ?: body["ticker"]) ?: return null
    val price = moneyOf(body["price"] ?: body["last"])
    val amount = price.amount ?: return null
    var change = signedOf(body["change"])
    var percent = signedOf(body["percent"] ?: body["change_percent"] ?: body["changePercent"] ?: body["percent_change"])
    if (change != null && percent == null && amount - change > 0) percent = change / (amount - change) * 100
    if (percent != null && change == null && percent > -100) change = amount - amount / (1 + percent / 100)
    var low = number(body["low"] ?: body["day_low"])
    var high = number(body["high"] ?: body["day_high"])
    if (low == null) pairOf(body["day_range"] ?: body["range"])?.let { low = it.first; high = it.second }
    if (low != null && high != null && low > high) {
        val swap = low; low = high; high = swap
    }
    var yearLow = number(body["year_low"] ?: body["52w_low"])
    var yearHigh = number(body["year_high"] ?: body["52w_high"])
    if (yearLow == null) {
        pairOf(body["year_range"] ?: body["52w_range"] ?: body["52_week_range"])?.let {
            yearLow = it.first; yearHigh = it.second
        }
    }
    val whenText = text(body["as_of"] ?: body["asOf"] ?: body["time"] ?: body["updated"])
    val asOf = whenText?.let { agendaWhen(it) }?.takeIf { !it.allDay }?.date
    var points = ((body["points"] ?: body["history"] ?: body["chart"] ?: body["prices"]).asArray().orEmpty())
        .mapNotNull { element ->
            val n = (element as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
                ?: element.asObject()?.let { number(it["price"] ?: it["close"] ?: it["value"]) }
            n?.takeIf { it.isFinite() }
        }
    if (points.size > MAX_POINTS) {
        val step = (points.size - 1).toDouble() / (MAX_POINTS - 1)
        points = (0 until MAX_POINTS).map { points[Math.round(it * step).toInt()] }
    }
    return ReplyCard.Quotes.Quote(
        symbol = symbol.take(12).uppercase(),
        name = text(body["name"] ?: body["company"])?.take(60),
        exchange = text(body["exchange"])?.take(20),
        price = amount,
        currency = ReplyCards.currencyCode(text(body["currency"])) ?: price.currency,
        change = change,
        percent = percent,
        open = number(body["open"]),
        low = low,
        high = high,
        yearLow = yearLow,
        yearHigh = yearHigh,
        marketCap = bigOf(body["market_cap"] ?: body["marketCap"] ?: body["cap"]),
        volume = bigOf(body["volume"]),
        asOf = asOf,
        asOfWords = if (asOf == null) whenText?.take(40) else null,
        delayed = bool(body["delayed"]) ?: text(body["delayed"])?.let {
            it.lowercase() !in setOf("false", "no", "0", "real-time", "realtime")
        },
        market = text(body["market"] ?: body["session"])?.take(24),
        points = if (points.size >= 2) points else emptyList(),
        url = webOf(body["url"] ?: body["link"]),
    )
}

internal fun quotesCard(body: JsonObject): ReplyCard.Quotes? {
    val listed = (body["items"].asArray() ?: body["quotes"].asArray() ?: body["stocks"].asArray())
        ?: if (body["symbol"] != null || body["ticker"] != null) listOf(body) else emptyList()
    val items = listed.take(MAX_QUOTES).mapNotNull { quoteOf(it) }
    if (items.isEmpty()) return null
    return ReplyCard.Quotes(items = items, note = text(body["note"])?.take(200))
}

// MARK: - La boîte de réception

private val MAIL_BUCKETS = setOf(
    "important", "needs_reply", "fyi", "receipts", "notifications", "promotions", "newsletters", "unsorted",
)

internal fun inboxCard(body: JsonObject): ReplyCard.Inbox? {
    val piles = (body["buckets"].asArray()).orEmpty().take(4).mapNotNull { element ->
        val b = element.asObject() ?: return@mapNotNull null
        val bucket = text(b["bucket"]) ?: return@mapNotNull null
        if (bucket !in MAIL_BUCKETS && !(bucket.startsWith("p-") && bucket.length > 2)) return@mapNotNull null
        val rows = (b["threads"].asArray()).orEmpty().take(5).mapNotNull { thread ->
            val t = thread.asObject() ?: return@mapNotNull null
            val id = text(t["id"]) ?: return@mapNotNull null
            ReplyCard.Inbox.Row(
                id = id,
                from = text(t["from"])?.take(80) ?: "",
                subject = text(t["subject"])?.take(160) ?: "(no subject)",
                summary = text(t["summary"])?.take(240),
                unread = bool(t["unread"]) ?: false,
            )
        }
        val count = (b["count"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
            ?.let { nearestInt(it) } ?: rows.size
        ReplyCard.Inbox.Pile(bucket = bucket, count = count, threads = rows)
    }
    if (piles.isEmpty()) return null
    return ReplyCard.Inbox(
        account = text(body["account"]),
        title = text(body["title"])?.take(120),
        buckets = piles,
    )
}

// MARK: - Les cartes à réponse : révision, plan, choix, liste, formulaire

private fun mailDraftOf(value: JsonElement?): ReplyCard.MailDraft? {
    val obj = value.asObject() ?: return null
    val id = obj["id"].asString()?.takeIf { it.isNotEmpty() } ?: return null
    val hash = obj["hash"].asString()?.takeIf { it.isNotEmpty() } ?: return null
    fun addresses(v: JsonElement?): List<String> {
        val list = v.asArray()
        if (list != null) return list.mapNotNull { it.asString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
        return (v.asString() ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }
    return ReplyCard.MailDraft(
        id = id,
        to = addresses(obj["to"]),
        cc = addresses(obj["cc"]),
        subject = obj["subject"].asString() ?: "",
        body = obj["body"].asString() ?: "",
        replyTo = obj["reply_to"].asString()?.takeIf { it.isNotEmpty() },
        account = obj["account"].asString()?.takeIf { it.isNotEmpty() },
        hash = hash,
    )
}

internal fun reviewCard(body: JsonObject): ReplyCard.Review? {
    val draft = mailDraftOf(body["draft"])
    val givenFields = body["fields"].asArray().orEmpty()
    if (draft != null && givenFields.isEmpty()) {
        val fields = mutableListOf(ReplyCard.Field("To", draft.to.joinToString(", "), long = false))
        if (draft.cc.isNotEmpty()) fields.add(ReplyCard.Field("Cc", draft.cc.joinToString(", "), long = false))
        fields.add(ReplyCard.Field("Subject", draft.subject.take(300), long = false))
        fields.add(ReplyCard.Field("Message", draft.body.take(4000), long = true))
        return ReplyCard.Review(
            title = text(body["title"])?.take(120) ?: "Email to send",
            action = text(body["action"])?.take(24) ?: "Send",
            fields = fields,
            note = text(body["note"])?.take(300),
            kind = ReplyCard.Review.Kind.EMAIL,
            subtitle = text(body["subtitle"])?.take(80),
            draft = draft,
        )
    }
    val fields = givenFields.take(MAX_FIELDS).mapNotNull { element ->
        val f = element.asObject() ?: return@mapNotNull null
        val label = text(f["label"] ?: f["name"]) ?: return@mapNotNull null
        val value = text(f["value"]) ?: ""
        ReplyCard.Field(
            label = label.take(60),
            value = value.take(4000),
            long = bool(f["long"]) ?: (value.length > 60 || value.contains("\n")),
        )
    }
    val title = text(body["title"]) ?: return null
    if (fields.isEmpty()) return null
    return ReplyCard.Review(
        title = title.take(120),
        action = text(body["action"])?.take(24) ?: "Do It",
        fields = fields,
        note = text(body["note"])?.take(300),
        kind = ReplyCard.Review.Kind.fromLenient(text(body["kind"])),
        subtitle = text(body["subtitle"])?.take(80),
        draft = draft,
    )
}

internal fun planCard(body: JsonObject): ReplyCard.Plan? {
    val title = text(body["title"] ?: body["doing"] ?: body["what"]) ?: return null
    val actions = (body["actions"].asArray() ?: body["options"].asArray()).orEmpty()
        .take(8).mapNotNull { element ->
            val a = element.asObject() ?: return@mapNotNull null
            val name = text(a["title"] ?: a["name"] ?: a["label"]) ?: return@mapNotNull null
            val request = text(a["request"] ?: a["do"] ?: a["prompt"]) ?: name
            val whenText = text(a["when"] ?: a["at"])?.takeIf { it.lowercase() != "now" }
            val at = whenText?.let { agendaWhen(it) }?.takeIf { !it.allDay }?.date
            ReplyCard.Plan.Action(
                title = name.take(80),
                why = text(a["why"] ?: a["detail"])?.take(140),
                at = at,
                when_ = if (at == null) null else whenText,
                request = request.take(600),
                picked = bool(a["picked"]) ?: false,
            )
        }
    if (actions.size < 2) return null
    return ReplyCard.Plan(
        title = title.take(120),
        subtitle = text(body["subtitle"])?.take(80),
        note = text(body["note"])?.take(300),
        actions = actions,
    )
}

internal fun choiceCard(body: JsonObject): ReplyCard.Choice? {
    val options = (body["options"].asArray()).orEmpty().take(MAX_OPTIONS).mapNotNull { element ->
        element.asString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            return@mapNotNull ReplyCard.Option(title = it.take(120))
        }
        val o = element.asObject() ?: return@mapNotNull null
        val title = text(o["title"] ?: o["name"] ?: o["label"]) ?: return@mapNotNull null
        ReplyCard.Option(
            title = title.take(120),
            detail = text(o["detail"] ?: o["description"])?.take(200),
            image = text(o["image"])?.takeIf { it.startsWith("https://", ignoreCase = true) },
        )
    }
    if (options.size < 2) return null
    return ReplyCard.Choice(
        title = text(body["title"])?.take(120),
        options = options,
        multiple = bool(body["multiple"]) ?: false,
    )
}

internal fun checklistCard(body: JsonObject): ReplyCard.Checklist? {
    fun item(element: JsonElement, section: String?): ReplyCard.Checklist.Item? {
        element.asString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            return ReplyCard.Checklist.Item(text = it.take(200), done = false, section = section)
        }
        val obj = element.asObject() ?: return null
        val itemText = text(obj["text"] ?: obj["title"]) ?: return null
        return ReplyCard.Checklist.Item(
            text = itemText.take(200),
            done = bool(obj["done"]) ?: false,
            section = text(obj["section"] ?: obj["group"])?.take(60) ?: section,
            note = text(obj["note"])?.take(40),
        )
    }
    var items = (body["items"].asArray()).orEmpty().mapNotNull { item(it, null) }.toMutableList()
    for (group in (body["sections"].asArray() ?: body["groups"].asArray()).orEmpty()) {
        val obj = group.asObject() ?: continue
        val groupTitle = text(obj["title"] ?: obj["name"])?.take(60)
        items += (obj["items"].asArray()).orEmpty().mapNotNull { item(it, groupTitle) }
    }
    items = items.take(MAX_ITEMS).toMutableList()
    if (items.isEmpty()) return null
    val emoji = text(body["emoji"])?.let { written ->
        val first = written.firstOrNull() ?: return@let null
        if (Character.getType(first) == Character.OTHER_SYMBOL.toInt() || first.code > 0x2000) first.toString() else null
    }
    return ReplyCard.Checklist(
        title = text(body["title"])?.take(120) ?: "List",
        items = items,
        emoji = emoji,
        subtitle = text(body["subtitle"])?.take(80),
        verb = text(body["verb"])?.take(24),
    )
}

internal fun formCard(body: JsonObject): ReplyCard.Form? {
    val fields = (body["fields"].asArray()).orEmpty().take(MAX_FIELDS).mapNotNull { element ->
        val f = element.asObject() ?: return@mapNotNull null
        val label = text(f["label"] ?: f["name"]) ?: return@mapNotNull null
        val options = (f["options"].asArray()).orEmpty().mapNotNull { text(it) }
            .take(MAX_OPTIONS).map { it.take(80) }
        var kind = ReplyCard.Form.Entry.Kind.entries.firstOrNull {
            it.name.lowercase() == (text(f["kind"] ?: f["type"]) ?: "").lowercase()
        } ?: ReplyCard.Form.Entry.Kind.TEXT
        if (kind == ReplyCard.Form.Entry.Kind.CHOICE && options.isEmpty()) kind = ReplyCard.Form.Entry.Kind.TEXT
        ReplyCard.Form.Entry(
            label = label.take(60),
            kind = kind,
            value = text(f["value"])?.take(2000) ?: "",
            options = options,
            required = bool(f["required"]) ?: false,
        )
    }
    val title = text(body["title"]) ?: return null
    if (fields.isEmpty()) return null
    return ReplyCard.Form(
        title = title.take(120),
        action = text(body["action"])?.take(24) ?: "Send",
        fields = fields,
    )
}

// MARK: - La clé d'une carte et si elle se répond (`key`, `answerable`)

/** Une carte se répond-elle (ses puces, ses contrôles, son bouton) ? */
val ReplyCard.answerable: Boolean
    get() = when (this) {
        is ReplyCard.Review, is ReplyCard.Choice, is ReplyCard.Checklist, is ReplyCard.Form,
        is ReplyCard.Plan, is ReplyCard.Purchase, is ReplyCard.Home, is ReplyCard.Reminder,
        is ReplyCard.Scores, is ReplyCard.Recipe, is ReplyCard.Delivery, is ReplyCard.Trip,
        is ReplyCard.Shows, is ReplyCard.Quotes,
        -> true
        is ReplyCard.Map, is ReplyCard.Places, is ReplyCard.Weather, is ReplyCard.Clock,
        is ReplyCard.Agenda, is ReplyCard.KeyAsk, is ReplyCard.Comparison, is ReplyCard.Conversion,
        is ReplyCard.Inbox,
        -> false
    }

/**
 * Sa clé : la même en direct et quand la conversation est relue (depuis ce qu'elle dit), pour
 * qu'une réponse, ici ou dans la note de la transcription, la retrouve. FNV-1a sur le texte
 * « type|champ|… », en base 36 — le calcul exact de la référence.
 */
val ReplyCard.key: String
    get() {
        val said: String = when (this) {
            is ReplyCard.Review -> "review|" + title + "|" + fields.joinToString("|") { it.label }
            is ReplyCard.Choice -> "choice|" + (title ?: "") + "|" + options.joinToString("|") { it.title }
            is ReplyCard.Checklist -> "checklist|" + title + "|" + items.joinToString("|") { it.text }
            is ReplyCard.Form -> "form|" + title + "|" + fields.joinToString("|") { it.label }
            is ReplyCard.Plan -> "plan|" + title + "|" + actions.joinToString("|") { it.title }
            is ReplyCard.Purchase -> "purchase|" + (title ?: "") + "|" + items.joinToString("|") { it.name }
            is ReplyCard.Home -> "home|" + (title ?: "") + "|" + devices.joinToString("|") { it.entity ?: it.name }
            is ReplyCard.Reminder -> "reminder|" + title + "|" + (id ?: "") + "|" +
                (at?.let { wholeFigures(it / 1000.0) } ?: when_ ?: "")
            is ReplyCard.Scores -> "score|" + games.joinToString("|") { game ->
                game.away.name + "@" + game.home.name + "|" + (game.start?.let { wholeFigures(it / 1000.0) } ?: "")
            }
            is ReplyCard.Recipe -> "recipe|" + title + "|" + (url ?: "") + "|" + ingredients.joinToString("|") { it.name }
            is ReplyCard.Delivery -> "delivery|" + (carrier ?: "") + "|" + (tracking ?: "") + "|" + (title ?: "")
            is ReplyCard.Trip -> "flight|" + legs.joinToString("|") { leg ->
                listOf(
                    leg.number ?: "",
                    leg.from.code ?: leg.from.city ?: "",
                    leg.departs?.let { wholeFigures(it.date / 1000.0) } ?: "",
                ).joinToString("|")
            }
            is ReplyCard.Shows -> "show|" + (title ?: "") + "|" + items.joinToString("|") { item ->
                item.name + (item.year?.let { " $it" } ?: "")
            }
            is ReplyCard.Quotes -> "stock|" + items.joinToString("|") { it.symbol } + "|" +
                (items.firstOrNull()?.asOf?.let { wholeFigures(it / 1000.0) } ?: "")
            else -> return ""
        }
        var hash = 0xcbf29ce484222325uL
        for (byte in said.toByteArray(Charsets.UTF_8)) {
            hash = (hash xor (byte.toInt() and 0xFF).toULong()) * 0x100000001b3uL
        }
        return hash.toString(36)
    }

// MARK: - Les unités d'une conversion

/**
 * Une unité comme les gens l'écrivent, ramenée à sa sorte et à son facteur vers l'unité de base
 * de sa sorte — la table de la référence (`Conversion.unit`), Foundation remplacée par des
 * facteurs. Les températures portent un décalage ; le L/100 km est l'inverse du mpg.
 */
class ConversionUnit private constructor(
    val kind: Kind,
    val symbol: String,
    private val factor: Double,
    private val offset: Double = 0.0,
    private val reciprocal: Double? = null,
) {
    enum class Kind { LENGTH, MASS, VOLUME, TEMPERATURE, SPEED, AREA, DURATION, ENERGY, PRESSURE, FUEL, STORAGE }

    fun toBase(value: Double): Double {
        reciprocal?.let { return if (value != 0.0) it / value else Double.POSITIVE_INFINITY }
        return (value + offset) * factor
    }

    fun fromBase(value: Double): Double {
        reciprocal?.let { return if (value != 0.0) it / value else Double.POSITIVE_INFINITY }
        return value / factor - offset
    }

    companion object {
        private fun u(kind: Kind, symbol: String, factor: Double, offset: Double = 0.0, reciprocal: Double? = null) =
            ConversionUnit(kind, symbol, factor, offset, reciprocal)

        private val TABLE: Map<String, ConversionUnit> = buildMap {
            fun put(unit: ConversionUnit, vararg names: String) {
                for (name in names) put(name, unit)
            }
            // Longueur (base : le mètre)
            put(u(Kind.LENGTH, "m", 1.0), "m", "meter", "meters", "metre", "metres")
            put(u(Kind.LENGTH, "km", 1000.0), "km", "kms", "kilometer", "kilometers", "kilometre", "kilometres")
            put(u(Kind.LENGTH, "cm", 0.01), "cm", "centimeter", "centimeters", "centimetre", "centimetres")
            put(u(Kind.LENGTH, "mm", 0.001), "mm", "millimeter", "millimeters", "millimetre", "millimetres")
            put(u(Kind.LENGTH, "mi", 1609.344), "mi", "mile", "miles")
            put(u(Kind.LENGTH, "yd", 0.9144), "yd", "yds", "yard", "yards")
            put(u(Kind.LENGTH, "ft", 0.3048), "ft", "foot", "feet", "'")
            put(u(Kind.LENGTH, "in", 0.0254), "in", "inch", "inches", "\"")
            put(u(Kind.LENGTH, "nmi", 1852.0), "nmi", "nautical mile", "nautical miles")
            // Masse (base : le gramme)
            put(u(Kind.MASS, "g", 1.0), "g", "gram", "grams", "gramme", "grammes")
            put(u(Kind.MASS, "kg", 1000.0), "kg", "kgs", "kilo", "kilos", "kilogram", "kilograms")
            put(u(Kind.MASS, "mg", 0.001), "mg", "milligram", "milligrams")
            put(u(Kind.MASS, "lb", 453.59237), "lb", "lbs", "pound", "pounds")
            put(u(Kind.MASS, "oz", 28.349523125), "oz", "ounce", "ounces")
            put(u(Kind.MASS, "st", 6350.29318), "st", "stone", "stones")
            put(u(Kind.MASS, "t", 1e6), "t", "tonne", "tonnes", "metric ton", "metric tons")
            put(u(Kind.MASS, "tons", 907184.74), "ton", "tons", "short ton", "short tons")
            // Volume (base : le millilitre)
            put(u(Kind.VOLUME, "ml", 1.0), "ml", "milliliter", "milliliters", "millilitre", "millilitres")
            put(u(Kind.VOLUME, "L", 1000.0), "l", "liter", "liters", "litre", "litres")
            put(u(Kind.VOLUME, "cl", 10.0), "cl", "centiliter", "centiliters", "centilitre", "centilitres")
            put(u(Kind.VOLUME, "dl", 100.0), "dl", "deciliter", "deciliters", "decilitre", "decilitres")
            put(u(Kind.VOLUME, "cups", 236.5882365), "cup", "cups")
            put(u(Kind.VOLUME, "tbsp", 14.7867648), "tbsp", "tablespoon", "tablespoons")
            put(u(Kind.VOLUME, "tsp", 4.928921594), "tsp", "teaspoon", "teaspoons")
            put(u(Kind.VOLUME, "fl oz", 29.5735296), "fl oz", "floz", "fluid ounce", "fluid ounces")
            put(u(Kind.VOLUME, "pt", 473.176473), "pt", "pint", "pints")
            put(u(Kind.VOLUME, "qt", 946.352946), "qt", "quart", "quarts")
            put(u(Kind.VOLUME, "gal", 3785.411784), "gal", "gallon", "gallons", "us gallon", "us gallons")
            put(u(Kind.VOLUME, "imp gal", 4546.09), "imperial gallon", "imperial gallons", "uk gallon", "uk gallons")
            put(u(Kind.VOLUME, "m³", 1e6), "m3", "cubic meter", "cubic meters", "cubic metre", "cubic metres")
            // Température (base : le degré Celsius)
            put(u(Kind.TEMPERATURE, "°C", 1.0), "c", "°c", "celsius", "°celsius", "centigrade")
            put(u(Kind.TEMPERATURE, "°F", 5.0 / 9.0, offset = -32.0), "f", "°f", "fahrenheit", "°fahrenheit")
            put(u(Kind.TEMPERATURE, "K", 1.0, offset = -273.15), "k", "kelvin", "kelvins")
            // Vitesse (base : le km/h)
            put(u(Kind.SPEED, "km/h", 1.0), "km/h", "kmh", "kph", "kmph", "kilometers per hour", "kilometres per hour")
            put(u(Kind.SPEED, "mph", 1.609344), "mph", "mi/h", "miles per hour")
            put(u(Kind.SPEED, "m/s", 3.6), "m/s", "meters per second", "metres per second")
            put(u(Kind.SPEED, "kn", 1.852), "kn", "kt", "kts", "knot", "knots")
            // Surface (base : le m²)
            put(u(Kind.AREA, "m²", 1.0), "m2", "sq m", "sqm", "sq meters", "sq metres")
            put(u(Kind.AREA, "km²", 1e6), "km2", "sq km", "sq kilometers", "sq kilometres")
            put(u(Kind.AREA, "sq ft", 0.09290304), "ft2", "sq ft", "sqft", "sq feet", "sq foot")
            put(u(Kind.AREA, "sq mi", 2589988.11), "mi2", "sq mi", "sq miles")
            put(u(Kind.AREA, "acres", 4046.8564224), "acre", "acres", "ac")
            put(u(Kind.AREA, "ha", 10000.0), "ha", "hectare", "hectares")
            // Durée (base : la seconde)
            put(u(Kind.DURATION, "s", 1.0), "s", "sec", "secs", "second", "seconds")
            put(u(Kind.DURATION, "min", 60.0), "min", "mins", "minute", "minutes")
            put(u(Kind.DURATION, "h", 3600.0), "h", "hr", "hrs", "hour", "hours")
            // Énergie (base : la kilocalorie)
            put(u(Kind.ENERGY, "kcal", 1.0), "kcal", "calorie", "calories", "cal", "kilocalorie", "kilocalories")
            put(u(Kind.ENERGY, "kJ", 1000.0 / 4184.0), "kj", "kilojoule", "kilojoules")
            put(u(Kind.ENERGY, "J", 1.0 / 4184.0), "j", "joule", "joules")
            put(u(Kind.ENERGY, "kWh", 3600000.0 / 4184.0), "kwh", "kilowatt hour", "kilowatt hours", "kilowatt-hour", "kilowatt-hours")
            // Pression (base : le kPa)
            put(u(Kind.PRESSURE, "psi", 6.894757), "psi")
            put(u(Kind.PRESSURE, "bar", 100.0), "bar", "bars")
            put(u(Kind.PRESSURE, "kPa", 1.0), "kpa", "kilopascal", "kilopascals")
            put(u(Kind.PRESSURE, "hPa", 0.1), "hpa", "hectopascal", "hectopascals", "mbar", "millibar", "millibars")
            put(u(Kind.PRESSURE, "inHg", 3.386389), "inhg", "in hg", "inches of mercury")
            put(u(Kind.PRESSURE, "mmHg", 0.133322), "mmhg", "mm hg")
            // Carburant (base : le mpg américain ; le L/100 km en est l'inverse)
            put(u(Kind.FUEL, "mpg", 1.0), "mpg", "miles per gallon", "mpg us")
            put(u(Kind.FUEL, "mpg (UK)", 1.0 / 1.20095), "mpg uk", "mpg imperial", "miles per imperial gallon")
            put(
                u(Kind.FUEL, "L/100 km", 1.0, reciprocal = 235.214583),
                "l/100km", "l/100 km", "liters per 100 km", "litres per 100 km",
                "liters per 100 kilometers", "litres per 100 kilometres",
            )
            // Stockage (base : l'octet)
            put(u(Kind.STORAGE, "KB", 1000.0), "kb", "kilobyte", "kilobytes")
            put(u(Kind.STORAGE, "MB", 1e6), "mb", "megabyte", "megabytes")
            put(u(Kind.STORAGE, "GB", 1e9), "gb", "gigabyte", "gigabytes")
            put(u(Kind.STORAGE, "TB", 1e12), "tb", "terabyte", "terabytes")
            put(u(Kind.STORAGE, "KiB", 1024.0), "kib", "kibibyte", "kibibytes")
            put(u(Kind.STORAGE, "MiB", 1048576.0), "mib", "mebibyte", "mebibytes")
            put(u(Kind.STORAGE, "GiB", 1073741824.0), "gib", "gibibyte", "gibibytes")
        }

        /** Une unité comme les gens l'écrivent (« mi », « miles », « °F », « km/h », « fl oz »). */
        fun of(written: String): ConversionUnit? {
            val key = written.lowercase()
                .replace("degrees ", "°").replace("degree ", "°")
                .replace("square ", "sq ").replace("²", "2").replace("³", "3")
                .trim { it.isWhitespace() || it == '.' }
            return TABLE[key]
        }
    }
}
