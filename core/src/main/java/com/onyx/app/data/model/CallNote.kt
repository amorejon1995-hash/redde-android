package com.onyx.app.data.model

/**
 * Port de `CallNote` (Echo/Models/ReplyLanguage.swift): la nota que lleva lo primero que la
 * persona dice tras descolgar una llamada de su agente (`AgentCalls`), para que el agente lo
 * tome como la respuesta a su llamada. Por la API de Hermes va entre las instrucciones del
 * turno ([instruction]); por el Dashboard va pegada al mensaje, al final, donde la app la
 * esconde al mostrarlo ([note] / [strip]). Palabras al modelo: inglés, como en iOS.
 */
object CallNote {

    /** De la línea del agente, lo que cabe en la nota. */
    const val LINE_LIMIT = 500

    /** La instrucción del turno por la API: la llamada, y con qué abrió el agente. */
    fun instruction(line: String): String =
        "The user just answered your phone call (call_user) and is talking with you by voice. " +
            "You opened with: \"" + line.take(LINE_LIMIT) + "\" " +
            "This message is their answer: carry on from there, briefly, as on a call."

    const val OPENING = "\n\n[Answering your call. "

    /** La nota pegada al mensaje por el Dashboard: la línea, en una sola línea. */
    fun note(line: String): String =
        OPENING + "You opened with: \"" +
            line.take(LINE_LIMIT).replace("\n", " ") + "\"]"

    /**
     * Un mensaje releído del servidor, sin la nota. La nota solo se quita si cierra el mensaje
     * y su cuerpo no trae saltos de línea (la línea verdadera va aplanada por [note]: un salto
     * dentro del cuerpo sería texto de la persona, no la nota).
     */
    fun strip(text: String): String {
        if (!text.endsWith("\"]")) return text
        val at = text.lastIndexOf(OPENING)
        if (at < 0) return text
        if (text.substring(at + OPENING.length).contains("\n")) return text
        return text.substring(0, at)
    }
}
