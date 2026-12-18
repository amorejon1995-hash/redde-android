package com.onyx.app.ui.waiting

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onyx.app.data.local.WaitingStore
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.Waiting
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.push.AnswerResult
import com.onyx.app.push.PluginCommands
import com.onyx.app.push.PluginReply
import com.onyx.app.push.PushAnswerer
import com.onyx.app.push.PushCrypto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * **Waiting on you** (R6): what every agent waits on the person for, read from
 * the Hermes through the plugin's one command (`waiting`) — the bots' own
 * waits and every conversation's open ask. Nothing is kept but the reading,
 * the waits put away on this device, and the snapshot the widgets count from:
 * a wait answered anywhere is gone at the next reading.
 */
class WaitingViewModel(
    private val config: ServerConfig,
    private val store: WaitingStore,
    private val dispatch: suspend (String) -> PluginReply = { arg ->
        PluginCommands(config).dispatchAuto(arg)
    },
    /**
     * Answers an approval where it stands (1.3.122, #37): the notification
     * answerer, which resumes the waiting session — **any** session, listed
     * as a conversation or not — checks the command's digest against what
     * the session still waits on, and answers only that. Injectable for tests.
     */
    private val answerer: suspend (Waiting.Ask, Boolean) -> AnswerResult = { ask, approve ->
        // Use requestId instead of text digest to avoid issues with commands >300 chars
        // Only pass fallbackDigest if requestId is blank (for backward compatibility)
        val fallback = if (ask.requestId.isBlank()) PushCrypto.digestOf(ask.text) else null
        PushAnswerer(config).answerApprovalById(
            stored = ask.session,
            requestId = ask.requestId,
            approve = approve,
            fallbackDigest = fallback,
        )
    },
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        /** The listing as read; null until one lands (or when the server can't say). */
        val listing: Waiting.Listing? = null,
        /** The server answered, but not with the plugin's words (an older plugin). */
        val tooOld: Boolean = false,
        val unreachable: Boolean = false,
        /** Bot waits put away on this device. */
        val dismissed: Set<String> = emptySet(),
        /** Asks (by session id) whose answer is on its way to the server. */
        val answering: Set<String> = emptySet(),
        /**
         * What an answer attempt came to, per ask (by session id), in words the
         * card shows: the wait changed, or the answer never landed. An answered
         * ask needs no note — the re-read takes it off the page.
         */
        val answerNotes: Map<String, String> = emptyMap(),
    ) {
        /** The bot waits still shown: the kept ones, minus the put-away. */
        val waits: List<Waiting.BotWait>
            get() = listing?.waits?.filter { it.id !in dismissed } ?: emptyList()

        val asks: List<Waiting.Ask>? get() = listing?.asks

        /** Everything still waiting, for the drawer's line and the badge. */
        val count: Int get() = waits.size + (asks?.size ?: 0)
    }

    private val _state = MutableStateFlow(UiState(dismissed = store.dismissed(config.rosterScope)))
    val state: StateFlow<UiState> = _state.asStateFlow()

    fun load() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, unreachable = false)
            when (val reply = dispatch("waiting")) {
                is PluginReply.Output -> {
                    val listing = Waiting.parse(reply.output)
                    if (listing == null) {
                        _state.value = _state.value.copy(loading = false, tooOld = true)
                    } else {
                        store.keepListing(config.rosterScope, listing)
                        _state.value = _state.value.copy(
                            loading = false,
                            listing = listing,
                            tooOld = false,
                            dismissed = store.dismissed(config.rosterScope),
                        )
                    }
                }
                PluginReply.Missing -> _state.value = _state.value.copy(loading = false, tooOld = true)
                is PluginReply.Failed -> _state.value = _state.value.copy(loading = false, unreachable = true)
                is PluginReply.Refused -> _state.value = _state.value.copy(loading = false, unreachable = true)
            }
        }
    }

    /** A bot wait put away with ✕: this device only; its next step shows again. */
    fun dismiss(wait: Waiting.BotWait) {
        store.dismiss(config.rosterScope, wait.id)
        _state.value = _state.value.copy(dismissed = store.dismissed(config.rosterScope))
    }

    /**
     * **Approve or deny an approval ask where it stands (1.3.122, #37).**
     *
     * Until this slice the page's only gesture opened the ask's conversation —
     * and for a wait whose session this phone does not list (a Mattermost
     * session, another client's) that was a dead end: the home announced
     * "Waiting on You · 1", and nothing anywhere could be tapped to answer it
     * before it expired. The answer now rides the same machinery that answers
     * from a notification ([PushAnswerer]): resume the session by its Hermes
     * id, verify the digest of the very command this card shows, answer only
     * that. A digest that no longer matches (the wait moved on, or a command
     * longer than the listing's 300 characters) is said on the card, never
     * forced: the conversation stays one tap away as the fallback.
     *
     * An answer that lands is not announced — the listing is re-read and the
     * card (and the count) simply go, as a wait answered anywhere goes.
     */
    fun answer(ask: Waiting.Ask, approve: Boolean) {
        if (ask.kind != Waiting.Ask.Kind.APPROVAL) return
        if (ask.id in _state.value.answering) return
        _state.value = _state.value.copy(
            answering = _state.value.answering + ask.id,
            answerNotes = _state.value.answerNotes - ask.id,
        )
        viewModelScope.launch {
            val result = runCatching { answerer(ask, approve) }.getOrElse { AnswerResult.FAILED }
            _state.value = _state.value.copy(answering = _state.value.answering - ask.id)
            when (result) {
                AnswerResult.ANSWERED, AnswerResult.NOTHING_WAITING -> load()
                AnswerResult.ANOTHER -> _state.value = _state.value.copy(
                    answerNotes = _state.value.answerNotes + (ask.id to
                        OnyxLocalization["That wait changed before the answer landed — open the conversation to answer what it asks now."]),
                )
                AnswerResult.FAILED -> _state.value = _state.value.copy(
                    answerNotes = _state.value.answerNotes + (ask.id to
                        OnyxLocalization["The answer did not reach the server. The wait is still open."]),
                )
            }
        }
    }
}
