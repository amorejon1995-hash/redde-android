package com.onyx.app.data.local

import android.content.Context
import com.onyx.app.data.model.HeldNote
import com.onyx.app.data.model.NoteLevels
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * **How notifications come, kept on this phone (R6)**: the level chosen for
 * each group of notes and the summary times (`NoteLevels`, the reference's
 * JSON shape), and the notes held for the next summary — what waited, so the
 * summary's own notification can say what it was. Held notes are the push
 * service's to write and the summary worker's to read and clear.
 */
class NoteLevelsStore(private val text: TextStore) {

    constructor(context: Context) : this(PreferencesTextStore(context, PREFERENCES))

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun levels(scope: String): NoteLevels =
        NoteLevels.fromText(text.get("levels:$scope") ?: "")

    fun saveLevels(scope: String, levels: NoteLevels) =
        text.put("levels:$scope", levels.text)

    /** A note held for the summary (the newest fifty kept, as the reference keeps). */
    fun hold(scope: String, note: HeldNote) {
        val next = (held(scope) + note).takeLast(50)
        text.put("held:$scope", buildJsonArray {
            next.forEach { held ->
                add(buildJsonObject {
                    put("kind", held.kind.wire); put("title", held.title); put("at", held.atMillis)
                })
            }
        }.toString())
    }

    fun held(scope: String): List<HeldNote> {
        val raw = text.get("held:$scope") ?: return emptyList()
        val rows = runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull() ?: return emptyList()
        return rows.mapNotNull { row ->
            val obj = row as? JsonObject ?: return@mapNotNull null
            val kind = HeldNote.Kind.fromWire(obj.str("kind")) ?: return@mapNotNull null
            HeldNote(kind, obj.str("title") ?: "", obj.long("at") ?: 0L)
        }
    }

    fun clearHeld(scope: String) = text.put("held:$scope", "[]")

    /** Every scope that has held notes (the summary worker serves them all). */
    fun heldScopes(): List<String> {
        val raw = text.get("held-scopes") ?: return emptyList()
        return runCatching { json.parseToJsonElement(raw).jsonArray }.getOrNull()
            ?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
    }

    fun noteScope(scope: String) {
        val next = (heldScopes() + scope).distinct()
        text.put("held-scopes", buildJsonArray { next.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }.toString())
    }

    companion object {
        const val PREFERENCES: String = "onyx_note_levels"
    }
}

private fun JsonObject.str(key: String): String? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

private fun JsonObject.long(key: String): Long? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull
