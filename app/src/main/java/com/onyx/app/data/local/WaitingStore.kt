package com.onyx.app.data.local

import android.content.Context
import com.onyx.app.data.model.Waiting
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
 * **What this phone keeps for Waiting on You (R6)**: the bot waits put away
 * with ✕ on this device (the reference keeps the same, per device: putting one
 * away never answers it, and its next step shows again), and the last listing
 * the page read — the snapshot the Home Screen widgets count from, since a
 * widget cannot ask the server itself.
 */
class WaitingStore(private val text: TextStore) {

    constructor(context: Context) : this(PreferencesTextStore(context, PREFERENCES))

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** The bot waits put away on this device for this connection (at most fifty kept). */
    fun dismissed(scope: String): Set<String> {
        val raw = text.get("waiting-dismissed:$scope") ?: return emptySet()
        return runCatching { json.parseToJsonElement(raw).jsonArray }
            .getOrNull()?.mapNotNull { it.jsonPrimitive.contentOrNull }?.toSet() ?: emptySet()
    }

    fun dismiss(scope: String, id: String) {
        val next = (dismissed(scope) + id).toList().takeLast(50)
        text.put("waiting-dismissed:$scope", buildJsonArray { next.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }.toString())
    }

    /** The listing as the page last read it, kept for the widgets. */
    fun keepListing(scope: String, listing: Waiting.Listing) {
        val snapshot = buildJsonObject {
            put("waits", buildJsonArray {
                listing.waits.forEach { wait ->
                    add(buildJsonObject {
                        put("id", wait.id); put("profile", wait.profile); put("title", wait.title)
                        put("word", wait.word); put("detail", wait.detail); put("at", wait.at)
                    })
                }
            })
            put("asks", buildJsonArray {
                listing.asks.orEmpty().forEach { ask ->
                    add(buildJsonObject {
                        put("id", ask.id); put("kind", ask.kind.wire); put("title", ask.title)
                        put("text", ask.text); put("session", ask.session)
                        put("since", ask.since); put("until", ask.until); put("profile", ask.profile)
                    })
                }
            })
            put("asksKnown", listing.asks != null)
        }
        text.put("waiting:$scope", snapshot.toString())
    }

    /** The kept listing, or null when the page has never read one on this connection. */
    fun listing(scope: String): Waiting.Listing? {
        val raw = text.get("waiting:$scope") ?: return null
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val waits = (root["waits"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { row ->
            val obj = row as? JsonObject ?: return@mapNotNull null
            Waiting.BotWait(
                id = obj.str("id") ?: return@mapNotNull null,
                profile = obj.str("profile") ?: "",
                title = obj.str("title") ?: return@mapNotNull null,
                word = obj.str("word") ?: "go",
                detail = obj.str("detail") ?: "",
                at = obj.long("at") ?: 0L,
            )
        } ?: return null
        val asksKnown = (root["asksKnown"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull == "true"
        val asks = if (!asksKnown) null else (root["asks"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { row ->
            val obj = row as? JsonObject ?: return@mapNotNull null
            val kind = Waiting.Ask.Kind.fromWire(obj.str("kind")) ?: return@mapNotNull null
            Waiting.Ask(
                id = obj.str("id") ?: return@mapNotNull null,
                kind = kind,
                title = obj.str("title"),
                text = obj.str("text") ?: "",
                session = obj.str("session") ?: return@mapNotNull null,
                since = obj.long("since") ?: 0L,
                until = obj.long("until") ?: 0L,
                profile = obj.str("profile"),
            )
        } ?: emptyList()
        return Waiting.Listing(waits, asks)
    }

    companion object {
        const val PREFERENCES: String = "onyx_waiting"
    }
}

private fun JsonObject.str(key: String): String? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

private fun JsonObject.long(key: String): Long? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull
