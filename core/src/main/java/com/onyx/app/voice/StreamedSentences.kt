package com.onyx.app.voice

/**
 * El corte de una respuesta que aún se escribe en frases completas (R7, la llamada
 * local): lo que la voz de lectura puede decir ya, y lo que aún puede crecer.
 *
 * Una frase está completa cuando su puntuación final (`.`, `!`, `?`, `…`, con las
 * comillas o paréntesis que la cierren) va seguida de un espacio: el texto que sigue
 * ya no puede cambiarla. Un decimal (`3.5`) no corta — su punto no va seguido de
 * espacio — y el resto, sin puntuación cerrada, es la cola: lo leerá el cierre del
 * flujo (`VoiceSession.endStreamedReply`), entero, cuando la respuesta termine.
 *
 * Puro y sin estado: quien llama guarda cuántas frases ya entregó y pide el resto.
 */
object StreamedSentences {

    /** Las frases completas de [text] y su cola, en orden. */
    fun split(text: String): Pair<List<String>, String> {
        val sentences = mutableListOf<String>()
        var start = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '.' || c == '!' || c == '?' || c == '…') {
                var j = i + 1
                while (j < text.length && text[j] in ".!?…\"'”’)]") j++
                if (j < text.length && text[j].isWhitespace()) {
                    val sentence = text.substring(start, j).trim()
                    if (sentence.isNotEmpty()) sentences += sentence
                    start = j
                    i = j
                    continue
                }
                i = j
                continue
            }
            i++
        }
        return sentences to text.substring(start).trim()
    }

    /** Solo las frases completas de [text]. */
    fun complete(text: String): List<String> = split(text).first

    /** Solo la cola de [text]: lo que sigue a su última frase completa. */
    fun tail(text: String): String = split(text).second
}
