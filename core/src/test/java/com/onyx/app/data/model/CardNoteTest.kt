package com.onyx.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** La nota d'une réponse à une carte (`CardNote`, miroir d'`AsideNote.swift`) : posée, relue, ôtée. */
class CardNoteTest {

    @Test
    fun `la nota se escribe y se lee`() {
        val said = "the user picked: \"Green Tea\""
        val text = "Green Tea" + CardNote.note("choice|Tea?|Green,Black", said)
        assertEquals("\n\n[Redde card choice|Tea?|Green,Black: the user picked: \"Green Tea\"]", CardNote.note("choice|Tea?|Green,Black", said))
        val split = CardNote.split(text)
        assertEquals("Green Tea", split.text)
        assertEquals("choice|Tea?|Green,Black", split.key)
        assertEquals(said, split.said)
        assertEquals("Green Tea", CardNote.strip(text))
    }

    @Test
    fun `sin nota, el texto queda como esta`() {
        val split = CardNote.split("Just words")
        assertEquals("Just words", split.text)
        assertNull(split.key)
        assertNull(split.said)
        assertNull(CardNote.find("Just words"))
    }

    @Test
    fun `find la encuentra entre otras notas`() {
        val text = "Do these: A" + CardNote.note("plan|Trip|1", "plan {\"title\":\"Trip\"}") + "\n\n[Redde: other note]"
        val found = CardNote.find(text)!!
        assertEquals("plan|Trip|1", found.first)
        assertEquals("plan {\"title\":\"Trip\"}", found.second)
    }

    @Test
    fun `una nota que no cierra el mensaje no se quita con strip`() {
        val text = "Words" + CardNote.note("k", "s") + " and more"
        assertEquals(text, CardNote.strip(text))
        // Pero find sí la lee.
        assertEquals("k" to "s", CardNote.find(text))
    }
}
