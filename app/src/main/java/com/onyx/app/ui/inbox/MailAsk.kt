package com.onyx.app.ui.inbox

import com.onyx.app.data.model.MailMessage

/**
 * **Les demandes que l'Inbox pose à l'agent** (1.3.127, R8) — les mots mêmes de
 * la référence : l'agent lit le courriel avec son propre outil, rédige la
 * réponse **en brouillon** et la montre sur une carte de révision à approuver.
 * Il n'envoie rien. Le texte vit ici, avec l'Inbox, plutôt que dans la racine
 * de l'app : c'est la surface du courrier qui parle.
 */
object MailAsk {

    /** La demande « Reply with Agent » pour un message ouvert. */
    fun replyDraft(message: MailMessage): String =
        "Draft a reply to the email \"" + (message.subject ?: "") +
            "\" from " + (message.from ?: "") + " <" + (message.address ?: "") +
            "> (redde_mail id " + message.id + "). Read it with redde_mail, " +
            "write the reply as a draft, and show it to me as a review card " +
            "to approve. Don't send it."
}
