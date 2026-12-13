package com.onyx.app.data.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * MCP Apps (1.3.127 ; port d'`Echo/Models/McpApp.swift` + `McpAppNote.swift`,
 * amont, spec 2026-01-26) : un outil MCP avec un écran à lui
 * (`_meta.ui.resourceUri`, une page `ui://` en HTML), dessiné sous la réponse
 * qui l'a appelé. Hermes ne donne au modèle que le texte de l'outil, donc le
 * plugin Redde (1.66.0, `mcp_apps.py`) liste les outils avec écran, garde
 * chaque appel avec ce qu'il a reçu et rendu, remet la page, et transmet ce
 * qu'une page demande à son propre serveur.
 */
object McpApp {
    /** Comment Hermes nomme un outil MCP pour l'agent : `mcp__<server>__<tool>`. */
    const val PREFIX: String = "mcp__"
    const val MIME: String = "text/html;profile=mcp-app"
    const val PROTOCOL_VERSION: String = "2026-01-26"

    /** Un outil avec un écran, tel que `apps index` le liste. */
    data class Tool(
        val name: String,
        val server: String,
        val tool: String,
        val uri: String,
        /** Qui peut l'appeler : « model » (l'agent), « app » (un écran de son serveur). */
        val visibility: List<String>,
        val title: String?,
    )

    /** Un appel d'un outil avec écran, tel que le plugin le garde (`apps calls`). */
    data class Call(
        /** L'id d'Hermes pour l'appel ; sinon fait de sa place, pour que deux n'en partagent jamais un. */
        val id: String,
        val name: String,
        val server: String,
        val tool: String,
        val uri: String,
        val args: JsonElement,
        /** Le CallToolResult de MCP : content, structuredContent, _meta. */
        val result: JsonElement,
        /** Secondes epoch. */
        val at: Double,
    )

    /** La page d'un écran et ce qu'elle demande à l'hôte (`apps ui`). */
    data class Screen(
        val html: String,
        val csp: Policy,
        val prefersBorder: Boolean?,
    )

    // MARK: Les réponses du plugin

    fun tools(reply: JsonObject?): List<Tool> =
        (reply?.get("apps") as? JsonArray).orEmpty().mapNotNull { element ->
            val app = element as? JsonObject ?: return@mapNotNull null
            val name = app.str("name")?.takeIf { it.startsWith(PREFIX) } ?: return@mapNotNull null
            val server = app.str("server") ?: return@mapNotNull null
            val tool = app.str("tool") ?: return@mapNotNull null
            val uri = app.str("uri")?.takeIf { it.startsWith("ui://") } ?: return@mapNotNull null
            val visibility = (app["visibility"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .ifEmpty { listOf("model", "app") }
            Tool(name, server, tool, uri, visibility, app.str("title"))
        }

    fun calls(reply: JsonObject?): List<Call> =
        (reply?.get("calls") as? JsonArray).orEmpty().mapIndexedNotNull { index, element ->
            val call = element as? JsonObject ?: return@mapIndexedNotNull null
            val name = call.str("name") ?: return@mapIndexedNotNull null
            val server = call.str("server") ?: return@mapIndexedNotNull null
            val tool = call.str("tool") ?: return@mapIndexedNotNull null
            val uri = call.str("uri")?.takeIf { it.startsWith("ui://") } ?: return@mapIndexedNotNull null
            val at = (call["at"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            val id = call.str("id")?.takeIf { it.isNotEmpty() } ?: "$name#$index@${at.toLong()}"
            Call(
                id = id, name = name, server = server, tool = tool, uri = uri,
                args = call["args"] ?: JsonObject(emptyMap()),
                result = call["result"] ?: JsonObject(emptyMap()),
                at = at,
            )
        }

    fun screen(reply: JsonObject?): Screen? {
        val page = reply?.get("screen") as? JsonObject ?: return null
        val html = page.str("html")?.takeIf { it.isNotEmpty() } ?: return null
        return Screen(html, Policy(page["csp"] as? JsonObject), (page["prefersBorder"] as? JsonPrimitive)?.booleanOrNull)
    }

    /** L'erreur d'une réponse du plugin (`{"error": "…"}`), quand il y en a une. */
    fun error(reply: JsonObject?): String? = reply?.str("error")?.takeIf { it.isNotEmpty() }

    /** L'argument d'une commande `apps ui|call|read` : le JSON en base64url, sans remplissage. */
    fun encoded(fields: JsonObject): String {
        val text = Json.encodeToString(JsonObject.serializer(), fields)
        return base64Url(text.toByteArray(Charsets.UTF_8))
    }

    /** Le base64url (RFC 4648 §5) sans remplissage, en pur Kotlin : testable sur la JVM. */
    fun base64Url(bytes: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val out = StringBuilder()
        var i = 0
        while (i + 3 <= bytes.size) {
            val n = ((bytes[i].toInt() and 0xFF) shl 16) or ((bytes[i + 1].toInt() and 0xFF) shl 8) or (bytes[i + 2].toInt() and 0xFF)
            out.append(alphabet[(n shr 18) and 0x3F]).append(alphabet[(n shr 12) and 0x3F])
                .append(alphabet[(n shr 6) and 0x3F]).append(alphabet[n and 0x3F])
            i += 3
        }
        when (bytes.size - i) {
            1 -> {
                val n = (bytes[i].toInt() and 0xFF) shl 16
                out.append(alphabet[(n shr 18) and 0x3F]).append(alphabet[(n shr 12) and 0x3F])
            }
            2 -> {
                val n = ((bytes[i].toInt() and 0xFF) shl 16) or ((bytes[i + 1].toInt() and 0xFF) shl 8)
                out.append(alphabet[(n shr 18) and 0x3F]).append(alphabet[(n shr 12) and 0x3F])
                    .append(alphabet[(n shr 6) and 0x3F])
            }
        }
        return out.toString()
    }

    // MARK: La politique de contenu de la page

    /**
     * Ce qu'un écran peut charger et joindre (`_meta.ui.csp`) : seulement les
     * domaines qu'il déclare, chacun une origine https (ou wss) ; tout ce
     * qu'il nomme d'autre est laissé de côté.
     */
    data class Policy(
        val connect: List<String> = emptyList(),
        val resource: List<String> = emptyList(),
        val frame: List<String> = emptyList(),
        val baseURI: List<String> = emptyList(),
    ) {
        constructor(value: JsonObject?) : this(
            connect = domains(value, "connectDomains"),
            resource = domains(value, "resourceDomains"),
            frame = domains(value, "frameDomains"),
            baseURI = domains(value, "baseUriDomains"),
        )

        /** L'en-tête Content-Security-Policy : le défaut de la spec, ouvert seulement comme déclaré. */
        val header: String
            get() {
                fun with(base: String, extra: List<String>): String = (listOf(base) + extra).joinToString(" ")
                return listOf(
                    "default-src 'none'",
                    with("script-src 'self' 'unsafe-inline'", resource),
                    with("style-src 'self' 'unsafe-inline'", resource),
                    with("img-src 'self' data: blob:", resource),
                    with("font-src data:", resource),
                    with("media-src 'self' data: blob:", resource),
                    if (connect.isEmpty()) "connect-src 'none'" else with("connect-src", connect),
                    if (frame.isEmpty()) "frame-src 'none'" else with("frame-src", frame),
                    if (baseURI.isEmpty()) "base-uri 'none'" else with("base-uri", baseURI),
                    "form-action 'none'",
                    "object-src 'none'",
                ).joinToString("; ")
            }

        companion object {
            private fun domains(value: JsonObject?, key: String): List<String> =
                (value?.get(key) as? JsonArray).orEmpty()
                    .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    .filter(::isOrigin)
                    .take(32)

            /**
             * Une origine https (ou wss), un joker d'hôte admis, un port admis :
             * pas de chemin, pas de guillemets ni de séparateurs qui ouvriraient
             * la politique plus loin.
             */
            fun isOrigin(text: String): Boolean =
                Regex("""^(https|wss)://(\*\.)?[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)*(:\d{1,5})?$""").matches(text)
        }
    }

    // MARK: Sous quelle réponse un appel va

    /** Une étape d'outil d'une réponse, pour le placement : son nom et le texte de ses arguments. */
    data class Step(val name: String, val args: String?)

    /** Un message pour le placement : son id, s'il est de l'assistant, et ses étapes. */
    data class AttachMessage(val id: String, val isAssistant: Boolean, val steps: List<Step>)

    /**
     * Les appels sous chaque réponse : les étapes propres d'une réponse pour
     * les outils avec écran, appariées aux appels du plugin du plus récent au
     * plus ancien (il garde les 40 derniers d'un chat), par le nom de l'outil
     * et, quand l'étape les a, par ses arguments.
     */
    fun attach(messages: List<AttachMessage>, calls: List<Call>): Map<String, List<Call>> {
        val left = calls.toMutableList()
        val placed = mutableMapOf<String, MutableList<Call>>()
        for (message in messages.asReversed()) {
            if (!message.isAssistant) continue
            for (step in message.steps.asReversed()) {
                if (!step.name.startsWith(PREFIX)) continue
                val sameArgs = { call: Call ->
                    step.args == null || step.args == ToolActivity.detail(call.args)
                }
                val at = left.indexOfLast { it.name == step.name && sameArgs(it) }
                    .takeIf { it >= 0 }
                    ?: left.indexOfLast { it.name == step.name }.takeIf { it >= 0 }
                    ?: continue
                val chosen = left.removeAt(at)
                placed.getOrPut(message.id) { mutableListOf() }.add(0, chosen)
                // Un appel plus récent resté sans étape ici (sa réponse a été coupée, ou
                // compressée) n'est pas celui d'une réponse plus ancienne.
                left.removeAll { it.name == step.name && it.at > chosen.at }
            }
        }
        return placed
    }

    /** Une réponse a-t-elle une étape d'un outil MCP (et peut-elle donc avoir un écran) ? */
    fun mayHaveScreens(message: AttachMessage): Boolean =
        message.isAssistant && message.steps.any { it.name.startsWith(PREFIX) }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}

/**
 * Ce qu'un écran a dit à l'hôte de transmettre à l'agent
 * (`ui/update-model-context`), avec le prochain message de la personne :
 * comme les instructions du tour sur l'API Hermes, ou comme une note sur le
 * message (remise au plugin, sinon portée par lui, retirée à la relecture).
 */
object McpAppNote {
    /** Le plus qui part avec un message. */
    const val LIMIT: Int = 4_000

    fun instruction(context: String): String =
        "What the screens of the tools you used in this chat (MCP Apps) show the user now, as the screens put it: " +
            context.take(LIMIT)

    const val OPENING: String = "\n\n[Screens now: "

    fun note(context: String): String =
        OPENING + context.take(LIMIT).replace("\n", " ").replace("]", ")") + "]"

    /** Un message relu depuis le serveur, sans la note. */
    fun strip(text: String): String {
        if (!text.endsWith("]")) return text
        val range = text.lastIndexOf(OPENING)
        if (range < 0) return text
        if (text.substring(range + OPENING.length).contains("\n")) return text
        return text.substring(0, range)
    }
}

/** Les mots du contenu MCP : un bloc de texte, ou une liste d'entre eux. */
fun mcpContentText(content: JsonElement?): String {
    val body = content as? JsonObject
    body?.let { (it["text"] as? JsonPrimitive)?.contentOrNull?.let { text -> return text } }
    (content as? JsonPrimitive)?.contentOrNull?.let { return it }
    return (content as? JsonArray).orEmpty().mapNotNull { element ->
        val block = element as? JsonObject ?: return@mapNotNull null
        if ((block["type"] as? JsonPrimitive)?.contentOrNull == "text") {
            (block["text"] as? JsonPrimitive)?.contentOrNull
        } else {
            null
        }
    }.joinToString("\n")
}

/** Un JSON lisible et compact pour l'affichage d'un contenu structuré. */
fun jsonDisplayText(value: JsonElement): String =
    if (value is JsonNull) "" else Json.encodeToString(JsonElement.serializer(), value)
