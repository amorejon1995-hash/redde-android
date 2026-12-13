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
    ): List<Conversation> {
        val already = known.mapNotNull { serverIdOf(it) }.toSet()
        return summaries
            .filterNot { it.id in already }
            .filterNot { it.id in botChats }
            // **A utility session is not a conversation** (1.3.119 #26,
            // widened 1.3.120 #31/#32): a session that exists to serve the
            // app — a cron run, in progress or closed, or a follow-up
            // suggestion turn — never enters the main Chats list. #26 kept
            // a noted routine run's row so its chat could open from the
            // briefing sheet; #31 closes that exception: the sheet opens
            // the run's chat from the session it names ([runConversation]),
            // and no cron row is owed to the list for it.
            .filterNot { summary -> isUtilitySession(summary) }
            .map { summary -> conversation(server, summary, profileOf(summary)) }
            .sortedByDescending { it.updatedAt }
    }

    /**
     * The opening of the follow-up chips' own ask — the exact words
     * `ChatViewModel.requestFollowUps` sends as its turn's last message
     * (1.3.120, #32). The gateway gives that utility turn a session of its
     * own, titled by the ask ("Suggest three short follow-up questions
     * #15"); the chips work, but their sessions are not conversations and
     * must neither list nor open as chats.
     */
    const val SUGGESTION_PREFIX = "Suggest three short follow-up questions"

    /** A cron run's session — any job's, live or closed (1.3.120, #31). */
    fun isCronSession(summary: SessionSummary): Boolean = summary.source == "cron"

    /** A follow-up-suggestion turn's session, by the ask that opens it (#32). */
    fun isSuggestionSession(summary: SessionSummary): Boolean =
        summary.title?.startsWith(SUGGESTION_PREFIX) == true ||
            summary.preview?.startsWith(SUGGESTION_PREFIX) == true

    /**
     * A session that exists to serve the app rather than to be read as a
     * chat: a cron run or a suggestion turn. Neither lists as a conversation
     * (1.3.120, #31/#32).
     */
    fun isUtilitySession(summary: SessionSummary): Boolean =
        isCronSession(summary) || isSuggestionSession(summary)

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
     * The imported utility rows that no longer belong in the list (1.3.120,
     * #31/#32 — widening #26's [staleRoutineRuns], whose noted-runs exception
     * #31 closes). Mirrors [staleBotChats]: rows an older import wrote stay
     * forever unless a later import takes them back out.
     *
     * **Identity only, never the kept title (1.3.122, #36).** The first cut
     * also swept a row whose kept title *looked* like a utility session's —
     * a routine run's tag, the cron preamble itself, the suggestion ask —
     * for the rows whose summaries the server no longer lists. Claude's
     * counter-review of the 1.3.120 named the cost: a conversation of the
     * person's own that happens to start with one of those texts (a chat
     * they titled "[redde-notify] …" themselves, a message that opens with
     * the preamble quoted) would vanish from their list, silently. A row is
     * stale only when the server's own current listing marks its session as
     * a utility one ([utilitySessions], by session id): what the server no
     * longer lists at all is not thereby internal, and stays. Only **remote**
     * rows: a conversation written on this phone is never swept.
     */
    fun staleUtilityRows(known: List<Conversation>, utilitySessions: Set<String>): List<String> =
        known.filter {
            it.remote && it.serverSessionId != null &&
                it.serverSessionId in utilitySessions
        }.map { it.id }

    /** A kept title that marks its row as a utility session's, never a person's chat. */
    fun isUtilityTitle(title: String): Boolean =
        title.startsWith(NOTIFY_TAG) ||
            title.startsWith(SessionTranscript.CRON_PROMPT_PREFIX) ||
            title.startsWith(SUGGESTION_PREFIX)

    /**
     * The remote rows a **local** conversation has since claimed (1.3.126, #41).
     *
     * The import writes a session as a remote row when nothing on this phone
     * carries it yet — but a bot's chat learns its session **from its first
     * turn** (`persistCurrent` writes the id the stream reported), and the row
     * the earlier import wrote is never taken back: the same session then lives
     * twice in the list, as the bot's live chat and as a titled remote
     * conversation (« Llamarme probar llamada »), with two transcripts that
     * diverge — the push names the session's title, the chat shows the bot, and
     * neither face shows the other's messages. [conversations] dedupes by the
     * registry it is given, but only for rows not yet written; this sweep is
     * its counterpart for rows already written.
     *
     * Identity only: a row is stale when a **non-remote** conversation carries
     * the same server session id. The local conversation is the face that
     * stays — it holds the messages written on this phone. Remote rows among
     * themselves are not this sweep's business, and a local conversation is
     * never swept.
     */
    fun staleClaimedRows(known: List<Conversation>): List<String> {
        val claimed = known
            .filter { !it.remote }
            .mapNotNull { it.serverSessionId?.takeIf { id -> id.isNotBlank() } }
            .toSet()
        if (claimed.isEmpty()) return emptyList()
        return known
            .filter { it.remote && it.serverSessionId != null && it.serverSessionId in claimed }
            .map { it.id }
    }

    /**
     * The one conversation a session opens as (1.3.126, #41): the conversation
     * that already carries the session — whichever face it wears, local first —
     * or, when none does, the on-the-spot remote conversation [runConversation]
     * builds. Every path that materializes a conversation from a session id
     * (a briefing's run, a note's session) goes through here, so a session can
     * never be opened under a second identity next to the chat that carries it.
     */
    fun conversationForSession(
        known: List<Conversation>,
        server: ServerConfig,
        sessionId: String,
        title: String,
    ): Conversation =
        known.firstOrNull { !it.remote && it.serverSessionId == sessionId }
            ?: known.firstOrNull { it.serverSessionId == sessionId }
            ?: runConversation(server, sessionId, title)

    /**
     * The conversation a briefing's run opens in (1.3.120, #31). Cron runs
     * no longer sit in the registry as list rows, so "Open the Run's Chat"
     * builds the conversation for the session the briefing names, on the
     * spot — titled by the briefing, never by the run's first message: a
     * cron run's first message is the generic preamble, and the preamble is
     * nobody's title. The conversation is opened, not saved: saving it
     * would put the run back in the list this slice keeps it out of.
     */
    fun runConversation(server: ServerConfig, sessionId: String, title: String): Conversation =
        Conversation(
            id = localId(server.id, sessionId),
            title = title.takeIf { it.isNotBlank() } ?: Conversation.DefaultTitle,
            createdAt = 0L,
            updatedAt = 0L,
            serverId = server.id,
            serverSessionId = sessionId,
            remote = true,
        )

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
        // The cron preamble is never a title (1.3.120, #31): a live run's
        // session can carry the preamble itself where its name should be.
        if (title.startsWith(SessionTranscript.CRON_PROMPT_PREFIX)) return null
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
            // The preview is a session's first message: for a cron run that
            // is the generic preamble, and for a suggestion turn the app's
            // own meta-prompt — neither is a title (1.3.120, #31/#32).
            title = localTitle(summary) ?: summary.preview?.takeIf {
                it.isNotBlank() && !isUtilityTitle(it)
            } ?: Conversation.DefaultTitle,
            createdAt = created,
            updatedAt = touched ?: created,
            serverId = server.id,
            serverSessionId = summary.id,
            remote = true,
            botProfile = profile?.trim()?.takeIf { it.isNotEmpty() },
        )
    }
}
