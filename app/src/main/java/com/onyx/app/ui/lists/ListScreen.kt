package com.onyx.app.ui.lists

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onyx.app.data.local.FilmLayout
import com.onyx.app.data.local.TodoLayout
import com.onyx.app.data.model.FilmLookUp
import com.onyx.app.data.model.ListWhen
import com.onyx.app.data.model.TodayList
import com.onyx.app.data.model.openByWhen
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.chat.components.CardImage
import com.onyx.app.ui.design.AlertAction
import com.onyx.app.ui.design.HouseSheet
import com.onyx.app.ui.design.OnyxAlert
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.OnyxPageHeader
import com.onyx.app.ui.design.OnyxPrompt
import com.onyx.app.ui.design.OnyxTextField
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.OnyxSpace
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.design.onyxPage
import com.onyx.app.ui.design.socleTitleInk
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import java.time.Instant
import java.time.ZoneId
import java.util.Calendar

/**
 * One of the person's lists, opened from its tile on the Today row (`TodayListView`): its
 * name large beside a ring of how much is done, what's left on one panel with a line to add
 * to it, and what's done below. Its colour washes the top of the page; a watch list is a
 * clean list of small posters, a shelf of large ones, or tickets to tear off; a to-do list
 * groups by when or takes one of its other layouts. The same changes an agent makes with
 * `redde_list`, kept on the Hermes.
 */
@Composable
fun ListScreen(
    viewModel: ListsViewModel,
    agentName: String?,
    onAskAgent: ((String) -> Unit)?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalOnyxTheme.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val list = state.openList

    Column(modifier.fillMaxSize().onyxPage(theme).statusBarsPadding()) {
        OnyxPageHeader(
            title = list?.title ?: OnyxLocalization["List"],
            onBack = onBack,
            localizeTitle = false,
        )
        if (list == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BasicText(
                    OnyxLocalization["List Deleted"],
                    style = theme.body.copy(color = theme.secondaryText),
                )
            }
            return
        }
        ListPage(state = state, list = list, viewModel = viewModel, agentName = agentName, onAskAgent = onAskAgent)
    }
}

/** What a list page is doing with one item: its long-press sheet, its date, its new words. */
private class ListPageActions {
    var menuFor: TodayList.Item? by mutableStateOf(null)
    var editing: TodayList.Item? by mutableStateOf(null)
    var dating: TodayList.Item? by mutableStateOf(null)
}

@Composable
private fun ListPage(
    state: ListsUiState,
    list: TodayList,
    viewModel: ListsViewModel,
    agentName: String?,
    onAskAgent: ((String) -> Unit)?,
) {
    val theme = LocalOnyxTheme.current
    val mark = list.markColor()
    val actions = remember { ListPageActions() }
    var adding by remember(list.id) { mutableStateOf("") }
    var doneFolded by remember(list.id) { mutableStateOf(false) }
    var stubsOpen by remember(list.id) { mutableStateOf(false) }
    var styling by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var renameWords by remember { mutableStateOf("") }
    var confirmingDelete by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var editWords by remember { mutableStateOf("") }

    val filmLayout = viewModel.filmLayout(list.id)
    val tickets = list.kind == TodayList.Kind.WATCH && filmLayout == FilmLayout.TICKETS
    val shelf = list.kind == TodayList.Kind.WATCH && filmLayout == FilmLayout.SHELF
    val todoLayout = if (list.groupsByWhen) viewModel.todoLayout(list.id) else null

    Box(Modifier.fillMaxSize()) {
        // Its colour washes the top of the page.
        Box(
            Modifier
                .fillMaxWidth()
                .height(240.dp)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(mark.copy(alpha = if (theme.dark) 0.34f else 0.22f), mark.copy(alpha = 0f)),
                    ),
                ),
        )
        LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "header") {
                ListHeader(
                    list = list,
                    mark = mark,
                    todoLayout = todoLayout,
                    shelf = shelf,
                    tickets = tickets,
                    filmIsList = list.kind == TodayList.Kind.WATCH && filmLayout == FilmLayout.LIST,
                ) {
                    styling = true
                }
            }
            if (state.problem != null) {
                item(key = "problem") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        OnyxIcon(Symbols.ExclamationBubble, tint = theme.warning, size = 14.dp)
                        BasicText(
                            state.problem,
                            style = theme.footnote.copy(color = theme.warning),
                            localize = false,
                        )
                    }
                }
            }

            // What's left, in the layout the list takes.
            when {
                tickets -> {
                    items(list.open, key = { "ticket-" + it.id }) { item ->
                        TicketRow(
                            item = item,
                            mark = mark,
                            onPlan = { actions.dating = item },
                            onTear = { viewModel.toggle(item, list) },
                            onMenu = { actions.menuFor = item },
                        )
                    }
                    item(key = "add") { AddRow(adding, mark, { adding = it }) { addTyped(viewModel, list, adding); adding = "" } }
                }
                shelf -> {
                    if (list.open.isNotEmpty()) {
                        item(key = "shelf") {
                            FilmShelf(
                                items = list.open,
                                mark = mark,
                                onPlan = { actions.dating = it },
                                onWatched = { viewModel.toggle(it, list) },
                                onMenu = { actions.menuFor = it },
                            )
                        }
                    } else if (list.items.isNotEmpty()) {
                        item(key = "alldone") { AllDoneRow(mark) }
                    }
                    item(key = "add") { AddRow(adding, mark, { adding = it }) { addTyped(viewModel, list, adding); adding = "" } }
                }
                todoLayout != null && todoLayout != TodoLayout.BY_WHEN -> {
                    val bridge = object : ListPageActionsBridge {
                        override fun menu(item: TodayList.Item) { actions.menuFor = item }
                        override fun date(item: TodayList.Item) { actions.dating = item }
                    }
                    todoLayoutItems(
                        layout = todoLayout,
                        list = list,
                        viewModel = viewModel,
                        canHelp = state.canHelp,
                        agentName = agentName,
                        onAskAgent = onAskAgent,
                        page = bridge,
                        adding = adding,
                        onAdding = { adding = it },
                        onAdd = { addTyped(viewModel, list, adding); adding = "" },
                    )
                }
                else -> {
                    val groups = if (list.groupsByWhen) list.openByWhen(System.currentTimeMillis()) else emptyList()
                    if (groups.any { it.bucket != ListWhen.ANYTIME }) {
                        for (group in groups) {
                            item(key = "when-" + group.bucket.name) { WhenHeader(group.bucket, mark) }
                            items(group.items, key = { "row-" + it.id }) { item ->
                                ItemRow(
                                    item = item,
                                    list = list,
                                    group = group.bucket,
                                    mark = mark,
                                    tinted = group.bucket == ListWhen.TODAY,
                                    onToggle = { viewModel.toggle(item, list) },
                                    onMenu = { actions.menuFor = item },
                                )
                            }
                        }
                        item(key = "add") { AddRow(adding, mark, { adding = it }) { addTyped(viewModel, list, adding); adding = "" } }
                    } else {
                        if (list.open.isEmpty() && list.items.isNotEmpty()) {
                            item(key = "alldone") { AllDoneRow(mark) }
                        }
                        items(list.open, key = { "row-" + it.id }) { item ->
                            ItemRow(
                                item = item,
                                list = list,
                                group = null,
                                mark = mark,
                                tinted = false,
                                onToggle = { viewModel.toggle(item, list) },
                                onMenu = { actions.menuFor = item },
                            )
                        }
                        item(key = "add") { AddRow(adding, mark, { adding = it }) { addTyped(viewModel, list, adding); adding = "" } }
                    }
                }
            }

            // What's done, below: stubs or a pile for a watch list, folded rows otherwise.
            if (list.finished.isNotEmpty() && (tickets || shelf)) {
                item(key = "stubs-header") {
                    StubsHeader(
                        list = list,
                        shelf = shelf,
                        open = stubsOpen,
                        onToggleOpen = { stubsOpen = !stubsOpen },
                        onClearDone = { viewModel.clearDone(list) },
                    )
                }
                if (stubsOpen) {
                    items(list.finished, key = { "done-" + it.id }) { item ->
                        ItemRow(item, list, null, mark, tinted = false,
                            onToggle = { viewModel.toggle(item, list) },
                            onMenu = { actions.menuFor = item })
                    }
                } else if (shelf) {
                    item(key = "watched-row") { WatchedRow(items = list.finished) }
                } else {
                    item(key = "stub-pile") { StubPile(items = list.finished) }
                }
            } else if (list.finished.isNotEmpty() && todoLayout != TodoLayout.NOTEPAD) {
                item(key = "done-header") {
                    DoneHeader(
                        list = list,
                        folded = doneFolded,
                        onToggleFold = { doneFolded = !doneFolded },
                        onClearDone = { viewModel.clearDone(list) },
                    )
                }
                if (!doneFolded) {
                    items(list.finished, key = { "done-" + it.id }) { item ->
                        ItemRow(item, list, null, mark, tinted = false,
                            onToggle = { viewModel.toggle(item, list) },
                            onMenu = { actions.menuFor = item })
                    }
                }
            }
            item(key = "menu") {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ListMenuButton("Change Look") { styling = true }
                    ListMenuButton("Rename") { renameWords = list.title; renaming = true }
                    if (list.finished.isNotEmpty()) {
                        ListMenuButton("Clear Done") { viewModel.clearDone(list) }
                    }
                    ListMenuButton("Delete List", destructive = true) { confirmingDelete = true }
                }
            }
        }
    }

    // The item's long-press sheet: its words, its day, its pages, its removal.
    actions.menuFor?.let { item ->
        ItemActionsSheet(
            item = item,
            list = list,
            onEdit = { editWords = item.text; actions.editing = item; actions.menuFor = null },
            onDate = { actions.dating = item; actions.menuFor = null },
            onRemoveDate = { viewModel.setDate(null, item, list); actions.menuFor = null },
            onRemove = { viewModel.remove(listOf(item), list); actions.menuFor = null },
            onDismiss = { actions.menuFor = null },
        )
    }
    actions.editing?.let { item ->
        OnyxPrompt(
            title = OnyxLocalization["Edit Item"],
            placeholder = item.text,
            value = editWords,
            onValueChange = { editWords = it.replace("\n", " ") },
            confirmLabel = OnyxLocalization["Save"],
            onConfirm = {
                viewModel.edit(item, editWords, list)
                actions.editing = null
            },
            onDismiss = { actions.editing = null },
            confirmEnabled = editWords.isNotBlank(),
        )
    }
    actions.dating?.let { item ->
        DatePickers(
            item = item,
            onSave = { millis ->
                viewModel.setDate(millis, item, list)
                actions.dating = null
            },
            onDismiss = { actions.dating = null },
        )
    }
    if (styling) {
        ListLookSheet(
            list = list,
            viewModel = viewModel,
            onDismiss = { styling = false },
        )
    }
    if (renaming) {
        OnyxPrompt(
            title = OnyxLocalization["Rename List"],
            placeholder = OnyxLocalization["Name"],
            value = renameWords,
            onValueChange = { renameWords = it },
            confirmLabel = OnyxLocalization["Rename"],
            onConfirm = {
                viewModel.rename(list, renameWords)
                renaming = false
            },
            onDismiss = { renaming = false },
            confirmEnabled = renameWords.isNotBlank(),
        )
    }
    if (confirmingDelete) {
        OnyxAlert(
            title = OnyxLocalization["Delete %s?"].replace("%s", list.title),
            message = OnyxLocalization["It goes for every bot and device, and its tile leaves the chat list."],
            actions = listOf(
                AlertAction(OnyxLocalization["Cancel"]) { confirmingDelete = false },
                AlertAction(OnyxLocalization["Delete List"], destructive = true) {
                    confirmingDelete = false
                    viewModel.delete(list)
                },
            ),
            onDismiss = { confirmingDelete = false },
        )
    }
}

private fun addTyped(viewModel: ListsViewModel, list: TodayList, words: String) {
    val text = words.trim()
    if (text.isEmpty()) return
    viewModel.add(text, list)
}

/** The page's head: its emoji, its name large, how it stands, and its ring or bar. */
@Composable
private fun ListHeader(
    list: TodayList,
    mark: Color,
    todoLayout: TodoLayout?,
    shelf: Boolean,
    tickets: Boolean,
    filmIsList: Boolean,
    onLook: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val done = list.finished.size
    val total = list.items.size
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val emoji = list.emoji
            if (emoji != null) {
                Box(
                    Modifier
                        .size(64.dp)
                        .background(mark.copy(alpha = if (theme.dark) 0.24f else 0.16f), RoundedCornerShape(OnyxSpace.CardCorner))
                        .onyxClickable { onLook() },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(emoji, style = theme.largeTitle.copy(color = socleTitleInk(theme)), localize = false)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                BasicText(
                    list.title,
                    style = theme.largeTitle.copy(fontWeight = FontWeight.Bold, color = theme.textColor),
                    maxLines = 2,
                    localize = false,
                )
                BasicText(
                    when {
                        total > 0 && done == total -> OnyxLocalization["All done"]
                        shelf -> OnyxLocalization["%d to watch · %d watched"]
                            .replaceFirst("%d", (total - done).toString()).replaceFirst("%d", done.toString())
                        tickets -> OnyxLocalization["%d tickets left · %d used"]
                            .replaceFirst("%d", (total - done).toString()).replaceFirst("%d", done.toString())
                        todoLayout == TodoLayout.HELP -> OnyxLocalization["%d left · can help with %d"]
                            .replaceFirst("%d", (total - done).toString())
                            .replaceFirst("%d", list.open.count { it.help != null }.toString())
                        else -> OnyxLocalization["%d of %d done"]
                            .replaceFirst("%d", done.toString()).replaceFirst("%d", total.toString())
                    },
                    style = theme.subheadline.copy(color = theme.secondaryText, fontWeight = FontWeight.Medium),
                    localize = false,
                )
            }
            if (total > 0 && list.kind != TodayList.Kind.WATCH && !list.groupsByWhen) {
                BigRing(done = done, total = total, mark = mark)
            }
        }
        if (total > 0 && (filmIsList || list.groupsByWhen)) {
            ThinBar(done = done, total = total, mark = mark)
        }
    }
}

@Composable
internal fun AllDoneRow(mark: Color) {
    val theme = LocalOnyxTheme.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.padding(vertical = 6.dp),
    ) {
        OnyxIcon(Symbols.CheckmarkCircle, tint = mark, size = 26.dp)
        BasicText(
            "All done",
            style = theme.body.copy(fontWeight = FontWeight.SemiBold, color = theme.textColor),
        )
    }
}

/** The line to add to a list: a plus and a field; what is typed goes on, the field stays ready. */
@Composable
internal fun AddRow(
    words: String,
    mark: Color,
    onWords: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(theme.surfaceColor, RoundedCornerShape(OnyxSpace.FieldCorner))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        OnyxIcon(Symbols.PlusCircle, tint = mark, size = 24.dp)
        Box(Modifier.weight(1f)) {
            OnyxTextField(
                value = words,
                onValueChange = onWords,
                placeholder = OnyxLocalization["Add an item"],
                imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                onSend = onAdd,
            )
        }
        if (words.isNotBlank()) {
            BasicText(
                "Add",
                style = theme.body.copy(color = mark, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.onyxClickable { onAdd() },
            )
        }
    }
}

/** A group of to-dos by when: "Overdue", "Today", "This week", "Later", "Anytime". */
@Composable
internal fun WhenHeader(bucket: ListWhen, mark: Color) {
    val theme = LocalOnyxTheme.current
    BasicText(
        bucket.label,
        style = theme.title3.copy(
            fontWeight = FontWeight.Bold,
            color = when (bucket) {
                ListWhen.OVERDUE -> theme.warning
                ListWhen.TODAY -> mark
                else -> theme.textColor
            },
        ),
    )
}

/**
 * One item, as its list draws it: a film's small poster row on a watch list, a dated row on a
 * grouped to-do list, a plain tick row otherwise. A tap checks it off; a hold opens its sheet.
 */
@Composable
internal fun ItemRow(
    item: TodayList.Item,
    list: TodayList,
    group: ListWhen?,
    mark: Color,
    tinted: Boolean,
    onToggle: () -> Unit,
    onMenu: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (tinted) Modifier.background(mark.copy(alpha = if (theme.dark) 0.22f else 0.14f), RoundedCornerShape(OnyxSpace.FieldCorner)) else Modifier)
            .combinedClickable(onClick = onToggle, onLongClick = onMenu)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (list.kind == TodayList.Kind.WATCH) {
            FilmRowContent(item = item, mark = mark)
        } else if (list.groupsByWhen && item.whenMillis != null) {
            val atMillis = item.whenMillis
            if (atMillis != null && !item.done && group != null && group != ListWhen.TODAY && group != ListWhen.ANYTIME) {
                DayBadge(millis = atMillis, showsMonth = group != ListWhen.THIS_WEEK, overdue = group == ListWhen.OVERDUE)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                BasicText(
                    item.text,
                    style = theme.body.copy(
                        color = if (item.done) theme.secondaryText else theme.textColor,
                        fontWeight = if (item.done) FontWeight.Normal else FontWeight.SemiBold,
                        textDecoration = if (item.done) TextDecoration.LineThrough else null,
                    ),
                    localize = false,
                )
                if (!item.done && item.timeAndCompany != null) {
                    BasicText(
                        item.timeAndCompany!!,
                        style = theme.footnote.copy(
                            color = when (group) {
                                ListWhen.OVERDUE -> theme.warning
                                ListWhen.TODAY -> theme.textColor
                                else -> mark
                            },
                            fontWeight = FontWeight.Medium,
                        ),
                        localize = false,
                    )
                }
            }
            ListTick(on = item.done, mark = mark)
        } else {
            ListTick(on = item.done, mark = mark)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                BasicText(
                    item.text,
                    style = theme.body.copy(
                        color = if (item.done) theme.secondaryText else theme.textColor,
                        textDecoration = if (item.done) TextDecoration.LineThrough else null,
                    ),
                    localize = false,
                )
                if (item.plan != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OnyxIcon(Symbols.Calendar, tint = if (item.done) theme.secondaryText else mark, size = 11.dp)
                        BasicText(
                            item.plan!!,
                            style = theme.caption.copy(
                                color = if (item.done) theme.secondaryText else mark,
                                fontWeight = FontWeight.Medium,
                            ),
                            localize = false,
                        )
                    }
                }
            }
        }
    }
}

/** "FRI 27" this week, "DEC 7" further off or overdue. */
@Composable
internal fun DayBadge(millis: Long, showsMonth: Boolean, overdue: Boolean) {
    val theme = LocalOnyxTheme.current
    val zoned = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val top = java.time.format.DateTimeFormatter.ofPattern(if (showsMonth) "MMM" else "EEE", java.util.Locale.ENGLISH)
        .format(zoned).uppercase()
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.size(width = 42.dp, height = 40.dp)) {
        BasicText(
            top,
            style = theme.caption2.copy(color = if (overdue) theme.warning else theme.secondaryText, fontWeight = FontWeight.Bold),
            localize = false,
        )
        BasicText(
            zoned.dayOfMonth.toString(),
            style = theme.title3.copy(color = if (overdue) theme.warning else theme.textColor, fontWeight = FontWeight.ExtraBold),
            localize = false,
        )
    }
}

/** A film on a watch list: a small poster, its name, its year and plan, and the tick. */
@Composable
internal fun FilmRowContent(item: TodayList.Item, mark: Color) {
    val theme = LocalOnyxTheme.current
    val width = if (item.done) 30.dp else 38.dp
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        CardImage(
            url = item.poster,
            modifier = Modifier
                .size(width = width, height = width * 1.48f)
                .clip(RoundedCornerShape(OnyxSpace.ControlCorner)),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            BasicText(
                item.name,
                style = (if (item.done) theme.subheadline else theme.body).copy(
                    color = if (item.done) theme.secondaryText else theme.textColor,
                    fontWeight = FontWeight.SemiBold,
                ),
                maxLines = 2,
                localize = false,
            )
            val details = listOfNotNull(item.year?.toString(), item.plan).joinToString(" · ")
            if (!item.done && details.isNotEmpty()) {
                BasicText(
                    details,
                    style = theme.footnote.copy(color = if (item.plan == null) theme.secondaryText else mark),
                    maxLines = 2,
                    localize = false,
                )
            }
        }
        if (item.done && item.year != null) {
            BasicText(
                item.year.toString(),
                style = theme.footnote.copy(color = theme.secondaryText),
                localize = false,
            )
        }
        ListTick(on = item.done, mark = mark)
    }
}

/** "Done · 2", folding the checked-off items away, and Clear Done beside it. */
@Composable
internal fun DoneHeader(
    list: TodayList,
    folded: Boolean,
    onToggleFold: () -> Unit,
    onClearDone: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.onyxClickable { onToggleFold() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BasicText(
                if (list.kind == TodayList.Kind.WATCH) "Watched" else "Done",
                style = theme.subheadline.copy(color = theme.secondaryText, fontWeight = FontWeight.SemiBold),
            )
            Box(
                Modifier.background(theme.fill, RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 1.dp),
            ) {
                BasicText(
                    list.finished.size.toString(),
                    style = theme.caption.copy(color = theme.secondaryText),
                    localize = false,
                )
            }
            OnyxIcon(
                if (folded) Symbols.ChevronRight else Symbols.ChevronDown,
                tint = theme.secondaryText,
                size = 11.dp,
            )
        }
        Spacer(Modifier.weight(1f))
        OnyxIcon(
            Symbols.Trash,
            tint = theme.secondaryText,
            size = 15.dp,
            modifier = Modifier.onyxClickable { onClearDone() },
        )
    }
}

/** "Used Stubs" (a shelf's "Watched"), See All to have them as rows, and Clear Done. */
@Composable
internal fun StubsHeader(
    list: TodayList,
    shelf: Boolean,
    open: Boolean,
    onToggleOpen: () -> Unit,
    onClearDone: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BasicText(
            if (shelf) "Watched" else "Used Stubs",
            style = theme.subheadline.copy(color = theme.secondaryText, fontWeight = FontWeight.SemiBold),
        )
        Spacer(Modifier.weight(1f))
        BasicText(
            if (open) "Show Less" else "See All ${list.finished.size}",
            style = theme.subheadline.copy(color = list.markColor(), fontWeight = FontWeight.SemiBold),
            modifier = Modifier.onyxClickable { onToggleOpen() },
            localize = false,
        )
        OnyxIcon(
            Symbols.Trash,
            tint = theme.secondaryText,
            size = 15.dp,
            modifier = Modifier.onyxClickable { onClearDone() },
        )
    }
}

@Composable
internal fun ListMenuButton(label: String, destructive: Boolean = false, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Box(
        Modifier
            .background(theme.surfaceColor, RoundedCornerShape(OnyxSpace.FormCorner))
            .border(0.5.dp, theme.separator, RoundedCornerShape(OnyxSpace.FormCorner))
            .onyxClickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        BasicText(
            label,
            style = theme.footnote.copy(
                color = if (destructive) theme.error else theme.textColor,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}

/** An item's long-press sheet: Edit, its day, a film's pages, Remove. */
@Composable
internal fun ItemActionsSheet(
    item: TodayList.Item,
    list: TodayList,
    onEdit: () -> Unit,
    onDate: () -> Unit,
    onRemoveDate: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    HouseSheet(onDismiss = onDismiss, title = item.text) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (list.kind == TodayList.Kind.WATCH) {
                for (site in FilmLookUp.sites(item)) {
                    SheetRow(site.title) {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(site.url)))
                        onDismiss()
                    }
                }
            }
            SheetRow("Edit", Symbols.Pencil) { onEdit() }
            if ((list.groupsByWhen || list.kind == TodayList.Kind.WATCH) && !item.done) {
                SheetRow(if (item.whenMillis == null) "Set Date" else "Change Date", Symbols.Calendar) { onDate() }
                if (item.whenMillis != null) {
                    SheetRow("Remove Date", Symbols.Calendar) { onRemoveDate() }
                }
            }
            SheetRow("Remove", Symbols.Trash, destructive = true) { onRemove() }
        }
    }
}

@Composable
internal fun SheetRow(
    label: String,
    symbol: Int? = null,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    Row(
        Modifier
            .fillMaxWidth()
            .background(theme.surfaceColor, RoundedCornerShape(OnyxSpace.FormCorner))
            .onyxClickable { onClick() }
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (symbol != null) {
            OnyxIcon(symbol, tint = if (destructive) theme.error else theme.secondaryText, size = 15.dp)
        }
        BasicText(
            label,
            style = theme.body.copy(color = if (destructive) theme.error else theme.textColor),
        )
    }
}

/**
 * A day and a time for an item, with the platform's own pickers (the house's way, as on the
 * bot schedules screen): the day first, then the time; Save in the second applies both.
 */
@Composable
internal fun DatePickers(
    item: TodayList.Item,
    onSave: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val suggested = TodayList.suggestedDate(item, System.currentTimeMillis())
    val range = TodayList.planRange(System.currentTimeMillis())
    val start = Calendar.getInstance().apply { timeInMillis = suggested.coerceIn(range) }
    androidx.compose.runtime.LaunchedEffect(item.id) {
        val dateDialog = DatePickerDialog(
            context,
            { _, year, month, day ->
                val timeDialog = TimePickerDialog(
                    context,
                    { _, hour, minute ->
                        val picked = Calendar.getInstance().apply {
                            set(year, month, day, hour, minute, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        onSave(picked.timeInMillis.coerceIn(range))
                    },
                    start.get(Calendar.HOUR_OF_DAY),
                    start.get(Calendar.MINUTE),
                    false,
                )
                timeDialog.setOnCancelListener { onDismiss() }
                timeDialog.show()
            },
            start.get(Calendar.YEAR),
            start.get(Calendar.MONTH),
            start.get(Calendar.DAY_OF_MONTH),
        )
        dateDialog.datePicker.minDate = range.first
        dateDialog.datePicker.maxDate = range.last
        dateDialog.setOnCancelListener { onDismiss() }
        dateDialog.show()
    }
}
