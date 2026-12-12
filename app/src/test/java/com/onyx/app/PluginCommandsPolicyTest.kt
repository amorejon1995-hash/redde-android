package com.onyx.app

import com.onyx.app.push.PluginCommands
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Une écriture ne se rejoue pas** (Redde 1.3.113, audit de Claude).
 *
 * `dispatchAuto` retentait tout échec par l'autre connexion. Pour une lecture,
 * c'est un filet ; pour une écriture, c'est un **doublon** : la première tentative
 * a pu s'exécuter côté serveur et ne perdre que sa réponse (un délai, une coupure),
 * et la seconde exécute alors le même changement une deuxième fois — un élément
 * ajouté deux fois, un check-in répondu deux fois. Ici : la classification des
 * commandes (les deux lectures seules repassent), et le verrou de source qui
 * tient le garde dans le dispatch lui-même.
 */
class PluginCommandsPolicyTest {

    @Test
    fun `les deux lectures sont des lectures`() {
        assertTrue(PluginCommands.isRead("goals list"))
        assertTrue(PluginCommands.isRead("lists list"))
        assertTrue("les espaces ne changent rien", PluginCommands.isRead("  lists   list  "))
    }

    @Test
    fun `les lectures de R6 sont des lectures, ses ecritures n'en sont pas`() {
        // R6 (cierre 2.8): Waiting on You, the Work listing and the memory search
        // only read; answering, stopping and forgetting write, and never replay.
        assertTrue(PluginCommands.isRead("waiting"))
        assertTrue(PluginCommands.isRead("work list"))
        assertTrue(PluginCommands.isRead("work list default"))
        assertTrue(PluginCommands.isRead("memory find ZGVudGlzdA"))
        assertFalse(PluginCommands.isRead("work stop default W3"))
        assertFalse(PluginCommands.isRead("work answer default W3 once"))
        assertFalse(PluginCommands.isRead("memory forget eyJ9"))
        assertFalse(PluginCommands.isRead("follow done b1"))
        assertFalse(PluginCommands.isRead("follow drop b1"))
        assertFalse(PluginCommands.isRead("waiting now"))
    }

    @Test
    fun `tout le reste ecrit, et defaut du cote sur`() {
        assertFalse(PluginCommands.isRead("lists do l1 i2"))
        assertFalse(PluginCommands.isRead("lists add l1 Dune"))
        assertFalse(PluginCommands.isRead("goals step g1 done"))
        assertFalse(PluginCommands.isRead("goals keep g1"))
        assertFalse(PluginCommands.isRead("goals note g1 texte"))
        assertFalse(PluginCommands.isRead("goals answer g1 oui"))
        assertFalse(PluginCommands.isRead("goals end g1"))
        assertFalse("un verbe inconnu ne repasse jamais", PluginCommands.isRead("goals frobnicate g1"))
        assertFalse(PluginCommands.isRead(""))
        assertFalse(PluginCommands.isRead("lists"))
    }

    @Test
    fun `les lectures de R5 sont des lectures, ses ecritures n'en sont pas`() {
        // R5 (Proactive): the follow-through state, the kept facts, the blocked
        // headings and the dial are read back — they may cross over.
        assertTrue(PluginCommands.isRead("follow list"))
        assertTrue(PluginCommands.isRead("facts list"))
        assertTrue(PluginCommands.isRead("ideas blocked"))
        assertTrue(PluginCommands.isRead("proactive"))
        assertTrue(PluginCommands.isRead("jobs"))
        assertTrue(PluginCommands.isRead("cleared since 12"))
        // Its changes are said once: a switch flipped twice, a fact added twice.
        assertFalse(PluginCommands.isRead("follow set mail off"))
        assertFalse(PluginCommands.isRead("follow drop m1"))
        assertFalse(PluginCommands.isRead("facts add abc"))
        assertFalse(PluginCommands.isRead("facts remove abc"))
        assertFalse(PluginCommands.isRead("proactive set less"))
        assertFalse(PluginCommands.isRead("ideas block abc"))
        assertFalse(PluginCommands.isRead("ideas unblock abc"))
        assertFalse(PluginCommands.isRead("ideas touched default"))
        assertFalse(PluginCommands.isRead("cleared - a,b"))
    }

    @Test
    fun `le dispatch renvoie le premier resultat pour une ecriture`() {
        val source = File("src/main/java/com/onyx/app/push/PluginCommands.kt").readText()
        assertTrue(
            "le garde est dans dispatchAuto, avant le second essai",
            source.contains("if (!crossesOver(first, isWrite = !isRead(arg))) return first"),
        )
    }

    @Test
    fun `un refus prouve que rien n a tourne, meme pour une ecriture`() {
        // 1.3.119, #20/#27: the gateway refused the dispatch while validating
        // it — the command provably never ran, so the other route may serve
        // it, writes included. That is the dial's fix.
        assertTrue(PluginCommands.crossesOver(com.onyx.app.push.PluginReply.Refused("not_found"), isWrite = true))
        assertTrue(PluginCommands.crossesOver(com.onyx.app.push.PluginReply.Missing, isWrite = true))
        assertTrue(PluginCommands.crossesOver(com.onyx.app.push.PluginReply.Refused("not_found"), isWrite = false))
    }

    @Test
    fun `un echec au sort inconnu ne se rejoue jamais en ecriture`() {
        // The 1.3.113 rule, kept: a timeout may have executed — a write is
        // never sent twice. A read may cross on any failure.
        assertFalse(PluginCommands.crossesOver(com.onyx.app.push.PluginReply.Failed("timeout"), isWrite = true))
        assertTrue(PluginCommands.crossesOver(com.onyx.app.push.PluginReply.Failed("timeout"), isWrite = false))
        assertFalse(PluginCommands.crossesOver(com.onyx.app.push.PluginReply.Output("ok"), isWrite = false))
        assertFalse(PluginCommands.crossesOver(com.onyx.app.push.PluginReply.Output("ok"), isWrite = true))
    }
}
