package com.onyx.app.ui.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onyx.app.data.model.ForgetTopic
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.push.PluginCommands
import com.onyx.app.push.PluginReply
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * **Forget a Topic** (R6): what the person's agents keep about a topic, found
 * with `memory find`, and forgotten with `memory forget` — the request names
 * each kept line word for word, and only the lines still reading so are
 * struck. Nothing is kept on the phone but the reading.
 */
class ForgetTopicViewModel(
    private val config: ServerConfig,
    private val dispatch: suspend (String) -> PluginReply = { arg ->
        PluginCommands(config).dispatchAuto(arg)
    },
) : ViewModel() {

    data class UiState(
        val searching: Boolean = false,
        val found: ForgetTopic.Found? = null,
        /** Lines left out of the forget: "profile|user|line" / "profile|memory|line" / "fact|line". */
        val unpicked: Set<String> = emptySet(),
        val block: Boolean = false,
        val forgetting: Boolean = false,
        /** What the last forget struck: (removed, missed, blocked). */
        val result: Triple<Int, Int, Boolean>? = null,
        val tooOld: Boolean = false,
        val unreachable: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    fun find(topic: String) {
        val clean = topic.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            _state.value = _state.value.copy(searching = true, unreachable = false, result = null)
            when (val reply = dispatch("memory find " + ForgetTopic.encodeTopic(clean))) {
                is PluginReply.Output -> {
                    val found = ForgetTopic.parse(reply.output)
                    _state.value = if (found == null) {
                        _state.value.copy(searching = false, tooOld = true)
                    } else {
                        _state.value.copy(searching = false, found = found, unpicked = emptySet(), tooOld = false)
                    }
                }
                PluginReply.Missing -> _state.value = _state.value.copy(searching = false, tooOld = true)
                is PluginReply.Failed -> _state.value = _state.value.copy(searching = false, unreachable = true)
                is PluginReply.Refused -> _state.value = _state.value.copy(searching = false, unreachable = true)
            }
        }
    }

    fun toggle(key: String) {
        val now = _state.value.unpicked
        _state.value = _state.value.copy(unpicked = if (key in now) now - key else now + key)
    }

    fun setBlock(block: Boolean) {
        _state.value = _state.value.copy(block = block)
    }

    /** Forget what stays picked; the findings are read again after, to show what remains. */
    fun forget() {
        val state = _state.value
        val found = state.found ?: return
        val agents = found.agents.map { agent ->
            agent.copy(
                user = agent.user.filter { key(agent, "user", it) !in state.unpicked },
                memory = agent.memory.filter { key(agent, "memory", it) !in state.unpicked },
            )
        }.filter { it.lines > 0 }
        val facts = found.facts.filter { "fact|$it" !in state.unpicked }
        if (agents.isEmpty() && facts.isEmpty() && !state.block) return
        viewModelScope.launch {
            _state.value = _state.value.copy(forgetting = true)
            val reply = dispatch("memory forget " + ForgetTopic.request(found, agents, facts, state.block))
            val result = (reply as? PluginReply.Output)?.let { ForgetTopic.parseForgot(it.output) }
            _state.value = _state.value.copy(forgetting = false, result = result)
            find(found.topic)
        }
    }

    companion object {
        fun key(agent: ForgetTopic.Agent, file: String, line: String): String =
            "${agent.profile}|$file|$line"
    }
}
