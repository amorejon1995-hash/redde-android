package com.onyx.app.data.model

/**
 * Port de `CardNote` (Echo/Models/AsideNote.swift) : la nota invisible que lleva un mensaje del
 * usuario cuando responde a una tarjeta — "[Redde card <clave>: <lo dicho>]". El agente la lee
 * como parte del mensaje; la app la quita de la vista y la usa para marcar la tarjeta respondida
 * cuando la conversación se relee. Palabras al modelo: inglés, como en iOS.
 */
object CardNote {
    const val OPENING = "\n\n[Redde card "

    fun note(key: String, said: String): String = OPENING + key + ": " + said + "]"

    /** Un mensaje releído: sus palabras propias, y la clave y lo dicho de la tarjeta respondida. */
    data class Split(val text: String, val key: String?, val said: String?)

    fun split(text: String): Split {
        if (!text.endsWith("]")) return Split(text, null, null)
        val at = text.lastIndexOf(OPENING)
        if (at < 0) return Split(text, null, null)
        val body = text.substring(at + OPENING.length, text.length - 1)
        val colon = body.indexOf(": ")
        if (colon < 0) return Split(text, null, null)
        return Split(text.substring(0, at), body.substring(0, colon), body.substring(colon + 2))
    }

    /** El texto sin la nota (cuando la nota cierra el mensaje). */
    fun strip(text: String): String = split(text).text

    /**
     * La tarjeta que un mensaje respondió, esté la nota donde esté entre las demás notas del
     * mensaje: (clave, lo dicho), o null.
     */
    fun find(text: String): Pair<String, String>? {
        val at = text.indexOf(OPENING)
        if (at < 0) return null
        val rest = text.substring(at + OPENING.length)
        val next = rest.indexOf("]\n\n[")
        val lastClose = rest.lastIndexOf(']')
        val end = when {
            next >= 0 -> next
            lastClose >= 0 -> lastClose
            else -> rest.length
        }
        val body = rest.substring(0, end)
        val colon = body.indexOf(": ")
        if (colon < 0) return null
        return body.substring(0, colon) to body.substring(colon + 2)
    }
}
