package com.onyx.app.data.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Le courrier, par le plugin Redde (1.3.127, tranche R8 ; contrat du plugin
 * `mail.py`, réponses `redde-push mail {json}`) : les piles où le plugin trie,
 * les fils d'une pile, et un message lu. L'Inbox (l'app) parle au plugin par
 * `PluginCommands` ; ce qui se lit d'une réponse est ici, testable.
 */
object MailBucket {
    const val IMPORTANT: String = "important"
    const val NEEDS_REPLY: String = "needs_reply"
    const val FYI: String = "fyi"
    const val RECEIPTS: String = "receipts"
    const val NOTIFICATIONS: String = "notifications"
    const val PROMOTIONS: String = "promotions"
    const val NEWSLETTERS: String = "newsletters"
    const val UNSORTED: String = "unsorted"

    private val names: Set<String> = setOf(
        IMPORTANT, NEEDS_REPLY, FYI, RECEIPTS, NOTIFICATIONS, PROMOTIONS, NEWSLETTERS, UNSORTED,
    )

    /** Une pile que le plugin nomme : les huit, ou une de la personne (`p-…`). */
    fun isBucket(raw: String): Boolean = raw in names || (raw.startsWith("p-") && raw.length > 2)

    /** Une pile de la personne (réglages du courrier › Piles). */
    fun isOwn(raw: String): Boolean = raw.startsWith("p-")

    /** Celles de chaque boîte, dans l'ordre de l'Inbox (plugin 1.31.0). */
    val fixed: List<String> = listOf(IMPORTANT, NEEDS_REPLY, FYI, RECEIPTS, NOTIFICATIONS, PROMOTIONS, NEWSLETTERS)

    /** Ce qu'un plugin d'avant 1.31.0 trie. */
    val older: List<String> = listOf(IMPORTANT, NEEDS_REPLY, FYI, NEWSLETTERS)

    /** Le nom d'une pile fixe ; `null` pour une pile de la personne (son nom vient du statut). */
    fun label(raw: String): String? = when (raw) {
        IMPORTANT -> "Important"
        NEEDS_REPLY -> "Needs Reply"
        FYI -> "FYI"
        RECEIPTS -> "Receipts"
        NOTIFICATIONS -> "Notifications"
        PROMOTIONS -> "Promotions"
        NEWSLETTERS -> "Newsletters"
        UNSORTED -> "Not Sorted Yet"
        else -> null
    }

    /** L'onglet de l'Inbox, court (« Reply 3 »). */
    fun tab(raw: String): String? = when (raw) {
        NEEDS_REPLY -> "Reply"
        NEWSLETTERS -> "News"
        UNSORTED -> "Unsorted"
        else -> label(raw)
    }
}

/** Une des piles de la personne : son id (`p-school`), son nom et ce qui y va, en mots. */
data class MailPile(
    val id: String,
    val name: String,
    val about: String,
    val own: Boolean,
)

/** Un compte du statut : sa ligne publique et ses compteurs. */
data class MailAccount(
    val id: String,
    val name: String?,
    val address: String?,
    val provider: String?,
    val via: String?,
    val usable: Boolean,
    val problem: String?,
    /** Les compteurs par pile (les piles neuves, `piles` du plugin). */
    val counts: Map<String, Int>,
    val unread: Int,
    val lastSync: Long?,
    val suggestions: List<MailSuggestion>,
)

data class MailSuggestion(val id: String, val why: String)

/** Le statut du courrier (`mail status`), lu d'une réponse du plugin. */
data class MailStatus(
    val accounts: List<MailAccount>,
    val piles: List<MailPile>,
    val triage: String?,
    val syncMinutes: Int?,
    /** Le plugin a les piles de 1.31.0 (un champ `piles` au statut). */
    val newer: Boolean,
) {
    /** Les piles montrées en onglets : les fixes (ou les anciennes), puis celles de la personne. */
    val shown: List<String>
        get() = (if (newer) MailBucket.fixed else MailBucket.older) +
            piles.filter { it.own }.map { it.id }

    /** Le nom d'une pile, fixe ou de la personne. */
    fun nameOf(bucket: String): String =
        MailBucket.label(bucket) ?: piles.firstOrNull { it.id == bucket }?.name ?: "Your Pile"

    /** L'onglet d'une pile, court. */
    fun tabOf(bucket: String): String = MailBucket.tab(bucket) ?: nameOf(bucket)

    /** Les onglets offerts : `shown`, et Unsorted tant que du courrier y attend. */
    fun offered(count: (String) -> Int): List<String> =
        shown + if (count(MailBucket.UNSORTED) > 0) listOf(MailBucket.UNSORTED) else emptyList()

    /** Le compte d'une pile sur un compte (ou la somme des comptes utilisables par défaut). */
    fun count(bucket: String, accountId: String? = null): Int =
        if (accountId != null) {
            accounts.firstOrNull { it.id == accountId }?.counts?.get(bucket) ?: 0
        } else {
            val targets = usableAccounts.ifEmpty { accounts }
            targets.sumOf { it.counts[bucket] ?: 0 }
        }

    val totalUnread: Int get() = accounts.sumOf { it.unread }

    /** Les comptes sur lesquels le courrier se lit vraiment. */
    val usableAccounts: List<MailAccount> get() = accounts.filter { it.usable }
}

/** Le résultat d'un `mail act` : ce qui est fait, ce qui a échoué, et le journal à défaire. */
data class MailActResult(
    val done: List<String>,
    val failed: List<String>,
    val log: String?,
)

/** Un fil dans une pile (`mail list`). */
data class MailThread(
    val id: String,
    val thread: String?,
    val from: String?,
    val address: String?,
    val subject: String?,
    val snippet: String?,
    /** Secondes epoch. */
    val date: Long?,
    val unread: Boolean,
    val bucket: String?,
    val summary: String?,
    val hasAttachments: Boolean,
    val canUnsubscribe: Boolean,
    val receipt: Boolean,
    val flagged: Boolean,
)

/** Une page d'une pile. */
data class MailPage(
    val account: String?,
    val bucket: String,
    val page: Int,
    val more: Boolean,
    val threads: List<MailThread>,
)

/** Un message lu (`mail read`). */
data class MailMessage(
    val id: String,
    val from: String?,
    val address: String?,
    val to: List<String>,
    val cc: List<String>,
    val subject: String?,
    /** Secondes epoch. */
    val date: Long?,
    val text: String?,
    val links: List<String>,
    val attachments: List<MailAttachment>,
    val canUnsubscribe: Boolean,
    val messageId: String?,
    val html: String?,
)

data class MailAttachment(val name: String, val size: Long?)

/** La lecture des réponses du plugin `mail`. */
object MailParse {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun root(output: String): JsonObject? {
        var text = output.trim()
        if (text.startsWith("redde-push mail ")) text = text.removePrefix("redde-push mail ").trim()
        return runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
    }

    /** L'erreur d'une réponse (`{"error": "…"}`), quand il y en a une. */
    fun error(output: String): String? = root(output)?.str("error")?.takeIf { it.isNotEmpty() }

    fun status(output: String): MailStatus? {
        val body = root(output) ?: return null
        val pilesRaw = body["piles"] as? JsonArray
        val piles = pilesRaw.orEmpty().mapNotNull { element ->
            val pile = element as? JsonObject ?: return@mapNotNull null
            val id = pile.str("id")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            MailPile(
                id = id,
                name = pile.str("name") ?: MailBucket.label(id) ?: id,
                about = pile.str("about") ?: "",
                own = pile.bool("own") ?: MailBucket.isOwn(id),
            )
        }
        val accounts = (body["accounts"] as? JsonArray).orEmpty().mapNotNull { element ->
            val account = element as? JsonObject ?: return@mapNotNull null
            val id = account.str("id")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val counts = mutableMapOf<String, Int>()
            ((account["piles"] ?: account["buckets"]) as? JsonObject)?.forEach { (bucket, value) ->
                (value as? JsonPrimitive)?.doubleOrNull?.let { counts[bucket] = it.toInt() }
            }
            MailAccount(
                id = id,
                name = account.str("name"),
                address = account.str("address"),
                provider = account.str("provider"),
                via = account.str("via"),
                usable = account.bool("usable") ?: true,
                problem = account.str("problem"),
                counts = counts,
                unread = account.int("unread") ?: 0,
                lastSync = (account["last_sync"] as? JsonPrimitive)?.longOrNull,
                suggestions = (account["suggestions"] as? JsonArray).orEmpty().mapNotNull { suggestion ->
                    val body = suggestion as? JsonObject ?: return@mapNotNull null
                    val suggestionId = body.str("id") ?: return@mapNotNull null
                    MailSuggestion(suggestionId, body.str("why") ?: "")
                },
            )
        }
        return MailStatus(
            accounts = accounts,
            piles = piles,
            triage = body.str("triage"),
            syncMinutes = body.int("sync_minutes"),
            newer = pilesRaw != null,
        )
    }

    fun page(output: String): MailPage? {
        val body = root(output) ?: return null
        val threads = (body["threads"] as? JsonArray).orEmpty().mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val id = row.str("id")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            MailThread(
                id = id,
                thread = row.str("thread"),
                from = row.str("from"),
                address = row.str("address"),
                subject = row.str("subject"),
                snippet = row.str("snippet"),
                date = (row["date"] as? JsonPrimitive)?.longOrNull
                    ?: (row["date"] as? JsonPrimitive)?.doubleOrNull?.toLong(),
                unread = row.bool("unread") ?: false,
                bucket = row.str("bucket"),
                summary = row.str("summary"),
                hasAttachments = row.bool("has_attachments") ?: false,
                canUnsubscribe = row.bool("can_unsubscribe") ?: false,
                receipt = row.bool("receipt") ?: false,
                flagged = row.bool("flagged") ?: false,
            )
        }
        return MailPage(
            account = body.str("account"),
            bucket = body.str("bucket") ?: "all",
            page = body.int("page") ?: 0,
            more = body.bool("more") ?: false,
            threads = threads,
        )
    }

    /** `mail act …` : le résultat, ou null si la réponse n'en est pas un. */
    fun actResult(output: String): MailActResult? {
        val json = root(output) ?: return null
        if (json.str("error") != null) return null
        fun ids(key: String): List<String> =
            (json[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content } ?: emptyList()
        return MailActResult(ids("done"), ids("failed"), json.str("log"))
    }

    fun message(output: String): MailMessage? {
        val body = root(output) ?: return null
        val id = body.str("id")?.takeIf { it.isNotEmpty() } ?: return null
        return MailMessage(
            id = id,
            from = body.str("from"),
            address = body.str("address"),
            to = addresses(body["to"]),
            cc = addresses(body["cc"]),
            subject = body.str("subject"),
            date = (body["date"] as? JsonPrimitive)?.longOrNull
                ?: (body["date"] as? JsonPrimitive)?.doubleOrNull?.toLong(),
            text = body.str("text"),
            links = (body["links"] as? JsonArray).orEmpty().mapNotNull {
                (it as? JsonPrimitive)?.contentOrNull ?: (it as? JsonObject)?.str("url")
            },
            attachments = (body["attachments"] as? JsonArray).orEmpty().mapNotNull { element ->
                when (element) {
                    is JsonObject -> MailAttachment(
                        element.str("name") ?: element.str("filename") ?: "Attachment",
                        (element["size"] as? JsonPrimitive)?.longOrNull,
                    )
                    is JsonPrimitive -> element.contentOrNull?.let { MailAttachment(it, null) }
                    else -> null
                }
            },
            canUnsubscribe = body.bool("can_unsubscribe") ?: (body["unsubscribe"] != null),
            messageId = body.str("message_id"),
            html = body.str("html"),
        )
    }

    /** Une liste, ou une adresse, ou plusieurs sur une ligne (« a@x.com, b@y.com »). */
    fun addresses(value: JsonElement?): List<String> {
        if (value is JsonArray) {
            return value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } }
        }
        val said = (value as? JsonPrimitive)?.contentOrNull ?: return emptyList()
        return said.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.doubleOrNull?.toInt()
}
