package com.onyx.app.ui.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Les relances vivent au-dessus du champ, pas sur la barre d'état** (erreur #7 du projet
 * Redde, 2026-12-09).
 *
 * Les captures du propriétaire : au bout d'un tour, les suggestions de la suite (« ¿Quieres
 * ver las ofertas de otra tienda cercana? », « Muéstrame el listado completo ») paraissaient
 * comme deux capsules sombres **tronquées en haut de l'écran**, par-dessus l'heure et les
 * icônes du système. La cause est dans la pose, pas dans le composant : le bloc des relances
 * (et, à côté de lui, la liste des mentions `@`) pendait du `Box` racine **sans
 * `Modifier.align`** — un enfant de `Box` sans alignement tombe au `contentAlignment` par
 * défaut, `TopStart`, et composé après la barre du haut il se dessine aussi **par-dessus**
 * elle. Sur la référence, les relances sont dans un `safeAreaInset` du bas, immédiatement
 * au-dessus du compositeur.
 *
 * Ce test tient la géométrie de la pose corrigée, sans appareil, sur les mêmes cas mesurés
 * que `ChatThreadReserveTest` : ancrée en bas sur la **réserve du fil** (la pile mesurée plus
 * l'écart de la maison), la rangée des relances a son bas exactement au haut de la réserve —
 * jamais dans la bande de l'en-tête, jamais sur la carte du compositeur — et la liste des
 * mentions, quand elle s'ouvre, la soulève de sa propre hauteur : un seul empilement, dans
 * l'ordre de la référence (champ, mentions, relances).
 */
class FollowUpsAnchorTest {

    /** Cadre de référence : 1080 × 2400 px à 420 dpi → 411 × 914 dp, barre d'état 24 dp. */
    private val windowDp = 914
    private val statusBarDp = 24

    /** Le bas de l'en-tête : la barre d'état (24 dp) plus la vitre du haut (64 dp). */
    private val headerBottomDp = statusBarDp + 64

    /** La rangée des relances : ses rembourrages (4 + 10) et une capsule (~36 dp). */
    private val chipsDp = 50

    /** La liste des mentions ouverte : trois lignes de bots. */
    private val mentionDp = 132

    private data class Case(
        val label: String,
        val composerDp: Int,
        val bottomRowDp: Int,
        val imeDp: Int,
        val navigationDp: Int,
    )

    private val cases = listOf(
        Case("réponse courte", 132, 86, 0, 24),
        Case("bandeau d'erreur", 176, 86, 0, 24),
        Case("pièce jointe", 198, 86, 0, 24),
        Case("police 1,3×", 172, 104, 0, 24),
        Case("pliable déplié", 132, 86, 0, 48),
        Case("clavier ouvert", 132, 86, 288, 24),
    )

    @Test
    fun `les relances sont posees sur la reserve, sous l entete et au-dessus de la pile`() {
        val report = StringBuilder(
            "\nTABLE DES RELANCES — dp\n" +
                "cas                 réserve  haut    bas     haut de pile  verdict\n",
        )
        cases.forEach { cas ->
            val reserve = ComposerStacking.threadBottomReserveDp(
                composerDp = cas.composerDp,
                bottomRowDp = cas.bottomRowDp,
                imeDp = cas.imeDp,
                navigationBarsDp = cas.navigationDp,
            )
            val stack = ComposerStacking.stackHeightDp(
                composerDp = cas.composerDp,
                bottomRowDp = cas.bottomRowDp,
                imeDp = cas.imeDp,
                navigationBarsDp = cas.navigationDp,
            )
            val top = ComposerStacking.aboveStackTopDp(windowDp, reserve, chipsDp)
            val bottom = top + chipsDp
            assertEquals(
                "${cas.label} : le bas de la rangée doit tomber sur le haut de la réserve",
                windowDp - reserve,
                bottom,
            )
            assertFalse(
                "${cas.label} : la rangée ne doit jamais entrer dans la bande de l'en-tête " +
                    "(haut $top, bas de l'en-tête $headerBottomDp)",
                ComposerStacking.overlapsHeader(top, headerBottomDp),
            )
            assertTrue(
                "${cas.label} : la rangée ne doit pas toucher la pile (bas $bottom, " +
                    "haut de pile ${windowDp - stack})",
                ComposerStacking.clearsStack(top, chipsDp, windowDp, stack),
            )
            assertEquals(
                "${cas.label} : l'écart au-dessus de la pile est celui de la maison",
                ComposerStacking.StackGapDp,
                (windowDp - stack) - bottom,
            )
            report.append(
                "%-19s %-8d %-7d %-7d %-13d %s\n".format(cas.label, reserve, top, bottom, windowDp - stack, "ok"),
            )
        }
        print(report)
    }

    @Test
    fun `l ancienne pose tombait sur la barre d etat`() {
        // **La morsure.** Sans alignement, le bloc naissait à `TopStart` : son haut valait
        // **zéro** — en pleine barre d'état, par-dessus l'heure et les icônes, et tronqué par
        // le bord de l'écran : exactement les captures du propriétaire.
        val oldTop = 0
        assertTrue(
            "l'ancienne pose recouvrait l'en-tête",
            ComposerStacking.overlapsHeader(oldTop, headerBottomDp),
        )
        assertTrue(
            "et la barre d'état elle-même (24 dp) était sous la rangée",
            oldTop + chipsDp > statusBarDp,
        )
    }

    @Test
    fun `la liste des mentions souleve les relances de sa hauteur, sans les toucher`() {
        val reserve = ComposerStacking.threadBottomReserveDp(132, 86, 0, 24)
        // La liste, posée sur la réserve ; les relances, soulevées de la hauteur de la liste.
        val mentionTop = ComposerStacking.aboveStackTopDp(windowDp, reserve, mentionDp)
        val chipsTop = ComposerStacking.aboveStackTopDp(windowDp, reserve + mentionDp, chipsDp)
        assertEquals(
            "le bas des relances touche le haut de la liste : un seul empilement, aucun trou",
            mentionTop,
            chipsTop + chipsDp,
        )
        assertFalse(
            "même soulevées, les relances restent sous l'en-tête",
            ComposerStacking.overlapsHeader(chipsTop, headerBottomDp),
        )
    }
}
