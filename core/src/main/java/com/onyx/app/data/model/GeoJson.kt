package com.onyx.app.data.model

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Un bloc ```geojson dans une réponse, dessiné comme une carte (1.3.127 ; port
 * d'`Echo/Models/GeoJSONMap.swift`, amont `d23253a`). GitHub dessine ces blocs
 * comme des cartes, donc un agent connaît le format ; Redde le dessine comme sa
 * propre carte, depuis n'importe quel agent, sans plugin. Les points sont des
 * épingles (`properties.name`, `address`, `description`), les lignes et les
 * polygones sont tracés dessus. Une collection qui dit `"route": "driving"`
 * (ou walking, transit, cycling) est un trajet : ses points sont ses arrêts,
 * dans l'ordre. Ce qui ne peut pas se dessiner reste un bloc de code.
 */
object GeoJson {
    const val maxPlaces: Int = 25
    const val maxShapes: Int = 20
    const val maxPoints: Int = 2_000

    private val json = Json { ignoreUnknownKeys = true }

    /** La carte du bloc, ou `null` si le bloc n'est pas du GeoJSON dessinable. */
    fun map(code: String): ReplyCard.Map? {
        val root = runCatching { json.parseToJsonElement(code).jsonObject }.getOrNull() ?: return null
        val places = mutableListOf<ReplyCard.Place>()
        val shapes = mutableListOf<ReplyCard.MapShape>()

        fun point(value: JsonElement?): Pair<Double, Double>? {
            val pair = value as? JsonArray ?: return null
            if (pair.size < 2) return null
            val longitude = (pair[0] as? JsonPrimitive)?.doubleOrNull ?: return null
            val latitude = (pair[1] as? JsonPrimitive)?.doubleOrNull ?: return null
            if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
            return latitude to longitude
        }

        fun place(name: String, properties: JsonObject, at: Pair<Double, Double>?): ReplyCard.Place {
            val url = text(properties["url"] ?: properties["website"])?.takeIf {
                it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
            }
            return ReplyCard.Place(
                name = name.take(120),
                address = text(properties["address"]),
                latitude = at?.first,
                longitude = at?.second,
                category = text(properties["category"] ?: properties["kind"]),
                note = text(properties["description"] ?: properties["note"])?.take(300),
                phone = text(properties["phone"]),
                url = url,
            )
        }

        fun line(coordinates: JsonElement?, name: String?, kind: ReplyCard.MapShape.Kind) {
            val points = (coordinates as? JsonArray).orEmpty()
                .take(maxPoints).mapNotNull(::point)
            if (points.size < 2 || shapes.size >= maxShapes) return
            shapes += ReplyCard.MapShape(
                kind = kind,
                points = points.map { listOf(it.first, it.second) },
                name = name,
            )
        }

        fun add(properties: JsonObject, geometry: JsonObject?) {
            val name = text(properties["name"] ?: properties["title"] ?: properties["label"])
            if (geometry == null) {
                // Pas de géométrie : un lieu par son nom et son adresse, cherché sur le téléphone.
                if (name != null && places.size < maxPlaces) places += place(name, properties, null)
                return
            }
            val coordinates = geometry["coordinates"]
            when (text(geometry["type"])) {
                "Point" -> point(coordinates)?.let { at ->
                    if (places.size < maxPlaces) {
                        places += place(name ?: numbered(places.size), properties, at)
                    }
                }
                "MultiPoint" -> for (at in (coordinates as? JsonArray).orEmpty().mapNotNull(::point)) {
                    if (places.size < maxPlaces) {
                        places += place(name ?: numbered(places.size), properties, at)
                    }
                }
                "LineString" -> line(coordinates, name, ReplyCard.MapShape.Kind.LINE)
                "MultiLineString" -> for (part in (coordinates as? JsonArray).orEmpty()) {
                    line(part, name, ReplyCard.MapShape.Kind.LINE)
                }
                "Polygon" -> line(
                    (coordinates as? JsonArray)?.firstOrNull(), name, ReplyCard.MapShape.Kind.AREA,
                )
                "MultiPolygon" -> for (polygon in (coordinates as? JsonArray).orEmpty()) {
                    line((polygon as? JsonArray)?.firstOrNull(), name, ReplyCard.MapShape.Kind.AREA)
                }
                "GeometryCollection" -> for (part in (geometry["geometries"] as? JsonArray).orEmpty()) {
                    (part as? JsonObject)?.let { add(properties, it) }
                }
                else -> Unit
            }
        }

        when (text(root["type"])) {
            "FeatureCollection" -> for (feature in (root["features"] as? JsonArray).orEmpty()) {
                val body = feature as? JsonObject ?: continue
                add(
                    (body["properties"] as? JsonObject) ?: JsonObject(emptyMap()),
                    body["geometry"] as? JsonObject,
                )
            }
            "Feature" -> add(
                (root["properties"] as? JsonObject) ?: JsonObject(emptyMap()),
                root["geometry"] as? JsonObject,
            )
            "Point", "MultiPoint", "LineString", "MultiLineString", "Polygon", "MultiPolygon",
            "GeometryCollection" -> add(JsonObject(emptyMap()), root)
            else -> return null
        }
        if (places.isEmpty() && shapes.isEmpty()) return null

        val rootProperties = root["properties"] as? JsonObject
        val title = text(root["title"] ?: root["name"] ?: rootProperties?.get("title") ?: rootProperties?.get("name"))
        // Un trajet : ses points sont les arrêts, dans l'ordre, et les routes entre eux sont dessinées.
        val said = root["route"] ?: rootProperties?.get("route")
        val mode = (said as? JsonPrimitive)?.let { primitive ->
            val word = primitive.contentOrNull?.lowercase(Locale.US)
            if (word in setOf("driving", "walking", "transit", "cycling")) {
                ReplyCard.Route.Mode.fromLenient(word)
            } else {
                primitive.booleanOrNull?.takeIf { it }?.let { ReplyCard.Route.Mode.DRIVING }
            }
        }
        if (mode != null && places.size >= 2) {
            val stops = places.take(ReplyCards.maxStops + 2)
            val route = ReplyCard.Route(
                from = stops.first(),
                to = stops.last(),
                mode = mode,
                via = if (stops.size > 2) stops.subList(1, stops.size - 1) else emptyList(),
            )
            return ReplyCard.Map(title = title, places = emptyList(), route = route, shapes = shapes)
        }
        return ReplyCard.Map(title = title, places = places, route = null, shapes = shapes)
    }

    /** Une épingle sans nom propre. */
    private fun numbered(index: Int): String = "Place ${index + 1}"

    private fun text(value: JsonElement?): String? {
        val primitive = value as? JsonPrimitive ?: return null
        val said = primitive.contentOrNull ?: primitive.doubleOrNull?.toString()
        return said?.trim()?.takeIf { it.isNotEmpty() }
    }
}
