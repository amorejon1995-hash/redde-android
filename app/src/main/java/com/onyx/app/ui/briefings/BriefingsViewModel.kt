package com.onyx.app.ui.briefings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onyx.app.data.local.BriefingStore
import com.onyx.app.data.model.AgentBriefing
import com.onyx.app.data.model.AgentFeedback
import com.onyx.app.data.model.ClearedProtocol
import com.onyx.app.data.model.JobChoiceProtocol
import com.onyx.app.data.model.JobDescribe
import com.onyx.app.data.model.JobNoticeChoice
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.serve.CronJob
import com.onyx.app.data.model.serve.RoutineWhen
import com.onyx.app.data.net.CronBackends
import com.onyx.app.data.net.CronJobsBackend
import com.onyx.app.push.PluginCommands
import com.onyx.app.push.PluginReply
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * **The briefings on this phone, for the chat list** (`BriefingsInbox` in the
 * reference): read again when the list opens and when one arrives with it open; the
 * deck, the sheet, All Briefings — and the sync that keeps the person's devices
 * saying the same thing (job choices and note clears, through the plugin).
 */
class BriefingsViewModel(
    private val config: ServerConfig,
    private val store: BriefingStore,
    private val scope: String,
    private val dispatch: suspend (String) -> PluginReply = { arg ->
        PluginCommands(config).dispatchAuto(arg)
    },
    private val deviceIds: () -> List<String> = { emptyList() },
    private val withdrawNotes: (List<String>) -> Unit = {},
    private val backend: () -> CronJobsBackend = { CronBackends.current(config) },
) : ViewModel() {

    data class UiState(
        /** The ones not put off, newest first, one back from Later as if it had just come. */
        val briefings: List<AgentBriefing> = emptyList(),
        /** The one open in its sheet, by id. */
        val openId: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    /**
     * Every briefing kept here, parsed ONCE per [reload] (error #44): the sheet
     * used to call [earlier] during composition, and each call re-read and
     * re-parsed the whole store on the main thread, so the sheet's buttons
     * answered late. Composition now reads only this in-memory copy; the store
     * is parsed again only when [reload] runs (a change, or coming forward).
     */
    private var cachedAll: List<AgentBriefing> = emptyList()

    /** The jobs' notice choices, read with the same reload (never per composition). */
    private var cachedChoices: Map<String, com.onyx.app.data.model.JobNoticeEntry> = emptyMap()

    /** The deck: each job once, its newest run not read yet, less the ones over. */
    val deck: List<AgentBriefing.DeckCard>
        get() = AgentBriefing.deck(_state.value.briefings, System.currentTimeMillis())

    /** Every briefing kept here, read or not (the deck's foot counts them for All Briefings). */
    val totalCount: Int get() = cachedAll.size

    /** Every briefing kept here (All Briefings draws them, snoozed ones too). */
    val all: List<AgentBriefing> get() = cachedAll

    val open: AgentBriefing?
        get() = _state.value.briefings.firstOrNull { it.id == _state.value.openId }
            ?: _state.value.openId?.let { id -> cachedAll.firstOrNull { it.id == id } }

    init {
        reload()
    }

    fun reload() {
        val now = System.currentTimeMillis()
        cachedAll = store.briefings(scope, now)
        cachedChoices = store.choices(scope)
        val showing = cachedAll
            .filter { it.showing(now) }
            .sortedByDescending { it.shownAt }
        if (showing != _state.value.briefings) {
            _state.value = _state.value.copy(briefings = showing)
        }
    }

    /** The same job's other runs kept here, newest first — from memory, never a store parse. */
    fun earlier(than: AgentBriefing): List<AgentBriefing> =
        cachedAll.filter { it.jobKey == than.jobKey && it.id != than.id && it.at <= than.at }
            .sortedByDescending { it.at }

    /** How this job's runs reach the person — from the choices read at the last reload. */
    fun notice(briefing: AgentBriefing): JobNoticeChoice =
        cachedChoices[briefing.jobKey]?.choice ?: JobNoticeChoice.NOTIFY

    fun setNotice(choice: JobNoticeChoice, forBriefing: AgentBriefing) {
        setNotice(choice, forBriefing.jobKey, forBriefing.heading)
    }

    /**
     * How a job's runs reach the person, by its key: the choice kept, a hidden job's
     * runs read (its card leaves the deck), the plugin told, and its mute published.
     */
    fun setNotice(choice: JobNoticeChoice, jobKey: String, title: String) {
        tellingOthers {
            store.setChoice(scope, jobKey, choice, title)
            if (choice == JobNoticeChoice.HIDDEN) store.markJobRead(scope, jobKey)
        }
        choiceSaid(choice, jobKey, title)
        publishMutes()
        reload()
    }

    /** A hidden job shown again (the list's Hidden Jobs). */
    fun showAgain(jobKey: String) {
        store.setChoice(scope, jobKey, JobNoticeChoice.NOTIFY, "")
        choiceSaid(JobNoticeChoice.NOTIFY, jobKey, "")
        publishMutes()
        reload()
    }

    /** Open a briefing whole: it and its job's earlier runs are read. */
    fun show(briefing: AgentBriefing) {
        tellingOthers {
            store.markRead(scope, briefing.id)
            store.markJobRead(scope, briefing.jobKey)
        }
        reload()
        _state.value = _state.value.copy(openId = briefing.id)
    }

    /** A briefing's notification, tapped: the newest one, opened (or the one it named). */
    fun showNewest(id: String?) {
        reload()
        val that = id?.let { wanted -> _state.value.briefings.firstOrNull { it.id == wanted } }
        if (that != null) show(that)
        else _state.value.briefings.firstOrNull()?.let { show(it) }
    }

    fun closeSheet() {
        _state.value = _state.value.copy(openId = null)
    }

    fun markRead(briefing: AgentBriefing) {
        tellingOthers { store.markRead(scope, briefing.id) }
        reload()
    }

    /** Done with a card: every run of its job read. */
    fun markJobRead(briefing: AgentBriefing) {
        tellingOthers { store.markJobRead(scope, briefing.jobKey) }
        reload()
    }

    /** Put off until [until]: out of the list, back unread then. Its earlier runs go with it. */
    fun later(briefing: AgentBriefing, until: Long) {
        if (_state.value.openId == briefing.id) closeSheet()
        tellingOthers {
            for (run in earlier(briefing)) {
                if (!run.read) store.markRead(scope, run.id)
            }
        }
        store.snooze(scope, briefing.id, until)
        reload()
    }

    /** Every run of a job, gone (the list's Delete on a job's row). */
    fun removeJob(briefing: AgentBriefing) {
        tellingOthers { store.removeJob(scope, briefing.jobKey) }
        reload()
    }

    /**
     * The session the briefing's run was in, to ask on in it: the caller opens it in
     * the chat's place. Null where the run can't be opened from here.
     */
    fun openRun(briefing: AgentBriefing): String? {
        val session = briefing.openableRun ?: return null
        markRead(briefing)
        closeSheet()
        return session
    }

    /** The person's word on a briefing (Useful / Not Useful, More / Fewer Like This). */
    fun feedback(briefing: AgentBriefing, liked: Boolean) {
        val topic = briefing.feedbackTopic ?: return
        val title = if (topic == AgentFeedback.Topic.HEADS_UP) briefing.heading else briefing.title
        store.saveFeedback(
            scope,
            AgentFeedback.record(store.feedback(scope), topic, title, briefing.agent, liked, System.currentTimeMillis()),
        )
        store.setFeedbackOwed(scope, true)
        foldSoon()
    }

    // -- A briefing's job (Change Time…, Edit Job…) --------------------------------

    /** A briefing's job, found on the server: the briefing knows only its id and whose it is. */
    suspend fun findJob(briefing: AgentBriefing): Result<CronJob> {
        val id = briefing.job ?: return Result.failure(IllegalStateException("No gateway configured."))
        return try {
            val jobs = backend().list()
            val profile = briefing.profile ?: "default"
            val found = jobs.firstOrNull { it.id == id && (it.botName ?: "default") == profile }
                ?: jobs.firstOrNull { it.id == id }
            if (found != null) Result.success(found)
            else Result.failure(
                IllegalStateException("Its job isn't on your Hermes any more, or it is a bot's that only the Hermes Dashboard lists."),
            )
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /** Change Time's save: when it runs, nothing else about the job changed. */
    suspend fun saveJobTime(job: CronJob, when_: RoutineWhen) {
        // The picked time is this phone's wall time: its zone is stamped with
        // it, or the server reads the expression in UTC (1.3.119).
        backend().editPartial(job.id, when_.schedule, null, job.botName, com.onyx.app.data.model.CronTime.localZoneId())
    }

    /** What Edit Job's Save sends, each only if it changed (the reference's own reckoning). */
    data class JobEdits(val schedule: String? = null, val prompt: String? = null, val paused: Boolean? = null)

    fun editsOf(job: CronJob, when_: RoutineWhen, custom: String?, prompt: String, paused: Boolean): JobEdits {
        var edits = JobEdits()
        // Both sides of the comparison in the phone's wall time (1.3.119):
        // the stored expression lives in the job's zone, the sheet's in local.
        val current = RoutineWhen.parse(job.scheduleExpr.ifEmpty { job.schedule })
            ?.let { com.onyx.app.data.model.CronTime.localWhen(job, it) }
        if (custom == null && current?.schedule != when_.schedule) edits = edits.copy(schedule = when_.schedule)
        val asks = prompt.trim()
        if (JobDescribe.asksEditable(job) && asks.isNotEmpty() && asks != job.prompt.trim()) {
            edits = edits.copy(prompt = asks)
        }
        if (paused != isPaused(job)) edits = edits.copy(paused = paused)
        return edits
    }

    fun isPaused(job: CronJob): Boolean = job.paused || job.state == "paused"

    suspend fun saveJobEdits(job: CronJob, edits: JobEdits) {
        if (edits.schedule != null || edits.prompt != null) {
            backend().editPartial(
                job.id, edits.schedule, edits.prompt, job.botName,
                if (edits.schedule != null) com.onyx.app.data.model.CronTime.localZoneId() else null,
            )
        }
        if (edits.paused != null) backend().setPaused(job.id, edits.paused, job.botName)
    }

    suspend fun deleteJob(job: CronJob) {
        backend().delete(job.id, job.botName)
    }

    // -- Sync: choices, clears, mutes, feedback (the reference's four services) ------

    private var syncJob: Job? = null
    private var foldJob: Job? = null

    /**
     * Redde came forward (the list opened): choices waiting are said, then every
     * job's choice read and taken here; clears waiting are said, and what was
     * cleared elsewhere is asked after; owed feedback is folded.
     */
    fun cameForward() {
        reload()
        viewModelScope.launch {
            flushChoices()
            if (store.pendingChoices(scope).isEmpty()) readChoices()
            flushClears()
            catchUpClears()
            if (store.feedbackWording(scope) < FEEDBACK_WORDING) store.setFeedbackOwed(scope, true)
            if (store.feedbackOwed(scope)) fold()
        }
    }

    private fun choiceSaid(choice: JobNoticeChoice, jobKey: String, title: String) {
        if (JobChoiceProtocol.commandLine(choice, jobKey, title) == null) return
        val pending = store.pendingChoices(scope).toMutableMap()
        pending[jobKey] = listOf(choice.wire, title)
        store.savePendingChoices(scope, pending)
        syncJob?.cancel()
        syncJob = viewModelScope.launch { flushChoices() }
    }

    /** Says the choices waiting. Kept when the server can't be reached; dropped when its plugin is too old. */
    private suspend fun flushChoices() {
        for ((jobKey, said) in store.pendingChoices(scope)) {
            val choice = JobNoticeChoice.fromWire(said.firstOrNull())
            val line = choice?.let { JobChoiceProtocol.commandLine(it, jobKey, said.getOrNull(1).orEmpty()) }
            if (line == null) {
                store.savePendingChoices(scope, store.pendingChoices(scope) - jobKey)
                continue
            }
            when (dispatch(line)) {
                is PluginReply.Output -> store.savePendingChoices(scope, store.pendingChoices(scope) - jobKey)
                PluginReply.Missing -> {
                    store.savePendingChoices(scope, emptyMap())
                    return
                }
                is PluginReply.Failed -> return // not reached now: said when Redde next comes forward
                is PluginReply.Refused -> return // refused before running: kept for next time too
            }
        }
    }

    /** Every job's choice, read from the plugin and taken here; one kept here it hasn't heard of is said to it. */
    private suspend fun readChoices() {
        val reply = dispatch("jobs")
        val there = (reply as? PluginReply.Output)?.let { JobChoiceProtocol.choices(it.output) } ?: return
        var changed = false
        for ((jobKey, found) in there) {
            if (store.choiceFor(scope, jobKey) != found.choice) {
                store.setChoice(scope, jobKey, found.choice, found.title)
                if (found.choice == JobNoticeChoice.HIDDEN) store.markJobRead(scope, jobKey)
                changed = true
            }
        }
        for ((jobKey, entry) in store.choices(scope)) {
            if (jobKey !in there) choiceSaid(entry.choice, jobKey, entry.title)
        }
        if (changed) {
            publishMutes()
            reload()
        }
    }

    /** What is muted, said whole: this device's chat mutes are its own affair; the jobs' ride here. */
    private fun publishMutes() {
        val line = JobChoiceProtocol.mutesLine(deviceIds(), store.hidden(scope).keys) ?: return
        viewModelScope.launch { dispatch(line) }
    }

    /**
     * Briefings read or gone here, read on the person's other devices too: their
     * notes are said as cleared, around the change that read them.
     */
    private fun tellingOthers(change: () -> Unit) {
        val unread = store.briefings(scope).filter { !it.read }
            .mapNotNull { briefing -> briefing.note?.let { briefing.id to it } }
            .toMap()
        change()
        if (unread.isEmpty()) return
        val after = store.briefings(scope).associate { it.id to it.read }
        val done = unread.filter { after[it.key] != false }.values.toList()
        if (done.isEmpty()) return
        cleared(done)
        withdrawNotes(done)
    }

    /** Notes gone here: said to their server's plugin shortly (several together go as one). */
    private fun cleared(ids: List<String>) {
        val valid = ids.filter { AgentBriefing.isNoteId(it) }
        if (valid.isEmpty()) return
        val pending = (store.pendingClears(scope) + valid).distinct()
        store.savePendingClears(scope, pending)
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            delay(1_000)
            flushClears()
        }
    }

    private suspend fun flushClears() {
        val ids = store.pendingClears(scope)
        if (ids.isEmpty()) return
        when (dispatch(ClearedProtocol.clearedLine(deviceIds(), ids))) {
            is PluginReply.Output, PluginReply.Missing -> {
                // Said, or a plugin that doesn't know the command: either way not said again.
                store.savePendingClears(scope, store.pendingClears(scope).filter { it !in ids })
            }
            is PluginReply.Failed -> Unit // kept for when Redde next comes forward
            is PluginReply.Refused -> Unit // refused before running: kept too
        }
    }

    /** What was cleared elsewhere since last asked, cleared here too. */
    private suspend fun catchUpClears() {
        val reply = dispatch("cleared since ${store.clearedSince(scope)}")
        val found = (reply as? PluginReply.Output)?.let { ClearedProtocol.clearedSince(it.output) } ?: return
        store.saveClearedSince(scope, found.first - 5) // a little back, for a clear said as this was asked
        if (found.second.isNotEmpty()) {
            store.markReadNotes(scope, found.second.toSet())
            withdrawNotes(found.second)
            reload()
        }
    }

    private fun foldSoon() {
        foldJob?.cancel()
        foldJob = viewModelScope.launch {
            delay(8_000)
            if (store.feedbackOwed(scope)) fold()
        }
    }

    /**
     * Each daily job that hears feedback and is on, its prompt said again with what
     * the person said (FeedbackFold). A failure keeps the debt for the next coming forward.
     */
    private suspend fun fold() {
        val backend = backend()
        val listed = try {
            backend.list()
        } catch (error: Exception) {
            return
        }
        var failed = false
        val feedback = store.feedback(scope)
        for (daily in DailyJobsFold) {
            val job = listed.firstOrNull { it.title == daily.name } ?: continue
            val time = com.onyx.app.data.model.DailyJob.timeOf(job) ?: (daily.hour to daily.minute)
            try {
                daily.set(
                    backend, time.first, time.second, daily.optionIn(job),
                    feedbackNote = AgentFeedback.note(daily.heard, feedback, System.currentTimeMillis()),
                    replacing = job,
                )
            } catch (error: Exception) {
                failed = true
            }
        }
        if (!failed) {
            store.setFeedbackOwed(scope, false)
            store.setFeedbackWording(scope, FEEDBACK_WORDING)
        }
    }

    companion object {
        /**
         * Bumped when the daily jobs' wording changes, so the jobs already on a
         * Hermes are said again once (the reference's FeedbackFold.wording).
         */
        const val FEEDBACK_WORDING = 1

        /** The jobs that hear what the person said (FeedbackFold's own list). */
        val DailyJobsFold = listOf(
            com.onyx.app.data.model.MorningIdeas.job,
            com.onyx.app.data.model.RoutineSuggestions.job,
            com.onyx.app.data.model.HeadsUps.job,
            com.onyx.app.data.model.EveningWrapUp.job,
            com.onyx.app.data.model.WeekAhead.job,
        )
    }
}
