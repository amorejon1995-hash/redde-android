package com.onyx.app.intake

/**
 * The rules for what another app hands to Redde. Any installed app can start the exported
 * activity without holding a permission, so nothing coming that way is trusted.
 */
object ExternalIntake {

    /**
     * Only a `content://` served by **someone else**. A `file://`, or a `content://` of this
     * app's own providers, would make Redde read its private storage and attach it.
     */
    fun acceptsFile(scheme: String?, authority: String?, packageName: String): Boolean {
        if (scheme != "content") return false
        // `content://0@authority` names the same provider.
        val host = authority?.substringAfterLast('@').orEmpty()
        return host.isNotEmpty() && host != packageName && !host.startsWith("$packageName.")
    }

    /** External text joins the draft: it never replaces what the person already typed. */
    fun intoDraft(draft: String, incoming: String): String =
        if (draft.isBlank()) incoming else "$draft\n$incoming"
}
