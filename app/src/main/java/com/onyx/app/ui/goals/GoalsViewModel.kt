package com.onyx.app.ui.goals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onyx.app.data.local.GoalListCache
import com.onyx.app.data.model.GoalPlan
import com.onyx.app.data.model.GoalReport
import com.onyx.app.data.model.GoalSchedule
import com.onyx.app.data.model.GoalsParse
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.serve.CronJob
import com.onyx.app.data.model.serve.KanbanCard
import com.onyx.app.data.model.serve.KanbanStatus
import com.onyx.app.data.net.ServeClient
import com.onyx.app.data.net.ServeCronApi
import com.onyx.app.data.net.ServeKanbanApi
import com.onyx.app.data.net.humanFailure
import com.onyx.app.push.PluginCommands
import com.onyx.app.push.PluginReply
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Base64

data class GoalsUiState(
    val goals: List<GoalReport> = emptyList(),
    val loading: Boolean = true,
    /** Why goals cannot be read, in words; null where they read fine. */
    val problem: String? = null,
    /** The goal whose page is open, with its board and its job. */
    val openGoalId: String? = null,
    val cards: List<KanbanCard> = emptyList(),
    val plan: GoalPlan? = null,
    val boardLoading: Boolean = false,
    /** Why the goal's cards cannot be read (the Dashboard is not signed in on this entry). */
    val boardProblem: String? = null,
    val job: CronJob? = null,
    /** A card or control is being acted on: its id (or the goal's, for goal-wide actions). */
    val working: String? = null,
    /** A line about the last action that failed, shown on the goal's page. */
    val notice: String? = null,
) {
    val openGoal: GoalReport? get() = goals.firstOrNull { it.id == openGoalId }
}

/**
 * The goals of one Hermes: the section on the chat list and the goal's own page.
 *
 * Port of the reference's `Goals` store: the reports come from the plugin (`goals list` over
 * the app's plugin channel — the Dashboard's dispatch, or the plugin's route on the API
 * server where the entry holds only the key), the plan from the Dashboard's Kanban board,
 * and the check-in controls from its cron jobs. What the plugin alone can do (ticking a
 * step, a note, an answer, Keep Going) works on either connection; the board and the job
 * need the Dashboard, and say so where they cannot be read.
 */
class GoalsViewModel(
    private val config: ServerConfig,
    private val cache: GoalListCache,
    /**
     * **1.3.127 (8760ca6)** — the entry the plugin is asked on: on an entry that is
     * not itself a Hermes, the plugin lives on the person's Hermes (resolved by
     * `PluginHermes` at the construction site). The board and the job stay on
     * [config] — they are the Dashboard's own surfaces.
     */
    pluginConfig: ServerConfig = config,
) : ViewModel() {

    private val commands = PluginCommands(pluginConfig)
    private val kanban = ServeKanbanApi(ServeClient(config))
    private val cron = ServeCronApi(ServeClient(config))

    private val _state = MutableStateFlow(GoalsUiState())
    val state: StateFlow<GoalsUiState> = _state.asStateFlow()

    init {
        // The kept copy first, as the reference shows its kept goals while it reads.
        val kept = cache.goals(config.rosterScope)?.let { GoalsParse.parse(it) }
        if (kept != null) _state.update { it.copy(goals = kept, loading = false) }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            when (val reply = commands.dispatchAuto("goals list")) {
                is PluginReply.Output -> {
                    val parsed = GoalsParse.parse(reply.output)
                    if (parsed == null) {
                        _state.update { it.copy(loading = false, problem = NEWER_PLUGIN) }
                    } else {
                        cache.keepGoals(config.rosterScope, reply.output)
                        _state.update { state ->
                            val open = state.openGoalId
                            state.copy(
                                goals = parsed,
                                loading = false,
                                problem = null,
                                // A goal that ended elsewhere leaves its page too.
                                openGoalId = open?.takeIf { id -> parsed.any { goal -> goal.id == id } } ?: open,
                            )
                        }
                        _state.value.openGoal?.let { openBoard(it) }
                    }
                }
                is PluginReply.Missing -> _state.update { it.copy(loading = false, problem = NEWER_PLUGIN) }
                is PluginReply.Failed -> _state.update { it.copy(loading = false, problem = reply.message) }
                is PluginReply.Refused -> _state.update { it.copy(loading = false, problem = reply.reason) }
            }
        }
    }

    /** Opens a goal's page: its board and its check-in job are read with it. */
    fun open(goal: GoalReport) {
        _state.update {
            it.copy(openGoalId = goal.id, cards = emptyList(), plan = null, job = null, notice = null)
        }
        openBoard(goal)
        openJob(goal)
    }

    fun close() {
        _state.update { it.copy(openGoalId = null, cards = emptyList(), plan = null, job = null) }
    }

    private fun openBoard(goal: GoalReport) {
        if (!config.canAdminister) {
            _state.update { it.copy(boardProblem = BOARD_NEEDS_DASHBOARD, boardLoading = false) }
            return
        }
        _state.update { it.copy(boardLoading = true, boardProblem = null) }
        viewModelScope.launch {
            try {
                val board = kanban.board()
                val mine = board.cards.filter { it.tenant == goal.tenant }
                // Why the first few waiting cards wait: their detail, read for the reason.
                val waiting = mine.filter {
                    KanbanStatus.fromId(it.status) in setOf(KanbanStatus.BLOCKED, KanbanStatus.REVIEW, KanbanStatus.TRIAGE)
                }.take(8)
                val reasons = mutableMapOf<String, String>()
                for (card in waiting) {
                    val detail = runCatching { kanban.task(card.id) }.getOrNull() ?: continue
                    val reason = detail.comments.lastOrNull { it.author != APP_AUTHOR }?.body
                        ?: detail.summary ?: detail.body
                    if (!reason.isNullOrBlank()) reasons[card.id] = reason
                }
                if (_state.value.openGoalId != goal.id) return@launch
                _state.update {
                    it.copy(
                        cards = board.cards,
                        plan = GoalPlan.build(goal, board.cards, reasons),
                        boardLoading = false,
                        boardProblem = null,
                    )
                }
            } catch (error: Exception) {
                if (_state.value.openGoalId != goal.id) return@launch
                _state.update {
                    it.copy(boardLoading = false, boardProblem = humanFailure(error, BOARD_NEEDS_DASHBOARD))
                }
            }
        }
    }

    private fun openJob(goal: GoalReport) {
        val jobId = goal.jobId ?: return
        if (!config.canAdminister) return
        viewModelScope.launch {
            val job = runCatching { cron.jobs("all").firstOrNull { it.id == jobId } }.getOrNull()
            if (job != null && _state.value.openGoalId == goal.id) {
                _state.update { it.copy(job = job) }
            }
        }
    }

    // MARK: The person's own steps and words (the plugin channel)

    /** A step of theirs, ticked or unticked: shown at once, and the plugin told. */
    fun tick(goal: GoalReport, stepIndex: Int, done: Boolean) {
        val step = goal.steps.getOrNull(stepIndex) ?: return
        if (step.done == done) return
        replace(goal.copy(steps = goal.steps.mapIndexed { index, kept ->
            if (index == stepIndex) kept.copy(done = done) else kept
        }))
        viewModelScope.launch {
            val reply = commands.dispatchAuto(
                "goals step ${goal.profileName} ${goal.id} ${stepIndex + 1} ${if (done) "done" else "undo"}",
            )
            if (reply !is PluginReply.Output) {
                replace(goal)
                noteProblem(reply)
            }
        }
    }

    /** Keep Going on a goal gone quiet: its check-ins resume where they left off. */
    fun keep(goal: GoalReport) {
        replace(goal.copy(faded = false, quietDays = 0))
        viewModelScope.launch {
            val reply = commands.dispatchAuto("goals keep ${goal.profileName} ${goal.id}")
            if (reply !is PluginReply.Output) {
                replace(goal)
                noteProblem(reply)
            }
        }
    }

    /** A note for the agent, or the answer to its check-in's question. */
    fun tell(goal: GoalReport, text: String, answering: Boolean) {
        val words = text.trim()
        if (words.isEmpty()) return
        replace(
            goal.copy(
                notes = goal.notes + GoalReport.Note(
                    atMillis = System.currentTimeMillis(),
                    text = words,
                    question = if (answering) goal.question?.text else null,
                ),
                question = if (answering) null else goal.question,
            ),
        )
        viewModelScope.launch {
            val encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(words.toByteArray(Charsets.UTF_8))
            val reply = commands.dispatchAuto(
                "goals ${if (answering) "answer" else "note"} ${goal.profileName} ${goal.id} $encoded",
            )
            if (reply !is PluginReply.Output) noteProblem(reply)
        }
    }

    // MARK: The plan's cards (the Dashboard's board)

    /** Approves a waiting card: the move the reference gives it, with its outcome said. */
    fun approve(card: KanbanCard) {
        val goal = _state.value.openGoal ?: return
        val status = GoalPlan.approvalStatus(card) ?: return
        actOn(card.id) {
            kanban.update(
                id = card.id,
                status = status,
                note = if (status == KanbanStatus.DONE) "Approved in Redde" else null,
            )
            openBoard(goal)
        }
    }

    /** Answers a blocked card: the words go on it as a comment. */
    fun answer(card: KanbanCard, text: String) {
        val words = text.trim()
        if (words.isEmpty()) return
        actOn(card.id) { kanban.comment(card.id, words) }
    }

    /** Asks for changes: the words go on the card, and a card that waited is set going again. */
    fun askChanges(card: KanbanCard, text: String) {
        val goal = _state.value.openGoal ?: return
        val words = text.trim()
        if (words.isEmpty()) return
        val status = KanbanStatus.fromId(card.status)
        actOn(card.id) {
            kanban.comment(card.id, words)
            if (status == KanbanStatus.REVIEW || status == KanbanStatus.BLOCKED) {
                kanban.update(id = card.id, status = KanbanStatus.READY)
            }
            openBoard(goal)
        }
    }

    private fun actOn(cardId: String, action: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(working = cardId, notice = null) }
            try {
                action()
            } catch (error: Exception) {
                _state.update { it.copy(notice = humanFailure(error)) }
            }
            _state.update { it.copy(working = null) }
        }
    }

    // MARK: The check-in controls (the Dashboard's cron)

    /** Check In Now: the goal's job runs at once. */
    fun runNow(goal: GoalReport) {
        val jobId = goal.jobId ?: return
        viewModelScope.launch {
            _state.update { it.copy(working = goal.id, notice = null) }
            try {
                cron.trigger(jobId, goal.profile.ifEmpty { null })
            } catch (error: Exception) {
                _state.update { it.copy(notice = humanFailure(error)) }
            }
            _state.update { it.copy(working = null) }
        }
    }

    /** Pauses or resumes the goal's check-ins: the job alone changes. */
    fun setPaused(goal: GoalReport, paused: Boolean) {
        val jobId = goal.jobId ?: return
        val profile = goal.profile.ifEmpty { null }
        replace(goal.copy(jobPaused = paused))
        _state.update { it.copy(job = it.job?.copy(paused = paused)) }
        viewModelScope.launch {
            try {
                if (paused) cron.pause(jobId, profile) else cron.resume(jobId, profile)
            } catch (error: Exception) {
                replace(goal)
                _state.update { it.copy(notice = humanFailure(error)) }
            }
        }
    }

    /** A new check-in schedule: the job's cron alone changes. */
    fun setSchedule(goal: GoalReport, schedule: GoalSchedule) {
        val job = _state.value.job ?: return
        viewModelScope.launch {
            _state.update { it.copy(working = goal.id, notice = null) }
            try {
                cron.update(
                    id = job.id,
                    title = job.title,
                    schedule = schedule.cron,
                    prompt = job.prompt,
                    deliverTo = job.deliverTo,
                    profile = goal.profile.ifEmpty { null },
                )
                _state.update { it.copy(job = job.copy(schedule = schedule.cron)) }
            } catch (error: Exception) {
                _state.update { it.copy(notice = humanFailure(error)) }
            }
            _state.update { it.copy(working = null) }
        }
    }

    /**
     * Ends the goal: its check-in job goes (the reference's way, over the Dashboard), or the
     * plugin ends it where this entry holds only the key — either way its page closes.
     */
    fun end(goal: GoalReport) {
        _state.update { state ->
            state.copy(goals = state.goals.filter { it.id != goal.id }, openGoalId = null, notice = null)
        }
        viewModelScope.launch {
            val jobId = goal.jobId
            if (jobId != null && config.canAdminister) {
                runCatching { cron.delete(jobId, goal.profile.ifEmpty { null }) }
            } else {
                commands.dispatchAuto("goals end ${goal.profileName} ${goal.id}")
            }
            refresh()
        }
    }

    private fun replace(goal: GoalReport) {
        _state.update { state ->
            state.copy(goals = state.goals.map { if (it.id == goal.id) goal else it })
        }
    }

    private fun noteProblem(reply: PluginReply) {
        val words = when (reply) {
            is PluginReply.Missing -> NEWER_PLUGIN
            is PluginReply.Failed -> reply.message
            is PluginReply.Refused -> reply.reason
            is PluginReply.Output -> null
        }
        if (words != null) _state.update { it.copy(notice = words) }
    }

    companion object {
        const val NEWER_PLUGIN = "Goals need a newer Redde plugin on your Hermes."
        const val BOARD_NEEDS_DASHBOARD =
            "The goal's plan lives on the Hermes Dashboard: sign in to the Dashboard on this server entry (Settings) to see and approve its cards."
        /** The author this app signs its board comments with (`ServeKanbanApi.comment`). */
        const val APP_AUTHOR = "onyx"
    }
}
