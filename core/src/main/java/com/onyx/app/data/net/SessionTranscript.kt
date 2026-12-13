package com.onyx.app.data.net

import com.onyx.app.data.model.ChatMessage
import com.onyx.app.data.model.ReplyCard
import com.onyx.app.data.model.ReplyCards
import com.onyx.app.data.model.Role
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.ToolActivity
import com.onyx.app.data.model.ToolStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * La transcription d'une session, relue chez l'hôte — **avec ses appels d'outils**.
 *
 * C'est la lecture qui manquait à la route 1:1 (erreur #6 du projet Redde, 2026-12-09) : sur
 * `/v1/chat/completions`, le serveur n'annonce chaque outil que par son nom et son état
 * (`hermes.tool.progress` : ni arguments, ni résultat), donc une réponse qui a demandé des
 * cartes avec `redde_show` arrive **sans rien à dessiner** — « Ran 24 tools », et aucune
 * carte sous le message, alors que le plugin les avait remplies. La référence règle cela à la
 * fin du tour (`Conversation.settleCards`) : elle relit la transcription de la session
 * (`ledgerAPI().newestMessages`, 60 lignes), où les appels portent leurs arguments et leurs
 * résultats, y résout les cartes (`ReplyCards.resolve`) et les colle à la réponse. Ce client
 * est cette lecture, contre le même `api_server` que la route 1:1 : la projection
 * `GET /api/sessions/{id}/messages?order=latest` est celle que le registre des sessions sert
 * aux deux routes, et elle porte `tool_calls` et les lignes `tool`.
 *
 * La porte est celle de [ServeSessionMessages] : même adresse, même profil dans l'URL, même
 * reprise de session ([ServeClient.executeAuthenticated]) — et le même silence en cas
 * d'échec : c'est un rattrapage de fin de tour, pas un écran ; une lecture ratée rend vide
 * et la réponse reste ce qu'elle est.
 *
 * **La clé ne part plus à la main vers la porte du webapp (1.3.109, erreur #13).**
 * Cette lecture posait elle-même `Authorization: Bearer <clé>` dès que l'entrée avait
 * une clé, et partait par le client d'[OnyxHttp] — **sans bocal à cookies**. Sur le
 * serveur réel du propriétaire, la porte du webapp tranche sur le Bearer **avant** le
 * cookie : en mode mot de passe (clé **et** identifiants enregistrés, la forme de son
 * téléphone), la relecture mourait en `invalid_or_expired_session` sans reprise
 * possible — la demande portait une autorisation, donc
 * [ServeClient.executeAuthenticated] ne réparait pas — et la carte de la tienda 66 ne
 * s'est jamais posée. La lecture part désormais par le client partitionné de
 * [ServeClient.clientFor] : à origine égale, l'intercepteur décide seul où la clé peut
 * monter (en mode mot de passe, **jamais** sur `/api/…`), le cookie de session vit dans
 * la partition de l'entrée, et la reprise rouvre la session pour de vrai. La clé posée
 * à la main ne survit que pour une origine API **distincte** de celle du Dashboard —
 * là, la porte est celle du serveur API et la clé y est l'identité (le modèle mixte).
 */
class SessionTranscript(
    private val config: ServerConfig,
    private val httpClient: OkHttpClient = ServeClient.clientFor(config),
) {

    /**
     * Les [limit] messages les plus récents de la session, du plus ancien au plus récent,
     * **mappés** comme la référence mappe ses lignes stockées ([mapStored]) : les appels
     * portent leurs arguments et leurs résultats, prêts pour `ReplyCards.resolve`.
     * Vide si le serveur ne donne rien ou si la lecture échoue.
     */
    suspend fun newestMessages(
        sessionId: String,
        profile: String? = null,
        limit: Int = SETTLE_WINDOW,
        offset: Int = 0,
    ): List<ChatMessage> = newestPage(sessionId, profile, limit, offset).messages

    /** One read page: the mapped messages, and how many stored rows the page held. */
    data class Page(val messages: List<ChatMessage>, val rowsRead: Int)

    /**
     * The same read as [newestMessages], with the raw row count kept: the
     * thread's paging decides "there is more" from the **rows** read (a page
     * full of tool calls maps to few messages, and must still offer the
     * earlier page — 1.3.119, #24).
     */
    suspend fun newestPage(
        sessionId: String,
        profile: String? = null,
        limit: Int = SETTLE_WINDOW,
        offset: Int = 0,
    ): Page = withContext(Dispatchers.IO) {
        val base = config.apiBaseUrl.trim().trimEnd('/')
        if (base.isEmpty() || sessionId.isBlank()) return@withContext Page(emptyList(), 0)
        val effective = profile?.trim()?.takeIf { it.isNotEmpty() } ?: config.effectiveProfile
        val url = (base + "/api/sessions/").toHttpUrlOrNull()?.newBuilder()
            ?.addPathSegment(sessionId.trim())
            ?.addPathSegment("messages")
            ?.apply { if (effective != null) addQueryParameter("profile", effective) }
            ?.apply {
                if (limit > 0) {
                    addQueryParameter("limit", limit.toString())
                    addQueryParameter("order", "latest")
                    if (offset > 0) addQueryParameter("offset", offset.toString())
                }
            }
            ?.build()
            ?: return@withContext Page(emptyList(), 0)
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .header("User-Agent", OnyxHttp.USER_AGENT)
            .apply {
                // La clé à la main **uniquement** quand la route vise une origine
                // distincte de celle du Dashboard : là, la porte est celle du serveur
                // API, où la clé est l'identité (le modèle mixte de
                // `MixedDashboardGatewayAuthTest`). **Même origine** : la porte est
                // celle du webapp, qui ignore le cookie dès qu'un Bearer se présente —
                // l'intercepteur du client partitionné décide seul (en mode mot de
                // passe, jamais de Bearer sur `/api/…`).
                if (!OnyxHttp.isSameOrigin(url, config.serveBase)) {
                    val key = config.effectiveApiKey.trim()
                    if (key.isNotEmpty()) header("Authorization", "Bearer $key")
                }
            }
            .build()
        try {
            ServeClient(config, httpClient).executeAuthenticated(request).use { response ->
                if (!response.isSuccessful) return@withContext Page(emptyList(), 0)
                val rows = parseRows(response.body?.string().orEmpty())
                Page(mapStored(rows), rows.size)
            }
        } catch (error: IOException) {
            Page(emptyList(), 0)
        } catch (error: TransportError) {
            Page(emptyList(), 0)
        }
    }

    /**
     * Un appel stocké : son nom et ses arguments, déjà lus comme du JSON quand
     * ils s'y prêtent, et son id quand l'hôte le donne (Hermes 1.0 : c'est par
     * lui que la ligne `tool` se rattache, 1.3.127, amont `52a5ff4`).
     */
    data class StoredCall(val name: String, val arguments: JsonElement?, val id: String? = null)

    /**
     * Une ligne de la session telle que l'hôte la tient : le rôle, le texte, et — ce que
     * [ServeSessionMessages.Row] laisse tomber — les appels de l'assistant et le nom de
     * l'outil d'une ligne de résultat.
     */
    data class StoredRow(
        val id: String?,
        val role: String,
        val text: String,
        val timestampSeconds: Double? = null,
        val reasoning: String = "",
        val displayKind: String? = null,
        val toolCalls: List<StoredCall> = emptyList(),
        val toolName: String? = null,
        /** L'id de l'appel auquel une ligne `tool` répond (Hermes 1.0 ne donne que lui et la réponse). */
        val toolCallId: String? = null,
    )

    companion object {

        /**
         * La fenêtre de la relecture de fin de tour : les 60 lignes les plus récentes, comme la
         * référence (`newestMessages(sessionID:, limit: 60)`). Un tour bavard y tient (24 outils
         * mesurés sur la panne) ; une fenêtre plus grande relirait la conversation entière à
         * chaque réponse qui touche aux cartes.
         */
        const val SETTLE_WINDOW = 60

        /** The opening of the scheduler's own wrapper around a cron run's prompt (1.3.119, #24). */
        const val CRON_PROMPT_PREFIX = "[IMPORTANT: You are running as a scheduled cron job"

        /** A cron run's silence marker: a delivery instruction, never a message (1.3.119, #24). */
        const val SILENT_MARKER = "[SILENT]"

        /**
         * Lit le corps de la route : `{"messages":[…]}`, `{"data":[…]}` ou le tableau nu.
         * Tolérant ligne à ligne, comme la `StoredMessage` de la référence : un champ d'un type
         * inattendu (l'`id` est un nombre chez l'hôte) ne fait pas échouer toute la transcription.
         */
        fun parseRows(body: String): List<StoredRow> {
            if (body.isBlank()) return emptyList()
            val root = runCatching { Json.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
            val array = when (root) {
                is JsonArray -> root
                is JsonObject -> (root["messages"] ?: root["data"])?.let { element ->
                    runCatching { element.jsonArray }.getOrNull()
                }
                else -> null
            } ?: return emptyList()
            return array.mapNotNull { element ->
                val row = runCatching { element.jsonObject }.getOrNull() ?: return@mapNotNull null
                val role = (row["role"] as? JsonPrimitive)?.content?.trim()?.lowercase()
                    ?: return@mapNotNull null
                StoredRow(
                    id = textOf(row["id"]),
                    role = role,
                    text = contentText(row["content"]),
                    timestampSeconds = numberOf(row["timestamp"]),
                    reasoning = textOf(row["reasoning"]) ?: textOf(row["reasoning_content"]) ?: "",
                    displayKind = textOf(row["display_kind"]),
                    toolCalls = callsOf(row["tool_calls"]),
                    toolName = textOf(row["tool_name"]) ?: textOf(row["name"]),
                    toolCallId = textOf(row["tool_call_id"]),
                )
            }
        }

        /**
         * Les lignes stockées → les messages du fil, miroir de `Conversation.mapStored` de la
         * référence, restreint à ce que la résolution des cartes consomme :
         *  - une ligne `assistant` devient un message dont les appels sont des étapes
         *    **terminées**, arguments gardés comme [ToolActivity.args] les garde ;
         *  - une ligne `tool` n'est pas un message : son contenu devient le **résultat** du
         *    premier appel de la réponse au-dessus qui n'en a pas encore (dans l'ordre, le nom
         *    d'abord quand la ligne le porte), gardé comme [ToolActivity.output] le garde ;
         *  - une ligne d'assistant **sans texte mais avec des appels** absorbe la ligne
         *    d'assistant qui la suit (le texte final du tour) : une seule bulle, ses étapes et
         *    ses mots, comme elle se montrait en direct — c'est elle que `resolve` doit voir ;
         *  - les lignes cachées (`display_kind = hidden`) et les rôles inconnus sont laissés ;
         *  - une réponse restée sans texte ni étapes (tour interrompu) est laissée aussi.
         */
        fun mapStored(rows: List<StoredRow>): List<ChatMessage> {
            // **Cron control rows are never painted (1.3.119, #24).** A cron
            // run's stored thread opens with the scheduler's own wrapper as
            // its "user" row and, when the run stayed silent, closes with the
            // literal `[SILENT]` as its answer. Neither is conversation: the
            // wrapper is Hermes talking to itself, and the marker is a
            // delivery instruction. Both are left out here, the one mapping
            // every transcript read goes through, so a run's thread shows
            // only what the run actually said and did.
            val visible = rows.filterNot { row ->
                (row.role == "user" && row.text.startsWith(CRON_PROMPT_PREFIX)) ||
                    (row.role == "assistant" && row.text.trim() == SILENT_MARKER && row.toolCalls.isEmpty())
            }
            val out = mutableListOf<ChatMessage>()
            visible.forEachIndexed { index, row ->
                if (row.displayKind == "hidden") return@forEachIndexed
                when (row.role) {
                    "user" -> out += ChatMessage(
                        id = row.id ?: "stored-$index",
                        role = Role.USER,
                        text = row.text,
                        createdAt = createdAt(row, index),
                    )

                    "assistant" -> {
                        val tools = row.toolCalls.mapNotNull { call ->
                            val (name, arguments) = unwrapped(call.name, call.arguments)
                            if (name.isBlank()) return@mapNotNull null
                            ToolActivity(
                                // L'id de l'appel quand l'hôte le donne : c'est lui que la
                                // ligne `tool` d'Hermes 1.0 nomme (`tool_call_id`), et par lui
                                // que sa réponse la rejoint (1.3.127, amont `52a5ff4`).
                                id = call.id ?: "stored-call-$index-$name",
                                name = name,
                                status = ToolStatus.COMPLETED,
                                args = ToolActivity.args(name, arguments),
                            )
                        }
                        val previous = out.lastOrNull()
                        when {
                            // L'absorption : la réponse précédente n'a que des appels, celle-ci
                            // est sa suite (ses mots, et parfois d'autres appels du même tour).
                            previous != null && previous.role == Role.ASSISTANT &&
                                previous.text.isEmpty() && previous.tools.isNotEmpty() -> {
                                out[out.lastIndex] = previous.copy(
                                    text = row.text,
                                    reasoning = listOf(previous.reasoning, row.reasoning)
                                        .filter { it.isNotEmpty() }
                                        .joinToString("\n\n"),
                                    tools = previous.tools + tools,
                                )
                            }

                            row.text.isNotEmpty() || tools.isNotEmpty() -> out += ChatMessage(
                                id = row.id ?: "stored-$index",
                                role = Role.ASSISTANT,
                                text = row.text,
                                createdAt = createdAt(row, index),
                                reasoning = row.reasoning,
                                tools = tools,
                            )

                            else -> Unit
                        }
                    }

                    "tool" -> {
                        val lastIndex = out.indexOfLast { it.role == Role.ASSISTANT }
                        if (lastIndex < 0) return@forEachIndexed
                        val message = out[lastIndex]
                        // Par l'id d'abord (Hermes 1.0 : la ligne ne porte que lui et sa
                        // réponse, sans nom) ; à défaut, dans l'ordre, le nom d'abord quand
                        // la ligne le porte — le repli d'avant 1.3.127.
                        val target = row.toolCallId?.let { callId ->
                            message.tools.indexOfFirst { it.id == callId && it.output == null }
                                .takeIf { it >= 0 }
                                ?: message.tools.indexOfFirst { it.id == callId }
                        } ?: message.tools.indexOfFirst {
                            it.output == null && (row.toolName == null || it.name == row.toolName)
                        }.takeIf { it >= 0 }
                            ?: message.tools.indexOfFirst { it.output == null }
                        if (target < 0) return@forEachIndexed
                        val step = message.tools[target]
                        out[lastIndex] = message.copy(
                            tools = message.tools.mapIndexed { i, tool ->
                                if (i == target) tool.copy(output = ToolActivity.output(step.name, row.text)) else tool
                            },
                        )
                    }

                    else -> Unit
                }
            }
            return out.filterNot {
                it.role == Role.ASSISTANT && it.text.isEmpty() && it.tools.isEmpty()
            }
        }

        /**
         * L'appel générique `tool_call` qui n'en fait qu'un devient cet appel (le Dashboard et
         * la transcription nomment l'outil lui-même ; un emballage à plusieurs appels reste tel
         * quel). Miroir de `ToolActivity.unwrapped` de la référence.
         */
        private fun unwrapped(name: String, args: JsonElement?): Pair<String, JsonElement?> {
            if (name != "tool_call") return name to args
            val calls = (args as? JsonObject)?.get("calls") as? JsonArray ?: return name to args
            if (calls.size != 1) return name to args
            val first = calls[0] as? JsonObject ?: return name to args
            val inner = (first["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
                ?: return name to args
            return inner to first["arguments"]
        }

        /** Les appels d'une ligne d'assistant : `function.name` et ses `arguments` (chaîne JSON ou objet). */
        private fun callsOf(element: JsonElement?): List<StoredCall> {
            val array = element as? JsonArray ?: return emptyList()
            return array.mapNotNull { item ->
                val call = item as? JsonObject ?: return@mapNotNull null
                val function = call["function"] as? JsonObject
                val name = textOf(function?.get("name") ?: call["name"]) ?: return@mapNotNull null
                val raw = function?.get("arguments") ?: call["arguments"]
                val arguments = when (raw) {
                    is JsonPrimitive -> if (raw.isString) {
                        runCatching { Json.parseToJsonElement(raw.content) }.getOrNull() ?: raw
                    } else {
                        raw
                    }

                    null -> null
                    else -> raw
                }
                StoredCall(name = name, arguments = arguments, id = textOf(call["id"]))
            }
        }

        /** Le texte d'un contenu : une chaîne, ou des parties dont on joint les textes. */
        private fun contentText(content: JsonElement?): String = when (content) {
            is JsonPrimitive -> content.content.takeIf { content.isString } ?: ""
            is JsonArray -> content.mapNotNull { block ->
                (block as? JsonObject)?.let { obj -> (obj["text"] as? JsonPrimitive)?.contentOrNull }
            }.joinToString("\n")

            is JsonObject -> (content["text"] as? JsonPrimitive)?.contentOrNull ?: ""
            else -> ""
        }

        private fun textOf(element: JsonElement?): String? {
            val primitive = element as? JsonPrimitive ?: return null
            return if (primitive.isString) primitive.contentOrNull else primitive.content
        }

        private fun numberOf(element: JsonElement?): Double? {
            val primitive = element as? JsonPrimitive ?: return null
            return primitive.contentOrNull?.toDoubleOrNull()
        }

        private fun createdAt(row: StoredRow, index: Int): Long =
            row.timestampSeconds?.let { (it * 1000).toLong() } ?: index.toLong()
    }
}

/**
 * La décision de fin de tour, pure : c'est elle que les tests interrogent, et elle seule dit
 * quand la relecture a lieu — **jamais** pour un tour qui n'a pas touché aux cartes.
 *
 * Miroir des gardes de `Conversation.settleCards` (la référence) : la réponse n'a pas encore
 * de cartes, et l'un de ses appels **non raté** est un appel qui en porte (`redde_show`,
 * `onyx_show`, `request_secret`).
 */
object SettleCards {

    /** Ce tour doit-il relire sa transcription pour y trouver ses cartes ? */
    fun needed(reply: ChatMessage): Boolean =
        reply.cards.isNullOrEmpty() &&
            reply.tools.any { ReplyCards.carriesCards(it.name) && it.status != ToolStatus.FAILED }

    /**
     * Les cartes de la réponse, depuis sa transcription relue : la résolution de
     * [ReplyCards.resolve] sur les messages mappés, et celles de la **dernière** réponse —
     * `null` quand elle n'en a pas, pour que l'appelant ne touche à rien.
     */
    fun cards(transcript: List<ChatMessage>): List<ReplyCard>? =
        ReplyCards.resolve(transcript)
            .lastOrNull { it.role == Role.ASSISTANT }
            ?.cards
            ?.takeIf { it.isNotEmpty() }
}
