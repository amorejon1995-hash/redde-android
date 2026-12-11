package com.onyx.app.ui.briefings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.AgentBriefing
import com.onyx.app.data.model.DayBrief
import com.onyx.app.data.model.JobDescribe
import com.onyx.app.data.model.ReplyCard
import com.onyx.app.data.model.ReplyCards
import com.onyx.app.data.model.dayBrief
import com.onyx.app.data.model.forecastPlace
import com.onyx.app.data.model.serve.CronJob
import com.onyx.app.data.model.shownText
import com.onyx.app.data.model.week
import com.onyx.app.data.net.CardLookup
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.chat.components.AgendaCardView
import com.onyx.app.ui.chat.components.MarkdownText
import com.onyx.app.ui.chat.components.ReplyCardsView
import com.onyx.app.ui.design.BotAvatar
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch

/**
 * **One briefing, whole** (`BriefingSheet`): its agent and its time, its week drawn
 * or its day's agenda in the app's own agenda card, its words under them, the
 * forecast where it names a place and says nothing of the weather, its job's
 * earlier runs under it — and its menu: how its job reaches the person, Copy,
 * Change Time…, Edit Job…, and the run's own chat.
 */
@Composable
fun BriefingSheet(
    viewModel: BriefingsViewModel,
    briefing: AgentBriefing,
    onClose: () -> Unit,
    onOpenRun: (String) -> Unit,
    onTellAgent: (String) -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var menuOpen by remember(briefing.id) { mutableStateOf(false) }
    var laterOpen by remember(briefing.id) { mutableStateOf(false) }
    var timeOpen by remember(briefing.id) { mutableStateOf(false) }
    var editOpen by remember(briefing.id) { mutableStateOf(false) }
    var job by remember(briefing.id) { mutableStateOf<CronJob?>(null) }
    var jobProblem by remember(briefing.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(briefing.id) {
        if (briefing.job == null) return@LaunchedEffect
        viewModel.findJob(briefing)
            .onSuccess { job = it }
            .onFailure { jobProblem = "Its job could not be read just now." }
    }

    // The forecast, looked up here as the reference's is: a place named and nothing
    // said of the weather, in a briefing that isn't the week's.
    val forecastPlace = briefing.forecastPlace
    var weather by remember(briefing.id) { mutableStateOf<ReplyCard.Weather?>(null) }
    LaunchedEffect(briefing.id, forecastPlace) {
        val place = forecastPlace ?: return@LaunchedEffect
        val card = ReplyCard.Weather(place = place, source = ReplyCards.lookedUpSource)
        val filled = runCatching { CardLookup.shared.fill(listOf(card)) }.getOrNull()
            ?.firstOrNull() as? ReplyCard.Weather
        if (filled != null && filled.hasReading) weather = filled
    }

    val day = briefing.dayBrief
    val week = briefing.week

    // Drawn inside the house sheet, which scrolls its rows itself.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BotAvatar(name = briefing.agent, size = 34.dp, blinks = false)
            Column(Modifier.weight(1f)) {
                BasicText(
                    briefing.agent,
                    style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.textColor),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    briefing.kindName() + " · " + briefingWhen(briefing.at),
                    style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                )
            }
            Box3Button(Symbols.DocOnDoc) { clipboard.setText(AnnotatedString(briefing.shownText)) }
            Box3Button(Symbols.Pencil) { menuOpen = true }
            Box3Button(Symbols.ChevronDown) { onClose() }
        }

        when {
            week != null -> WeekCalendarView(week)
            day != null -> AgendaCardView(agendaOf(briefing, day))
            briefing.isHeadsUp -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                briefing.eventAt?.let { starts ->
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        OnyxIcon(Symbols.Clock, tint = theme.secondaryText, size = 14.dp)
                        BasicText(clockText(starts), style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = theme.textColor))
                    }
                }
                briefing.place?.takeIf { it.isNotEmpty() }?.let { place ->
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        OnyxIcon(Symbols.Person, tint = theme.secondaryText, size = 14.dp)
                        BasicText(place, style = TextStyle(fontSize = 15.sp, color = theme.secondaryText))
                    }
                }
            }
        }

        val words = if (day != null) DayBrief.withoutSchedule(briefing.shownText) else briefing.shownText
        if (words.isNotBlank()) {
            MarkdownText(markdown = words, isStreaming = false)
        }
        weather?.let { card -> ReplyCardsView(cards = listOf(card)) }

        if (briefing.failed) {
            BasicText(
                OnyxLocalization["This run failed. Its words above are what it managed to say."],
                style = TextStyle(fontSize = 12.sp, color = theme.warning),
            )
        }
        jobProblem?.let { problem ->
            BasicText(problem, style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText))
        }

        // Its job, and its run.
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (job != null) {
                SheetAction(OnyxLocalization["Change Time…"]) { timeOpen = true }
                SheetAction(OnyxLocalization["Edit Job…"]) { editOpen = true }
            }
            briefing.openableRun?.let { session ->
                SheetAction(OnyxLocalization["Open the Run's Chat"]) { onOpenRun(session) }
            }
            if (briefing.feedbackTopic != null) {
                SheetAction(OnyxLocalization["Tell Your Agent"]) {
                    onTellAgent("About the ${briefing.title} briefings: ")
                }
            }
        }

        val earlier = viewModel.earlier(briefing)
        if (earlier.isNotEmpty()) {
            BasicText(
                OnyxLocalization["Earlier"],
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                modifier = Modifier.padding(top = 6.dp),
            )
            earlier.forEach { run ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onyxClickable { viewModel.show(run) }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            briefingWhen(run.at),
                            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                        )
                        BasicText(
                            run.shownText.lineSequence().firstOrNull().orEmpty(),
                            style = TextStyle(fontSize = 15.sp, color = theme.textColor),
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!run.read) {
                        BasicText(
                            OnyxLocalization["Unread"],
                            style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = theme.accentInk),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    if (menuOpen) {
        BriefingMenuSheet(
            briefing = briefing,
            choice = viewModel.notice(briefing),
            onDismiss = { menuOpen = false },
            onNotice = { choice ->
                menuOpen = false
                viewModel.setNotice(choice, briefing)
            },
            onFeedback = { liked ->
                menuOpen = false
                viewModel.feedback(briefing, liked)
            },
            onLater = {
                menuOpen = false
                laterOpen = true
            },
        )
    }
    if (laterOpen) {
        LaterSheet(
            briefing = briefing,
            onDismiss = { laterOpen = false },
            onPick = { until ->
                laterOpen = false
                viewModel.later(briefing, until)
                onClose()
            },
        )
    }
    job?.let { found ->
        if (timeOpen) {
            JobTimeSheet(
                job = found,
                onDismiss = { timeOpen = false },
                onSave = { when_ ->
                    scope.launch {
                        runCatching { viewModel.saveJobTime(found, when_) }
                        timeOpen = false
                        viewModel.findJob(briefing).onSuccess { job = it }
                    }
                },
            )
        }
        if (editOpen) {
            JobEditSheet(
                job = found,
                asksEditable = JobDescribe.asksEditable(found),
                onDismiss = { editOpen = false },
                onSave = { edits ->
                    scope.launch {
                        runCatching { viewModel.saveJobEdits(found, edits) }
                        editOpen = false
                        viewModel.findJob(briefing).onSuccess { job = it }
                    }
                },
                onDelete = {
                    scope.launch {
                        runCatching { viewModel.deleteJob(found) }
                        editOpen = false
                        job = null
                    }
                },
                editsOf = { when_, custom, prompt, paused -> viewModel.editsOf(found, when_, custom, prompt, paused) },
                isPaused = viewModel.isPaused(found),
            )
        }
    }
}

@Composable
private fun Box3Button(symbol: Int, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .padding(2.dp)
            .onyxClickable(onClick = onClick)
            .padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        OnyxIcon(symbol, tint = theme.secondaryText, size = 18.dp)
    }
}

@Composable
private fun SheetAction(label: String, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onyxClickable(onClick = onClick)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            label,
            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = theme.accentInk),
        )
    }
}

/** The day's agenda as the app's own agenda card draws it (the reference's `DayBriefAgenda`). */
private fun agendaOf(briefing: AgentBriefing, day: DayBrief): ReplyCard.Agenda {
    val zone = ZoneId.systemDefault()
    val date = Instant.ofEpochMilli(briefing.at).atZone(zone).toLocalDate()
    val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val events = day.rows.map { row ->
        ReplyCard.Agenda.Event(
            title = row.title,
            start = dayStart + (row.start ?: 0) * 60_000L,
            end = row.end?.let { dayStart + it * 60_000L },
            allDay = row.allDay,
            day = date.toString(),
            location = row.place,
        )
    }
    return ReplyCard.Agenda(events = events, days = listOf(date.toString()))
}
