package com.onyx.app.ui.chat

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le branchement de la relecture des cartes (erreur #6 du projet Redde, 2026-12-09) : à la
 * fin d'un tour réussi, `ChatViewModel.settle` appelle `settleCards`, qui ne lit la
 * transcription **que** si la porte ([com.onyx.app.data.net.SettleCards.needed]) le demande,
 * jamais sur la route Dashboard (son flux porte les appels entiers), et pose les cartes
 * avant de lancer leur remplissage météo/heure.
 *
 * La mécanique (porte, mappage, résolution) est tenue par `SessionTranscriptTest` (core) ;
 * ici, le câblage du ViewModel — vérifications de source, comme `SilentTurnRescueTest`.
 */
class SettleCardsWiringTest {
    private val source = File("src/main/java/com/onyx/app/ui/chat/ChatViewModel.kt").readText()

    @Test
    fun `un tour reussi se clot par la relecture des cartes`() {
        assertTrue(
            "la clôture d'un tour réussi doit appeler settleCards",
            source.contains("settleCards(live.assistantId)"),
        )
    }

    @Test
    fun `la porte est consultee avant toute lecture`() {
        val gate = source.indexOf("if (!SettleCards.needed(reply)) return")
        val read = source.indexOf("SessionTranscript(server).newestMessages(")
        assertTrue("la porte doit exister dans settleCards", gate >= 0)
        assertTrue("la lecture doit exister dans settleCards", read >= 0)
        assertTrue("la porte doit être consultée **avant** la lecture", gate < read)
        assertTrue(
            "la lecture est celle de la référence : la session gardée, la fenêtre de 60",
            source.contains("SessionTranscript.SETTLE_WINDOW"),
        )
    }

    @Test
    fun `la route dashboard est exclue, ses appels arrivent entiers`() {
        assertTrue(
            "le Dashboard porte les appels entiers : pas de relecture sur sa route",
            source.contains("if (state.server.transport == Transport.HERMES_SERVE) return"),
        )
    }

    @Test
    fun `les cartes posees, le remplissage suit sans tenir le tour`() {
        val settle = source.indexOf("private fun settleCards(assistantId: String)")
        val fill = source.indexOf("fillCards(assistantId)", settle)
        assertTrue("settleCards doit lancer le remplissage après la pose", fill > settle)
        assertTrue(
            "le remplissage passe par la recherche du téléphone",
            source.contains("CardLookup.shared.fill(cards)"),
        )
        assertTrue(
            "et il ne pose que si les cartes n'ont pas changé entre-temps",
            source.contains("if (message.cards == cards) message.copy(cards = filled) else message"),
        )
    }
}
