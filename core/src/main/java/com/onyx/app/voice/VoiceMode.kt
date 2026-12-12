package com.onyx.app.voice

/**
 * Cómo se sostiene una conversación de voz (Réglages → Voix → Mode vocal) : la parte de
 * `Settings.VoiceEngine` de la referencia que este teléfono puede servir sin llave de un
 * tercero (Redde 1.3.118, R7).
 *
 * Los motores en vivo de la referencia (GPT-Live, Gemini Live, Grok Voice, ElevenLabs en
 * tiempo real) no están aquí: hablan con el servicio de voz del fabricante con la llave
 * propia de la persona, por un transporte de audio en tiempo real que esta app no tiene;
 * quedan fuera de esta rebanada, registrados en PROYECTO.md.
 */
enum class VoiceMode(val id: String, val label: String) {

    /** El teléfono oye, el agente responde, la voz de lectura lee la respuesta al final. */
    REDDE("redde", "Redde"),

    /**
     * Una llamada que se queda en el teléfono (`LocalCall` de la referencia, 2.5) : oye en
     * el dispositivo, el agente responde todo, y la respuesta se lee frase a frase mientras
     * se escribe, con la voz de lectura. Sin llave y sin servicio de voz.
     */
    LOCAL("local", "Local call"),
    ;

    companion object {
        fun fromId(id: String?): VoiceMode = entries.firstOrNull { it.id == id } ?: REDDE
    }
}
