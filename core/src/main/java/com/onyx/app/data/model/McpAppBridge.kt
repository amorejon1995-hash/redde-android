package com.onyx.app.data.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/**
 * La moitié hôte du protocole MCP Apps pour un écran (1.3.127 ; port
 * d'`Echo/Services/McpAppBridge.swift`, spec 2026-01-26) : JSON-RPC 2.0 avec
 * la page par postMessage. La vue web ne fait que porter les messages ; ceci
 * leur répond, remet à la page l'entrée et le résultat de l'outil une fois
 * qu'elle est prête, et fait ce que la page demande par [Host] : appeler un
 * outil ou lire une ressource de son propre serveur (par le plugin, qui ne
 * laisse une page appeler que les outils que son serveur laisse les pages
 * appeler), ouvrir un lien, envoyer un message dans le chat, grandir, passer
 * en plein écran, dire à l'agent ce qu'elle montre.
 */
class McpAppBridge(
    val call: McpApp.Call,
    val tool: McpApp.Tool?,
    initialContext: JsonObject,
    private val host: Host,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
) {
    interface Host {
        /** Un outil du propre serveur de la page, appelé par elle. */
        suspend fun callTool(name: String, arguments: JsonElement): JsonElement

        /** Une ressource du propre serveur de la page, lue par elle. */
        suspend fun readResource(uri: String): JsonElement

        fun openLink(url: String)

        /** Des mots peuvent-ils partir d'ici dans le chat (faux dans un chat en lecture seule) ? */
        val canSay: Boolean

        /** Envoie des mots dans le chat comme la personne ; faux quand ça n'a pas pu partir. */
        fun say(text: String): Boolean

        fun resize(height: Double)

        /** Demande un mode d'affichage que la page peut prendre ; répond celui où elle est après. */
        fun displayMode(wanted: String): String

        /** Ce que la page veut que l'agent sache au prochain message (le dernier compte). */
        fun keepContext(text: String)
    }

    enum class Code(val value: Int) { NOT_FOUND(-32601), INVALID(-32602), FAILED(-32000) }

    var context: JsonObject = initialContext
        private set

    /** La page a dit qu'elle est prête : l'entrée et le résultat de l'outil ont été envoyés. */
    var ready: Boolean = false
        private set

    /** Les modes d'affichage que la page a dit pouvoir prendre. */
    var pageModes: Set<String> = setOf("inline")
        private set

    private var lastSaid: Long? = null
    private var asked: Int = 0

    // MARK: Depuis la page

    /** Un message de la page ; les messages à lui poster en retour, dans l'ordre. */
    suspend fun receive(message: JsonElement): List<JsonObject> {
        val body = message as? JsonObject ?: return emptyList()
        if ((body["jsonrpc"] as? JsonPrimitive)?.contentOrNull != "2.0") return emptyList()
        val method = (body["method"] as? JsonPrimitive)?.contentOrNull ?: return emptyList()
        val params = body["params"] as? JsonObject ?: JsonObject(emptyMap())
        val id = body["id"]
        if (id == null || id is JsonNull) return notified(method, params)
        val posts = mutableListOf<JsonObject>()
        when (method) {
            "ui/initialize" -> {
                val modes = (params["appCapabilities"] as? JsonObject)
                    ?.let { it["availableDisplayModes"] as? JsonArray }.orEmpty()
                    .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                pageModes = modes.toSet().intersect(setOf("inline", "fullscreen")) + "inline"
                posts += answer(id, initializeResult(context))
            }
            "ping" -> posts += answer(id, JsonObject(emptyMap()))
            "tools/call" -> {
                val name = params.str("name")?.takeIf { it.isNotEmpty() }
                if (name == null) {
                    posts += refuse(id, Code.INVALID, "No tool named.")
                } else {
                    val arguments = params["arguments"] ?: JsonObject(emptyMap())
                    posts += run(id) { host.callTool(name, arguments) }
                }
            }
            "resources/read" -> {
                val uri = params.str("uri")?.takeIf { it.isNotEmpty() }
                if (uri == null) {
                    posts += refuse(id, Code.INVALID, "No address.")
                } else {
                    posts += run(id) { host.readResource(uri) }
                }
            }
            "ui/open-link" -> {
                val url = params.str("url")
                val scheme = url?.substringBefore("://")?.lowercase()
                if (url == null || (scheme != "http" && scheme != "https")) {
                    posts += refuse(id, Code.INVALID, "Only web links open.")
                } else {
                    host.openLink(url)
                    posts += answer(id, JsonObject(emptyMap()))
                }
            }
            "ui/message" -> {
                val text = mcpContentText(params["content"]).trim()
                when {
                    text.isEmpty() -> posts += refuse(id, Code.INVALID, "Nothing to send.")
                    else -> {
                        // Une page ne peut pas en envoyer un flot : un par seconde au plus,
                        // compté avant l'envoi, comme la référence.
                        when {
                            !host.canSay -> posts += refuse(id, Code.FAILED, "Messages can't be sent from here.")
                            lastSaid != null && nowMillis() - lastSaid!! < 1_000 ->
                                posts += refuse(id, Code.FAILED, "Too soon after the last message.")
                            else -> {
                                lastSaid = nowMillis()
                                if (host.say(text.take(McpAppNote.LIMIT))) {
                                    posts += answer(id, JsonObject(emptyMap()))
                                } else {
                                    posts += refuse(id, Code.FAILED, "The message wasn't sent.")
                                }
                            }
                        }
                    }
                }
            }
            "ui/update-model-context" -> {
                var said = mcpContentText(params["content"])
                val structured = params["structuredContent"]
                if (structured != null && structured !is JsonNull) {
                    said += (if (said.isEmpty()) "" else "\n") + jsonDisplayText(structured)
                }
                host.keepContext(said)
                posts += answer(id, JsonObject(emptyMap()))
            }
            "ui/request-display-mode" -> {
                val wanted = params.str("mode") ?: ""
                val mode = if (wanted in pageModes) host.displayMode(wanted)
                else (context["displayMode"] as? JsonPrimitive)?.contentOrNull ?: "inline"
                posts += answer(id, buildJsonObject { put("mode", mode) })
            }
            else -> posts += refuse(id, Code.NOT_FOUND, "Redde doesn't do $method.")
        }
        return posts
    }

    private fun notified(method: String, params: JsonObject): List<JsonObject> = when (method) {
        "ui/notifications/initialized" -> {
            if (ready) {
                emptyList()
            } else {
                ready = true
                listOf(
                    notify("ui/notifications/tool-input", buildJsonObject {
                        put("arguments", if (call.args is JsonNull) JsonObject(emptyMap()) else call.args)
                    }),
                    notify("ui/notifications/tool-result", call.result),
                )
            }
        }
        "ui/notifications/size-changed" -> {
            val height = (params["height"] as? JsonPrimitive)?.doubleOrNull
            if (height != null && height.isFinite() && height > 0) host.resize(height)
            emptyList()
        }
        else -> emptyList() // notifications/message (le journal de la page) et tout ce qui est plus neuf : rien à faire.
    }

    private suspend fun run(id: JsonElement, work: suspend () -> JsonElement): JsonObject =
        try {
            answer(id, work())
        } catch (error: Exception) {
            // Jamais le texte brut de l'exception vers la page (le verrou de la maison) :
            // un refus fixe, et les mots du plugin remontent par l'écran, pas par ici.
            refuse(id, Code.FAILED, "The call failed.")
        }

    // MARK: Vers la page

    private fun answer(id: JsonElement, result: JsonElement): JsonObject = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("result", result)
    }

    private fun refuse(id: JsonElement, code: Code, message: String): JsonObject = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("error", buildJsonObject {
            put("code", code.value)
            put("message", message)
        })
    }

    private fun notify(method: String, params: JsonElement): JsonObject = buildJsonObject {
        put("jsonrpc", "2.0")
        put("method", method)
        put("params", params)
    }

    /**
     * Le contexte de l'hôte a changé (clair ou sombre, plein écran ou non, sa
     * taille) : la page est dite ce qui a changé, une fois prête. Le message à
     * poster, ou `null`.
     */
    fun update(changes: Map<String, JsonElement>): JsonObject? {
        val changed = changes.filter { (key, value) -> context[key] != value }
        if (changed.isEmpty()) return null
        context = JsonObject(context + changed)
        if (!ready) return null
        return notify("ui/notifications/host-context-changed", JsonObject(changed))
    }

    /** L'écran s'en va : la page peut garder ce qu'il lui faut. Le message à poster, ou `null`. */
    fun teardown(): JsonObject? {
        if (!ready) return null
        asked += 1
        return buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", "redde-teardown-$asked")
            put("method", "ui/resource-teardown")
            put("params", buildJsonObject { put("reason", "The screen was closed.") })
        }
    }

    companion object {
        fun initializeResult(context: JsonObject): JsonObject = buildJsonObject {
            put("protocolVersion", McpApp.PROTOCOL_VERSION)
            put("hostInfo", buildJsonObject {
                put("name", "Redde")
                put("version", "")
            })
            put("hostCapabilities", buildJsonObject {
                put("openLinks", JsonObject(emptyMap()))
                put("serverTools", JsonObject(emptyMap()))
                put("serverResources", JsonObject(emptyMap()))
                put("logging", JsonObject(emptyMap()))
            })
            put("hostContext", context)
        }

        /**
         * Les alentours de la page : de qui est l'appel, clair ou sombre, les
         * couleurs et la typographie de Redde en variables CSS, comment elle
         * est montrée et quelle taille elle peut prendre, la langue et le
         * fuseau de la personne, et l'appareil.
         */
        fun context(
            call: McpApp.Call,
            tool: McpApp.Tool?,
            dark: Boolean,
            variables: Map<String, String>,
            width: Double,
            maxHeight: Double,
            displayMode: String = "inline",
            locale: String,
            timeZone: String,
            mobile: Boolean,
        ): JsonObject = buildJsonObject {
            put("toolInfo", buildJsonObject {
                put("id", call.id)
                put("tool", buildJsonObject {
                    put("name", call.tool)
                    tool?.title?.let { put("title", it) }
                })
            })
            put("theme", if (dark) "dark" else "light")
            put("styles", buildJsonObject {
                put("variables", buildJsonObject { variables.forEach { (key, value) -> put(key, value) } })
            })
            put("displayMode", displayMode)
            put("availableDisplayModes", JsonArray(listOf(JsonPrimitive("inline"), JsonPrimitive("fullscreen"))))
            put("containerDimensions", buildJsonObject {
                put("width", Math.round(width))
                put("maxHeight", Math.round(maxHeight))
            })
            put("locale", locale)
            put("timeZone", timeZone)
            put("userAgent", "Redde")
            put("platform", if (mobile) "mobile" else "desktop")
            put("deviceCapabilities", buildJsonObject {
                put("touch", mobile)
                put("hover", !mobile)
            })
            put("safeAreaInsets", buildJsonObject {
                put("top", 0)
                put("right", 0)
                put("bottom", 0)
                put("left", 0)
            })
        }
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}
