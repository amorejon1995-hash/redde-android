package com.onyx.app.ui.briefings

import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.AgentBriefing
import com.onyx.app.data.model.DailyJob
import com.onyx.app.data.model.DailyJobs
import com.onyx.app.data.model.JobNoticeChoice
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.HouseSheet
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.OnyxSpace
import com.onyx.app.ui.design.onyxPage
import com.onyx.app.ui.design.OnyxSwitch
import com.onyx.app.ui.design.OnyxTextField
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import kotlinx.coroutines.launch

/** Each daily job's face (the reference's own symbols). */
private fun DailyJob.symbol(): Int = when (name) {
    com.onyx.app.data.model.MorningIdeas.NAME -> Symbols.Sunrise
    com.onyx.app.data.model.HeadsUps.NAME -> Symbols.Person
    com.onyx.app.data.model.EveningWrapUp.NAME -> Symbols.MoonStars
    com.onyx.app.data.model.WeekAhead.NAME -> Symbols.Calendar
    com.onyx.app.data.model.RoutineSuggestions.NAME -> Symbols.Lightbulb
    else -> Symbols.MoonFill
}

/**
 * **Your Day** (`YourDaySettings`' briefing parts, with `BriefingSwitches` and
 * `DailyJobsView`): the daily jobs as switches with their times under them, each
 * with a page of its own; the other jobs that brief, by how they reach the person;
 * every briefing kept; and what a briefing's tap opens.
 */
@Composable
fun YourDayScreen(
    briefingsViewModel: BriefingsViewModel,
    dailyJobsViewModel: DailyJobsViewModel,
    ideasViewModel: com.onyx.app.ui.ideas.IdeasViewModel,
    proactiveViewModel: com.onyx.app.ui.proactive.ProactiveViewModel,
    briefings: List<AgentBriefing>,
    tapsOpenRun: Boolean,
    onTapsOpenRunChange: (Boolean) -> Unit,
    onOpenPastBriefings: () -> Unit,
    onOpenFollowThrough: () -> Unit,
    onOpenKeepInMind: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val dailyState by dailyJobsViewModel.state.collectAsState()
    val pageDaily = dailyJobsViewModel.pageDaily
    if (pageDaily != null) {
        DailyJobPage(
            daily = pageDaily, viewModel = dailyJobsViewModel, ideasViewModel = ideasViewModel,
            onBack = { dailyJobsViewModel.closePage() },
        )
        return
    }

    val theme = LocalOnyxTheme.current
    var pickingJob by remember { mutableStateOf<AgentBriefing?>(null) }

    // The jobs that brief and aren't Redde's own six: by their newest run's job.
    val others = remember(briefings) {
        val dailyNames = DailyJobs.all.map { it.name }.toSet()
        AgentBriefing.byJob(briefings)
            .filter { group -> group.briefing.title !in dailyNames }
            .map { it.briefing }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onyxPage(theme)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (onBack != null) {
            com.onyx.app.ui.design.OnyxPageHeader(title = OnyxLocalization["Your Day"], onBack = onBack)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (onBack == null) {
                BasicText(
                    OnyxLocalization["Your Day"],
                    style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = theme.textColor),
                )
            }
            BasicText(
                OnyxLocalization["The briefings your agent sends, and when."],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
        }

        // **Agents Bring Up (R5)**: the page's first section, as the reference's
        // is — one dial for what every agent brings up on its own.
        com.onyx.app.ui.proactive.AgentsBringUpSection(viewModel = proactiveViewModel)

        // The six, as switches.
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BasicText(
                OnyxLocalization["Briefings"],
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
            )
            if (dailyState.found == null && dailyState.problem == null) {
                BasicText(
                    OnyxLocalization["Reading your Hermes…"],
                    style = TextStyle(fontSize = 15.sp, color = theme.tertiaryText),
                )
            }
            dailyState.problem?.let { problem ->
                BasicText(problem, style = TextStyle(fontSize = 12.sp, color = theme.warning))
            }
            DailyJobs.all.forEach { daily ->
                val job = dailyState.found?.get(daily.name)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                        .background(theme.surfaceColor)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OnyxIcon(daily.symbol(), tint = theme.secondaryText, size = 19.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .onyxClickable { dailyJobsViewModel.openPage(daily) },
                    ) {
                        BasicText(
                            daily.title,
                            style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = theme.textColor),
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        BasicText(
                            DailyJobsViewModel.status(job, daily),
                            style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                        )
                    }
                    OnyxSwitch(
                        checked = job != null,
                        onCheckedChange = { dailyJobsViewModel.set(daily, it) },
                        enabled = !dailyState.working.contains(daily.name),
                    )
                }
            }
            BasicText(
                OnyxLocalization["Times, options and calendars live in Times & Options."],
                style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
            )
        }

        // The other jobs that brief.
        if (others.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(
                    OnyxLocalization["From Your Other Jobs"],
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                )
                others.forEach { briefing ->
                    val choice = briefingsViewModel.notice(briefing)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                            .background(theme.surfaceColor)
                            .onyxClickable { pickingJob = briefing }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OnyxIcon(choice.symbol(), tint = theme.secondaryText, size = 18.dp)
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                briefing.heading,
                                style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = theme.textColor),
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            BasicText(
                                choice.label,
                                style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                            )
                        }
                        OnyxIcon(Symbols.ChevronRight, tint = theme.tertiaryText, size = 13.dp)
                    }
                }
                BasicText(
                    OnyxLocalization["Scheduled jobs that send a briefing, and how each one reaches you. Hidden ones stop coming."],
                    style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
                )
            }
        }

        // Every briefing kept, and what a tap opens.
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                    .background(theme.surfaceColor)
                    .onyxClickable(onClick = onOpenPastBriefings)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OnyxIcon(Symbols.Tray, tint = theme.secondaryText, size = 18.dp)
                BasicText(
                    OnyxLocalization["Past Briefings"],
                    style = TextStyle(fontSize = 16.sp, color = theme.textColor),
                    modifier = Modifier.weight(1f),
                )
                OnyxIcon(Symbols.ChevronRight, tint = theme.tertiaryText, size = 13.dp)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                    .background(theme.surfaceColor)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    BasicText(
                        OnyxLocalization["Briefing Taps Open the Run"],
                        style = TextStyle(fontSize = 16.sp, color = theme.textColor),
                    )
                    BasicText(
                        OnyxLocalization["A briefing's notification opens the conversation its run happened in, instead of the briefing."],
                        style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                    )
                }
                OnyxSwitch(checked = tapsOpenRun, onCheckedChange = onTapsOpenRunChange)
            }
        }

        // **Keeping Watch (R5)**: what the agent follows up on, and what it keeps
        // in mind — the reference's section of the page, with its two rows here.
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BasicText(
                OnyxLocalization["Keeping Watch"],
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
            )
            listOf(
                Triple(Symbols.Tray, "Follow-Through", onOpenFollowThrough),
                Triple(Symbols.Lightbulb, "Things to Keep in Mind", onOpenKeepInMind),
            ).forEach { (symbol, title, open) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                        .background(theme.surfaceColor)
                        .onyxClickable(onClick = open)
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OnyxIcon(symbol, tint = theme.secondaryText, size = 18.dp)
                    BasicText(
                        OnyxLocalization[title],
                        style = TextStyle(fontSize = 16.sp, color = theme.textColor),
                        modifier = Modifier.weight(1f),
                    )
                    OnyxIcon(Symbols.ChevronRight, tint = theme.tertiaryText, size = 13.dp)
                }
            }
        }
    }

    pickingJob?.let { briefing ->
        HouseSheet(onDismiss = { pickingJob = null }, title = briefing.heading) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                JobNoticeChoice.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onyxClickable {
                                pickingJob = null
                                briefingsViewModel.setNotice(option, briefing)
                            }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OnyxIcon(option.symbol(), tint = theme.secondaryText, size = 17.dp)
                        Column(Modifier.weight(1f)) {
                            BasicText(option.label, style = TextStyle(fontSize = 16.sp, color = theme.textColor))
                            BasicText(option.detail, style = TextStyle(fontSize = 12.sp, color = theme.secondaryText))
                        }
                        if (option == briefingsViewModel.notice(briefing)) {
                            OnyxIcon(Symbols.Checkmark, tint = theme.accent, size = 16.dp)
                        }
                    }
                }
            }
        }
    }
}

/** One daily job's own page (`DailyJobView`): on or off, its time, its option, a run now, its last run. */
@Composable
private fun DailyJobPage(
    daily: DailyJob,
    viewModel: DailyJobsViewModel,
    ideasViewModel: com.onyx.app.ui.ideas.IdeasViewModel,
    onBack: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val job = state.pageJob
    var asked by remember(daily.name) { mutableStateOf(false) }
    var newCalendar by remember(daily.name) { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onyxPage(theme)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        com.onyx.app.ui.design.OnyxPageHeader(title = daily.title, onBack = onBack)
        BasicText(
            daily.footer,
            style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
        )
        state.pageProblem?.let { problem ->
            BasicText(problem, style = TextStyle(fontSize = 12.sp, color = theme.warning))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                .background(theme.surfaceColor)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                daily.toggle,
                style = TextStyle(fontSize = 16.sp, color = theme.textColor),
                modifier = Modifier.weight(1f),
            )
            OnyxSwitch(
                checked = state.pageOn,
                onCheckedChange = { viewModel.pageToggle(it) },
                enabled = !state.working.contains(daily.name),
            )
        }

        if (state.pageOn) {
            if (!daily.hourly) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                        .background(theme.surfaceColor)
                        .onyxClickable {
                            TimePickerDialog(
                                context,
                                { _, hour, minute -> viewModel.pageTime(hour, minute) },
                                state.pageHour, state.pageMinute, false,
                            ).show()
                        }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OnyxIcon(Symbols.Clock, tint = theme.secondaryText, size = 17.dp)
                    BasicText(
                        daily.timeLabel,
                        style = TextStyle(fontSize = 16.sp, color = theme.textColor),
                        modifier = Modifier.weight(1f),
                    )
                    BasicText(
                        clockText(
                            java.time.LocalDate.now().atTime(state.pageHour, state.pageMinute)
                                .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                        ),
                        style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
                    )
                }
            }
            if (daily.options.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BasicText(
                        daily.optionLabel,
                        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        daily.options.forEach { option ->
                            val picked = state.pageOption == option
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (picked) theme.accent else theme.fill)
                                    .onyxClickable { viewModel.pageOption(option) }
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                            ) {
                                BasicText(
                                    if (daily.hourly) "$option hours" else "$option min",
                                    style = TextStyle(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (picked) Color.White else theme.secondaryText,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            if (daily.calendars) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BasicText(
                        OnyxLocalization["Calendars"],
                        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                    )
                    if (state.pagePicked.isEmpty()) {
                        BasicText(
                            OnyxLocalization["All calendars"],
                            style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
                        )
                    } else {
                        state.pagePicked.forEach { name ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(OnyxSpace.ControlCorner))
                                    .background(theme.fill)
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    name,
                                    style = TextStyle(fontSize = 15.sp, color = theme.textColor),
                                    modifier = Modifier.weight(1f),
                                )
                                BasicText(
                                    OnyxLocalization["Remove"],
                                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.warning),
                                    modifier = Modifier.onyxClickable {
                                        viewModel.pageCalendars(state.pagePicked - name)
                                    },
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            OnyxTextField(
                                value = newCalendar,
                                onValueChange = { newCalendar = it },
                                placeholder = OnyxLocalization["A calendar's name"],
                                singleLine = true,
                            )
                        }
                        BasicText(
                            OnyxLocalization["Add"],
                            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.accentInk),
                            modifier = Modifier.onyxClickable {
                                val name = newCalendar.trim()
                                if (name.isNotEmpty() && name !in state.pagePicked) {
                                    viewModel.pageCalendars(state.pagePicked + name)
                                }
                                newCalendar = ""
                            },
                        )
                    }
                    BasicText(
                        OnyxLocalization["Only events in the calendars named here count. With none named, all of them do."],
                        style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
                    )
                }
            }
            if (job != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(OnyxSpace.ControlCorner))
                            .background(theme.fill)
                            .onyxClickable(enabled = !state.working.contains(daily.name)) {
                                if (asked) {
                                    asked = false
                                    viewModel.pageRunNow()
                                } else {
                                    asked = true
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    ) {
                        BasicText(
                            if (asked) OnyxLocalization["Run it now?"] else daily.runNow,
                            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.textColor),
                        )
                    }
                    if (state.pageSent) {
                        BasicText(
                            daily.asked,
                            style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    BasicText(
                        OnyxLocalization["Last run"],
                        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                    )
                    val lastRun = job.lastRunAt
                    BasicText(
                        when {
                            job.lastStatus == "error" || !job.lastError.isNullOrEmpty() ->
                                OnyxLocalization["It didn't finish."] + " " + (job.lastError ?: "")
                            lastRun != null -> briefingWhen(lastRun)
                            else -> OnyxLocalization["It hasn't run yet."]
                        },
                        style = TextStyle(
                            fontSize = 15.sp,
                            color = if (job.lastStatus == "error") theme.warning else theme.textColor,
                        ),
                    )
                }
            }
        }
        // Morning Ideas keeps what the person said not to suggest (R5).
        if (daily.name == com.onyx.app.data.model.MorningIdeas.NAME) {
            NotSuggestedSection(ideasViewModel = ideasViewModel)
        }
        Spacer(Modifier.weight(1f))
    }
}

/**
 * **Morning Ideas › Not Suggested** (R5): what the person said not to suggest
 * (Don't Suggest This on an idea), kept on the Hermes for every agent; each one
 * let back in from here. Shown only where there is something to show.
 */
@Composable
private fun NotSuggestedSection(ideasViewModel: com.onyx.app.ui.ideas.IdeasViewModel) {
    val theme = LocalOnyxTheme.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var titles by remember { mutableStateOf<List<String>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        titles = ideasViewModel.blockedList()
    }

    val shown = titles
    if (shown != null && shown.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BasicText(
                OnyxLocalization["Not Suggested"],
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
            )
            shown.forEach { title ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                        .background(theme.surfaceColor)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BasicText(
                        title,
                        style = TextStyle(fontSize = 15.sp, color = theme.textColor),
                        modifier = Modifier.weight(1f),
                    )
                    OnyxIcon(
                        Symbols.Xmark, tint = theme.tertiaryText, size = 13.dp,
                        modifier = Modifier.onyxClickable {
                            titles = shown - title
                            problem = null
                            scope.launch {
                                if (!ideasViewModel.unblock(title)) {
                                    problem = OnyxLocalization["Couldn't reach your Hermes. Try again in a moment."]
                                    titles = ideasViewModel.blockedList()
                                }
                            }
                        }.padding(4.dp),
                    )
                }
            }
            BasicText(
                OnyxLocalization["You said not to suggest these (Don't Suggest This on an idea). Your agents leave out ideas like them. Take one off to let it back in."],
                style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
            )
            problem?.let {
                BasicText(it, style = TextStyle(fontSize = 12.sp, color = theme.warning))
            }
        }
    }
}
