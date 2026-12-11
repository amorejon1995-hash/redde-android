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
    fun `le dispatch renvoie le premier resultat pour une ecriture`() {
        val source = File("src/main/java/com/onyx/app/push/PluginCommands.kt").readText()
        assertTrue(
            "le garde est dans dispatchAuto, avant le second essai",
            source.contains("if (!isRead(arg)) return first"),
        )
    }
}
