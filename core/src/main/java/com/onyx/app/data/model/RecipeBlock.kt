package com.onyx.app.data.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Une recette de n'importe quel agent (1.3.127 ; port
 * d'`Echo/Models/RecipeBlock.swift`, amont `d52fbd8`) : un bloc ```recipe de
 * JSON dessiné comme la carte recette, avec ses parts, ses unités et son mode
 * cuisine, comme la carte `recipe` du plugin l'est sur Hermes. Les champs
 * propres de la carte (title, servings, ingredients, steps, source, url…), ou
 * le Recipe schema.org d'une page tel que trouvé (`recipeIngredient`,
 * `recipeInstructions`, `recipeYield` ; dans un `@graph` aussi).
 */
object RecipeBlock {
    /** La carte du bloc, ou `null` si le bloc n'est pas une recette lisible. */
    fun card(code: String): ReplyCard.Recipe? {
        val parsed = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(code)
        }.getOrNull() ?: return null
        var fields = recipeIn(parsed) ?: return null
        if (fields.containsKey("recipeIngredient") || fields.containsKey("recipeInstructions")) {
            fields = fromSchema(fields)
        }
        val withType = buildJsonObject {
            fields.forEach { (key, value) -> put(key, value) }
            put("type", "recipe")
        }
        return ReplyCards.card(withType) as? ReplyCard.Recipe
    }

    /** La recette dans ce qui a été écrit : elle-même, ou le seul Recipe d'une liste ou du `@graph` d'une page. */
    private fun recipeIn(value: JsonElement): JsonObject? {
        if (value is JsonObject) {
            (value["@graph"] as? JsonArray)?.let { graph ->
                for (element in graph) recipeIn(element)?.let { return it }
            }
            val kind = value["@type"]
            if (kind != null) {
                val kinds = (kind as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    ?: listOfNotNull((kind as? JsonPrimitive)?.contentOrNull)
                if (kinds.none { it.equals("Recipe", ignoreCase = true) }) return null
            }
            val type = (value["type"] as? JsonPrimitive)?.contentOrNull
            if (type != null && !type.equals("recipe", ignoreCase = true)) return null
            return value
        }
        if (value is JsonArray) {
            for (element in value) recipeIn(element)?.let { return it }
        }
        return null
    }

    /** Les noms de schema.org comme ceux de la carte. */
    private fun fromSchema(schema: JsonObject): JsonObject {
        val fields = schema.toMutableMap()
        schema["recipeIngredient"]?.let { fields["ingredients"] = it }
        val steps = mutableListOf<JsonElement>()
        fun add(value: JsonElement) {
            when {
                value is JsonPrimitive && value.isString -> steps += value
                value is JsonArray -> value.forEach(::add)
                value is JsonObject -> {
                    value["itemListElement"]?.let { add(it); return }
                    val text = (value["text"] as? JsonPrimitive)?.contentOrNull
                        ?: (value["name"] as? JsonPrimitive)?.contentOrNull
                    if (text != null) steps += JsonPrimitive(text)
                }
            }
        }
        schema["recipeInstructions"]?.let { add(it) }
        if (steps.isNotEmpty()) fields["steps"] = JsonArray(steps)
        schema["recipeYield"]?.let { yielded ->
            fields["servings"] = (yielded as? JsonArray)?.firstOrNull() ?: yielded
        }
        schema["image"]?.let { image ->
            val first = (image as? JsonArray)?.firstOrNull() ?: image
            val url = (first as? JsonPrimitive)?.contentOrNull
                ?: ((first as? JsonObject)?.get("url") as? JsonPrimitive)?.contentOrNull
            if (url != null) fields["image"] = JsonPrimitive(url)
        }
        if (!fields.containsKey("source")) {
            val author = (schema["author"] as? JsonArray)?.firstOrNull() ?: schema["author"]
            val name = ((schema["publisher"] as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull
                ?: ((author as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull
                ?: (author as? JsonPrimitive)?.contentOrNull
            if (name != null) fields["source"] = JsonPrimitive(name)
        }
        return JsonObject(fields)
    }
}
