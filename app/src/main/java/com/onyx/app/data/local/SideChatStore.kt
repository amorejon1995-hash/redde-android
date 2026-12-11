package com.onyx.app.data.local

import android.content.Context
import com.onyx.app.data.model.SideChats

/**
 * **Side chats, kept on this phone (R6)**: which chat is whose side chat, by
 * connection and session (the reference's `SideChats` store), and the quote a
 * side chat starts with before its session exists — the composer shows it, and
 * the first message sent carries it. The link itself is recorded when that
 * first message lands and the session is known.
 */
class SideChatStore(private val text: TextStore) {

    constructor(context: Context) : this(PreferencesTextStore(context, PREFERENCES))

    fun links(scope: String): SideChats.Links =
        SideChats.Links.fromText(text.get("sidechats:$scope") ?: "")

    fun saveLinks(scope: String, links: SideChats.Links) =
        text.put("sidechats:$scope", links.text)

    /** The quote the next new chat on this connection starts under, if one is starting. */
    fun pendingQuote(scope: String): PendingSide? {
        val raw = text.get("pending-side:$scope")?.ifEmpty { null } ?: return null
        val parts = raw.split("\u0001", limit = 4)
        if (parts.size < 4) return null
        return PendingSide(parentSession = parts[0], parentTitle = parts[1], quote = parts[2], botProfile = parts[3])
    }

    fun setPendingQuote(scope: String, pending: PendingSide?) {
        if (pending == null) {
            text.put("pending-side:$scope", "")
        } else {
            text.put(
                "pending-side:$scope",
                listOf(pending.parentSession, pending.parentTitle, pending.quote, pending.botProfile)
                    .joinToString("\u0001"),
            )
        }
    }

    /** A side chat about to start: the chat it comes from, and the message it quotes. */
    data class PendingSide(
        val parentSession: String,
        val parentTitle: String,
        val quote: String,
        /** The bot the parent chat is with: the side chat goes by the same agent. */
        val botProfile: String,
    )

    companion object {
        const val PREFERENCES: String = "onyx_sidechats"
    }
}
