package com.onyx.app.ui.lists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onyx.app.data.local.GoalListCache
import com.onyx.app.data.local.ListLayoutStore
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.TodayList
import com.onyx.app.data.model.TodayListsParse
import com.onyx.app.push.PluginCommands
import com.onyx.app.push.PluginReply
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class ListsUiState(
    val lists: List<TodayList> = emptyList(),
    val loading: Boolean = true,
    /** Why the lists cannot be read or changed, in words; null where they read fine. */
    val problem: String? = null,
    /** The plugin serves help lines (1.46 or later). */
    val canHelp: Boolean = false,
    /** The list whose page is open. */
    val openListId: String? = null,
    /** Bumped when a list's layout pick changes: the pages redraw in their new layout. */
    val layoutTick: Int = 0,
) {
    val openList: TodayList? get() = lists.firstOrNull { it.id == openListId }
}

/**
 * The person's lists on one Hermes: their tiles on the chat list and each list's page.
 *
 * Port of the reference's `TodayLists` store: every change is made on the phone first and
 * then told to the plugin (`lists do …`), whose answer — the list as it now stands — is
 * adopted where it comes back; a change the plugin refuses is taken back and the lists read
 * again, so the phone never keeps a change the Hermes did not.
 */
class ListsViewModel(
    private val config: ServerConfig,
    private val cache: GoalListCache,
    private val layouts: ListLayoutStore,
    /** **1.3.127 (8760ca6)** — the entry the plugin is asked on (`PluginHermes`). */
    pluginConfig: ServerConfig = config,
) : ViewModel() {

    private val commands = PluginCommands(pluginConfig)

    private val _state = MutableStateFlow(ListsUiState())
    val state: StateFlow<ListsUiState> = _state.asStateFlow()

    init {
        val kept = cache.lists(config.rosterScope)?.let { TodayListsParse.parse(it) }
        if (kept != null) {
            _state.update { it.copy(lists = kept.lists, canHelp = kept.canHelp, loading = false) }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            when (val reply = commands.dispatchAuto("lists list")) {
                is PluginReply.Output -> {
                    val parsed = TodayListsParse.parse(reply.output)
                    if (parsed == null) {
                        _state.update { it.copy(loading = false, problem = NEWER_PLUGIN) }
                    } else {
                        cache.keepLists(config.rosterScope, reply.output)
                        _state.update {
                            it.copy(lists = parsed.lists, canHelp = parsed.canHelp, loading = false, problem = null)
                        }
                    }
                }
                is PluginReply.Missing -> _state.update { it.copy(loading = false, problem = NEWER_PLUGIN) }
                is PluginReply.Failed -> _state.update { it.copy(loading = false, problem = reply.message) }
                is PluginReply.Refused -> _state.update { it.copy(loading = false, problem = reply.reason) }
            }
        }
    }

    fun open(list: TodayList) {
        _state.update { it.copy(openListId = list.id) }
        // A watch list's posters come a moment after its titles: read once more, shortly.
        if (list.kind == TodayList.Kind.WATCH && list.items.any { it.poster == null }) {
            viewModelScope.launch {
                kotlinx.coroutines.delay(6_000)
                refresh()
            }
        }
    }

    fun close() {
        _state.update { it.copy(openListId = null) }
    }

    // MARK: Changes

    fun toggle(item: TodayList.Item, inList: TodayList) {
        apply(inList.id, buildJsonObject {
            put("action", if (item.done) "uncheck" else "check")
            put("items", JsonArray(listOf(JsonPrimitive(item.id))))
        }) { kept ->
            kept.copy(items = kept.items.map { if (it.id == item.id) it.copy(done = !item.done) else it })
        }
    }

    fun add(text: String, to: TodayList) {
        val words = text.trim()
        if (words.isEmpty()) return
        apply(to.id, buildJsonObject {
            put("action", "add")
            put("items", JsonArray(listOf(JsonPrimitive(words))))
        }) { kept ->
            kept.copy(items = kept.items + TodayList.Item(id = "…", text = words))
        }
    }

    fun remove(items: List<TodayList.Item>, from: TodayList) {
        if (items.isEmpty()) return
        val ids = items.map { it.id }.toSet()
        apply(from.id, buildJsonObject {
            put("action", "remove")
            put("items", JsonArray(items.map { JsonPrimitive(it.id) }))
        }) { kept ->
            kept.copy(items = kept.items.filter { it.id !in ids })
        }
    }

    fun clearDone(inList: TodayList) {
        apply(inList.id, buildJsonObject { put("action", "clear_done") }) { kept ->
            kept.copy(items = kept.items.filter { !it.done })
        }
    }

    fun rename(list: TodayList, to: String) {
        val title = to.trim()
        if (title.isEmpty() || title == list.title) return
        apply(list.id, buildJsonObject {
            put("action", "rename")
            put("title", title)
        }) { it.copy(title = title) }
    }

    fun edit(item: TodayList.Item, to: String, inList: TodayList) {
        val words = to.trim()
        if (words.isEmpty() || words == item.text) return
        apply(inList.id, buildJsonObject {
            put("action", "edit")
            put("items", JsonArray(listOf(JsonPrimitive(item.id))))
            put("title", words)
        }) { kept ->
            kept.copy(items = kept.items.map { if (it.id == item.id) it.copy(text = words) else it })
        }
    }

    /** Gives an item its day, or takes it off (a null day): the plugin plans its reminders. */
    fun setDate(millis: Long?, forItem: TodayList.Item, inList: TodayList) {
        val change = buildJsonObject {
            put("action", if (millis == null) "unplan" else "plan")
            put("items", JsonArray(listOf(JsonPrimitive(forItem.id))))
            if (millis != null) put("when", TodayList.planText(millis))
        }
        apply(inList.id, change) { kept ->
            kept.copy(items = kept.items.map { if (it.id == forItem.id) it.copy(whenMillis = millis) else it })
        }
    }

    /** A list's look: its emoji, its colour, its kind — each pick goes at once. */
    fun style(list: TodayList, emoji: String? = null, hue: TodayList.Hue? = null, kind: TodayList.Kind? = null) {
        val change = buildJsonObject {
            put("action", "style")
            if (emoji != null) put("emoji", emoji)
            if (hue != null) put("color", hue.wire)
            if (kind != null) put("kind", kind.wire)
        }
        apply(list.id, change) { kept ->
            kept.copy(
                emoji = emoji ?: kept.emoji,
                hue = hue ?: kept.hue,
                kind = kind ?: kept.kind,
            )
        }
    }

    fun delete(list: TodayList) {
        _state.update { state ->
            state.copy(
                lists = state.lists.filter { it.id != list.id },
                openListId = state.openListId?.takeIf { it != list.id },
            )
        }
        viewModelScope.launch {
            val reply = commands.dispatchAuto("lists do " + TodayListsParse.encode(buildJsonObject {
                put("action", "delete")
                put("list", list.id)
            }))
            if (reply !is PluginReply.Output) refresh()
        }
    }

    // MARK: Layouts (kept on this phone, as the reference keeps them in its settings)

    fun filmLayout(listId: String) = layouts.filmLayout(config.rosterScope, listId)

    fun setFilmLayout(listId: String, layout: com.onyx.app.data.local.FilmLayout) {
        layouts.setFilmLayout(config.rosterScope, listId, layout)
        _state.update { it.copy(layoutTick = it.layoutTick + 1) }
    }

    fun todoLayout(listId: String) = layouts.todoLayout(config.rosterScope, listId)

    fun setTodoLayout(listId: String, layout: com.onyx.app.data.local.TodoLayout) {
        layouts.setTodoLayout(config.rosterScope, listId, layout)
        _state.update { it.copy(layoutTick = it.layoutTick + 1) }
    }

    /**
     * One change: the phone first, then the plugin. Its answer carries the list as it now
     * stands, which is adopted; a refusal (its `said` carries the reason) takes the change
     * back, says why, and reads the lists again.
     */
    private fun apply(listId: String, change: JsonObject, optimistic: (TodayList) -> TodayList) {
        val before = _state.value.lists
        _state.update { state ->
            state.copy(lists = state.lists.map { if (it.id == listId) optimistic(it) else it })
        }
        viewModelScope.launch {
            val args = JsonObject(change + ("list" to JsonPrimitive(listId)))
            when (val reply = commands.dispatchAuto("lists do " + TodayListsParse.encode(args))) {
                is PluginReply.Output -> {
                    val error = TodayListsParse.saidError(reply.output)
                    val parsed = TodayListsParse.parse(reply.output)
                    if (parsed == null) {
                        _state.update { it.copy(lists = before, problem = NEWER_PLUGIN) }
                        refresh()
                    } else {
                        // The answer carries the lists as they now stand: adopted either way.
                        // A refusal (its `said` carries the reason) is said in words — an
                        // "Unknown action" names the plugin version the change needs.
                        cache.keepLists(config.rosterScope, reply.output)
                        val action = change["action"]?.let { (it as? JsonPrimitive)?.content }
                        _state.update {
                            it.copy(
                                lists = parsed.lists,
                                canHelp = parsed.canHelp,
                                problem = when {
                                    error == null -> null
                                    !error.startsWith("Unknown action") -> error
                                    action == "edit" -> EDIT_NEEDS_UPDATE
                                    action == "plan" || action == "unplan" -> DATES_NEED_UPDATE
                                    else -> NEWER_PLUGIN
                                },
                            )
                        }
                    }
                }
                is PluginReply.Missing -> {
                    _state.update { it.copy(lists = before, problem = NEWER_PLUGIN) }
                }
                is PluginReply.Failed -> {
                    _state.update { it.copy(lists = before, problem = reply.message) }
                    refresh()
                }
                is PluginReply.Refused -> {
                    _state.update { it.copy(lists = before, problem = reply.reason) }
                    refresh()
                }
            }
        }
    }

    companion object {
        const val NEWER_PLUGIN = "Lists need a newer Redde plugin on your Hermes."
        const val EDIT_NEEDS_UPDATE = "Editing items needs the Redde plugin 1.45 or later on your Hermes."
        const val DATES_NEED_UPDATE = "Planning a day needs the Redde plugin 1.42 or later on your Hermes."
    }
}
