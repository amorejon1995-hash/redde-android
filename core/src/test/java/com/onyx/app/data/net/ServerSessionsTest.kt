package com.onyx.app.data.net

import com.onyx.app.data.model.Conversation
import com.onyx.app.data.model.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Les conversations du **serveur** vues par le registre local.
 *
 * Le défaut observé : le volet des conversations ne montrait que ce que l'app avait **écrit sur
 * ce téléphone**. Les sessions du serveur — 53 d'entre elles, dont celles de la CLI et des
 * autres appareils — restaient invisibles, et le volet paraissait vide alors que le serveur
 * répondait parfaitement.
 *
 * Ces tests tiennent la règle : une session du serveur devient une conversation **distante**
 * (une projection, pas une copie), jamais deux fois, et l'identifiant local est stable.
 */
class ServerSessionsTest {

    private fun server(id: String = "srv-1") = ServerConfig(
        id = id,
        name = "Redde",
        baseUrl = "https://example.test",
    )

    private fun summary(
        id: String,
        title: String? = "Un titre",
        startedAt: Double? = 1_700_000_000.0,
        lastActive: Double? = null,
    ) = SessionSummary(
        id = id,
        title = title,
        startedAt = startedAt,
        lastActive = lastActive,
    )

    @Test
    fun `une session du serveur devient une conversation distante`() {
        val made = ServerSessions.conversation(server(), summary("s1"))

        assertEquals("s1", made.serverSessionId)
        assertEquals("srv-1", made.serverId)
        assertTrue("la conversation vient du serveur", made.remote)
        assertEquals("Un titre", made.title)
    }

    @Test
    fun `une session deja connue n est pas dupliquee`() {
        val known = listOf(
            Conversation(
                id = "local-1",
                createdAt = 0L,
                updatedAt = 0L,
                serverId = "srv-1",
                serverSessionId = "s1",
            ),
        )

        val made = ServerSessions.conversations(server(), listOf(summary("s1"), summary("s2")), known)

        assertEquals(1, made.size)
        assertEquals("s2", made.first().serverSessionId)
    }

    @Test
    fun `les conversations distantes sont triees de la plus recente a la plus ancienne`() {
        val summaries = listOf(
            summary("vieux", startedAt = 1_000.0),
            summary("recent", startedAt = 9_000.0),
            summary("milieu", startedAt = 5_000.0),
        )

        val made = ServerSessions.conversations(server(), summaries, emptyList())

        assertEquals(listOf("recent", "milieu", "vieux"), made.map { it.serverSessionId })
    }

    @Test
    fun `l identifiant local est stable et propre`() {
        val first = ServerSessions.localId("srv-1", "abc")
        val second = ServerSessions.localId("srv-1", "abc")

        assertEquals(first, second)
        assertTrue("l identifiant ne doit pas contenir d espace : $first", !first.contains(' '))
    }

    @Test
    fun `une session sans titre garde le titre par defaut`() {
        val made = ServerSessions.conversation(server(), summary("s1", title = null))

        assertEquals(Conversation.DefaultTitle, made.title)
    }

    @Test
    fun `une conversation locale n est pas distante`() {
        val local = Conversation(id = "c", createdAt = 0L, updatedAt = 0L)

        assertFalse(local.remote)
    }

    /**
     * **Le défaut « j'ai 3 bots ».**
     *
     * Le chat d'un bot (son `canonical_session`) n'est pas une conversation de la liste : il
     * s'ouvre par la tuile du bot. L'importer comme les autres faisait apparaître tout seul une
     * ligne vide par bot — titrée de son nom, sans aperçu — juste après qu'on eut créé une
     * conversation avec l'un d'eux.
     */
    @Test
    fun `le chat d un bot n est pas importe comme conversation`() {
        val imported = ServerSessions.conversations(
            server = server(),
            summaries = listOf(
                summary("sess-coder", title = "coder"),
                summary("sess-kilo", title = "kilo"),
                summary("sess-vraie", title = "Une vraie conversation"),
            ),
            known = emptyList(),
            botChats = setOf("sess-coder", "sess-kilo"),
        )

        assertEquals(listOf("Une vraie conversation"), imported.map { it.title })
    }

    @Test
    fun `sans roster connu, rien n est ecarte`() {
        // Au tout premier lancement le roster n'est pas encore gardé : on n'écarte rien plutôt
        // que d'écarter au hasard.
        val imported = ServerSessions.conversations(
            server = server(),
            summaries = listOf(summary("sess-a", title = "a"), summary("sess-b", title = "b")),
            known = emptyList(),
        )

        assertEquals(2, imported.size)
    }

    /**
     * Les lignes que l'ancien import a déjà écrites doivent **partir**, sinon le correctif ne
     * corrigerait que l'avenir et les lignes vides resteraient dans la liste du propriétaire.
     *
     * On n'y touche que si elles sont **distantes** : une conversation écrite ici peut être le fil
     * ouvert avec le bot, et c'est celle-là qu'il faut garder.
     */
    @Test
    fun `les lignes deja ecrites d un chat de bot sont listees pour effacement`() {
        val importedBotChat = Conversation(
            id = "srv-srv-1-sess-coder",
            title = "coder",
            createdAt = 0L,
            updatedAt = 0L,
            serverId = "srv-1",
            serverSessionId = "sess-coder",
            remote = true,
        )
        val writtenHere = importedBotChat.copy(id = "conv-vraie", remote = false)

        val stale = ServerSessions.staleBotChats(
            known = listOf(importedBotChat, writtenHere),
            botChats = setOf("sess-coder"),
        )

        assertEquals(listOf("srv-srv-1-sess-coder"), stale)
    }

    /**
     * **Le visage d'une conversation réimportée.**
     *
     * Une conversation relue du serveur n'a ni titre de bot ni `canonical_session` : le seul lien
     * qui lui reste est son profil. L'import doit donc l'écrire — sinon, après une réinstallation,
     * toutes les conversations portent le visage d'Onyx au lieu de celui de leur bot.
     */
    @Test
    fun `une conversation importee porte le profil qui la nomme`() {
        val made = ServerSessions.conversation(server(), summary("s1", title = "Un titre"), "coder")

        assertEquals("coder", made.botProfile)
        assertEquals("un profil vide ne compte pas", null, ServerSessions.conversation(server(), summary("s2"), "  ")?.botProfile)
    }

    @Test
    fun `l import transmet le profil de chaque session`() {
        val imported = ServerSessions.conversations(
            server = server(),
            summaries = listOf(summary("a", title = "a"), summary("b", title = "b")),
            known = emptyList(),
            profileOf = { summary -> if (summary.id == "a") "coder" else "kilo" },
        )

        assertEquals(mapOf("a" to "coder", "b" to "kilo"), imported.associate { it.serverSessionId to it.botProfile })
    }

    private fun routineSummary(id: String) = SessionSummary(
        id = id,
        title = "[redde-notify] When you've gone quiet · Dec 12 12:26",
        startedAt = 1_765_542_360.0,
        source = "cron",
    )

    @Test
    fun `une routine n entre pas dans la liste, meme avec note`() {
        // 1.3.119, #26: the hourly gone-quiet runs that end in [SILENT] leave
        // no note and must not flood the main Chats list; a run the phone
        // held a briefing for kept its row, so its chat could open from the
        // briefing sheet.
        // **Amended 1.3.120, #31:** the exception is closed — no cron run
        // lists, noted or not; the sheet opens the run's chat on demand
        // (`runConversation`). Only the ordinary session imports here.
        val imported = ServerSessions.conversations(
            server = server(),
            summaries = listOf(routineSummary("quiet-1"), routineSummary("quiet-2"), summary("s9")),
            known = emptyList(),
        )
        assertEquals(listOf("s9"), imported.map { it.serverSessionId })
        assertTrue(ServerSessions.isRoutineRun(routineSummary("quiet-1")))
        assertFalse(ServerSessions.isRoutineRun(summary("s9")))
    }

    @Test
    fun `une session cron quelconque ne s importe pas, en cours ou fermee`() {
        // 1.3.120, #31: not only `[redde-notify]` routines — every cron
        // session stays out of the Chats list, including a live one the
        // server has not named yet, whose preview is the generic preamble.
        val live = SessionSummary(
            id = "live-1",
            title = null,
            preview = "[IMPORTANT: You are running as a scheduled cron job. DELIVER the result.]",
            source = "cron",
            startedAt = 1_765_560_000.0,
        )
        val own = SessionSummary(
            id = "own-1",
            title = "Morning stretches · Dec 12 12:00",
            source = "cron",
            startedAt = 1_765_500_000.0,
        )
        val imported = ServerSessions.conversations(
            server = server(),
            summaries = listOf(live, own, summary("s1")),
            known = emptyList(),
        )
        assertEquals(listOf("s1"), imported.map { it.serverSessionId })
        assertTrue(ServerSessions.isCronSession(live))
        assertTrue(ServerSessions.isUtilitySession(own))
    }

    @Test
    fun `le preambule cron n est jamais un titre`() {
        // 1.3.120, #31: a session carrying the preamble where its name or
        // its preview should be falls back to the default title — the raw
        // machinery never heads a row.
        val named = SessionSummary(
            id = "p1",
            title = "[IMPORTANT: You are running as a scheduled cron job. DELIVER…",
            source = "cron",
        )
        assertEquals(null, ServerSessions.localTitle(named))
        val previewed = SessionSummary(
            id = "p2",
            title = null,
            preview = "[IMPORTANT: You are running as a scheduled cron job. DELIVER…",
            source = "cron",
        )
        assertEquals(Conversation.DefaultTitle, ServerSessions.conversation(server(), previewed).title)
        assertTrue(ServerSessions.isUtilityTitle(previewed.preview!!))
    }

    @Test
    fun `les sessions de suggestions ne s importent pas`() {
        // 1.3.120, #32: the follow-up chips' own turns get sessions titled
        // by their ask; the mechanism works, its sessions are not chats —
        // by title or by preview, they stay out of the list.
        val byTitle = SessionSummary(
            id = "sug-1",
            title = "Suggest three short follow-up questions #15",
            source = "api_server",
        )
        val byPreview = SessionSummary(
            id = "sug-2",
            title = null,
            preview = "Suggest three short follow-up questions I might ask next. One per line…",
            source = "api_server",
        )
        val imported = ServerSessions.conversations(
            server = server(),
            summaries = listOf(byTitle, byPreview, summary("s1")),
            known = emptyList(),
        )
        assertEquals(listOf("s1"), imported.map { it.serverSessionId })
        assertTrue(ServerSessions.isSuggestionSession(byTitle))
        assertTrue(ServerSessions.isSuggestionSession(byPreview))
        assertFalse(ServerSessions.isSuggestionSession(summary("s1")))
    }

    @Test
    fun `les lignes utilitaires deja ecrites sont listees pour effacement`() {
        // 1.3.120, #31/#32, resserré par la 1.3.122, #36 : le balayage ne suit
        // plus que l'**identité** — une ligne distante dont la session figure
        // dans la liste utilitaire du serveur est reprise ; une ligne dont le
        // titre **ressemble** à celui d'une session utilitaire (préambule de
        // cron, question de suggestions, étiquette [redde-notify]) mais dont
        // la session n'est pas marquée utilitaire par le serveur **reste** :
        // c'est la conversation légitime du propriétaire qui commencerait par
        // un de ces textes — le cas mauvais planté de la contrarrevisión.
        fun row(id: String, title: String, session: String, remote: Boolean = true) = Conversation(
            id = id,
            title = title,
            createdAt = 0L,
            updatedAt = 0L,
            serverId = "srv-1",
            serverSessionId = session,
            remote = remote,
        )
        val known = listOf(
            row("r1", "[IMPORTANT: You are running as a scheduled cron job. DELIVER…", "live-1"),
            row("r2", "Suggest three short follow-up questions #16", "sug-9"),
            row("r3", "[redde-notify] When you've gone quiet · Dec 12 12:26", "quiet-7"),
            row("r4", "Morning stretches · Dec 12 12:00", "own-3"),
            row("r5", "[IMPORTANT: You are running as a scheduled cron job. DELIVER…", "mine", remote = false),
            row("r6", "Une vraie conversation", "s1"),
        )
        val stale = ServerSessions.staleUtilityRows(known, utilitySessions = setOf("own-3"))
        assertEquals(listOf("r4"), stale)
    }

    @Test
    fun `le chat d une routine s ouvre a la demande, titre par sa note`() {
        // 1.3.120, #31: with no row in the registry, the briefing sheet
        // builds the run's conversation from the session it names — remote,
        // stable id, the briefing's own title (never the preamble).
        val made = ServerSessions.runConversation(server(), "quiet-2", "When you've gone quiet")
        assertEquals("quiet-2", made.serverSessionId)
        assertEquals(ServerSessions.localId("srv-1", "quiet-2"), made.id)
        assertTrue(made.remote)
        assertEquals("When you've gone quiet", made.title)
        assertEquals(
            Conversation.DefaultTitle,
            ServerSessions.runConversation(server(), "quiet-3", " ").title,
        )
    }

    @Test
    fun `le titre d une routine lit son heure dans le fuseau du telephone`() {
        // 1.3.119, #26: the title's stamp is the server's UTC; the list must
        // read it in this phone's zone.
        val local = ServerSessions.localTitle(routineSummary("quiet-1"))
        val expected = java.time.LocalDateTime.of(2025, 12, 12, 12, 26)
            .atZone(java.time.ZoneOffset.UTC)
            .withZoneSameInstant(java.time.ZoneId.systemDefault())
        val stamp = java.time.format.DateTimeFormatter.ofPattern("MMM d HH:mm", java.util.Locale.US).format(expected)
        assertEquals("[redde-notify] When you've gone quiet · $stamp", local)
        // A non-cron title passes through untouched.
        assertEquals("Un titre", ServerSessions.localTitle(summary("s1")))
    }

    @Test
    fun `une ligne distante reclamee par le chat du bot est balayee`() {
        // 1.3.126, #41: the session « Llamarme probar llamada » was imported as
        // a remote row before the default bot's chat learned it was its own
        // session — the same session then lived twice in the list.
        val botChat = Conversation(
            id = "bot-default",
            createdAt = 0L,
            updatedAt = 0L,
            serverId = "srv-1",
            serverSessionId = "api-b355",
        )
        val claimedRow = Conversation(
            id = ServerSessions.localId("srv-1", "api-b355"),
            createdAt = 0L,
            updatedAt = 0L,
            serverId = "srv-1",
            serverSessionId = "api-b355",
            title = "Llamarme probar llamada",
            remote = true,
        )
        val unclaimedRow = Conversation(
            id = ServerSessions.localId("srv-1", "cli-9"),
            createdAt = 0L,
            updatedAt = 0L,
            serverId = "srv-1",
            serverSessionId = "cli-9",
            remote = true,
        )

        val stale = ServerSessions.staleClaimedRows(listOf(botChat, claimedRow, unclaimedRow))

        assertEquals(listOf(claimedRow.id), stale)
    }

    @Test
    fun `une session s ouvre sous la conversation qui la porte deja`() {
        // 1.3.126, #41: opening a session (a briefing's run, a note) lands on
        // the conversation that carries it — the local face first — and only
        // builds a row when no conversation carries it yet.
        val botChat = Conversation(
            id = "bot-default",
            createdAt = 0L,
            updatedAt = 0L,
            serverId = "srv-1",
            serverSessionId = "api-b355",
        )
        val remoteRow = Conversation(
            id = ServerSessions.localId("srv-1", "cli-9"),
            createdAt = 0L,
            updatedAt = 0L,
            serverId = "srv-1",
            serverSessionId = "cli-9",
            remote = true,
        )
        val known = listOf(botChat, remoteRow)

        assertEquals(
            "bot-default",
            ServerSessions.conversationForSession(known, server(), "api-b355", "Llamarme probar llamada").id,
        )
        assertEquals(
            remoteRow.id,
            ServerSessions.conversationForSession(known, server(), "cli-9", "CLI").id,
        )
        val built = ServerSessions.conversationForSession(known, server(), "quiet-7", "When you've gone quiet")
        assertEquals(ServerSessions.localId("srv-1", "quiet-7"), built.id)
        assertTrue(built.remote)
        assertEquals("When you've gone quiet", built.title)
    }
}
