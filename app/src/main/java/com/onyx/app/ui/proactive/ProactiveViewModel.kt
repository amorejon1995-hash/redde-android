package com.onyx.app.ui.proactive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onyx.app.data.model.FollowThrough
import com.onyx.app.data.model.KeptFacts
import com.onyx.app.data.model.ProactiveLevel
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.push.PluginCommands
import com.onyx.app.push.PluginReply
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * **What the agents bring up, and what they keep an eye on** (R5): the Agents
 * Bring Up dial, Follow-Through's switches and followed things, and the Things
 * to Keep in Mind — all of it kept on the Hermes and spoken to through the
 * plugin's commands, so every device shows the same. Nothing of it lives on the
 * phone but the reading.
 */
class ProactiveViewModel(
    private val config: ServerConfig,
    private val dispatch: suspend (String) -> PluginReply = { arg ->
        PluginCommands(config).dispatchAuto(arg)
    },
) : ViewModel() {

    /** How reading the dial went (the reference's `AgentsBringUp.Read`). */
    enum class DialRead { LOADING, LEVEL, TOO_OLD, UNREACHABLE }

    data class UiState(
        val dial: ProactiveLevel? = null,
        val dialRead: DialRead = DialRead.LOADING,
        val dialSaving: Boolean = false,
        /** Why the last dial change did not take, in words; null when it did (1.3.119, #20). */
        val dialProblem: String? = null,
        val follow: FollowThrough? = null,
        val followLoaded: Boolean = false,
        val followProblem: String? = null,
        val facts: List<String>? = null,
        val factsLoaded: Boolean = false,
        val factsProblem: String? = null,
        val factsWorking: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    // -- Agents Bring Up ---------------------------------------------------------

    fun loadDial() {
        viewModelScope.launch {
            _state.value = readDial(_state.value, ProactiveLevel.READ_LINE)
        }
    }

    /** A level chosen: shown at once, and the server's answer is the word kept. */
    fun chooseDial(level: ProactiveLevel) {
        val before = _state.value
        if (before.dial == level || before.dialSaving) return
        _state.value = before.copy(dial = level, dialRead = DialRead.LEVEL, dialSaving = true, dialProblem = null)
        viewModelScope.launch {
            val answered = readDial(_state.value, ProactiveLevel.setLine(level))
            _state.value = if (answered.dialRead == DialRead.UNREACHABLE) {
                // **The failure is said, not just undone (1.3.119, #20).** The
                // dial used to snap back to the old level in silence — the
                // person tapped "More Often", watched it return to "Normal",
                // and learned nothing. The level still restores (nothing was
                // written), but the row now says why.
                before.copy(dialSaving = false, dialProblem = DIAL_UNREACHABLE)
            } else {
                answered.copy(dialSaving = false)
            }
        }
    }

    private suspend fun readDial(state: UiState, line: String): UiState =
        when (val reply = dispatch(line)) {
            is PluginReply.Output -> {
                val level = ProactiveLevel.parse(reply.output)
                if (level != null) state.copy(dial = level, dialRead = DialRead.LEVEL)
                else state.copy(dialRead = DialRead.TOO_OLD)
            }
            PluginReply.Missing -> state.copy(dialRead = DialRead.TOO_OLD)
            is PluginReply.Failed -> state.copy(dialRead = DialRead.UNREACHABLE)
            is PluginReply.Refused -> state.copy(dialRead = DialRead.UNREACHABLE)
        }

    // -- Follow-Through ------------------------------------------------------------

    fun loadFollow() {
        viewModelScope.launch {
            when (val reply = dispatch(FollowThrough.LIST_LINE)) {
                is PluginReply.Output -> {
                    val parsed = FollowThrough.parse(reply.output)
                    _state.value = _state.value.copy(
                        follow = parsed ?: _state.value.follow,
                        followLoaded = true,
                        followProblem = if (parsed == null) FOLLOW_TOO_OLD else null,
                    )
                }
                PluginReply.Missing -> _state.value = _state.value.copy(
                    followLoaded = true, followProblem = FOLLOW_TOO_OLD,
                )
                is PluginReply.Failed -> _state.value = _state.value.copy(
                    followLoaded = true, followProblem = UNREACHABLE,
                )
                is PluginReply.Refused -> _state.value = _state.value.copy(
                    followLoaded = true, followProblem = UNREACHABLE,
                )
            }
        }
    }

    /** A switch flipped: kept here at once; the plugin's answer (the state again) settles it. */
    fun setFollow(name: String, on: Boolean) {
        val current = _state.value.follow ?: return
        _state.value = _state.value.copy(follow = current.withSwitch(name, on), followProblem = null)
        viewModelScope.launch {
            when (val reply = dispatch(FollowThrough.setLine(name, on))) {
                is PluginReply.Output -> {
                    val parsed = FollowThrough.parse(reply.output)
                    if (parsed != null) {
                        _state.value = _state.value.copy(follow = parsed)
                    } else {
                        _state.value = _state.value.copy(followProblem = UNREACHABLE)
                        loadFollow()
                    }
                }
                PluginReply.Missing -> {
                    _state.value = _state.value.copy(followProblem = UNREACHABLE)
                    loadFollow()
                }
                is PluginReply.Failed -> {
                    _state.value = _state.value.copy(followProblem = UNREACHABLE)
                    loadFollow()
                }
                is PluginReply.Refused -> {
                    _state.value = _state.value.copy(followProblem = UNREACHABLE)
                    loadFollow()
                }
            }
        }
    }

    /** One thing let go: off the list here, and the plugin told. */
    fun dropFollow(id: String) {
        val current = _state.value.follow ?: return
        _state.value = _state.value.copy(follow = current.copy(items = current.items.filter { it.id != id }))
        viewModelScope.launch {
            val reply = dispatch(FollowThrough.dropLine(id))
            val parsed = (reply as? PluginReply.Output)?.let { FollowThrough.parse(it.output) }
            if (parsed != null) _state.value = _state.value.copy(follow = parsed)
        }
    }

    // -- Things to Keep in Mind ------------------------------------------------------

    fun loadFacts() {
        viewModelScope.launch {
            when (val reply = dispatch(KeptFacts.LIST_LINE)) {
                is PluginReply.Output -> _state.value = _state.value.copy(
                    facts = KeptFacts.parse(reply.output),
                    factsLoaded = true,
                )
                PluginReply.Missing -> _state.value = _state.value.copy(factsLoaded = true)
                is PluginReply.Failed -> _state.value = _state.value.copy(factsLoaded = true)
                is PluginReply.Refused -> _state.value = _state.value.copy(factsLoaded = true)
            }
        }
    }

    fun addFact(text: String) {
        val clean = text.trim()
        if (clean.length < KeptFacts.MIN_LENGTH || _state.value.factsWorking) return
        _state.value = _state.value.copy(factsWorking = true, factsProblem = null)
        viewModelScope.launch {
            val problem = changeFact("add", clean)
            _state.value = _state.value.copy(factsWorking = false, factsProblem = problem)
            if (problem == null) loadFacts()
        }
    }

    fun removeFact(text: String) {
        _state.value = _state.value.copy(
            facts = _state.value.facts?.filter { it != text },
            factsProblem = null,
        )
        viewModelScope.launch {
            val problem = changeFact("remove", text)
            if (problem != null) _state.value = _state.value.copy(factsProblem = problem)
            loadFacts()
        }
    }

    /** Null when it was done; else why not, in the words the reference uses. */
    private suspend fun changeFact(verb: String, text: String): String? =
        when (val reply = dispatch(KeptFacts.line(verb, text))) {
            is PluginReply.Output -> KeptFacts.changeProblem(reply.output, verb)
            PluginReply.Missing -> FACTS_TOO_OLD
            is PluginReply.Failed -> UNREACHABLE
            is PluginReply.Refused -> UNREACHABLE
        }

    companion object {
        const val UNREACHABLE = "Couldn't reach your Hermes. Try again in a moment."
        const val DIAL_UNREACHABLE =
            "That didn't reach your Hermes, so the dial is unchanged. Try again in a moment."
        const val FOLLOW_TOO_OLD =
            "Your Hermes can't say. Follow-Through takes the Redde plugin 1.40: update it in Settings › Redde Plugin."
        const val FACTS_TOO_OLD =
            "Things to Keep in Mind takes the Redde plugin 1.36: update it in Settings › Redde Plugin."
    }
}
