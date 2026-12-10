package com.onyx.app.ui.browser

/**
 * **Direct typing** (Redde 1.3.108 — divergence from iOS, issue #12).
 *
 * iOS keeps a box: type the text, press Send, and the whole string crosses at once.
 * Alfredo chose otherwise for Android: the phone keyboard writes **straight into the
 * page**, character by character, as it is typed. The capture field is therefore a
 * **mirror** — it holds what the page has received since the takeover — and every
 * edit of the mirror is translated here into the smallest honest replay:
 *
 * - the common prefix has already crossed: it stays;
 * - the tail that changed is erased with that many **Backspace** keys;
 * - the new tail is typed.
 *
 * Replayed in that order, the field focused on the page ends up showing exactly
 * what the mirror shows — for an append (the ordinary keystroke), a deletion, a
 * paste, or a tail replacement alike. Nothing here knows which field it is: the
 * page's focus, set by the tap on the image, decides where the keys land.
 */
object DirectTyping {

    /** One edit, priced for the page: how many erasures, then what new text. */
    data class Forward(val backspaces: Int, val text: String)

    fun forward(old: String, new: String): Forward {
        var prefix = 0
        val limit = minOf(old.length, new.length)
        while (prefix < limit && old[prefix] == new[prefix]) prefix++
        val erased = old.substring(prefix)
        // **One Backspace per character the finger erased**, counted in code points:
        // a character above the BMP is two UTF-16 units in the mirror but a single
        // character in the page, and the key must match the page.
        return Forward(
            backspaces = erased.codePointCount(0, erased.length),
            text = new.substring(prefix),
        )
    }

    /**
     * [s] without its last code point — the mirror-side half of the ⌫ pill: the pill
     * deletes on the page without going through the field, so the mirror drops the
     * same character here; left in, the next edit would diff against a letter the
     * page no longer has and delete it twice.
     */
    fun dropLastCodePoint(s: String): String {
        if (s.isEmpty()) return s
        return s.substring(0, s.length - Character.charCount(s.codePointBefore(s.length)))
    }
}
