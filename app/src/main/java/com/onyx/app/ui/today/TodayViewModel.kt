package com.onyx.app.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onyx.app.data.model.FollowThrough
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.TodayDueRow
import com.onyx.app.data.model.TodayList
import com.onyx.app.data.model.TodayListsParse
import com.onyx.app.push.PluginCommands
import com.onyx.app.push.PluginReply
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * **Today** (R6): what the day asks for, gathered as the reference gathers it —
 * Due Today is worked out here, in the app, from what Follow-Through keeps and
 * the lists, both read through the plugin. Re-read as Today opens, at most
 * every five minutes. Ticking a followed thing settles it (`follow done`; a
 * plugin before 1.62 has no `done`, so there it is dropped instead).
 */
class TodayViewModel(
    private val config: ServerConfig,
    private val dispatch: suspend (String) -> PluginReply = { arg ->
        PluginCommands(config).dispatchAuto(arg)
    },
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val rows: List<TodayDueRow> = emptyList(),
        val lists: List<TodayList> = emptyList(),
        val loaded: Boolean = false,
        val unreachable: Boolean = false,
        /** When the rows were last read, epoch milliseconds (the five-minute rule). */
        val readAt: Long = 0L,
        /** **Up Next (1.3.127)**: the device calendar's fold — what shows, what waits. */
        val upNextShown: List<com.onyx.app.data.model.UpNext.Event> = emptyList(),
        val upNextLater: List<com.onyx.app.data.model.UpNext.Event> = emptyList(),
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Read the day's due things, unless they were read within five minutes. */
    fun load(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && _state.value.loaded && now - _state.value.readAt < FIVE_MINUTES) return
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            val followReply = dispatch("follow list")
            val listsReply = dispatch("lists list")
            val follow = (followReply as? PluginReply.Output)?.let { FollowThrough.parse(it.output) }
            val lists = (listsReply as? PluginReply.Output)?.let { TodayListsParse.parse(it.output) }?.lists
            if (follow == null && lists == null) {
                _state.value = _state.value.copy(loading = false, unreachable = true)
                return@launch
            }
            val zone = ZoneId.systemDefault()
            _state.value = UiState(
                loading = false,
                rows = TodayDueRow.gathered(lists.orEmpty(), follow?.items ?: emptyList(), java.time.Instant.ofEpochMilli(now), zone),
                lists = lists.orEmpty(),
                loaded = true,
                readAt = now,
                upNextShown = _state.value.upNextShown,
                upNextLater = _state.value.upNextLater,
            )
        }
    }

    /** A followed thing ticked off: gone here at once, then settled on the Hermes. */
    fun tickTracked(item: FollowThrough.Item) {
        _state.value = _state.value.copy(
            rows = _state.value.rows.filterNot { it.id == "follow/" + item.id },
        )
        viewModelScope.launch {
            val done = dispatch("follow done ${item.id}")
            val parsed = (done as? PluginReply.Output)?.let { FollowThrough.parse(it.output) }
            if (parsed == null) dispatch("follow drop ${item.id}")
            load(force = true)
        }
    }

    /**
     * The device calendar's events for today, folded by [com.onyx.app.data.model.UpNext]:
     * the screen reads the device (its permission, its calendars) and hands the fold's
     * raw material here, so this model stays off the platform.
     */
    fun setDeviceEvents(events: List<com.onyx.app.data.model.UpNext.Event>) {
        val (shown, later) = com.onyx.app.data.model.UpNext.upNext(events, System.currentTimeMillis())
        _state.update { it.copy(upNextShown = shown, upNextLater = later) }
    }

    companion object {
        const val FIVE_MINUTES: Long = 5 * 60 * 1000L
    }
}
