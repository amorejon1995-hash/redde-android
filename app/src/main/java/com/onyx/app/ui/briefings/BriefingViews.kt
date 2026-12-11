package com.onyx.app.ui.briefings

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.AgentBriefing
import com.onyx.app.data.model.AgentFeedback
import com.onyx.app.data.model.DayBrief
import com.onyx.app.data.model.JobNoticeChoice
import com.onyx.app.data.model.LaterChoice
import com.onyx.app.data.model.WeekPlan
import com.onyx.app.data.model.dayBrief
import com.onyx.app.data.model.plainText
import com.onyx.app.data.model.shownText
import com.onyx.app.data.model.week
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.BotAvatar
import com.onyx.app.ui.design.HouseSheet
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

// -- The reference's small reckonings, shared by the deck, the list and the sheet ------

/** What a briefing is, by its face: a failed run, the week, the day, a heads-up, a routine. */
fun AgentBriefing.kindName(): String = when {
    failed -> "Run Failed"
    title == AgentBriefing.WeekAheadTitle -> "Week Ahead"
    dayBrief != null -> "Morning Briefing"
    isHeadsUp -> "Heads-Up"
    else -> title.ifEmpty { "Briefing" }
}

/** Its face in the deck: the evening's moon, the week's calendar, the morning's sun. */
fun AgentBriefing.symbol(): Int = when {
    failed -> Symbols.ExclamationTriangle
    title == AgentBriefing.EveningWrapUpTitle -> Symbols.MoonStars
    title == AgentBriefing.WeekAheadTitle -> Symbols.Calendar
    dayBrief != null -> Symbols.Sunrise
    else -> Symbols.Tray
}

fun JobNoticeChoice.symbol(): Int = when (this) {
    JobNoticeChoice.NOTIFY -> Symbols.Bell
    JobNoticeChoice.DRAWER_ONLY -> Symbols.Tray
    JobNoticeChoice.HIDDEN -> Symbols.BellSlash
}

/** "Today, 7:30 AM" — the day in a word, the time after (the reference's `when`). */
fun briefingWhen(millis: Long, now: Long = System.currentTimeMillis()): String {
    val zone = ZoneId.systemDefault()
    val date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day = when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US))
    }
    val time = Instant.ofEpochMilli(millis).atZone(zone)
        .format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
    return "$day, $time"
}

/** A clock time on its own ("7:30 AM"). */
fun clockText(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))

/** A day brief row's time, as its card writes it ("All day", "10:00 – 11:00"). */
fun DayBrief.Row.whenText(): String {
    if (allDay) return "All day"
    val start = start ?: return ""
    fun at(minutes: Int): String {
        val today = java.time.LocalDate.now()
        return clockText(today.atTime(minutes / 60, minutes % 60).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
    }
    return if (end != null) "${at(start)} – ${at(end!!)}" else at(start)
}

/** A week item's words: its time where it has one, then what it is. */
fun WeekPlan.Item.text(): String = listOfNotNull(time, what).joinToString(" ")

/** How a job's runs reach the person, in the person's words (the menu's three). */
val JobNoticeChoice.label: String
    get() = when (this) {
        JobNoticeChoice.NOTIFY -> "Notify Me"
        JobNoticeChoice.DRAWER_ONLY -> "In Briefings Only"
        JobNoticeChoice.HIDDEN -> "Don't Send"
    }

/** What each of the three does, under its name in the menu. */
val JobNoticeChoice.detail: String
    get() = when (this) {
        JobNoticeChoice.NOTIFY -> "A notification, and a card over your chats."
        JobNoticeChoice.DRAWER_ONLY -> "No notification. It waits in Briefings."
        JobNoticeChoice.HIDDEN -> "It doesn't reach this phone at all."
    }

// -- One briefing's face ---------------------------------------------------------------

/**
 * **One briefing's face** (`BriefingCard`): its agent, what it is, and its words —
 * the day's own strip or the week's, in a heads-up its time and place, otherwise the
 * first of what it says. Drawn at most four lines tall.
 */
@Composable
fun BriefingCard(
    card: AgentBriefing.DeckCard,
    modifier: Modifier = Modifier,
    showsBody: Boolean = true,
) {
    val theme = LocalOnyxTheme.current
    val briefing = card.briefing
    val earlier = card.earlier
    val day = briefing.dayBrief
    val week = briefing.week
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(theme.surfaceColor)
            .border(1.dp, theme.separator, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            BotAvatar(name = briefing.agent, size = 30.dp, blinks = false)
            Column(Modifier.weight(1f)) {
                BasicText(
                    briefing.agent,
                    style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.textColor),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    listOf(briefing.kindName(), briefingWhen(briefing.at))
                        .joinToString(" · ") + if (earlier > 0) " · $earlier earlier" else "",
                    style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            if (briefing.failed) {
                BasicText(
                    OnyxLocalization["Failed"],
                    style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = theme.warning),
                )
            }
        }
        if (showsBody) {
            when {
                week != null -> WeekStrip(week)
                day != null -> DayStrip(day)
                briefing.isHeadsUp -> Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    briefing.eventAt?.let { starts ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            OnyxIcon(Symbols.Clock, tint = theme.secondaryText, size = 13.dp)
                            BasicText(clockText(starts), style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = theme.textColor))
                        }
                    }
                    briefing.place?.takeIf { it.isNotEmpty() }?.let { place ->
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            OnyxIcon(Symbols.Person, tint = theme.secondaryText, size = 13.dp)
                            BasicText(place, style = TextStyle(fontSize = 15.sp, color = theme.secondaryText), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                else -> BasicText(
                    briefing.plainText,
                    style = TextStyle(fontSize = 15.sp, color = theme.textColor),
                    maxLines = 4, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The day at a glance, in the morning briefing's card: its first hours, then what is left. */
@Composable
fun DayStrip(day: DayBrief) {
    val theme = LocalOnyxTheme.current
    val rows = day.rows
    val shown = rows.take(4)
    if (shown.isEmpty()) {
        BasicText(
            OnyxLocalization["Nothing on the calendar."],
            style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        shown.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText(
                    row.whenText(),
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.accentInk),
                    modifier = Modifier.padding(end = 2.dp),
                )
                BasicText(
                    row.title,
                    style = TextStyle(fontSize = 15.sp, color = theme.textColor),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (rows.size > shown.size) {
            BasicText(
                "+${rows.size - shown.size} more",
                style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
            )
        }
    }
}

/** The week at a glance, in the Week Ahead's card: a row of days, what is on each in words. */
@Composable
fun WeekStrip(week: WeekPlan) {
    val theme = LocalOnyxTheme.current
    val days = week.days.filter { it.items.isNotEmpty() }.take(3)
    if (days.isEmpty()) {
        BasicText(
            OnyxLocalization["A clear week."],
            style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        days.forEach { day ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText(
                    day.weekday,
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.accentInk),
                )
                BasicText(
                    day.items.joinToString(" · ") { it.text() },
                    style = TextStyle(fontSize = 15.sp, color = theme.textColor),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The week drawn whole, in its sheet: every day, what is on it under its name. */
@Composable
fun WeekCalendarView(week: WeekPlan) {
    val theme = LocalOnyxTheme.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(theme.tertiarySurfaceColor)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        week.days.forEach { day ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(
                    day.title,
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                )
                if (day.items.isEmpty()) {
                    BasicText(
                        OnyxLocalization["Nothing scheduled"],
                        style = TextStyle(fontSize = 15.sp, color = theme.tertiaryText),
                    )
                } else {
                    day.items.forEach { item ->
                        BasicText(
                            item.text(),
                            style = TextStyle(fontSize = 15.sp, color = theme.textColor),
                        )
                    }
                }
            }
        }
    }
}

/** A briefing in All Briefings: its face, its kind, its time, whether it stands read. */
@Composable
fun BriefingRow(
    briefing: AgentBriefing,
    runs: Int,
    quiet: Boolean,
    onOpen: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onyxClickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(theme.fill),
            contentAlignment = Alignment.Center,
        ) {
            OnyxIcon(briefing.symbol(), tint = theme.secondaryText, size = 19.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            BasicText(
                briefing.heading,
                style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.textColor),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                briefing.kindName() + " · " + briefingWhen(briefing.at) + if (runs > 1) " · $runs runs" else "",
                style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        if (quiet) {
            OnyxIcon(Symbols.Tray, tint = theme.tertiaryText, size = 15.dp)
        }
        if (!briefing.read) {
            Box(Modifier.size(9.dp).clip(RoundedCornerShape(50)).background(theme.accent))
        }
    }
}

// -- The deck, over the chat list --------------------------------------------------------

private enum class BriefingShelf { TODAY, UPDATES }

/**
 * **The briefings, over the chat list** (`BriefingsSection`): a deck of the day's
 * cards — drag the top one right to read it whole, left when it is done; Done,
 * Read and Later under it; the day's briefings and the rest on their own shelves
 * when there are both.
 */
@Composable
fun BriefingsSection(
    viewModel: BriefingsViewModel,
    onOpenAll: () -> Unit,
) {
    val totalCount = viewModel.totalCount
    val theme = LocalOnyxTheme.current
    val deck = viewModel.deck
    var shelf by remember { mutableStateOf(BriefingShelf.TODAY) }
    var open by remember { mutableStateOf(true) }
    var laterFor by remember { mutableStateOf<AgentBriefing?>(null) }

    val todays = deck.filter { it.briefing.isAboutTheDay }
    val updates = deck.filter { !it.briefing.isAboutTheDay }
    val both = todays.isNotEmpty() && updates.isNotEmpty()
    val cards = if (both && shelf == BriefingShelf.UPDATES) updates else if (both) todays else deck

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onyxClickable { open = !open }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            BasicText(
                OnyxLocalization["Briefings"],
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
            )
            if (deck.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(theme.accent)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        deck.size.toString(),
                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            OnyxIcon(if (open) Symbols.ChevronDown else Symbols.ChevronRight, tint = theme.tertiaryText, size = 13.dp)
        }
        if (open && cards.isNotEmpty()) {
            if (both) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ShelfChip(OnyxLocalization["Today"], shelf == BriefingShelf.TODAY, todays.size) { shelf = BriefingShelf.TODAY }
                    ShelfChip(OnyxLocalization["Updates"], shelf == BriefingShelf.UPDATES, updates.size) { shelf = BriefingShelf.UPDATES }
                }
            }
            DeckPile(
                cards = cards,
                onShow = { viewModel.show(it) },
                onDone = { viewModel.markJobRead(it) },
                onLater = { laterFor = it },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    OnyxLocalization["Tap to read, hold for more"],
                    style = TextStyle(fontSize = 11.sp, color = theme.tertiaryText),
                )
                Spacer(Modifier.weight(1f))
                if (totalCount > 1) {
                    BasicText(
                        OnyxLocalization["All Briefings"],
                        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = theme.accentInk),
                        modifier = Modifier.onyxClickable(onClick = onOpenAll),
                    )
                }
            }
        }
    }

    laterFor?.let { briefing ->
        LaterSheet(
            briefing = briefing,
            onDismiss = { laterFor = null },
            onPick = { until ->
                laterFor = null
                viewModel.later(briefing, until)
            },
        )
    }
}

@Composable
private fun ShelfChip(label: String, picked: Boolean, count: Int, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (picked) theme.accent else theme.fill)
            .onyxClickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        BasicText(
            "$label · $count",
            style = TextStyle(
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (picked) Color.White else theme.secondaryText,
            ),
        )
    }
}

/** The pile itself: the top card drags; the next waits under it, a little smaller. */
@Composable
private fun DeckPile(
    cards: List<AgentBriefing.DeckCard>,
    onShow: (AgentBriefing) -> Unit,
    onDone: (AgentBriefing) -> Unit,
    onLater: (AgentBriefing) -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val top = cards.firstOrNull() ?: return
    val offset = remember(top.briefing.id) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var widthPx by remember { mutableStateOf(0) }
    var peeked by remember(top.briefing.id) { mutableStateOf(false) }
    val density = LocalDensity.current

    LaunchedEffect(cards.map { it.briefing.id }) { peeked = false }

    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Box(Modifier.fillMaxWidth().onSizeChanged { widthPx = it.width }) {
            cards.getOrNull(1)?.let { under ->
                BriefingCard(
                    card = under,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                        .offset { IntOffset(0, (8.dp.toPx()).roundToInt()) },
                    showsBody = false,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(offset.value.roundToInt(), 0) }
                    .pointerInput(top.briefing.id) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                val limit = (widthPx * 0.32f).coerceAtLeast(90f)
                                scope.launch {
                                    when {
                                        offset.value > limit -> {
                                            offset.animateTo(widthPx + 60f)
                                            onShow(top.briefing)
                                        }
                                        offset.value < -limit -> {
                                            offset.animateTo(-(widthPx + 60f))
                                            onDone(top.briefing)
                                        }
                                        else -> offset.animateTo(0f)
                                    }
                                }
                            },
                            onDragCancel = { scope.launch { offset.animateTo(0f) } },
                        ) { _, dragAmount -> scope.launch { offset.snapTo(offset.value + dragAmount) } }
                    },
            ) {
                BriefingCard(
                    card = top,
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { if (!peeked) onShow(top.briefing) },
                            onLongClick = { peeked = !peeked },
                        ),
                )
                if (offset.value > 24f) {
                    DeckStamp(OnyxLocalization["Read"], theme.accent, -12f, Modifier.align(Alignment.TopStart))
                } else if (offset.value < -24f) {
                    DeckStamp(OnyxLocalization["Done"], theme.success, 12f, Modifier.align(Alignment.TopEnd))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (peeked) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(theme.fill)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OnyxIcon(top.briefing.symbol(), tint = theme.secondaryText, size = 14.dp)
                BasicText(
                    top.briefing.kindName(),
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.textColor),
                )
                top.briefing.place?.takeIf { it.isNotEmpty() }?.let { place ->
                    BasicText(place, style = TextStyle(fontSize = 12.sp, color = theme.secondaryText), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.weight(1f))
                BasicText(
                    briefingWhen(top.briefing.at),
                    style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DeckButton(OnyxLocalization["Done"], Modifier.weight(1f)) { onDone(top.briefing) }
            DeckButton(OnyxLocalization["Read"], Modifier.weight(1f)) { onShow(top.briefing) }
            DeckButton(OnyxLocalization["Later"], Modifier.weight(1f)) { onLater(top.briefing) }
        }
        if (cards.size > 1) {
            BasicText(
                "1 of ${cards.size}",
                style = TextStyle(fontSize = 11.sp, color = theme.tertiaryText),
                modifier = Modifier.padding(top = 6.dp).align(Alignment.CenterHorizontally),
            )
        }
    }
}

@Composable
private fun DeckStamp(text: String, color: Color, rotation: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .padding(12.dp)
            .rotate(rotation)
            .border(2.dp, color, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        BasicText(
            text.uppercase(),
            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = color),
        )
    }
}

@Composable
private fun DeckButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(theme.fill)
            .onyxClickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.textColor),
        )
    }
}

// -- Later, and a briefing's menu --------------------------------------------------------

/** Put off until when? The reference's four, each with the day it lands on. */
@Composable
fun LaterSheet(
    briefing: AgentBriefing,
    onDismiss: () -> Unit,
    onPick: (Long) -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val now = remember { System.currentTimeMillis() }
    HouseSheet(onDismiss = onDismiss, title = OnyxLocalization["Read it later"]) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            LaterChoice.choices(now).forEach { (choice, lands) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onyxClickable { onPick(lands) }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OnyxIcon(Symbols.Clock, tint = theme.secondaryText, size = 17.dp)
                    BasicText(
                        choice.label,
                        style = TextStyle(fontSize = 16.sp, color = theme.textColor),
                        modifier = Modifier.weight(1f),
                    )
                    BasicText(
                        briefingWhen(lands, now),
                        style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
                    )
                }
            }
        }
    }
}

/**
 * **A briefing's menu** (`BriefingMenu`): how its job's runs reach the person, the
 * word on it for the agent, and putting it off — in the sheet, over the briefing.
 */
@Composable
fun BriefingMenuSheet(
    briefing: AgentBriefing,
    choice: JobNoticeChoice,
    onDismiss: () -> Unit,
    onNotice: (JobNoticeChoice) -> Unit,
    onFeedback: (Boolean) -> Unit,
    onLater: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    HouseSheet(onDismiss = onDismiss, title = briefing.heading) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            BasicText(
                OnyxLocalization["Notifications"],
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
            JobNoticeChoice.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onyxClickable { onNotice(option) }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OnyxIcon(option.symbol(), tint = theme.secondaryText, size = 17.dp)
                    Column(Modifier.weight(1f)) {
                        BasicText(option.label, style = TextStyle(fontSize = 16.sp, color = theme.textColor))
                        BasicText(
                            option.detail,
                            style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                        )
                    }
                    if (option == choice) {
                        OnyxIcon(Symbols.Checkmark, tint = theme.accent, size = 16.dp)
                    }
                }
            }
            val topic = briefing.feedbackTopic
            if (topic != null) {
                BasicText(
                    if (topic == AgentFeedback.Topic.HEADS_UP) OnyxLocalization["Was this a good time to tell you?"]
                    else OnyxLocalization["Was this useful?"],
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onyxClickable { onFeedback(true) }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OnyxIcon(Symbols.Checkmark, tint = theme.secondaryText, size = 17.dp)
                    BasicText(
                        if (topic == AgentFeedback.Topic.HEADS_UP) OnyxLocalization["Good time"] else OnyxLocalization["Useful"],
                        style = TextStyle(fontSize = 16.sp, color = theme.textColor),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onyxClickable { onFeedback(false) }
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OnyxIcon(Symbols.BellSlash, tint = theme.secondaryText, size = 17.dp)
                    BasicText(
                        if (topic == AgentFeedback.Topic.HEADS_UP) OnyxLocalization["Bad time"] else OnyxLocalization["Not Useful"],
                        style = TextStyle(fontSize = 16.sp, color = theme.textColor),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onyxClickable(onClick = onLater)
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OnyxIcon(Symbols.Clock, tint = theme.secondaryText, size = 17.dp)
                BasicText(
                    OnyxLocalization["Read it later"],
                    style = TextStyle(fontSize = 16.sp, color = theme.textColor),
                )
            }
        }
    }
}
