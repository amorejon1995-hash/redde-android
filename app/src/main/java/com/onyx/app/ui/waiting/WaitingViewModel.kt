package com.onyx.app.ui.waiting

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onyx.app.data.local.WaitingStore
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.Waiting
import com.onyx.app.push.PluginCommands
import com.onyx.app.push.PluginReply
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
}
