package com.onyx.app.voice

import org.junit.Assert.assertEquals
import org.junit.Test

/** El corte en frases de la llamada local (R7): completo solo lo cerrado y seguido de espacio. */
class StreamedSentencesTest {

    @Test
    fun `closed sentences are complete, the open one is the tail`() {
        val (sentences, tail) = StreamedSentences.split("One done. Two done! Three is still grow")
        assertEquals(listOf("One done.", "Two done!"), sentences)
        assertEquals("Three is still grow", tail)
    }

    @Test
    fun `a decimal point does not cut`() {
        val (sentences, tail) = StreamedSentences.split("It costs 3.5 dollars. Paid")
        assertEquals(listOf("It costs 3.5 dollars."), sentences)
        assertEquals("Paid", tail)
    }

    @Test
    fun `question and ellipsis close a sentence`() {
        val (sentences, tail) = StreamedSentences.split("Ready? Wait… Go now")
        assertEquals(listOf("Ready?", "Wait…"), sentences)
        assertEquals("Go now", tail)
    }

    @Test
    fun `a closing quote rides with its sentence`() {
        val (sentences, tail) = StreamedSentences.split("She said \"go home.\" Then left")
        assertEquals(listOf("She said \"go home.\""), sentences)
        assertEquals("Then left", tail)
    }

    @Test
    fun `no punctuation yet means everything is tail`() {
        val (sentences, tail) = StreamedSentences.split("Still writing this one")
        assertEquals(emptyList<String>(), sentences)
        assertEquals("Still writing this one", tail)
    }

    @Test
    fun `a sentence closed at the very end without a space stays tail until the stream closes`() {
        // Sin espacio tras el punto, el texto aún puede crecer («3.» → «3.5»): la frase
        // no se entrega como completa; la leerá la cola al cerrar el flujo.
        val (sentences, tail) = StreamedSentences.split("One done.")
        assertEquals(emptyList<String>(), sentences)
        assertEquals("One done.", tail)
    }

    @Test
    fun `empty text splits to nothing`() {
        val (sentences, tail) = StreamedSentences.split("")
        assertEquals(emptyList<String>(), sentences)
        assertEquals("", tail)
    }

    @Test
    fun `a newline after punctuation also closes a sentence`() {
        val (sentences, tail) = StreamedSentences.split("First line.\nSecond grows")
        assertEquals(listOf("First line."), sentences)
        assertEquals("Second grows", tail)
    }
}
