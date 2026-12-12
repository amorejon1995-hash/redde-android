package com.onyx.app.data.net

import com.onyx.app.data.model.Conversation
import com.onyx.app.data.model.ServerConfig
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Les conversations du **serveur**, lues dans le registre des sessions, et traduites en
 * conversations qu'Onyx sait afficher.
 *
 * Le volet des conversations ne montre que ce que l'app a **écrit** sur ce téléphone : le
 * registre local. Les sessions du serveur — celles des autres appareils, celles de la CLI,
 * celles d'hier — n'y sont pas, faute d'être lues. La liste paraissait alors vide alors que
 * le serveur en comptait des dizaines.
 *
 * Chaque session devient une conversation **sans message** : le fil est lu à l'ouverture
 * (`ServeSessionMessages`), jamais d'avance. C'est ce qui permet d'ouvrir une session déjà
 * commencée sans en charger tout l'historique dans la liste.
 */
object ServerSessions {

    /** The tag every Redde routine's job name carries; its run sessions carry it too. */
    const val NOTIFY_TAG = "[redde-notify]"

    /** L'identifiant local d'une conversation distante : stable, et lié à la session. */
    fun localId(serverId: String, sessionId: String): String = "srv-$serverId-$sessionId"

    /** La session distant qu'une conversation locale représente. */
    fun serverIdOf(conversation: Conversation): String? =
        conversation.serverSessionId?.takeIf { it.isNotBlank() }

    /**
     * Les conversations distantes d'un serveur, triées comme le registre local : les plus
     * récentes d'abord.
     *
     * Une session déjà connue du registre local n'est pas dupliquée : c'est la même
     * conversation, déjà enregistrée avec ses messages.
     *
     * **Le chat d'un bot n'est pas une conversation de la liste.** [botChats] porte les
     * `canonical_session` des bots du roster (`BotProfile.chatId`) : le chat d'un bot s'ouvre par
     * sa tuile, et l'importer comme conversation faisait apparaître, **tout seul**, une ligne vide
     * par bot — titrée de son nom, sans aperçu — juste après qu'on eut créé une conversation avec
     * l'un d'eux. C'est le défaut relevé : « j'ai créé une conversation avec coder et j'ai 3 bots,
     * je devrais avoir que le bot que j'ai choisi ».
     */
    fun conversations(
        server: ServerConfig,
        summaries: List<SessionSummary>,
        known: List<Conversation>,
        botChats: Set<String> = emptySet(),
        profileOf: (SessionSummary) -> String? = { null },
        notedSessions: Set<String> = emptySet(),
    ): List<Conversation> {
        val already = known.mapNotNull { serverIdOf(it) }.toSet()
        return summaries
            .filterNot { it.id in already }
            .filterNot { it.id in botChats }
            // **A routine run that produced no note is not a conversation**
            // (1.3.119, #26): the hourly `[redde-notify]` checks end in
            // `[SILENT]` most hours, and each one used to land in the main
            // Chats list as its own row. A run that DID leave a note keeps
            // its row — its chat opens from the briefing sheet — and the
            // phone knows those sessions: they are the briefings it holds.
            .filterNot { summary -> isRoutineRun(summary) && summary.id !in notedSessions }
            .map { summary -> conversation(server, summary, profileOf(summary)) }
            .sortedByDescending { it.updatedAt }
    }

    /**
     * A `[redde-notify]` routine's run session, as the server names it: its
     * source is `cron` and its title carries the tag ("[redde-notify] When
     * you've gone quiet · Dec 12 21:47"). Other cron sessions (the person's
     * own jobs) are not routines and keep their rows.
     */
    fun isRoutineRun(summary: SessionSummary): Boolean =
        summary.source == "cron" && summary.title?.startsWith(NOTIFY_TAG) == true

    /** The same, for a conversation already in the local registry (by its kept title). */
    fun isRoutineRun(conversation: Conversation): Boolean =
        conversation.title.startsWith(NOTIFY_TAG)

    /**
     * The imported routine runs that no longer belong in the list: remote,
     * a `[redde-notify]` run, and no briefing on this phone names its
     * session. Mirrors [staleBotChats]: rows an older import wrote stay
     * forever unless a later import takes them back out.
     */
    fun staleRoutineRuns(known: List<Conversation>, notedSessions: Set<String>): List<String> =
        known.filter {
            it.remote && it.serverSessionId != null &&
                it.serverSessionId !in notedSessions && isRoutineRun(it)
        }.map { it.id }

    /**
     * Les conversations **distantes** qui ne sont que le chat d'un bot — celles que l'ancien
     * import avait écrites dans le registre du téléphone.
     *
     * Purement comparatif : une conversation écrite ici (`remote == false`) n'est jamais listée,
     * même si elle porte la session d'un bot — c'est peut-être exactement le fil qu'on a ouvert
     * avec lui.
     */
    fun staleBotChats(known: List<Conversation>, botChats: Set<String>): List<String> =
        known.filter { it.remote && it.serverSessionId in botChats }.map { it.id }

    /**
     * La conversation locale qui représente une session du serveur.
     *
     * [profile] est **le profil qui porte la session** : il devient `botProfile`, le seul lien qui
     * reste entre une conversation réimportée et son bot. Sans lui, une réinstallation rendait
     * toutes les conversations au visage d'Onyx.
     */
    /**
     * A session's title with its server-stamped time read in **this phone's**
     * zone (1.3.119, #26's date family). Hermes names a cron run's session
     * "… · Dec 12 21:47" in the server's zone (UTC): painted raw, the list
     * showed "Dec 12 12:26" for a 07:26 run. Only that trailing stamp is
     * converted; any other title passes through untouched.
     */
    fun localTitle(summary: SessionSummary): String? {
        val title = summary.title?.takeIf { it.isNotBlank() } ?: return null
        if (summary.source != "cron") return title
        val match = TITLE_STAMP.find(title) ?: return title
        val (prefix, monthName, dayText, hourText, minuteText) = match.destructured
        val month = MONTHS[monthName] ?: return title
        val year = summary.startedAt?.let { seconds ->
            Instant.ofEpochSecond(seconds.toLong()).atZone(ZoneOffset.UTC).year
        } ?: LocalDateTime.now(ZoneOffset.UTC).year
        val utc = runCatching {
            LocalDateTime.of(year, month, dayText.toInt(), hourText.toInt(), minuteText.toInt())
        }.getOrNull() ?: return title
        val local = utc.atZone(ZoneOffset.UTC).withZoneSameInstant(ZoneId.systemDefault())
        return prefix + TITLE_FORMAT.format(local)
    }

    private val TITLE_STAMP = Regex("""^(.*· )([A-Z][a-z]{2}) (\d{1,2}) (\d{2}):(\d{2})$""")
    private val TITLE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d HH:mm", Locale.US)
    private val MONTHS = mapOf(
        "Jan" to 1, "Feb" to 2, "Mar" to 3, "Apr" to 4, "May" to 5, "Jun" to 6,
        "Jul" to 7, "Aug" to 8, "Sep" to 9, "Oct" to 10, "Nov" to 11, "Dec" to 12,
    )

    fun conversation(server: ServerConfig, summary: SessionSummary, profile: String? = null): Conversation {
        val started = summary.startedAt?.let { (it * 1000).toLong() }
        val touched = summary.lastActive?.let { (it * 1000).toLong() }
        val created = started ?: touched ?: 0L
        return Conversation(
            id = localId(server.id, summary.id),
            title = localTitle(summary) ?: summary.preview?.takeIf { it.isNotBlank() }
                ?: Conversation.DefaultTitle,
            createdAt = created,
            updatedAt = touched ?: created,
            serverId = server.id,
            serverSessionId = summary.id,
            remote = true,
            botProfile = profile?.trim()?.takeIf { it.isNotEmpty() },
        )
    }
}
