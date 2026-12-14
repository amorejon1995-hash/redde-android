package com.onyx.app.data.local

import com.onyx.app.data.model.ReactArtifact
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * What a React component in a reply saves (`window.storage`, the calls Claude's
 * artifacts have): kept on this device for that component
 * ([ReactArtifact.storageSpace]), one file each, so a habit tracker still has
 * yesterday's ticks when the chat is opened again. Text values only, as
 * Claude's are; "shared" data is kept apart from the rest, though here both
 * are the person's own. Port of the reference's `ArtifactStorage` (1.3.127),
 * limits and answer shapes alike.
 */
class ArtifactStorage(private val folder: File) {

    private val cache = mutableMapOf<String, MutableMap<String, String>>()

    /**
     * A page's call, as its bridge sends it (`{op, key, value, shared, prefix}`),
     * and what goes back: Claude's shapes, JSON null for a key never set, or
     * `{error}`. [space] comes from the page the app drew — never from the page.
     */
    @Synchronized
    fun answer(body: JsonElement, space: String?): JsonElement {
        val call = body as? JsonObject ?: return error("Not a storage call.")
        val op = call["op"]?.jsonPrimitive?.contentOrNull ?: return error("Not a storage call.")
        val safe = space?.let { ReactArtifact.safeSpace(it) } ?: return error("Not a storage call.")
        val shared = (call["shared"] as? JsonPrimitive)?.booleanOrNull ?: false
        val data = load(safe)
        fun stored(key: String): String = (if (shared) "shared/" else "own/") + key
        return when (op) {
            "get" -> {
                val key = call["key"]?.jsonPrimitive?.contentOrNull ?: return error("No key.")
                val value = data[stored(key)] ?: return kotlinx.serialization.json.JsonNull
                buildJsonObject {
                    put("key", key)
                    put("value", value)
                    put("shared", shared)
                }
            }
            "set" -> {
                val key = call["key"]?.jsonPrimitive?.contentOrNull ?: return error("No key or value.")
                val value = call["value"]?.jsonPrimitive?.contentOrNull ?: return error("No key or value.")
                if (key.isEmpty() || key.length > KEY_LIMIT || key.contains("/") || key.contains("\\") ||
                    key.contains("'") || key.contains("\"")
                ) {
                    return error("Keys are up to $KEY_LIMIT characters, without slashes or quotes.")
                }
                if (value.toByteArray(Charsets.UTF_8).size > VALUE_LIMIT) {
                    return error("That's more than 5 MB to keep under one key.")
                }
                val previous = data[stored(key)]
                data[stored(key)] = value
                if (data.values.sumOf { it.toByteArray(Charsets.UTF_8).size } > SPACE_LIMIT) {
                    if (previous != null) data[stored(key)] = previous else data.remove(stored(key))
                    return error("This page has saved all it can (10 MB).")
                }
                save(data, safe)
                buildJsonObject {
                    put("key", key)
                    put("value", value)
                    put("shared", shared)
                }
            }
            "delete" -> {
                val key = call["key"]?.jsonPrimitive?.contentOrNull ?: return error("No key.")
                val deleted = data.remove(stored(key)) != null
                if (deleted) save(data, safe)
                buildJsonObject {
                    put("key", key)
                    put("deleted", deleted)
                    put("shared", shared)
                }
            }
            "list" -> {
                val prefix = call["prefix"]?.jsonPrimitive?.contentOrNull ?: ""
                val mine = if (shared) "shared/" else "own/"
                val keys = data.keys.filter { it.startsWith(mine + prefix) }
                    .map { it.drop(mine.length) }.sorted()
                buildJsonObject {
                    put("keys", JsonArray(keys.map { JsonPrimitive(it) }))
                    put("prefix", prefix)
                    put("shared", shared)
                }
            }
            else -> error("Unknown call $op.")
        }
    }

    private fun error(message: String): JsonObject = buildJsonObject { put("error", message) }

    private fun file(space: String): File = File(folder, "$space.json")

    private fun load(space: String): MutableMap<String, String> {
        cache[space]?.let { return it }
        val data = runCatching {
            val text = file(space).takeIf { it.exists() }?.readText() ?: return@runCatching mutableMapOf()
            val obj = Json.parseToJsonElement(text).jsonObject
            obj.mapValues { (_, value) -> value.jsonPrimitive.contentOrNull ?: "" }.toMutableMap()
        }.getOrDefault(mutableMapOf())
        cache[space] = data
        return data
    }

    private fun save(data: Map<String, String>, space: String) {
        cache[space] = data.toMutableMap()
        runCatching {
            folder.mkdirs()
            val obj = buildJsonObject { data.forEach { (key, value) -> put(key, value) } }
            val tmp = File(folder, "$space.json.tmp")
            tmp.writeText(obj.toString())
            tmp.renameTo(file(space))
        }
    }

    companion object {
        const val KEY_LIMIT = 200
        const val VALUE_LIMIT = 5 * 1024 * 1024
        const val SPACE_LIMIT = 10 * 1024 * 1024
    }
}
