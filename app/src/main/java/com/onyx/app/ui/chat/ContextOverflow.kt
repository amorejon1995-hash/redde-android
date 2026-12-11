package com.onyx.app.ui.chat

/**
 * **Le refus « conversation trop grosse » du gateway, reconnu pour ce qu'il est.**
 *
 * Quand un tour ne peut plus partir, le gateway ne renvoie pas une erreur de transport :
 * il **termine le tour** avec un texte — l'une des trois copies de
 * `agent/turn_failure_copy.py` côté Hermes :
 *
 *  - `payload_too_large` — « This conversation (including attachments) has grown too
 *    large to send to {model}, and Hermes couldn't shrink it enough automatically.
 *    Start a new session with /new (your history is kept), or try /compress once more. »
 *  - `context_overflow` — « This conversation has grown too long for {model} to read,
 *    and Hermes couldn't shrink it enough automatically. Start a new session with
 *    /new … »
 *  - `compression_disabled` — « This conversation is too long for {model} and automatic
 *    shrinking is turned off in your settings … »
 *
 * L'app peignait ce texte comme une réponse ordinaire : aucun bouton, aucune sortie —
 * et le conseil qu'il porte (« /new ») est celui d'une autre surface. Pire, le cas
 * signalé le 2026-12-10 n'était même pas une conversation trop grosse : la route du
 * modèle rejetait **chaque** requête (413 du fournisseur, plafond de jetons par minute
 * sous la taille du plus petit tour possible), donc la session neuve héritait du même
 * refus — ce que l'écran laissait croire impossible à comprendre.
 *
 * Reconnaître le texte est donc ce qui permet la sortie : sous un tel message, l'écran
 * pose la récupération ([ChatViewModel.startNewSessionFromOverflow]) — une conversation
 * neuve, dont le premier tour frappe une session neuve chez le serveur, la dernière
 * question déjà dans le champ. La reconnaissance se fait sur les fragments **stables**
 * des trois copies (le nom du modèle, lui, varie), et elle exige deux fragments à la
 * fois : une réponse qui *parle* de ces refus ne les contient pas par paires.
 *
 * Pur : la reconnaissance se teste sur JVM, avec les copies verbatim du serveur.
 */
object ContextOverflowNotice {

    /** Vrai quand [text] est l'un des refus « trop gros » du gateway. */
    fun matches(text: String): Boolean {
        if (text.isEmpty()) return false
        val shrunk = "couldn't shrink it enough" in text
        return (shrunk && ("grown too large to send to" in text || "grown too long for" in text)) ||
            ("is too long for" in text && "automatic shrinking is turned off" in text)
    }
}
