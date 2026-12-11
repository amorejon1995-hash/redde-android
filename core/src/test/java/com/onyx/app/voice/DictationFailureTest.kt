package com.onyx.app.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La fin de dictée sur échec de démarrage — le piège « Listening… » du 2026-12-10.
 *
 * Le reconnaisseur avait refusé de démarrer (code 5) et le champ restait en écoute
 * pour toujours : l'état du moteur portait la panne (`isListening = false`,
 * `isFinal = false`, problème posé), mais rien ne la lisait comme une fin. La règle
 * éprouvée ici : un moteur qui n'écoute pas et qui porte un échec **a fini** — la
 * dictée se termine, le problème reste affiché, le champ redevient un champ de texte.
 */
class DictationFailureTest {

    @Test
    fun `un demarrage refuse met fin a la dictee`() {
        // L'état exact du refus de démarrage (code 5) : jamais en écoute, jamais final,
        // le problème en toutes lettres et le drapeau d'échec posé.
        val refused = SpeechState(
            isListening = false,
            isFinal = false,
            problem = "The recogniser could not start (code 5). Tap the orb to listen again.",
            failed = true,
        )
        assertTrue(dictationFailureEndsIt(refused))
    }

    @Test
    fun `un appareil sans reconnaisseur met fin a la dictee`() {
        // Le départ impossible sans panne réseau : le problème seul, sans `failed`.
        val noEngine = SpeechState(
            isListening = false,
            isFinal = false,
            problem = "This device has no speech recogniser.",
        )
        assertTrue(dictationFailureEndsIt(noEngine))
    }

    @Test
    fun `un echec sans probleme affiche met aussi fin a la dictee`() {
        // Certaines fins refusées ne portent pas de message (le drapeau seul) : la
        // dictée doit finir quand même — un champ libre sans mot vaut mieux qu'un
        // champ coincé.
        val silent = SpeechState(isListening = false, isFinal = false, failed = true)
        assertTrue(dictationFailureEndsIt(silent))
    }

    @Test
    fun `un moteur qui ecoute ne termine rien`() {
        // Pendant l'écoute, même un état transitoire chargé ne doit pas couper la
        // dictée : c'est `isListening` qui protège la session en cours.
        val listening = SpeechState(isListening = true, isFinal = false)
        assertFalse(dictationFailureEndsIt(listening))
    }

    @Test
    fun `un depart sain ne termine rien`() {
        // L'état d'un départ qui vient de réussir : en écoute, aucun problème, aucun
        // échec — et l'état de repos avant tout départ ne termine rien non plus.
        assertFalse(dictationFailureEndsIt(SpeechState(isListening = true, problem = null, failed = false)))
        assertFalse(dictationFailureEndsIt(SpeechState()))
    }

    @Test
    fun `une fin ordinaire ne passe pas par cette regle`() {
        // Résultat ou silence : `isFinal` pose la fin, et l'état qui la porte n'a ni
        // problème ni échec — la règle d'échec ne doit pas se déclencher dessus (elle
        // viderait la base du brouillon avant que le texte entendu soit joint).
        val finished = SpeechState(isListening = false, isFinal = true, transcript = "Bonjour")
        assertFalse(dictationFailureEndsIt(finished))
    }
}
