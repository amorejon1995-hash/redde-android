package com.onyx.app.data.net

import com.onyx.app.data.model.ReplyCard
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **La météo et l'heure remplies par le téléphone** (`CardLookup`, miroir de la référence) :
 * seulement les cartes que la réponse du plugin n'a pas remplies, la prévision lue chez
 * Open-Meteo — le même service que le plugin — et le fuseau du lieu pour l'heure.
 * Réseau doublé : ce qui est interrogé, ce sont la décision et la lecture de la réponse.
 */
class CardLookupTest {

    private val forecastBody = """
        {
          "utc_offset_seconds": -18000,
          "current": {"time": "2026-12-09T20:45", "temperature_2m": 24.6,
            "apparent_temperature": 26.1, "relative_humidity_2m": 71, "weather_code": 2,
            "wind_speed_10m": 13.7, "wind_direction_10m": 90, "is_day": 0},
          "hourly": {"time": ["2026-12-09T20:00", "2026-12-09T21:00"],
            "temperature_2m": [24.6, 24.1], "weather_code": [2, 3],
            "precipitation_probability": [10, 20], "is_day": [0, 0],
            "wind_gusts_10m": [22.0, 25.5]},
          "daily": {"time": ["2026-12-09", "2026-12-10"], "weather_code": [2, 61],
            "temperature_2m_max": [28.0, 27.5], "temperature_2m_min": [22.0, 21.8],
            "precipitation_probability_max": [30, 60]}
        }
    """.trimIndent()

    private fun lookup() = CardLookup(
        find = { CardLookup.Found(26.19, -80.13, "America/New_York") },
        fetch = { url ->
            assertTrue("la prévision se demande à Open-Meteo : $url", url.contains("api.open-meteo.com"))
            forecastBody
        },
    )

    @Test
    fun `seules les cartes non remplies par le plugin attendent le telephone`() {
        assertTrue(CardLookup.needsLookup(ReplyCard.Weather(place = "Fort Lauderdale", units = "F")))
        assertFalse(
            CardLookup.needsLookup(
                ReplyCard.Weather(place = "Fort Lauderdale", units = "F", source = "Open-Meteo.com"),
            ),
        )
        assertTrue(CardLookup.needsLookup(ReplyCard.Clock(place = "Lisbon", timeZone = null)))
        assertFalse(CardLookup.needsLookup(ReplyCard.Clock(place = "Lisbon", timeZone = "Europe/Lisbon")))
        assertFalse(CardLookup.needsLookup(ReplyCard.Clock(place = null, timeZone = null)))
        assertFalse(
            CardLookup.needsLookup(
                ReplyCard.Places(title = null, places = listOf(ReplyCard.Place(name = "X"))),
            ),
        )
    }

    @Test
    fun `la meteo se remplit depuis la reponse du service`() = runBlocking {
        val filled = lookup().fill(listOf(ReplyCard.Weather(place = "Fort Lauderdale", units = "F")))
        val weather = filled.single() as ReplyCard.Weather
        assertEquals("Open-Meteo.com", weather.source)
        val now = weather.now!!
        assertEquals(24.6, now.temperature, 0.001)
        assertEquals(ReplyCard.Condition.PARTLY_CLOUDY, now.condition)
        assertEquals("14 mph E", now.wind)
        assertEquals(71, now.humidity)
        assertEquals(10, now.precipitation)
        assertEquals(true, now.night)
        assertEquals(28.0, now.high!!, 0.001)
        assertEquals(22.0, now.low!!, 0.001)
        assertEquals(2, weather.hours.size)
        assertEquals(25.5, weather.hours[1].gusts!!, 0.001)
        assertEquals(2, weather.days.size)
        assertEquals(ReplyCard.Condition.RAIN, weather.days[1].condition)
        assertEquals("2026-12-09T20:45:00-05:00", weather.updated)
    }

    @Test
    fun `l heure prend le fuseau du lieu, et le reste ne bouge pas`() = runBlocking {
        val places = ReplyCard.Places(title = null, places = listOf(ReplyCard.Place(name = "X")))
        val filled = lookup().fill(listOf(ReplyCard.Clock(place = "Fort Lauderdale"), places))
        assertEquals("America/New_York", (filled[0] as ReplyCard.Clock).timeZone)
        assertEquals(places, filled[1])
    }

    @Test
    fun `sans lieu trouve, la carte reste ce qu elle est`() = runBlocking {
        val lookup = CardLookup(find = { null }, fetch = { null })
        val card = ReplyCard.Weather(place = "Nulle part", units = "C")
        assertEquals(listOf(card), lookup.fill(listOf(card)))
    }
}
