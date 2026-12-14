package com.onyx.app.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onyx.app.data.model.MailMessage
import com.onyx.app.data.model.MailParse
import com.onyx.app.data.model.MailStatus
import com.onyx.app.data.model.MailThread
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.push.PluginCommands
import com.onyx.app.push.PluginReply
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * **The Inbox** (R8, 1.3.127): the person's mail, read and worked through the plugin
 * (`mail …`), as the reference's store does — the status first (accounts, piles and
 * their counts), then the shown pile's pages, one account at a time and put together
 * newest first. The plugin connection is the one [com.onyx.app.data.model.PluginHermes]
 * resolves: on a non-Hermes entry the mail still lives on the person's Hermes.
 *
 * A tap acts on the list at once and then on the server; a refusal puts the list back
 * by reading the pile again, so the phone never keeps a change the mail server did not.
 */
class InboxViewModel(
    private val config: ServerConfig,
    private val dispatch: suspend (String) -> PluginReply = { arg ->
        PluginCommands(config).dispatchAuto(arg)
    },
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val status: MailStatus? = null,
        /** Why the mail cannot be read, in words; null where it reads fine. */
        val problem: String? = null,
        /** The pile shown: a fixed bucket's name or an own pile's id. */
        val pile: String = "important",
        val threads: List<MailThread> = emptyList(),
        val page: Int = 0,
        val more: Boolean = false,
        val loadingMore: Boolean = false,
        /** The email open whole, when one is. */
        val open: MailMessage? = null,
        /** A line about the last action, with the log id an Undo spends. */
        val notice: String? = null,
        val undoLog: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var pileJob: kotlinx.coroutines.Job? = null

    /** Opening the Inbox, or pulling it: the status, then the pile shown. */
    fun load(force: Boolean = false) {
        if (_state.value.status != null && !force) return
        pileJob?.cancel()
        pileJob = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val status = when (val reply = dispatch("mail status")) {
                is PluginReply.Output -> {
                    MailParse.error(reply.output)?.let { return@launch fail(it) }
                    MailParse.status(reply.output)
                }
                is PluginReply.Failed -> return@launch fail(reply.message)
                PluginReply.Missing -> return@launch fail(null)
                is PluginReply.Refused -> return@launch fail(reply.reason)
            }
            if (status == null) return@launch fail(null)
            _state.update { it.copy(status = status, problem = null, notice = null) }
            loadPile(_state.value.pile, 0)
            _state.update { it.copy(loading = false) }
        }
    }

    private fun fail(message: String?) {
        _state.update { it.copy(loading = false, problem = message ?: NO_PLUGIN) }
    }

    fun select(pile: String) {
        if (pile == _state.value.pile && _state.value.status != null) return
        _state.update { it.copy(pile = pile, open = null, notice = null) }
        pileJob?.cancel()
        pileJob = viewModelScope.launch { loadPile(pile, 0) }
    }

    fun loadMore() {
        val current = _state.value
        if (!current.more || current.loadingMore) return
        viewModelScope.launch {
            _state.update { it.copy(loadingMore = true) }
            loadPile(current.pile, current.page + 1)
            _state.update { it.copy(loadingMore = false) }
        }
    }

    /** One pile's page for every usable account, put together newest first. */
    private suspend fun loadPile(pile: String, page: Int) {
        val status = _state.value.status ?: return
        val accounts = status.usableAccounts
        if (accounts.isEmpty()) {
            _state.update { it.copy(threads = emptyList(), more = false, page = 0) }
            return
        }
        val gathered = mutableListOf<MailThread>()
        var anyMore = false
        var answered = false
        for (account in accounts) {
            when (val reply = dispatch("mail list $pile $page ${account.id} piles")) {
                is PluginReply.Output -> {
                    val parsed = MailParse.page(reply.output)
                    if (parsed != null) {
                        answered = true
                        gathered += parsed.threads
                        anyMore = anyMore || parsed.more
                    }
                }
                else -> Unit
            }
        }
        if (!answered && page == 0) {
            _state.update { it.copy(problem = NO_PLUGIN) }
            return
        }
        _state.update { state ->
            val merged = if (page == 0) {
                gathered
            } else {
                (state.threads + gathered.filter { fresh -> state.threads.none { it.id == fresh.id } })
            }.sortedByDescending { it.date }
            state.copy(threads = merged, more = anyMore, page = page, problem = null)
        }
    }

    /** One email whole. The plugin marks it read; so does the list here. */
    fun open(thread: MailThread) {
        viewModelScope.launch {
            when (val reply = dispatch("mail read ${thread.id}")) {
                is PluginReply.Output -> {
                    val message = MailParse.message(reply.output)
                    if (message == null) {
                        _state.update { it.copy(notice = MailParse.error(reply.output) ?: ACT_FAILED) }
                    } else {
                        _state.update { state ->
                            state.copy(
                                open = message,
                                notice = null,
                                threads = state.threads.map {
                                    if (it.id == thread.id) it.copy(unread = false) else it
                                },
                            )
                        }
                    }
                }
                is PluginReply.Failed -> _state.update { it.copy(notice = reply.message) }
                else -> _state.update { it.copy(notice = NO_PLUGIN) }
            }
        }
    }

    fun closeMessage() = _state.update { it.copy(open = null) }

    /**
     * An act on threads where they stand: archive, trash, read, unread, flag, unflag.
     * Done on the list at once, then told to the plugin; a refusal reads the pile again.
     */
    fun act(action: String, threads: List<MailThread>) {
        if (threads.isEmpty()) return
        val ids = threads.map { it.id }
        _state.update { state ->
            state.copy(
                threads = when (action) {
                    "archive", "trash" -> state.threads.filter { it.id !in ids }
                    "read" -> state.threads.map { if (it.id in ids) it.copy(unread = false) else it }
                    "unread" -> state.threads.map { if (it.id in ids) it.copy(unread = true) else it }
                    "flag" -> state.threads.map { if (it.id in ids) it.copy(flagged = true) else it }
                    "unflag" -> state.threads.map { if (it.id in ids) it.copy(flagged = false) else it }
                    else -> state.threads
                },
                open = if (state.open?.id in ids && (action == "archive" || action == "trash")) null else state.open,
            )
        }
        viewModelScope.launch {
            val csv = ids.joinToString(",")
            when (val reply = dispatch("mail act $action $csv")) {
                is PluginReply.Output -> {
                    val result = MailParse.actResult(reply.output)
                    if (result == null || (result.failed.isNotEmpty() && result.done.isEmpty())) {
                        _state.update { it.copy(notice = ACT_FAILED) }
                        loadPile(_state.value.pile, 0)
                    } else {
                        _state.update { it.copy(undoLog = result.log) }
                        // The counts moved: read the status again behind the list.
                        (dispatch("mail status") as? PluginReply.Output)
                            ?.let { MailParse.status(it.output) }
                            ?.let { fresh -> _state.update { state -> state.copy(status = fresh) } }
                    }
                }
                else -> {
                    _state.update { it.copy(notice = ACT_FAILED) }
                    loadPile(_state.value.pile, 0)
                }
            }
        }
    }

    /** Take the last act back, by the log id the plugin answered with. */
    fun undo() {
        val log = _state.value.undoLog ?: return
        _state.update { it.copy(undoLog = null) }
        viewModelScope.launch {
            dispatch("mail act undo $log")
            loadPile(_state.value.pile, 0)
        }
    }

    companion object {
        const val NO_PLUGIN = "Your Hermes didn't answer the mail commands. Update Redde's plugin on the Hermes, then try again."
        const val ACT_FAILED = "Your mail server didn't take it."
    }
}
