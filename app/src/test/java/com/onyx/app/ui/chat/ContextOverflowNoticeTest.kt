package com.onyx.app.ui.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La reconnaissance du refus « conversation trop grosse » du gateway.
 *
 * Les trois copies sont celles de `agent/turn_failure_copy.py` côté Hermes, **verbatim**
 * (le nom du modèle varie, ici « hermes-nuc » comme sur le téléphone du propriétaire) :
 * c'est le texte exact que l'app peignait sans sortie le 2026-12-10. La reconnaissance
 * porte la récupération — elle doit donc prendre les trois copies, et rien d'autre :
 * une réponse qui *parle* de contexte ne doit pas recevoir la carte.
 */
class ContextOverflowNoticeTest {

    @Test
    fun `la copie payload_too_large est reconnue`() {
        assertTrue(
            ContextOverflowNotice.matches(
                "This conversation (including attachments) has grown too large to send to " +
                    "hermes-nuc, and Hermes couldn't shrink it enough automatically. Start a new " +
                    "session with /new (your history is kept), or try /compress once more.",
            ),
        )
    }

    @Test
    fun `la copie context_overflow est reconnue`() {
        assertTrue(
            ContextOverflowNotice.matches(
                "This conversation has grown too long for hermes-nuc to read, and Hermes " +
                    "couldn't shrink it enough automatically. Start a new session with /new " +
                    "(your history is kept), or try /compress once more. Switching to a model " +
                    "with a bigger context window also works.",
            ),
        )
    }

    @Test
    fun `la copie compression_disabled est reconnue`() {
        assertTrue(
            ContextOverflowNotice.matches(
                "This conversation is too long for hermes-nuc and automatic shrinking is " +
                    "turned off in your settings (compression.enabled). Run /compress to shrink " +
                    "it now, /new to start fresh, or pick a model with a bigger context window.",
            ),
        )
    }

    @Test
    fun `une reponse ordinaire n est pas un refus`() {
        assertFalse(ContextOverflowNotice.matches("Aquí está el banner de la tienda 66."))
        assertFalse(ContextOverflowNotice.matches(""))
        // Un seul fragment ne suffit pas : il faut la paire, sinon une réponse qui
        // discute de contexte recevrait la carte de récupération.
        assertFalse(ContextOverflowNotice.matches("The file has grown too large to send to the printer."))
        assertFalse(ContextOverflowNotice.matches("I couldn't shrink it enough, sorry."))
        assertFalse(ContextOverflowNotice.matches("This conversation is too long for a single message."))
    }
}
