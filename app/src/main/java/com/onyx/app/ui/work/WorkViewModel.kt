package com.onyx.app.ui.work

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.WorkStreams
import com.onyx.app.push.PluginCommands
import com.onyx.app.push.PluginReply
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * **Work** (R6): the workstreams a bot keeps for the person — Planned and
 * Made — read through the plugin (`work list <profile>`), stopped and
 * answered by their ref. Nothing is kept on the phone but the reading.
 */
class WorkViewModel(
    private val config: ServerConfig,
    private val dispatch: suspend (String) -> PluginReply = { arg ->
        PluginCommands(config).dispatchAuto(arg)
    },
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val listing: WorkStreams.Listing? = null,
        val tooOld: Boolean = false,
        val unreachable: Boolean = false,
        val problem: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** The profile the commands name: the server's own, as the plugin keeps it per agent. */
    private val profile: String get() = config.hermesProfile.trim().ifEmpty { "default" }

    fun load() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, unreachable = false)
            when (val reply = dispatch("work list $profile")) {
                is PluginReply.Output -> {
                    val listing = WorkStreams.parse(reply.output)
                    _state.value = if (listing == null) {
                        _state.value.copy(loading = false, tooOld = true)
                    } else {
                        _state.value.copy(loading = false, listing = listing, tooOld = false)
                    }
                }
                PluginReply.Missing -> _state.value = _state.value.copy(loading = false, tooOld = true)
                is PluginReply.Failed -> _state.value = _state.value.copy(loading = false, unreachable = true)
                is PluginReply.Refused -> _state.value = _state.value.copy(loading = false, unreachable = true)
            }
        }
    }

    /** Stop a stream that is still going; the list is read again after. */
    fun stop(stream: WorkStreams.Stream) {
        viewModelScope.launch {
            dispatch("work stop $profile ${stream.id}")
            load()
        }
    }

    /** Answer the approval a stream waits on (once / deny), from this page. */
    fun answer(stream: WorkStreams.Stream, choice: String) {
        viewModelScope.launch {
            dispatch("work answer $profile ${stream.id} $choice")
            load()
        }
    }
}
