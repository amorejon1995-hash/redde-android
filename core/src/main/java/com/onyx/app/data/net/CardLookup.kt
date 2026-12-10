package com.onyx.app.data.net

import com.onyx.app.data.model.ReplyCard
import com.onyx.app.data.model.ReplyCards
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Les cartes météo et heure **remplies par le téléphone**, là où la réponse du plugin ne les
 * a pas remplies : un plugin d'avant 1.7.0, ou une réponse qui n'a pas pu être lue.
 *
 * Miroir de `CardLookup` de la référence : le lieu est cherché (ici par le géocodage
 * d'Open-Meteo — MapKit est le service d'iOS, il n'existe pas sur Android — qui donne aussi
 * son fuseau), sa prévision est demandée à Open-Meteo par coordonnées, **le même service que
 * le plugin interroge**, pour que la carte et ce que l'agent a dit concordent. Seulement pour
 * une réponse qui arrive (`ChatViewModel.fillCards`) : une carte relue plus tard garde ce
 * avec quoi elle a été enregistrée, sa météo étant celle de ce jour-là.
 *
 * [find] et [fetch] sont injectés : le réseau par défaut, des doubles en test.
 */
class CardLookup(
    private val find: suspend (String) -> Found?,
    private val fetch: suspend (String) -> String?,
) {

    /** Un lieu trouvé : où il est, et son fuseau quand le géocodage le donne. */
    data class Found(val latitude: Double, val longitude: Double, val timeZone: String? = null)

    /** Les prévisions gardées dix minutes, par lieu et unité ; les fuseaux, sans date. */
    private val forecasts = mutableMapOf<String, Pair<Long, ReplyCard.Weather>>()
    private val zones = mutableMapOf<String, String>()

    /** Les cartes, chacune de météo et d'heure remplie quand elle peut l'être ; le reste tel quel. */
    suspend fun fill(cards: List<ReplyCard>): List<ReplyCard> {
        if (cards.none(::needsLookup)) return cards
        return cards.map { card ->
            when {
                card is ReplyCard.Weather && needsLookup(card) -> forecast(card) ?: card
                card is ReplyCard.Clock && needsLookup(card) ->
                    card.place?.let { place -> zoneOf(place)?.let { card.copy(timeZone = it) } } ?: card

                else -> card
            }
        }
    }

    private suspend fun forecast(card: ReplyCard.Weather): ReplyCard.Weather? {
        val key = key(card.place) + "|" + card.units
        forecasts[key]?.let { (at, weather) ->
            if (System.currentTimeMillis() - at < CACHE_MS) return weather
        }
        val found = find(card.place) ?: return null
        val body = fetch(OpenMeteo.forecastUrl(found.latitude, found.longitude, card.units)) ?: return null
        val json = runCatching { Json.parseToJsonElement(body) }.getOrNull() ?: return null
        val weather = OpenMeteo.weather(json, place = card.place, units = card.units) ?: return null
        forecasts[key] = System.currentTimeMillis() to weather
        return weather
    }

    private suspend fun zoneOf(place: String): String? {
        zones[key(place)]?.let { return it }
        val zone = find(place)?.timeZone ?: return null
        zones[key(place)] = zone
        return zone
    }

    companion object {
        private const val CACHE_MS = 600_000L

        /** La clé d'un lieu : minuscules, espaces resserrés — la même pour la météo et le fuseau. */
        private fun key(place: String): String =
            place.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

        /**
         * Une carte attend-elle le téléphone ? Une météo dont la source n'est pas celle de la
         * recherche (`Open-Meteo.com` — celle que le plugin remplit lui-même), et une heure
         * dont le fuseau manque alors que le lieu est nommé.
         */
        fun needsLookup(card: ReplyCard): Boolean = when (card) {
            is ReplyCard.Weather -> card.source != ReplyCards.lookedUpSource
            is ReplyCard.Clock -> card.timeZone == null && card.place != null
            else -> false
        }

        /** L'instance du processus : géocodage et prévisions chez Open-Meteo, sans clé. */
        val shared: CardLookup by lazy {
            CardLookup(
                find = { place -> OpenMeteo.geocode(place, ::network) },
                fetch = ::network,
            )
        }

        private val http = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

        /** Un GET qui ne rend le corps qu'en 200 ; `null` sinon, et sur toute panne. */
        private suspend fun network(url: String): String? = withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                    if (response.isSuccessful) response.body?.string() else null
                }
            }.getOrNull()
        }
    }
}

/**
 * La prévision d'Open-Meteo (api.open-meteo.com, gratuite sans clé ; données CC BY 4.0) comme
 * carte météo : maintenant, les 12 prochaines heures (avec leurs rafales), 7 jours, et l'heure
 * du relevé. Le `forecast.py` du plugin la lit de la même façon. Miroir de l'`OpenMeteo` de la
 * référence.
 */
object OpenMeteo {

    /** L'adresse du géocodage : le premier lieu trouvé pour ce nom, avec son fuseau. */
    fun geocodeUrl(place: String): String =
        "https://geocoding-api.open-meteo.com/v1/search?name=" +
            URLEncoder.encode(place, "UTF-8") + "&count=1&format=json"

    /** Le premier résultat du géocodage, ou `null` : ses coordonnées et son fuseau IANA. */
    fun parseGeocode(json: JsonElement): CardLookup.Found? {
        val first = ((json as? JsonObject)?.get("results") as? JsonArray)?.firstOrNull() as? JsonObject
            ?: return null
        val latitude = number(first["latitude"]) ?: return null
        val longitude = number(first["longitude"]) ?: return null
        return CardLookup.Found(
            latitude = latitude,
            longitude = longitude,
            timeZone = (first["timezone"] as? JsonPrimitive)?.contentOrNull,
        )
    }

    /** Le géocodage d'un lieu par le service, avec le [fetch] donné. */
    suspend fun geocode(place: String, fetch: suspend (String) -> String?): CardLookup.Found? {
        val body = fetch(geocodeUrl(place)) ?: return null
        val json = runCatching { Json.parseToJsonElement(body) }.getOrNull() ?: return null
        return parseGeocode(json)
    }

    /** L'adresse de la prévision pour ces coordonnées, dans ces unités. */
    fun forecastUrl(latitude: Double, longitude: Double, units: String): String {
        val round = { value: Double -> String.format(java.util.Locale.US, "%.3f", value) }
        val query = listOf(
            "latitude" to round(latitude),
            "longitude" to round(longitude),
            "current" to "temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,wind_direction_10m,is_day",
            "hourly" to "temperature_2m,weather_code,precipitation_probability,is_day,wind_gusts_10m",
            "daily" to "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max",
            "temperature_unit" to if (units == "F") "fahrenheit" else "celsius",
            "wind_speed_unit" to if (units == "F") "mph" else "kmh",
            "timezone" to "auto",
            "forecast_days" to "7",
            "forecast_hours" to "12",
        ).joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }
        return "https://api.open-meteo.com/v1/forecast?$query"
    }

    /** La réponse du service → la carte, ou `null` sans température actuelle lisible. */
    fun weather(json: JsonElement, place: String, units: String): ReplyCard.Weather? {
        val root = json as? JsonObject ?: return null
        val now = root["current"] as? JsonObject ?: return null
        val hourly = root["hourly"] as? JsonObject
        val daily = root["daily"] as? JsonObject
        val temperature = number(now["temperature_2m"]) ?: return null

        fun at(list: JsonObject?, field: String, index: Int): JsonElement? =
            ((list?.get(field) as? JsonArray)?.getOrNull(index))

        fun numberAt(list: JsonObject?, field: String, index: Int): Double? = number(at(list, field, index))

        fun percentAt(list: JsonObject?, field: String, index: Int): Int? =
            numberAt(list, field, index)?.roundToInt()?.coerceIn(0, 100)

        val wind = number(now["wind_speed_10m"])?.let { speed ->
            val measured = "${speed.roundToInt()} ${if (units == "F") "mph" else "km/h"}"
            listOf(measured, compass(number(now["wind_direction_10m"])))
                .filter { it.isNotEmpty() }
                .joinToString(" ")
        }
        val reading = ReplyCard.Weather.Now(
            temperature = temperature,
            condition = condition(number(now["weather_code"])),
            feelsLike = number(now["apparent_temperature"]),
            high = numberAt(daily, "temperature_2m_max", 0),
            low = numberAt(daily, "temperature_2m_min", 0),
            wind = wind,
            humidity = number(now["relative_humidity_2m"])?.roundToInt()?.coerceIn(0, 100),
            precipitation = percentAt(hourly, "precipitation_probability", 0),
            summary = null,
            night = number(now["is_day"])?.let { it == 0.0 },
        )
        val times = (hourly?.get("time") as? JsonArray).orEmpty()
        val hours = times.take(12).mapIndexedNotNull { index, element ->
            val time = (element as? JsonPrimitive)?.contentOrNull ?: return@mapIndexedNotNull null
            val hourTemperature = numberAt(hourly, "temperature_2m", index) ?: return@mapIndexedNotNull null
            ReplyCard.Weather.Hour(
                time = time,
                temperature = hourTemperature,
                condition = condition(numberAt(hourly, "weather_code", index)),
                precipitation = percentAt(hourly, "precipitation_probability", index),
                night = numberAt(hourly, "is_day", index)?.let { it == 0.0 },
                gusts = numberAt(hourly, "wind_gusts_10m", index),
            )
        }
        val dates = (daily?.get("time") as? JsonArray).orEmpty()
        val days = dates.take(7).mapIndexedNotNull { index, element ->
            val date = (element as? JsonPrimitive)?.contentOrNull ?: return@mapIndexedNotNull null
            val high = numberAt(daily, "temperature_2m_max", index) ?: return@mapIndexedNotNull null
            val low = numberAt(daily, "temperature_2m_min", index) ?: return@mapIndexedNotNull null
            ReplyCard.Weather.Day(
                date = date,
                high = high,
                low = low,
                condition = condition(numberAt(daily, "weather_code", index)),
                precipitation = percentAt(daily, "precipitation_probability_max", index),
            )
        }
        return ReplyCard.Weather(
            place = place,
            units = units,
            now = reading,
            hours = hours,
            days = days,
            source = ReplyCards.lookedUpSource,
            updated = stamp((now["time"] as? JsonPrimitive)?.contentOrNull, number(root["utc_offset_seconds"])),
        )
    }

    /** L'heure du relevé (« 2026-10-23T17:45 », celle du lieu) avec son décalage : « …:00-04:00 ». */
    fun stamp(time: String?, offsetSeconds: Double?): String? {
        if (time == null || time.length != 16 || offsetSeconds == null) return null
        val minutes = offsetSeconds.toInt() / 60
        val sign = if (minutes < 0) "-" else "+"
        val absolute = kotlin.math.abs(minutes)
        return time + String.format(java.util.Locale.US, ":00%s%02d:%02d", sign, absolute / 60, absolute % 60)
    }

    /** Un code météo WMO comme condition de la carte. */
    fun condition(code: Double?): ReplyCard.Condition = when (code?.toInt() ?: -1) {
        0, 1 -> ReplyCard.Condition.CLEAR
        2 -> ReplyCard.Condition.PARTLY_CLOUDY
        3 -> ReplyCard.Condition.CLOUDY
        45, 48 -> ReplyCard.Condition.FOG
        51, 53, 55 -> ReplyCard.Condition.DRIZZLE
        56, 57, 66, 67 -> ReplyCard.Condition.SLEET
        61, 63, 80, 81 -> ReplyCard.Condition.RAIN
        65, 82 -> ReplyCard.Condition.HEAVY_RAIN
        71, 73, 75, 77, 85, 86 -> ReplyCard.Condition.SNOW
        95, 96, 99 -> ReplyCard.Condition.THUNDERSTORM
        else -> ReplyCard.Condition.CLOUDY
    }

    /** La rose des vents en huit points, pour la direction du vent. */
    fun compass(degrees: Double?): String {
        if (degrees == null) return ""
        val points = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val normalized = ((degrees % 360.0) + 360.0) % 360.0
        return points[((normalized / 45.0) + 0.5).toInt() % 8]
    }

    private fun number(element: JsonElement?): Double? =
        (element as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
}
