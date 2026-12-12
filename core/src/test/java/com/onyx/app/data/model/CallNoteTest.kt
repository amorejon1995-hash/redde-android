package com.onyx.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La nota de una llamada descolgada (`CallNote`), tal como la referencia la define
 * (Echo/Models/ReplyLanguage.swift): la instrucción por la API, la nota pegada por el
 * Dashboard y su retirada al releer — incluida la guarda de que un texto de la persona que
 * casualmente cierre igual no pierda su cola.
 */
class CallNoteTest {

    @Test
    fun `la instruccion dice la llamada y con que abrio`() {
        val text = CallNote.instruction("The oven is still on.")
        assertEquals(
            "The user just answered your phone call (call_user) and is talking with you by voice. " +
                "You opened with: \"The oven is still on.\" " +
                "This message is their answer: carry on from there, briefly, as on a call.",
            text,
        )
    }

    @Test
    fun `la instruccion recorta la linea a su limite`() {
        val line = "x".repeat(CallNote.LINE_LIMIT + 50)
        val text = CallNote.instruction(line)
        assertTrue(text.contains("x".repeat(CallNote.LINE_LIMIT)))
        assertTrue(!text.contains("x".repeat(CallNote.LINE_LIMIT + 1)))
    }

    @Test
    fun `la nota del dashboard aplana la linea`() {
        assertEquals(
            "I am downstairs\n\n[Answering your call. You opened with: \"One line. Still one line.\"]",
            "I am downstairs" + CallNote.note("One line.\nStill one line."),
        )
    }

    @Test
    fun `strip quita la nota que cierra el mensaje`() {
        val said = "Yes, turn it off"
        assertEquals(said, CallNote.strip(said + CallNote.note("The oven is still on.")))
    }

    @Test
    fun `strip no toca un mensaje sin nota`() {
        val said = "A plain answer\"]"
        assertEquals(said, CallNote.strip(said))
    }

    @Test
    fun `strip no quita una cola con saltos de linea`() {
        // Un cuerpo con salto tras la apertura no puede ser la nota (la línea va aplanada):
        // es texto de la persona y se queda entero.
        val said = "Look at this\n\n[Answering your call. You opened with: \"one\"\nand two\"]"
        assertEquals(said, CallNote.strip(said))
    }

    @Test
    fun `strip no quita una nota que no cierra el mensaje`() {
        val said = "Words" + CallNote.note("Hi.") + " and more after"
        assertEquals(said, CallNote.strip(said))
    }
}
