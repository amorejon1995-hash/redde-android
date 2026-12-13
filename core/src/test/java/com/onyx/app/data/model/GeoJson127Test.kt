package com.onyx.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.3.127 — GeoJSON blocks drawn as maps (upstream `d23253a`): points are
 * pins, lines and polygons are shapes, a `"route"` collection is a trip with
 * its stops in order, and what can't be drawn stays code.
 */
class GeoJson127Test {

    @Test
    fun `a feature collection of points becomes pins with their properties`() {
        val map = GeoJson.map(
            """
            {"type":"FeatureCollection","title":"Coffee","features":[
              {"type":"Feature","properties":{"name":"Café A","address":"1 Main St","description":"Good espresso","phone":"555","url":"https://a.example"},
               "geometry":{"type":"Point","coordinates":[-80.1,26.1]}},
              {"type":"Feature","properties":{},"geometry":{"type":"Point","coordinates":[-80.2,26.2]}}
            ]}
            """.trimIndent(),
        )!!
        assertEquals("Coffee", map.title)
        assertEquals(2, map.places.size)
        assertEquals("Café A", map.places[0].name)
        assertEquals("1 Main St", map.places[0].address)
        assertEquals("Good espresso", map.places[0].note)
        assertEquals(26.1, map.places[0].latitude!!, 0.0001)
        assertEquals(-80.1, map.places[0].longitude!!, 0.0001)
        assertEquals("Place 2", map.places[1].name)
        assertTrue(map.shapes.isEmpty())
        assertNull(map.route)
    }

    @Test
    fun `lines and polygons become shapes, points keep lat lon order in shapes`() {
        val map = GeoJson.map(
            """
            {"type":"FeatureCollection","features":[
              {"type":"Feature","properties":{"name":"Walk"},"geometry":{"type":"LineString","coordinates":[[-80.0,26.0],[-80.1,26.1]]}},
              {"type":"Feature","properties":{"name":"Yard"},"geometry":{"type":"Polygon","coordinates":[[[-80.0,26.0],[-80.1,26.0],[-80.1,26.1],[-80.0,26.0]]]}}
            ]}
            """.trimIndent(),
        )!!
        assertEquals(2, map.shapes.size)
        assertEquals(ReplyCard.MapShape.Kind.LINE, map.shapes[0].kind)
        assertEquals(listOf(26.0, -80.0), map.shapes[0].points[0])
        assertEquals(ReplyCard.MapShape.Kind.AREA, map.shapes[1].kind)
        assertEquals(4, map.shapes[1].points.size)
    }

    @Test
    fun `a route collection makes its points the stops in order`() {
        val map = GeoJson.map(
            """
            {"type":"FeatureCollection","route":"driving","features":[
              {"type":"Feature","properties":{"name":"Home"},"geometry":{"type":"Point","coordinates":[-80.0,26.0]}},
              {"type":"Feature","properties":{"name":"Bakery"},"geometry":{"type":"Point","coordinates":[-80.05,26.05]}},
              {"type":"Feature","properties":{"name":"Office"},"geometry":{"type":"Point","coordinates":[-80.1,26.1]}}
            ]}
            """.trimIndent(),
        )!!
        val route = map.route!!
        assertEquals("Home", route.from?.name)
        assertEquals("Office", route.to.name)
        assertEquals(listOf("Bakery"), route.via.map { it.name })
        assertEquals(ReplyCard.Route.Mode.DRIVING, route.mode)
        assertTrue(map.places.isEmpty())
    }

    @Test
    fun `a bare geometry and a feature with no geometry both read`() {
        val bare = GeoJson.map("""{"type":"Point","coordinates":[2.35,48.85]}""")!!
        assertEquals(1, bare.places.size)
        val byAddress = GeoJson.map(
            """{"type":"Feature","properties":{"name":"Museum","address":"1 Rue X"},"geometry":null}""",
        )!!
        assertEquals("Museum", byAddress.places[0].name)
        assertNull(byAddress.places[0].latitude)
    }

    @Test
    fun `what is not drawable stays code`() {
        assertNull(GeoJson.map("""{"type":"Banana","features":[]}"""))
        assertNull(GeoJson.map("""{"type":"FeatureCollection","features":[]}"""))
        assertNull(GeoJson.map("not json"))
        assertNull(GeoJson.map("""{"type":"FeatureCollection","route":"flying","features":[{"type":"Feature","properties":{"name":"A"},"geometry":{"type":"Point","coordinates":[0,0]}}]}""")?.route)
    }

    @Test
    fun `a non http url is dropped and long notes are cut`() {
        val map = GeoJson.map(
            """{"type":"Feature","properties":{"name":"X","url":"javascript:alert(1)","description":"${"y".repeat(400)}"},"geometry":{"type":"Point","coordinates":[0,0]}}""",
        )!!
        assertNull(map.places[0].url)
        assertEquals(300, map.places[0].note!!.length)
    }
}
