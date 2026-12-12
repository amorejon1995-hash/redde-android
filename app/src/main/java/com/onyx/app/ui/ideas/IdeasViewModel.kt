package com.onyx.app.ui.ideas

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onyx.app.data.local.BriefingStore
import com.onyx.app.data.local.IdeaStore
import com.onyx.app.data.model.AgentFeedback
import com.onyx.app.data.model.AgentIdea
import com.onyx.app.data.model.ClearedProtocol
import com.onyx.app.data.model.IdeasBlocked
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.push.PluginCommands
import com.onyx.app.push.PluginReply
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * **The agents' ideas on this phone, for the chat list** (`IdeasInbox` in the
 * reference): read again when the list opens and when one arrives with it open;
 * the deck and its sheet — and what each action says back: a taken or put-away
 * card is cleared on the person's other devices (its clear rides the briefings'
 * queue, which their sync says), a word on a card is feedback for the daily jobs,
 * Don't Suggest This is kept on the Hermes, and any touch tells the plugin the
 * agent's cards are being read (once an hour per agent), so it stops going quiet.
 */
class IdeasViewModel(
    private val config: ServerConfig,
    private val store: IdeaStore,
    private val briefingStore: BriefingStore,
    private val scope: String,
    private val dispatch: suspend (String) -> PluginReply = { arg ->
        PluginCommands(config).dispatchAuto(arg)
    },
    private val deviceIds: () -> List<String> = { emptyList() },
    private val scheduleReturn: (AgentIdea, Long) -> Unit = { _, _ -> },
    private val cancelReturn: (String) -> Unit = {},
) : ViewModel() {

    data class UiState(
        /** The ones showing now, the ones back from Later first. */
        val ideas: List<AgentIdea> = emptyList(),
        /** The one open in its sheet, by id. */
        val openId: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    val open: AgentIdea?
        get() = _state.value.openId?.let { id -> store.ideas(scope).firstOrNull { it.id == id } }

    /** How many cards the deck holds (the sidebar's line counts them). */
    val count: Int get() = _state.value.ideas.size

    init {
        reload()
    }

    fun reload() {
        val now = System.currentTimeMillis()
        val showing = AgentIdea.showing(store.ideas(scope, now), now)
        if (showing != _state.value.ideas) {
            _state.value = _state.value.copy(ideas = showing)
        }
        wakeForNextBack(now)
    }

    /** With Redde open, one put off comes back into the deck when its time comes. */
    private var wakeJob: Job? = null

    private fun wakeForNextBack(now: Long) {
        wakeJob?.cancel()
        val back = AgentIdea.nextBack(store.ideas(scope, now), now) ?: return
        wakeJob = viewModelScope.launch {
            delay((back - now).coerceAtLeast(1_000) + 500)
            reload()
        }
    }

    fun show(idea: AgentIdea) {
        _state.value = _state.value.copy(openId = idea.id)
    }

    fun closeSheet() {
        _state.value = _state.value.copy(openId = null)
    }

    /**
     * Taken (Do It): off the deck and cleared elsewhere, and the caller opens
     * that agent's conversation and sends [AgentIdea.message] — the reference's
     * host order (the card goes first, then the chat takes its place).
     */
    fun take(idea: AgentIdea) {
        if (_state.value.openId == idea.id) closeSheet()
        remove(idea)
    }

    /** Put away (Not Now, or Done — the two are one act here, as in the reference). */
    fun putAway(idea: AgentIdea) {
        if (_state.value.openId == idea.id) closeSheet()
        remove(idea)
    }

    /** Put off until [until], with a quiet notification when it's back. */
    fun later(idea: AgentIdea, until: Long) {
        if (_state.value.openId == idea.id) closeSheet()
        touched(idea)
        store.snooze(scope, idea.id, until)
        scheduleReturn(idea, until)
        reload()
    }

    /** More Like This, or Fewer Like This (which puts it away too). */
    fun said(idea: AgentIdea, liked: Boolean) {
        touched(idea)
        briefingStore.saveFeedback(
            scope,
            AgentFeedback.record(
                briefingStore.feedback(scope), AgentFeedback.Topic.IDEA,
                idea.title, idea.agent, liked, System.currentTimeMillis(),
            ),
        )
        briefingStore.setFeedbackOwed(scope, true)
        if (!liked) remove(idea) else reload()
    }

    /**
     * Don't Suggest This: put away, heard as Fewer Like This, and its heading
     * kept on the Hermes so no agent offers its like again.
     */
    fun block(idea: AgentIdea) {
        if (_state.value.openId == idea.id) closeSheet()
        briefingStore.saveFeedback(
            scope,
            AgentFeedback.record(
                briefingStore.feedback(scope), AgentFeedback.Topic.IDEA,
                idea.title, idea.agent, false, System.currentTimeMillis(),
            ),
        )
        briefingStore.setFeedbackOwed(scope, true)
        remove(idea)
        viewModelScope.launch { dispatch(IdeasBlocked.line("block", idea.title)) }
    }

    /** What the person said not to suggest, read from the Hermes; null when it can't say. */
    suspend fun blockedList(): List<String>? =
        (dispatch("ideas blocked") as? PluginReply.Output)?.let { IdeasBlocked.parse(it.output) }

    /** Let one back in. True when the Hermes said it was done. */
    suspend fun unblock(title: String): Boolean =
        (dispatch(IdeasBlocked.line("unblock", title)) as? PluginReply.Output)
            ?.let { IdeasBlocked.unblockedAnswer(it.output) } ?: false

    /** Taken or put away: off this deck, off the other devices' too, its Later word cancelled. */
    private fun remove(idea: AgentIdea) {
        touched(idea)
        if (store.remove(scope, idea.id)) {
            cancelReturn(idea.id)
            cleared(idea.clearID)
        }
        reload()
    }

    // -- What the actions say back ---------------------------------------------------

    /** The agents whose cards were touched lately, and when: told once an hour each. */
    private val told = mutableMapOf<String, Long>()

    /**
     * One of an agent's cards taken, put away, put off or answered (plugin 1.36):
     * that agent's ideas, quiet after sets left alone, notify again.
     */
    private fun touched(idea: AgentIdea) {
        val profile = idea.profile.ifEmpty { "default" }
        val now = System.currentTimeMillis()
        val last = told[profile]
        if (last != null && now - last < 3_600_000L) return
        told[profile] = now
        viewModelScope.launch { dispatch(IdeasBlocked.touchedLine(profile)) }
    }

    /**
     * A card gone here, gone on the person's other devices too: its clear id is
     * queued in the briefings' own queue (one channel for both) and said shortly.
     * Not for Later: a device asking what was cleared would take its own
     * put-off card out.
     */
    private fun cleared(clearID: String) {
        val pending = (briefingStore.pendingClears(scope) + clearID).distinct()
        briefingStore.savePendingClears(scope, pending)
        viewModelScope.launch {
            delay(1_000)
            flushClears()
        }
    }

    private suspend fun flushClears() {
        val ids = briefingStore.pendingClears(scope)
        if (ids.isEmpty()) return
        when (dispatch(ClearedProtocol.clearedLine(deviceIds(), ids))) {
            is PluginReply.Output, PluginReply.Missing -> {
                briefingStore.savePendingClears(scope, briefingStore.pendingClears(scope).filter { it !in ids })
            }
            is PluginReply.Failed -> Unit // kept for when Redde next comes forward
            is PluginReply.Refused -> Unit // refused before running: kept too
        }
    }
}
