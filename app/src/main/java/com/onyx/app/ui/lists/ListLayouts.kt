package com.onyx.app.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.local.FilmLayout
import com.onyx.app.data.local.TodoLayout
import com.onyx.app.data.model.ListWhen
import com.onyx.app.data.model.TodayList
import com.onyx.app.data.model.openByWhen
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.chat.components.CardImage
import com.onyx.app.ui.design.HouseSheet
import com.onyx.app.ui.design.OnyxEdge
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.OnyxTextField
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.design.readableInk
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar

/**
 * A to-do list's other layouts (`TodoLayouts` on the reference): Next Up, Agent Can Help,
 * Week and Notepad — picked in its Change Look. By When, the default, is the page's own.
 * Each row keeps the list's long press, applied where these are put on the page.
 */

/** A placed to-do: an open item and the group it falls in by when. */
private data class Placed(val bucket: ListWhen, val item: TodayList.Item)

private fun placedAll(list: TodayList, nowMillis: Long): List<Placed> =
    list.openByWhen(nowMillis).flatMap { group -> group.items.map { Placed(group.bucket, it) } }

internal fun LazyListScope.todoLayoutItems(
    layout: TodoLayout,
    list: TodayList,
    viewModel: ListsViewModel,
    canHelp: Boolean,
    agentName: String?,
    onAskAgent: ((String) -> Unit)?,
    page: ListPageActionsBridge,
    adding: String,
    onAdding: (String) -> Unit,
    onAdd: () -> Unit,
) {
    when (layout) {
        TodoLayout.NEXT_UP -> nextUpItems(list, viewModel, page)
        TodoLayout.HELP -> helpItems(list, viewModel, canHelp, agentName, onAskAgent, page, adding, onAdding, onAdd)
        TodoLayout.WEEK -> weekItems(list, viewModel, page, adding, onAdding, onAdd)
        TodoLayout.NOTEPAD -> notepadItems(list, viewModel, page, adding, onAdding, onAdd)
        TodoLayout.BY_WHEN -> Unit
    }
}

/** The bridge the page hands its layouts: opening an item's sheet, its date, its new words. */
interface ListPageActionsBridge {
    fun menu(item: TodayList.Item)
    fun date(item: TodayList.Item)
}

// MARK: Next Up

/** Next Up: the soonest to-do large, Mark Done or Later on it, then the rest. */
private fun LazyListScope.nextUpItems(
    list: TodayList,
    viewModel: ListsViewModel,
    page: ListPageActionsBridge,
) {
    val mark = list.markColor()
    val order = placedAll(list, System.currentTimeMillis())
    val first = order.firstOrNull()
    if (first == null) {
        if (list.items.isNotEmpty()) {
            item(key = "alldone") { AllDoneRow(mark) }
        }
        return
    }
    item(key = "nextup-" + first.item.id) {
        NextUpCard(
            item = first.item,
            mark = mark,
            onDone = { viewModel.toggle(first.item, list) },
            onTomorrow = {
                tomorrowFor(first.item)?.let { viewModel.setDate(it, first.item, list) }
            },
            onPick = { page.date(first.item) },
            onMenu = { page.menu(first.item) },
        )
    }
    if (order.size > 1) {
        item(key = "after") {
            val theme = LocalOnyxTheme.current
            BasicText(
                "After That",
                style = theme.title3.copy(fontWeight = FontWeight.Bold, color = theme.textColor),
            )
        }
        items(order.drop(1), key = { "row-" + it.item.id }) { placed ->
            ItemRow(
                item = placed.item,
                list = list,
                group = placed.bucket,
                mark = mark,
                tinted = placed.bucket == ListWhen.TODAY,
                onToggle = { viewModel.toggle(placed.item, list) },
                onMenu = { page.menu(placed.item) },
            )
        }
    }
}

/** Later on Next Up: tomorrow, at its own time or nine. */
private fun tomorrowFor(item: TodayList.Item): Long? {
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()
    val time = item.whenMillis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
        ?: java.time.LocalTime.of(9, 0)
    val tomorrow = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1)
    return tomorrow.atTime(time).atZone(zone).toInstant().toEpochMilli()
}

@Composable
private fun NextUpCard(
    item: TodayList.Item,
    mark: Color,
    onDone: () -> Unit,
    onTomorrow: () -> Unit,
    onPick: () -> Unit,
    onMenu: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val light = luminance(mark) > 0.4f
    val fill = if (light) mark else readableOnLight(mark)
    val ink = if (light) InkOnFilledLight else Color.White
    Column(
        Modifier
            .fillMaxWidth()
            .background(fill, RoundedCornerShape(24.dp))
            .combinedClickable(onClick = {}, onLongClick = onMenu)
            .padding(18.dp),
    ) {
        BasicText(
            "NEXT UP",
            style = theme.caption.copy(color = ink.copy(alpha = 0.75f), fontWeight = FontWeight.ExtraBold),
        )
        BasicText(
            item.text,
            style = theme.title.copy(color = ink, fontWeight = FontWeight.ExtraBold),
            maxLines = 4,
            modifier = Modifier.padding(top = 8.dp),
            localize = false,
        )
        if (item.plan != null) {
            BasicText(
                item.plan!!,
                style = theme.callout.copy(color = ink, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(top = 5.dp),
                localize = false,
            )
        }
        Row(
            Modifier.padding(top = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .height(50.dp)
                    .background(ink, RoundedCornerShape(15.dp))
                    .onyxClickable { onDone() },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    "Mark Done",
                    style = theme.body.copy(color = fill, fontWeight = FontWeight.Bold),
                )
            }
            var laterOpen by remember { mutableStateOf(false) }
            Box(
                Modifier
                    .weight(1f)
                    .height(50.dp)
                    .border(2.dp, ink, RoundedCornerShape(15.dp))
                    .onyxClickable { laterOpen = true },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    "Later",
                    style = theme.body.copy(color = ink, fontWeight = FontWeight.Bold),
                )
            }
            if (laterOpen) {
                HouseSheet(onDismiss = { laterOpen = false }, title = OnyxLocalization["Later"]) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SheetRow("Tomorrow", Symbols.SunMax) { laterOpen = false; onTomorrow() }
                        SheetRow("Pick a Date…", Symbols.Calendar) { laterOpen = false; onPick() }
                    }
                }
            }
        }
    }
}

/** A colour's luminance, for the filled card's ink (the reference's `GoalCard.luminance`). */
private fun luminance(color: Color): Float =
    0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue

/** A colour deepened to read under white words (the reference's `CardInk.readable` in light). */
private fun readableOnLight(color: Color): Color {
    var result = color
    var guard = 0
    while (luminance(result) > 0.32f && guard < 12) {
        result = Color(result.red * 0.82f, result.green * 0.82f, result.blue * 0.82f, result.alpha)
        guard++
    }
    return result
}

// MARK: Agent Can Help

/** Agent Can Help: the to-dos the agent can do part of, then the ones that are just yours. */
private fun LazyListScope.helpItems(
    list: TodayList,
    viewModel: ListsViewModel,
    canHelp: Boolean,
    agentName: String?,
    onAskAgent: ((String) -> Unit)?,
    page: ListPageActionsBridge,
    adding: String,
    onAdding: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val mark = list.markColor()
    val order = placedAll(list, System.currentTimeMillis())
    val helped = order.filter { it.item.help != null }
    val yours = order.filter { it.item.help == null }
    item(key = "help-head") {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            OnyxIcon(Symbols.Bolt, tint = mark, size = 16.dp)
            BasicText(
                "Agent Can Help",
                style = com.onyx.app.ui.theme.LocalOnyxTheme.current.title3.copy(color = com.onyx.app.ui.theme.LocalOnyxTheme.current.textColor, fontWeight = FontWeight.Bold),
            )
        }
    }
    items(helped, key = { "help-" + it.item.id }) { placed ->
        HelpCard(
            item = placed.item,
            mark = mark,
            onToggle = { viewModel.toggle(placed.item, list) },
            onAsk = onAskAgent?.let { ask -> { ask(helpWords(placed.item, list)) } },
            onMenu = { page.menu(placed.item) },
        )
    }
    if (!canHelp) {
        item(key = "help-old") {
            BasicText(
                "Help lines need the Redde plugin 1.46 or later on your Hermes.",
                style = com.onyx.app.ui.theme.LocalOnyxTheme.current.footnote.copy(
                    color = com.onyx.app.ui.theme.LocalOnyxTheme.current.secondaryText,
                ),
            )
        }
    } else if (onAskAgent != null && order.isNotEmpty()) {
        item(key = "help-look") {
            val theme = LocalOnyxTheme.current
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .border(1.5.dp, mark.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .onyxClickable { onAskAgent(lookOverWords(list)) },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    OnyxLocalization["Ask %s What It Can Help With"].replace("%s", agentName ?: "your agent"),
                    style = theme.subheadline.copy(color = mark, fontWeight = FontWeight.SemiBold),
                    localize = false,
                )
            }
        }
    }
    if (yours.isNotEmpty()) {
        item(key = "yours-head") {
            BasicText(
                "Just You",
                style = com.onyx.app.ui.theme.LocalOnyxTheme.current.title3.copy(color = com.onyx.app.ui.theme.LocalOnyxTheme.current.textColor, fontWeight = FontWeight.Bold),
            )
        }
    }
    if (order.isEmpty() && list.items.isNotEmpty()) {
        item(key = "alldone") { AllDoneRow(mark) }
    }
    items(yours, key = { "row-" + it.item.id }) { placed ->
        ItemRow(
            item = placed.item,
            list = list,
            group = placed.bucket,
            mark = mark,
            tinted = placed.bucket == ListWhen.TODAY,
            onToggle = { viewModel.toggle(placed.item, list) },
            onMenu = { page.menu(placed.item) },
        )
    }
    item(key = "add") { AddRow(adding, mark, onAdding, onAdd) }
}

/** What a tap on a help line says to the agent. */
private fun helpWords(item: TodayList.Item, list: TodayList): String =
    "“${item.text}” is on my ${list.title} list, and you offered to help: ${item.help ?: ""}. Please go ahead."

/** What Ask … What It Can Help With says to the agent. */
private fun lookOverWords(list: TodayList): String =
    "Please look over my ${list.title} list. Give each to-do you could do part of yourself a help line (redde_list 'help'), and say which you took on."

@Composable
private fun HelpCard(
    item: TodayList.Item,
    mark: Color,
    onToggle: () -> Unit,
    onAsk: (() -> Unit)?,
    onMenu: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(theme.surfaceColor, RoundedCornerShape(18.dp))
            .combinedClickable(onClick = {}, onLongClick = onMenu)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                BasicText(
                    item.text,
                    style = theme.body.copy(color = theme.textColor, fontWeight = FontWeight.Bold),
                    localize = false,
                )
                if (item.plan != null) {
                    BasicText(
                        item.plan!!,
                        style = theme.footnote.copy(color = mark, fontWeight = FontWeight.SemiBold),
                        localize = false,
                    )
                }
            }
            Box(
                Modifier.size(44.dp).onyxClickable { onToggle() },
                contentAlignment = Alignment.Center,
            ) {
                ListTick(on = item.done, mark = mark)
            }
        }
        if (item.help != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(mark.copy(alpha = if (theme.dark) 0.22f else 0.14f), RoundedCornerShape(13.dp))
                    .then(if (onAsk != null) Modifier.onyxClickable { onAsk() } else Modifier)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                OnyxIcon(Symbols.Bolt, tint = mark, size = 14.dp)
                BasicText(
                    item.help!!,
                    style = theme.subheadline.copy(color = mark, fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f),
                    localize = false,
                )
            }
        }
    }
}

// MARK: Week

/** Week: this week's strip, a timeline of what has a day, and the to-dos with none. */
private fun LazyListScope.weekItems(
    list: TodayList,
    viewModel: ListsViewModel,
    page: ListPageActionsBridge,
    adding: String,
    onAdding: (String) -> Unit,
    onAdd: () -> Unit,
) {
    // The picked day is the page's state in the reference; here it rides the layout's own
    // composition, reset when the list changes.
    item(key = "week-body") {
        WeekBody(list = list, viewModel = viewModel, page = page)
    }
    item(key = "add") { AddRow(adding, list.markColor(), onAdding, onAdd) }
}

@Composable
private fun WeekBody(list: TodayList, viewModel: ListsViewModel, page: ListPageActionsBridge) {
    val theme = LocalOnyxTheme.current
    val mark = list.markColor()
    var picked by remember(list.id) { mutableStateOf<LocalDate?>(null) }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val weekStart = today.minusDays((today.dayOfWeek.value % 7).toLong())
    val days = (0..6).map { weekStart.plusDays(it.toLong()) }
    val dated = list.open.filter { it.whenMillis != null }.sortedBy { it.whenMillis }
    val busy = dated.map { Instant.ofEpochMilli(it.whenMillis!!).atZone(zone).toLocalDate() }.toSet()
    val shown = picked?.let { day -> dated.filter { Instant.ofEpochMilli(it.whenMillis!!).atZone(zone).toLocalDate() == day } } ?: dated
    val loose = list.open.filter { it.whenMillis == null }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // The week's strip.
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (day in days) {
                val isToday = day == today
                val chosen = picked == day
                val has = day in busy
                Column(
                    Modifier
                        .weight(1f)
                        .height(74.dp)
                        .background(
                            if (isToday) readableOnLight(mark) else theme.surfaceColor,
                            RoundedCornerShape(14.dp),
                        )
                        .then(
                            if (chosen) Modifier.border(2.5.dp, mark, RoundedCornerShape(14.dp)) else Modifier,
                        )
                        .onyxClickable { picked = if (chosen) null else day }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    BasicText(
                        java.time.format.DateTimeFormatter.ofPattern("EEE", java.util.Locale.ENGLISH)
                            .format(day).uppercase(),
                        style = theme.caption2.copy(
                            color = if (isToday) Color.White.copy(alpha = 0.8f) else theme.secondaryText,
                            fontWeight = FontWeight.Bold,
                        ),
                        localize = false,
                    )
                    BasicText(
                        day.dayOfMonth.toString(),
                        style = theme.title3.copy(
                            color = if (isToday) readableInk(theme.userText, readableOnLight(mark)) else theme.textColor,
                            fontWeight = FontWeight.ExtraBold,
                        ),
                        localize = false,
                    )
                    Box(
                        Modifier
                            .size(6.dp)
                            .background(
                                if (has) (if (isToday) Color.White else mark) else Color.Transparent,
                                RoundedCornerShape(50),
                            ),
                    )
                }
            }
        }
        if (list.open.isEmpty() && list.items.isNotEmpty()) {
            AllDoneRow(mark)
        }
        if (shown.isEmpty() && picked != null) {
            BasicText(
                OnyxLocalization["Nothing on %s"].replace(
                    "%s",
                    java.time.format.DateTimeFormatter.ofPattern("EEEE", java.util.Locale.ENGLISH).format(picked),
                ),
                style = theme.subheadline.copy(color = theme.secondaryText),
                localize = false,
            )
        }
        if (shown.isNotEmpty()) {
            BasicText(
                picked?.let {
                    java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d", java.util.Locale.ENGLISH).format(it)
                } ?: "Coming Up",
                style = theme.title3.copy(fontWeight = FontWeight.Bold, color = theme.textColor),
                localize = false,
            )
            Column {
                shown.forEachIndexed { index, item ->
                    TimelineRow(
                        item = item,
                        mark = mark,
                        first = index == 0,
                        last = index == shown.lastIndex,
                        onToggle = { viewModel.toggle(item, list) },
                        onMenu = { page.menu(item) },
                    )
                }
            }
        }
        if (loose.isNotEmpty() && picked == null) {
            BasicText(
                "No Day Yet",
                style = theme.title3.copy(fontWeight = FontWeight.Bold, color = theme.textColor),
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                loose.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (item in pair) {
                            LooseCard(
                                item = item,
                                mark = mark,
                                modifier = Modifier.weight(1f),
                                onPlan = { page.date(item) },
                                onToggle = { viewModel.toggle(item, list) },
                                onMenu = { page.menu(item) },
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** A dated to-do on the week's timeline: a node on the line, its day over it, its tick. */
@Composable
private fun TimelineRow(
    item: TodayList.Item,
    mark: Color,
    first: Boolean,
    last: Boolean,
    onToggle: () -> Unit,
    onMenu: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val zone = ZoneId.systemDefault()
    val zoned = item.whenMillis?.let { Instant.ofEpochMilli(it).atZone(zone) }
    val whenAt = item.whenMillis
    val overdue = whenAt != null && whenAt < LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
    val ink = if (overdue) theme.warning else mark
    val isToday = zoned?.toLocalDate() == LocalDate.now(zone)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(14.dp)) {
            if (!first) Box(Modifier.width(2.dp).height(8.dp).background(theme.separator))
            Box(
                Modifier
                    .size(12.dp)
                    .border(2.dp, ink, RoundedCornerShape(50))
                    .then(if (isToday) Modifier.background(ink, RoundedCornerShape(50)) else Modifier),
            )
            if (!last) Box(Modifier.width(2.dp).height(30.dp).background(theme.separator))
        }
        Column(Modifier.weight(1f).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (zoned != null) {
                BasicText(
                    java.time.format.DateTimeFormatter.ofPattern("EEEE, MMM d, h:mm a", java.util.Locale.ENGLISH).format(zoned),
                    style = theme.footnote.copy(color = ink, fontWeight = FontWeight.Bold),
                    localize = false,
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(theme.surfaceColor, RoundedCornerShape(15.dp))
                    .combinedClickable(onClick = onToggle, onLongClick = onMenu)
                    .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    BasicText(
                        item.text,
                        style = theme.body.copy(color = theme.textColor, fontWeight = FontWeight.SemiBold),
                        localize = false,
                    )
                    if (item.company != null) {
                        BasicText(
                            "with ${item.company}",
                            style = theme.footnote.copy(color = theme.secondaryText),
                            localize = false,
                        )
                    }
                }
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    ListTick(on = item.done, mark = mark)
                }
            }
        }
    }
}

/** A to-do with no day yet, on the week's page: a dashed card. A tap gives it a day. */
@Composable
private fun LooseCard(
    item: TodayList.Item,
    mark: Color,
    modifier: Modifier = Modifier,
    onPlan: () -> Unit,
    onToggle: () -> Unit,
    onMenu: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    Row(
        modifier
            .height(78.dp)
            .border(
                1.dp,
                OnyxEdge.fil(theme),
                RoundedCornerShape(15.dp),
            )
            .combinedClickable(onClick = onPlan, onLongClick = onMenu)
            .padding(start = 11.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        BasicText(
            item.text,
            style = theme.subheadline.copy(color = theme.textColor, fontWeight = FontWeight.SemiBold),
            modifier = Modifier.weight(1f),
            localize = false,
        )
        Box(
            Modifier.size(40.dp).onyxClickable { onToggle() },
            contentAlignment = Alignment.Center,
        ) {
            ListTick(on = item.done, mark = mark)
        }
    }
}

// MARK: Notepad

/** Notepad: the list written on a yellow pad, in its own order, things crossed off where they are. */
private fun LazyListScope.notepadItems(
    list: TodayList,
    viewModel: ListsViewModel,
    page: ListPageActionsBridge,
    adding: String,
    onAdding: (String) -> Unit,
    onAdd: () -> Unit,
) {
    item(key = "pad") {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Pad.paper),
        ) {
            // Its red binding, punched.
            Row(
                Modifier.fillMaxWidth().height(30.dp).background(Pad.binding).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(9) {
                    Box(
                        Modifier.weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(10.dp).background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(50)))
                    }
                }
            }
            Box {
                // The red margin, down the whole pad.
                Box(
                    Modifier
                        .fillMaxHeight()
                        .padding(start = Pad.MARGIN_X.dp)
                        .width(2.dp)
                        .background(Pad.margin),
                )
                Column {
                    for (item in list.items) {
                        PadRow(
                            item = item,
                            onToggle = { viewModel.toggle(item, list) },
                            onMenu = { page.menu(item) },
                        )
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Pad.rule))
                    }
                    // The line to write on.
                    Row(
                        Modifier.fillMaxWidth().height(54.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(Pad.MARGIN_X.dp), contentAlignment = Alignment.Center) {
                            BasicText(
                                "+",
                                style = androidx.compose.ui.text.TextStyle(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Pad.faded,
                                ),
                                localize = false,
                            )
                        }
                        Box(Modifier.weight(1f)) {
                            OnyxTextField(
                                value = adding,
                                onValueChange = onAdding,
                                placeholder = "add something…",
                                style = androidx.compose.ui.text.TextStyle(
                                    fontSize = 16.sp,
                                    color = Pad.ink,
                                ),
                                imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                                onSend = onAdd,
                            )
                        }
                        if (adding.isNotBlank()) {
                            BasicText(
                                "Add",
                                style = androidx.compose.ui.text.TextStyle(
                                    fontSize = 16.sp,
                                    color = Pad.red,
                                    fontWeight = FontWeight.Bold,
                                ),
                                modifier = Modifier.padding(end = 10.dp).onyxClickable { onAdd() },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A to-do written on the pad: a hand-drawn box, ticked once done, the words crossed out. */
@Composable
private fun PadRow(item: TodayList.Item, onToggle: () -> Unit, onMenu: () -> Unit) {
    val zone = ZoneId.systemDefault()
    val mark: String? = if (!item.done && item.whenMillis != null) {
        val zoned = Instant.ofEpochMilli(item.whenMillis!!).atZone(zone)
        val today = LocalDate.now(zone)
        when {
            zoned.toLocalDate() == today ->
                java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH).format(zoned)
            zoned.toLocalDate().isBefore(today.plusDays(7)) ->
                java.time.format.DateTimeFormatter.ofPattern("EEE", java.util.Locale.ENGLISH).format(zoned)
            else ->
                java.time.format.DateTimeFormatter.ofPattern("MMM d", java.util.Locale.ENGLISH).format(zoned)
        }
    } else null
    Row(
        Modifier
            .fillMaxWidth()
            .height(if (item.done) 48.dp else 54.dp)
            .combinedClickable(onClick = onToggle, onLongClick = onMenu)
            .padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(Pad.MARGIN_X.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(21.dp)
                    .rotate(-3f)
                    .border(2.5.dp, if (item.done) Pad.faded else Pad.ink, RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (item.done) {
                    BasicText(
                        "✓",
                        style = androidx.compose.ui.text.TextStyle(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Black,
                            color = Pad.tick,
                        ),
                        localize = false,
                    )
                }
            }
        }
        BasicText(
            item.text,
            style = androidx.compose.ui.text.TextStyle(
                fontSize = 16.sp,
                color = if (item.done) Pad.faded else Pad.ink,
                textDecoration = if (item.done) TextDecoration.LineThrough else null,
            ),
            modifier = Modifier.weight(1f).padding(start = 14.dp),
            localize = false,
        )
        if (mark != null) {
            Box(
                Modifier
                    .rotate(-3f)
                    .border(2.dp, Pad.red, RoundedCornerShape(9.dp))
                    .padding(horizontal = 7.dp, vertical = 1.dp),
            ) {
                BasicText(
                    mark,
                    style = androidx.compose.ui.text.TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Pad.red,
                    ),
                    localize = false,
                )
            }
        }
    }
}
