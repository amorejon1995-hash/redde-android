package com.onyx.app.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * **L'arithmétique du miroir** (1.3.108, divergence #12).
 *
 * Le champ de capture tient ce que la page a déjà reçu ; chaque édition devient
 * des effacements puis une queue neuve, **dans cet ordre** — rejouée ainsi, la
 * page finit par montrer exactement ce que le miroir montre. C'est ce contrat
 * qui permet d'écrire au fil de l'eau au lieu d'attendre un envoi groupé.
 */
class DirectTypingTest {

    @Test
    fun `une frappe ajoute sa lettre, sans rien effacer`() {
        assertEquals(DirectTyping.Forward(0, "d"), DirectTyping.forward("abc", "abcd"))
    }

    @Test
    fun `un collage traverse d un coup`() {
        assertEquals(
            DirectTyping.Forward(0, "alfredo@example.com"),
            DirectTyping.forward("", "alfredo@example.com"),
        )
    }

    @Test
    fun `un effacement compte ses caracteres`() {
        assertEquals(DirectTyping.Forward(1, ""), DirectTyping.forward("abcd", "abc"))
        assertEquals(DirectTyping.Forward(3, ""), DirectTyping.forward("abcdef", "abc"))
        assertEquals(DirectTyping.Forward(6, ""), DirectTyping.forward("secret", ""))
    }

    @Test
    fun `une queue remplacee repart de son prefixe commun`() {
        // « teh » corrigé en « the » : le `t` reste, `eh` s'efface, `he` se tape.
        assertEquals(DirectTyping.Forward(2, "he"), DirectTyping.forward("teh", "the"))
        assertEquals(DirectTyping.Forward(2, "Xcd"), DirectTyping.forward("abcd", "abXcd"))
    }

    @Test
    fun `aucun changement ne coute rien`() {
        assertEquals(DirectTyping.Forward(0, ""), DirectTyping.forward("abc", "abc"))
        assertEquals(DirectTyping.Forward(0, ""), DirectTyping.forward("", ""))
    }

    @Test
    fun `un caractere hors BMP vaut une seule touche d effacement`() {
        assertEquals(DirectTyping.Forward(1, ""), DirectTyping.forward("a\uD83D\uDE00", "a"))
    }

    @Test
    fun `la pastille effacement retire le meme caractere du miroir`() {
        // La pastille ⌫ efface sur la page sans passer par le champ : le miroir
        // doit perdre la même lettre, sinon l'édition suivante l'effacerait
        // une seconde fois. Un caractère hors BMP part entier, jamais à moitié.
        assertEquals("ab", DirectTyping.dropLastCodePoint("abc"))
        assertEquals("", DirectTyping.dropLastCodePoint("a"))
        assertEquals("", DirectTyping.dropLastCodePoint(""))
        assertEquals("a", DirectTyping.dropLastCodePoint("a\uD83D\uDE00"))
    }
}
