package com.onyx.app.ui.chat

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le branchement de la pose des relances et des mentions (erreur #7 du projet Redde,
 * 2026-12-09) : les deux blocs pendaient du `Box` racine de `ChatScreen` **sans
 * `Modifier.align`** et naissaient au coin supérieur, sur la barre d'état. Ils sont désormais
 * ancrés en bas, sur la réserve du fil (`glassBottomInset`) — la géométrie elle-même est
 * tenue par `FollowUpsAnchorTest` (core) ; ici, le câblage de l'écran.
 *
 * Vérifications de source : elles portent sur le câblage, pas sur le rendu — c'est la capture
 * du banc qui juge le rendu.
 */
class FollowUpsAnchorWiringTest {
    private val screen = File("src/main/java/com/onyx/app/ui/chat/ChatScreen.kt").readText()

    /** Le bloc qui commence à [marker] et finit au prochain [end] (ou à la fin du fichier). */
    private fun block(marker: String, end: String? = null): String {
        val start = screen.indexOf(marker)
        require(start >= 0) { "bloc introuvable : $marker" }
        val stop = end?.let { screen.indexOf(it, start + marker.length) } ?: -1
        return screen.substring(start, if (stop > start) stop else minOf(screen.length, start + 2400))
    }

    @Test
    fun `les relances sont ancrees en bas, sur la reserve`() {
        val chips = block("visible = !state.isStreaming && state.followUps.isNotEmpty()")
        assertTrue(
            "les relances doivent être alignées en bas",
            chips.contains(".align(Alignment.BottomCenter)"),
        )
        assertTrue(
            "et posées sur la réserve du fil, pas sur une estimation",
            chips.contains("bottom = glassBottomInset"),
        )
        assertTrue(
            "la liste des mentions, ouverte, les soulève de sa hauteur mesurée",
            chips.contains("mentionMenuHeightPx.toDp()"),
        )
    }

    @Test
    fun `la liste des mentions est ancree en bas, elle aussi`() {
        val mentions = block("MentionSuggestions(\n                    bots = mentionSuggestions", end = "CompactComposerDock(")
        assertTrue(
            "les mentions doivent être alignées en bas",
            mentions.contains(".align(Alignment.BottomCenter)"),
        )
        assertTrue(
            "et posées sur la même réserve",
            mentions.contains(".padding(bottom = glassBottomInset)"),
        )
        assertTrue(
            "leur hauteur est mesurée, pour soulever les relances",
            mentions.contains("onSizeChanged { mentionMenuHeightPx = it.height }"),
        )
    }

    @Test
    fun `le composant des relances n a pas bouge`() {
        // Le composant était fidèle ; seul son ancrage était faux. Son contrat (envoi au tap,
        // arrivée échelonnée) reste celui de `FollowUpChips.kt`, non touché par ce lot.
        val chips = File("src/main/java/com/onyx/app/ui/chat/components/FollowUpChips.kt").readText()
        assertTrue(chips.contains("fun FollowUpChips("))
        assertTrue(chips.contains(".horizontalScroll(rememberScrollState())"))
    }
}
