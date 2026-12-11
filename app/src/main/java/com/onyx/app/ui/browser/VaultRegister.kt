package com.onyx.app.ui.browser

/**
 * **The vault register** (Redde 1.3.113, audit): what was typed into the field the
 * person is in **now** — and nothing from any other field.
 *
 * Before, one register accumulated the whole driving session: e-mail, Tab, password
 * all landed in the same string, and handing control back offered to save
 * `email + password` in the vault **as** the password — and the offer appeared even
 * after typing a mere search into a page with no password at all. Two rules fix it:
 *
 * 1. **The register belongs to one field.** A tap, a Tab or an Enter changes the
 *    field (or ends it): [fieldChanged] empties the register, so what it holds at
 *    hand-back is only ever what the **last** field received. A Backspace un-writes
 *    its character, as before — the register stays what the page actually holds.
 * 2. **The offer needs the page's own word.** The plugin measures the page when
 *    control is handed back and publishes the facts — the host, whether the page
 *    holds a `type=password` field, and whether **that field** holds the focus
 *    (`login_form_facts`, "without ever guessing"). [offerHost] makes the offer
 *    only when those facts say the field the session ended in was the password
 *    field; the app never infers one from the fact that *something* was typed.
 */
class VaultRegister {

    private val buffer = StringBuilder()

    /** What the current field has received, net of erasures. */
    val value: String get() = buffer.toString()

    val isEmpty: Boolean get() = buffer.isEmpty()

    /** Text crossed to the page: it joins the current field's register. */
    fun append(text: String) {
        buffer.append(text.take(2000))
    }

    /** A Backspace — the keyboard's own delete or the pill — un-writes its character. */
    fun backspace() {
        if (buffer.isNotEmpty()) buffer.deleteCharAt(buffer.length - 1)
    }

    /** The field changed (a tap, a Tab, an Enter): the old field's text stays behind. */
    fun fieldChanged() {
        buffer.setLength(0)
    }

    /** A new takeover, a dismissal, a stop: nothing is kept. */
    fun clear() {
        buffer.setLength(0)
    }
}

object VaultOffer {

    /**
     * The host the save offer binds to, or `null` when **no offer may be made**. Both
     * measured facts must hold: the page holds a password field, and **that field is
     * the one the session ended in** (the plugin measures its focus) — presence alone
     * would offer after typing a mere e-mail on a login page, binding the e-mail as
     * the password. The register must also hold something from that field. The facts'
     * host wins — it is the page as measured at hand-back; the frame's host is the
     * fallback for a plugin that publishes facts without one. A plugin too old to
     * measure the focus publishes no `passwordFocused` — read as false, so it offers
     * nothing: the safe side.
     */
    fun offerHost(
        fieldValue: String,
        hasPassword: Boolean,
        passwordFocused: Boolean,
        factsHost: String,
        pageHost: String,
    ): String? {
        if (!hasPassword || !passwordFocused || fieldValue.isEmpty()) return null
        return factsHost.ifBlank { pageHost }.ifBlank { null }
    }
}
