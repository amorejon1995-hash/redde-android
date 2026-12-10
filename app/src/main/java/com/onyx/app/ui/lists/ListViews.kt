package com.onyx.app.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onyx.app.data.model.TodayList
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.chat.components.CardImage
import com.onyx.app.ui.design.OnyxEdge
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/** A list's colour: its hue, else the checklists' green. */
fun TodayList.markColor(): Color = hue?.color() ?: ChecklistGreen

/** The symbol a list's kind carries. */
fun TodayList.Kind.symbol(): Int = when (this) {
    TodayList.Kind.WATCH -> Symbols.Film
    TodayList.Kind.TODO -> Symbols.CheckmarkCircle
    TodayList.Kind.SHOPPING -> Symbols.ListBullet
    TodayList.Kind.READING -> Symbols.Doc
    TodayList.Kind.PACKING -> Symbols.SquareStack3dUp
    TodayList.Kind.GIFTS -> Symbols.Heart
    TodayList.Kind.OTHER -> Symbols.ListBullet
}

/** An item's circle on the page: open, or filled in the list's colour with a tick (`ListTick`). */
@Composable
fun ListTick(on: Boolean, mark: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(24.dp)
            .then(
                if (on) Modifier.background(mark, RoundedCornerShape(50))
                else Modifier.border(1.75.dp, OnyxEdge.fil(LocalOnyxTheme.current), RoundedCornerShape(50)),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (on) {
            OnyxIcon(
                Symbols.Checkmark,
                tint = Color.White,
                size = 12.dp,
            )
        }
    }
}

/** The list page's ring: how much is done, "2/5" in it (`BigRing`). */
@Composable
fun BigRing(done: Int, total: Int, mark: Color, modifier: Modifier = Modifier) {
    val theme = LocalOnyxTheme.current
    Box(modifier.size(64.dp), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.size(64.dp)) {
            val stroke = 7.dp.toPx()
            val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
            val topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2)
            drawArc(mark.copy(alpha = 0.18f), 0f, 360f, false, topLeft, arcSize,
                style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
            if (total > 0) {
                drawArc(mark, -90f, 360f * done / total, false, topLeft, arcSize,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
        }
        if (total > 0 && done >= total) {
            OnyxIcon(Symbols.Checkmark, tint = mark, size = 22.dp)
        } else {
            BasicText(
                "$done/$total",
                style = theme.body.copy(fontWeight = FontWeight.Bold, color = theme.textColor),
                localize = false,
            )
        }
    }
}

/** A watch list's progress, a thin bar in its colour (`ThinBar`). */
@Composable
fun ThinBar(done: Int, total: Int, mark: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(6.dp)
            .background(mark.copy(alpha = 0.22f), RoundedCornerShape(50)),
    ) {
        if (total > 0) {
            Box(
                Modifier
                    .fillMaxWidth(done.toFloat() / total.toFloat())
                    .height(6.dp)
                    .background(mark, RoundedCornerShape(50)),
            )
        }
    }
}

/**
 * The Today row of the chat list, lists only: a tile per list, scrolled sideways. (The
 * reference's row also carries briefings and the day's next event; those are their own
 * slices.) A tile's hold offers Clear Done and Delete List, as the reference's does.
 */
@Composable
fun TodayListsRow(
    state: ListsUiState,
    onOpen: (TodayList) -> Unit,
    onClearDone: (TodayList) -> Unit,
    onDelete: (TodayList) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.lists.isEmpty()) return
    var menuFor by remember { mutableStateOf<TodayList?>(null) }
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (list in state.lists) {
            ListTile(
                list = list,
                onOpen = { onOpen(list) },
                onMenu = { menuFor = list },
            )
        }
    }
    menuFor?.let { list ->
        com.onyx.app.ui.design.HouseSheet(
            onDismiss = { menuFor = null },
            title = list.title,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (list.finished.isNotEmpty()) {
                    SheetRow("Clear Done") { onClearDone(list); menuFor = null }
                }
                SheetRow("Delete List", destructive = true) { onDelete(list); menuFor = null }
            }
        }
    }
}

/**
 * A list's tile on the Today row of the chat list (`TodayTile` + `TodayListItems`): its kind
 * and standing, its name with its emoji, a bar of how much is done, and its first open items
 * — a watch list's, a row of their posters. A tap opens the list; a hold offers Clear Done
 * and Delete.
 */
@Composable
fun ListTile(
    list: TodayList,
    onOpen: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalOnyxTheme.current
    val mark = list.markColor()
    val open = list.open
    val kindWords = when {
        list.items.isEmpty() -> OnyxLocalization["List"]
        open.isEmpty() -> OnyxLocalization["All done"]
        list.kind == TodayList.Kind.WATCH -> OnyxLocalization["%d to watch"].replace("%d", open.size.toString())
        else -> OnyxLocalization["%d to do"].replace("%d", open.size.toString())
    }
    Column(
        modifier
            .width(168.dp)
            .height(168.dp)
            .background(theme.surfaceColor, RoundedCornerShape(22.dp))
            .border(0.5.dp, theme.separator, RoundedCornerShape(22.dp))
            .combinedClickable(onClick = onOpen, onLongClick = onMenu)
            .padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OnyxIcon(
                if (open.isEmpty() && list.items.isNotEmpty()) Symbols.CheckmarkCircle else (list.kind?.symbol() ?: Symbols.ListBullet),
                tint = mark,
                size = 13.dp,
            )
            BasicText(
                kindWords,
                style = theme.caption.copy(color = theme.secondaryText, fontWeight = FontWeight.Bold),
                maxLines = 1,
                localize = false,
            )
        }
        BasicText(
            listOfNotNull(list.emoji, list.title).joinToString(" "),
            style = theme.body.copy(color = theme.textColor, fontWeight = FontWeight.SemiBold),
            maxLines = 2,
            localize = false,
        )
        if (list.items.isNotEmpty()) {
            ThinBar(done = list.finished.size, total = list.items.size, mark = mark)
            if (list.kind == TodayList.Kind.WATCH && open.any { it.poster != null }) {
                Row(horizontalArrangement = Arrangement.spacedBy((-12).dp)) {
                    for (item in open.take(4)) {
                        CardImage(
                            url = item.poster,
                            modifier = Modifier
                                .size(width = 40.dp, height = 60.dp)
                                .clip(RoundedCornerShape(6.dp)),
                        )
                    }
                }
                open.firstOrNull()?.let { item ->
                    BasicText(
                        item.text,
                        style = theme.caption.copy(color = theme.textColor),
                        maxLines = 1,
                        localize = false,
                    )
                }
            } else {
                for (item in open.take(3)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OnyxIcon(Symbols.Circle, tint = mark, size = 9.dp)
                        BasicText(
                            item.text,
                            style = theme.caption.copy(color = theme.textColor),
                            maxLines = 1,
                            localize = false,
                        )
                    }
                }
                if (open.size > 3) {
                    BasicText(
                        "+${open.size - 3}",
                        style = theme.caption2.copy(color = theme.secondaryText, fontWeight = FontWeight.SemiBold),
                        localize = false,
                    )
                }
            }
        } else {
            BasicText(
                "Nothing on it yet",
                style = theme.caption.copy(color = theme.secondaryText),
            )
        }
    }
}
