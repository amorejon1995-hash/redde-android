package com.onyx.app.voice

/**
 * **Quand un échec du moteur met fin à la dictée du champ** — la règle qui empêche le
 * compositeur de rester coincé sur « Listening… ».
 *
 * Le défaut signalé (téléphone du propriétaire, 2026-12-10) : le reconnaisseur refuse de
 * démarrer (code 5 — « The recogniser could not start (code 5). Tap the orb to listen
 * again. ») et le champ garde l'invite « Listening… » pour toujours. L'état du moteur
 * disait pourtant la panne dès le premier instant : `isListening = false`,
 * `isFinal = false`, le `problem` posé, `failed = true`. Mais l'effet du champ ne
 * sortait de la dictée que sur `isFinal` — qu'un moteur mort avant d'écouter ne pose
 * jamais — et sa garde d'ouverture (« pas encore ouvert, pas en écoute → attendre »)
 * sautait même la copie du problème. La dictée ne finissait donc jamais, le bouton de
 * fin de rangée restait « Stop dictating », et même ce bouton-là ne libérait rien :
 * `stop()` ne pose aucun état terminal quand le moteur n'a jamais démarré.
 *
 * La règle : **un moteur qui n'écoute pas et qui porte un échec a fini**. La dictée se
 * termine là où elle est, le problème reste affiché, et le champ redevient un champ de
 * texte — clavier et envoi libres. Un moteur qui écoute encore, ou qui n'a rien à se
 * reprocher, ne termine rien ici : les fins ordinaires (résultat, silence) passent par
 * `isFinal`, comme avant.
 *
 * Pur, comme [EngineFailure] : la politique se teste sur JVM, sans micro.
 */

/**
 * Vrai quand l'état du moteur met fin à la dictée du champ : le moteur **n'écoute pas**
 * et il porte un échec (un `problem` à afficher, ou le drapeau `failed` d'une session
 * refusée). C'est l'état exact d'un démarrage refusé — et d'aucun autre moment d'une
 * dictée saine : pendant l'écoute `isListening` vaut vrai, et un départ qui réussit
 * repart avec `problem = null` et `failed = false`.
 */
fun dictationFailureEndsIt(state: SpeechState): Boolean =
    !state.isListening && (state.problem != null || state.failed)
