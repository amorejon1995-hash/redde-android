package com.onyx.app.ui.briefings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.onyx.app.data.local.BriefingStore
import com.onyx.app.data.model.AgentFeedback
import com.onyx.app.data.model.DailyJob
import com.onyx.app.data.model.DailyJobs
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.serve.CronJob
import com.onyx.app.data.net.CronBackends
import com.onyx.app.data.net.CronJobsBackend
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * **Your Day's daily jobs** (`DailyJobsView`, `DailyJobView` and `BriefingSwitches`
 * in the reference): the six jobs Redde sets up, each found again on the server by
 * its name — on as a switch with its time under it, and a page of its own for its
 * time, its option, its calendars and a run now.
 */
class DailyJobsViewModel(
    private val config: ServerConfig,
    private val store: BriefingStore,
    private val scope: String,
    private val backend: () -> CronJobsBackend = { CronBackends.current(config) },
) : ViewModel() {

    data class UiState(
        /** The server's daily jobs by name; null until read (or when they can't be). */
        val found: Map<String, CronJob>? = null,
        val problem: String? = null,
        val working: Set<String> = emptySet(),
        /** The daily job whose page is open, by name. */
        val pageName: String? = null,
        val pageJob: CronJob? = null,
        val pageLoaded: Boolean = false,
        val pageOn: Boolean = false,
        val pageHour: Int = 0,
        val pageMinute: Int = 0,
        val pageOption: Int = 0,
        /** The calendars the open page's job reads; empty for all. */
        val pagePicked: List<String> = emptyList(),
        val pageSent: Boolean = false,
        val pageProblem: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    val pageDaily: DailyJob? get() = _state.value.pageName?.let { DailyJobs.byName(it) }

    init {
        load()
    }

    /** One look at the server's jobs for all six (again on coming back from a job's page). */
    fun load() {
        viewModelScope.launch {
            try {
                val names = DailyJobs.all.map { it.name }.toSet()
                val found = backend().list()
                    .filter { it.title in names }
                    .associateBy { it.title }
                _state.value = _state.value.copy(found = found, problem = null)
            } catch (error: Exception) {
                _state.value = _state.value.copy(problem = "Scheduled jobs could not be read.")
            }
        }
    }

    /** A switch on Your Day: on at its usual time, off by removing the job, as its own page does. */
    fun set(daily: DailyJob, on: Boolean) {
        val current = _state.value
        if (current.working.contains(daily.name)) return
        _state.value = current.copy(working = current.working + daily.name)
        viewModelScope.launch {
            try {
                if (on) {
                    daily.set(
                        backend(), daily.hour, daily.minute, daily.defaultOption,
                        feedbackNote = feedbackNote(daily),
                        replacing = _state.value.found?.get(daily.name),
                    )
                } else {
                    _state.value.found?.get(daily.name)?.let { job -> backend().delete(job.id, job.botName) }
                }
                _state.value = _state.value.copy(problem = null)
            } catch (error: Exception) {
                _state.value = _state.value.copy(problem = "The job could not be changed.")
            } finally {
                _state.value = _state.value.copy(working = _state.value.working - daily.name)
                load()
            }
        }
    }

    // -- One job's page -------------------------------------------------------------

    fun openPage(daily: DailyJob) {
        _state.value = _state.value.copy(
            pageName = daily.name,
            pageJob = null,
            pageLoaded = false,
            pageOn = false,
            pageHour = daily.hour,
            pageMinute = daily.minute,
            pageOption = daily.defaultOption,
            pagePicked = emptyList(),
            pageSent = false,
            pageProblem = null,
        )
        viewModelScope.launch {
            try {
                val job = daily.find(backend())
                var picked = store.pickedCalendars(scope, daily.name)
                if (daily.calendars && job != null) {
                    picked = DailyJob.calendarsIn(job.prompt)
                        ?: if (job.prompt.length > 300) emptyList() else picked
                }
                _state.value = _state.value.copy(
                    pageJob = job,
                    pageOn = job != null,
                    pageHour = job?.let { DailyJob.timeOf(it)?.first } ?: daily.hour,
                    pageMinute = job?.let { DailyJob.timeOf(it)?.second } ?: daily.minute,
                    pageOption = if (job != null && daily.options.isNotEmpty()) daily.optionIn(job) else daily.defaultOption,
                    pagePicked = picked,
                    pageProblem = null,
                )
            } catch (error: Exception) {
                _state.value = _state.value.copy(pageProblem = "The job could not be read.")
            } finally {
                // Loading set the pickers: what they set off isn't a change of the person's.
                delay(50)
                _state.value = _state.value.copy(pageLoaded = true)
            }
        }
    }

    fun closePage() {
        _state.value = _state.value.copy(pageName = null)
        load()
    }

    fun pageToggle(on: Boolean) {
        _state.value = _state.value.copy(pageOn = on)
        applyPage()
    }

    fun pageTime(hour: Int, minute: Int) {
        _state.value = _state.value.copy(pageHour = hour, pageMinute = minute)
        applyPage()
    }

    fun pageOption(option: Int) {
        _state.value = _state.value.copy(pageOption = option)
        applyPage()
    }

    /** Saving the calendars picked, a moment after the last tap (one change to the job, not one a tap). */
    private var calendarSave: Job? = null

    fun pageCalendars(picked: List<String>) {
        _state.value = _state.value.copy(pagePicked = picked)
        calendarSave?.cancel()
        calendarSave = viewModelScope.launch {
            delay(800)
            applyPage()
        }
    }

    fun pageRunNow() {
        val daily = pageDaily ?: return
        val job = _state.value.pageJob ?: return
        _state.value = _state.value.copy(pageSent = true, working = _state.value.working + daily.name)
        viewModelScope.launch {
            try {
                backend().runNow(job.id, job.botName)
                val fresh = daily.find(backend())
                _state.value = _state.value.copy(pageJob = fresh ?: job, pageProblem = null)
            } catch (error: Exception) {
                _state.value = _state.value.copy(pageProblem = "It could not be run.")
            } finally {
                _state.value = _state.value.copy(working = _state.value.working - daily.name)
            }
        }
    }

    /** The page's one verb: the job said again with the page's choices, or gone when off. */
    private fun applyPage() {
        val daily = pageDaily ?: return
        val page = _state.value
        if (!page.pageLoaded || page.working.contains(daily.name)) return
        _state.value = page.copy(working = page.working + daily.name)
        viewModelScope.launch {
            try {
                if (page.pageOn) {
                    if (daily.calendars) store.setPickedCalendars(scope, daily.name, page.pagePicked)
                    daily.set(
                        backend(), page.pageHour, page.pageMinute, page.pageOption,
                        calendarsPicked = if (daily.calendars) page.pagePicked else null,
                        feedbackNote = feedbackNote(daily),
                        replacing = _state.value.pageJob,
                    )
                } else {
                    _state.value.pageJob?.let { job -> backend().delete(job.id, job.botName) }
                }
                val fresh = daily.find(backend())
                _state.value = _state.value.copy(pageJob = fresh, pageProblem = null)
            } catch (error: Exception) {
                _state.value = _state.value.copy(
                    pageProblem = "The job could not be changed.",
                    pageOn = _state.value.pageJob != null,
                )
            } finally {
                _state.value = _state.value.copy(working = _state.value.working - daily.name)
            }
        }
    }

    private fun feedbackNote(daily: DailyJob): String? =
        AgentFeedback.note(daily.heard, store.feedback(scope), System.currentTimeMillis())

    companion object {
        /** A job's standing on its row: "7:30 AM", "Sundays, 6:00 PM", "After 24 hours", or Off. */
        fun status(job: CronJob?, daily: DailyJob): String {
            if (job == null) return "Off"
            if (daily.hourly) return "After ${daily.optionIn(job)} hours"
            val time = DailyJob.timeOf(job) ?: return "On"
            val words = timeWords(time.first, time.second)
            // The weekday in the phone's zone too (1.3.119): the raw field is
            // the job's zone's weekday, which a zone shift can move a day.
            val days = com.onyx.app.data.model.CronTime.localSchedule(job)?.third
                ?: job.scheduleExpr.trim().split(Regex("\\s+")).lastOrNull()
                ?: daily.days
            return if (days == "0") "Sundays, $words" else words
        }

        private fun timeWords(hour: Int, minute: Int): String {
            val twelve = when {
                hour == 0 -> 12
                hour > 12 -> hour - 12
                else -> hour
            }
            val suffix = if (hour < 12) "AM" else "PM"
            return "%d:%02d %s".format(twelve, minute, suffix)
        }
    }
}
