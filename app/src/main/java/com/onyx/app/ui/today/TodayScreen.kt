package com.onyx.app.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.AgentBriefing
import com.onyx.app.data.model.TodayDueRow
import com.onyx.app.data.model.TodayList
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxPageHeader
import com.onyx.app.ui.design.OnyxSpace
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.design.onyxPage
import com.onyx.app.ui.lists.ListsViewModel
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * **Today** (R6, one of the four places): the day itself — what is due today
 * or overdue, from the lists and from what Follow-Through keeps, each row
 * ticked off where it stands; and the day's briefings under it. (The drawer's
 * decks — Ideas, Briefings, Goals, Lists — stay where R3–R5 put them; this
 * page is the day's own gathering, as the reference's Today is.)
 */
@Composable
fun TodayScreen(
    viewModel: TodayViewModel,
    listsViewModel: ListsViewModel,
    briefings: List<AgentBriefing>,
    onOpenBriefing: (AgentBriefing) -> Unit,
    onOpenList: (TodayList) -> Unit,
    onBack: (() -> Unit)?,
) {
    val theme = LocalOnyxTheme.current
    val state by viewModel.state.collectAsState()

    LaunchedEffect(Unit) { viewModel.load() }

    val zone = ZoneId.systemDefault()
    val today = Instant.now().atZone(zone).toLocalDate()
    val todaysBriefings = briefings.filter {
        Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() == today
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onyxPage(theme)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (onBack != null) {
            OnyxPageHeader(title = OnyxLocalization["Today"], onBack = onBack)
            BasicText(
                today.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)),
                style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
            )
        }
        UpNextSection(viewModel = viewModel, state = state)
        BasicText(
            OnyxLocalization["Due Today"],
            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
        )
        when {
            state.loading && !state.loaded -> BasicText(
                OnyxLocalization["Reading your Hermes…"],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
            state.unreachable -> BasicText(
                OnyxLocalization["Your Hermes didn't answer. Check the connection and try again."],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
            state.rows.isEmpty() -> BasicText(
                OnyxLocalization["Nothing is due today."],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
            else -> state.rows.forEach { row ->
                DueRow(
                    row = row,
                    onTick = {
                        when (row) {
                            is TodayDueRow.FromTracked -> viewModel.tickTracked(row.due.item)
                            is TodayDueRow.FromList -> {
                                listsViewModel.toggle(row.due.item, row.due.list)
                                viewModel.load(force = true)
                            }
                        }
                    },
                    onOpen = {
                        if (row is TodayDueRow.FromList) onOpenList(row.due.list)
                    },
                )
            }
        }
        if (todaysBriefings.isNotEmpty()) {
            BasicText(
                OnyxLocalization["Briefings"],
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
            )
            todaysBriefings.forEach { briefing ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                        .background(theme.surfaceColor)
                        .onyxClickable { onOpenBriefing(briefing) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    BasicText(
                        briefing.title,
                        style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.primaryText),
                    )
                    BasicText(
                        briefing.text,
                        style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
                        maxLines = 3,
                    )
                }
            }
        }
    }
}

/**
 * **Up Next** (1.3.127): the device calendar's next event on Today, as the
 * reference shows it — the fold is [com.onyx.app.data.model.UpNext]'s; this
 * section only reads the device (with its permission, asked for where the
 * section would stand) and draws the rows.
 */
@Composable
private fun UpNextSection(viewModel: TodayViewModel, state: TodayViewModel.UiState) {
    val theme = LocalOnyxTheme.current
    val context = LocalContext.current
    var granted by remember { mutableStateOf(DeviceCalendar.granted(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
    }
    LaunchedEffect(granted) {
        if (granted) {
            val events = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                DeviceCalendar.today(context)
            }
            viewModel.setDeviceEvents(events)
        }
    }
    if (!granted) {
        BasicText(
            OnyxLocalization["Show your calendar here"],
            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.accent),
            modifier = Modifier.onyxClickable { launcher.launch(Manifest.permission.READ_CALENDAR) },
        )
        return
    }
    if (state.upNextShown.isEmpty() && state.upNextLater.isEmpty()) return
    BasicText(
        OnyxLocalization["Up Next"],
        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
    )
    state.upNextShown.forEach { event -> UpNextRow(event) }
    if (state.upNextLater.isNotEmpty()) {
        var expanded by remember { mutableStateOf(false) }
        if (expanded) {
            state.upNextLater.forEach { event -> UpNextRow(event) }
        } else {
            BasicText(
                OnyxLocalization.format("%1\$d more", state.upNextLater.size),
                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.accent),
                modifier = Modifier.onyxClickable { expanded = true },
            )
        }
    }
}

@Composable
private fun UpNextRow(event: com.onyx.app.data.model.UpNext.Event) {
    val theme = LocalOnyxTheme.current
    val now = System.currentTimeMillis()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(OnyxSpace.FormCorner))
            .background(theme.surfaceColor)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        BasicText(
            event.title,
            localize = false,
            style = TextStyle(fontSize = 15.sp, color = theme.primaryText),
        )
        BasicText(
            com.onyx.app.data.model.UpNext.pill(event, now) +
                (event.location?.let { " · $it" } ?: ""),
            localize = false,
            style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
        )
    }
}

@Composable
private fun DueRow(row: TodayDueRow, onTick: () -> Unit, onOpen: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(OnyxSpace.FormCorner))
            .background(theme.surfaceColor)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // The tick: a small square that settles the row where it stands.
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(OnyxSpace.ControlCorner))
                .background(theme.fill)
                .onyxClickable(onClick = onTick),
        )
        Column(modifier = Modifier.weight(1f).onyxClickable(onClick = onOpen)) {
            BasicText(
                row.title,
                style = TextStyle(fontSize = 15.sp, color = theme.primaryText),
            )
            BasicText(
                when (row) {
                    is TodayDueRow.FromList -> row.due.list.title
                    is TodayDueRow.FromTracked -> row.due.item.kind
                } + if (row.overdue) " · " + OnyxLocalization["Overdue"] else "",
                style = TextStyle(
                    fontSize = 12.sp,
                    color = if (row.overdue) theme.error else theme.secondaryText,
                ),
            )
        }
    }
}
