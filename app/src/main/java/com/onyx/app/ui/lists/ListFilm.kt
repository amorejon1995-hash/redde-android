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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onyx.app.data.local.FilmLayout
import com.onyx.app.data.local.TodoLayout
import com.onyx.app.data.model.TodayList
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.chat.components.CardImage
import com.onyx.app.ui.design.HouseSheet
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.OnyxTextField
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/**
 * A watch list's other shapes (`FilmShelf`, `TicketStubs` on the reference): one large
 * poster at a time on the Shelf, a ticket to tear off in Ticket Stubs, and the watched
 * films as a row of faded posters or a pile of used stubs.
 */

/** The Shelf: one large poster at a time, swiped through, its name and night under it. */
@Composable
fun FilmShelf(
    items: List<TodayList.Item>,
    mark: Color,
    onPlan: (TodayList.Item) -> Unit,
    onWatched: (TodayList.Item) -> Unit,
    onMenu: (TodayList.Item) -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val listState = rememberLazyListState()
    val currentIndex by remember(items) {
        derivedStateOf {
            val visible = listState.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) 0
            else visible.minByOrNull { kotlin.math.abs(it.offset + it.size / 2 - listState.layoutInfo.viewportSize.width / 2) }?.index ?: 0
        }
    }
    val shown = items.getOrNull(currentIndex) ?: items.firstOrNull() ?: return
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 60.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            itemsIndexed(items, key = { _, item -> item.id }) { _, item ->
                CardImage(
                    url = item.poster,
                    modifier = Modifier
                        .size(width = 230.dp, height = 345.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .combinedClickable(onClick = {}, onLongClick = { onMenu(item) }),
                )
            }
        }
        Column(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            BasicText(
                shown.name,
                style = theme.title2.copy(fontWeight = FontWeight.ExtraBold, color = theme.textColor),
                maxLines = 2,
                localize = false,
            )
            val details = listOfNotNull(shown.year?.toString(), shown.plan).joinToString(" · ")
            if (details.isNotEmpty()) {
                BasicText(
                    details,
                    style = theme.subheadline.copy(color = theme.secondaryText),
                    localize = false,
                )
            }
            if (items.any { it.plot != null }) {
                BasicText(
                    shown.plot ?: "",
                    style = theme.footnote.copy(color = theme.secondaryText),
                    maxLines = 3,
                    modifier = Modifier.padding(top = 6.dp),
                    localize = false,
                )
            }
        }
        // Where the one in the middle is: a dot each, its own long; past a dozen, "3 of 20".
        if (items.size > 12) {
            BasicText(
                "${currentIndex + 1} of ${items.size}",
                style = theme.footnote.copy(color = theme.secondaryText, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(top = 12.dp),
                localize = false,
            )
        } else if (items.size > 1) {
            Row(
                Modifier.padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                items.indices.forEach { n ->
                    Box(
                        Modifier
                            .size(width = if (n == currentIndex) 18.dp else 7.dp, height = 7.dp)
                            .background(
                                if (n == currentIndex) mark else theme.secondaryText.copy(alpha = 0.45f),
                                RoundedCornerShape(50),
                            ),
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .background(theme.fill, RoundedCornerShape(14.dp))
                    .onyxClickable { onPlan(shown) },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    if (shown.whenMillis == null) "Plan a Night" else "Change Night",
                    style = theme.body.copy(color = theme.textColor, fontWeight = FontWeight.Bold),
                )
            }
            val light = luminanceOf(mark) > 0.4f
            Box(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .background(if (light) mark else readableOnLightOf(mark), RoundedCornerShape(14.dp))
                    .onyxClickable { onWatched(shown) },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    "Watched",
                    style = theme.body.copy(
                        color = if (light) InkOnFilledLight else Color.White,
                        fontWeight = FontWeight.Bold,
                    ),
                )
            }
        }
    }
}

private fun luminanceOf(color: Color): Float =
    0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue

private fun readableOnLightOf(color: Color): Color {
    var result = color
    var guard = 0
    while (luminanceOf(result) > 0.32f && guard < 12) {
        result = Color(result.red * 0.82f, result.green * 0.82f, result.blue * 0.82f, result.alpha)
        guard++
    }
    return result
}

/** The films watched, under a shelf: small faded posters in a row. */
@Composable
fun WatchedRow(items: List<TodayList.Item>) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        for (item in items) {
            CardImage(
                url = item.poster,
                modifier = Modifier
                    .size(width = 62.dp, height = 93.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
        }
    }
}

/** A film's ticket: its poster, "ADMIT ONE", its night, and the stub to tear off. */
@Composable
fun TicketRow(
    item: TodayList.Item,
    mark: Color,
    onPlan: () -> Unit,
    onTear: () -> Unit,
    onMenu: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val paper = if (theme.dark) TicketPaperDark else TicketPaperLight
    val ink = TicketInk
    val softInk = TicketSoftInk
    Row(
        Modifier
            .fillMaxWidth()
            .height(138.dp)
            .background(paper, RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onPlan, onLongClick = onMenu),
    ) {
        CardImage(
            url = item.poster,
            modifier = Modifier
                .size(width = 92.dp, height = 138.dp)
                .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)),
        )
        Column(
            Modifier.weight(1f).padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        ) {
            BasicText(
                "ADMIT ONE",
                style = theme.caption2.copy(color = softInk, fontWeight = FontWeight.ExtraBold),
            )
            BasicText(
                item.name,
                style = theme.title3.copy(color = ink, fontWeight = FontWeight.ExtraBold),
                maxLines = 2,
                modifier = Modifier.padding(top = 3.dp),
                localize = false,
            )
            Spacer(Modifier.weight(1f))
            if (item.whenMillis != null) {
                BasicText(
                    item.plan ?: "",
                    style = theme.footnote.copy(color = softInk, fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                    localize = false,
                )
            } else {
                BasicText(
                    "No night yet",
                    style = theme.footnote.copy(color = softInk, fontWeight = FontWeight.SemiBold),
                )
                BasicText(
                    "Tap to plan one",
                    style = theme.footnote.copy(color = softInk),
                )
            }
        }
        // The stub: a perforation, its tick to tear off, its year.
        Box(
            Modifier
                .width(2.dp)
                .fillMaxHeight()
                .padding(vertical = 12.dp)
                .background(softInk.copy(alpha = 0.35f)),
        )
        Column(
            Modifier
                .width(74.dp)
                .fillMaxHeight()
                .padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                Modifier
                    .size(46.dp)
                    .border(2.dp, mark, RoundedCornerShape(50))
                    .onyxClickable { onTear() },
                contentAlignment = Alignment.Center,
            ) {
                OnyxIcon(Symbols.Checkmark, tint = mark, size = 17.dp)
            }
            if (item.year != null) {
                BasicText(
                    item.year.toString(),
                    style = theme.caption2.copy(color = softInk, fontWeight = FontWeight.Bold),
                    localize = false,
                )
            }
        }
    }
}

/** The watched films as a pile of used stubs, each a little askew, overlapping. */
@Composable
fun StubPile(items: List<TodayList.Item>) {
    val theme = LocalOnyxTheme.current
    val paper = if (theme.dark) StubPaperDark else StubPaperLight
    val ink = if (theme.dark) StubInkDark else StubInkLight
    val turns = listOf(-4f, 3f, -2f, 4f, -3f, 2f)
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy((-22).dp),
    ) {
        items.forEachIndexed { n, item ->
            Column(
                Modifier
                    .size(width = 92.dp, height = 112.dp)
                    .rotate(turns[n % turns.size])
                    .background(paper, RoundedCornerShape(9.dp))
                    .border(2.dp, theme.separator, RoundedCornerShape(9.dp))
                    .padding(9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CardImage(
                    url = item.poster,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
                BasicText(
                    item.name,
                    style = theme.caption2.copy(color = ink, fontWeight = FontWeight.Bold),
                    maxLines = 3,
                    localize = false,
                )
            }
        }
    }
}

/**
 * A list's look (`ListLookSheet`): its emoji, its colour and its kind, and how it is drawn
 * (a watch list's layout, a to-do list's). Each pick goes at once.
 */
@Composable
fun ListLookSheet(
    list: TodayList,
    viewModel: ListsViewModel,
    onDismiss: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val shown = state.lists.firstOrNull { it.id == list.id } ?: list
    var typed by remember { mutableStateOf("") }
    HouseSheet(onDismiss = onDismiss, title = OnyxLocalization["Change Look"]) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText(
                    "Emoji",
                    style = theme.footnote.copy(color = theme.secondaryText, fontWeight = FontWeight.SemiBold),
                )
                val emojis = listOf(
                    "🎄", "🎃", "🎉", "🍿", "🎬", "📺", "🛒", "🥦", "✅", "🧹", "📚", "🧳",
                    "🎁", "🏖️", "⛺️", "🏡", "💪", "🐶", "🌱", "🍳", "💡", "🎮", "🎵", "❤️",
                )
                emojis.chunked(6).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (emoji in row) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .then(
                                        if (shown.emoji == emoji) {
                                            Modifier.background(shown.markColor().copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                                        } else Modifier,
                                    )
                                    .onyxClickable { viewModel.style(shown, emoji = emoji) },
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(emoji, style = theme.title, localize = false)
                            }
                        }
                    }
                }
                OnyxTextField(
                    value = typed,
                    onValueChange = { now ->
                        typed = now
                        val last = now.lastOrNull()?.toString()
                        if (last != null && last.codePointCount(0, last.length) == 1 && last != " ") {
                            // A typed emoji: the last glyph, where it is one.
                            val code = last.codePointAt(0)
                            if (code > 0x238C) {
                                viewModel.style(shown, emoji = last)
                                typed = ""
                            }
                        }
                    },
                    placeholder = OnyxLocalization["Or type one"],
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText(
                    "Color",
                    style = theme.footnote.copy(color = theme.secondaryText, fontWeight = FontWeight.SemiBold),
                )
                TodayList.Hue.entries.chunked(6).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (hue in row) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(44.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier
                                        .size(38.dp)
                                        .background(hue.color(), RoundedCornerShape(50))
                                        .onyxClickable { viewModel.style(shown, hue = hue) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (shown.hue == hue) {
                                        OnyxIcon(Symbols.Checkmark, tint = Color.White, size = 15.dp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(
                    "Kind",
                    style = theme.footnote.copy(color = theme.secondaryText, fontWeight = FontWeight.SemiBold),
                )
                for (kind in TodayList.Kind.entries) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(
                                if (shown.kind == kind) shown.markColor().copy(alpha = 0.14f) else theme.surfaceColor,
                                RoundedCornerShape(12.dp),
                            )
                            .onyxClickable { viewModel.style(shown, kind = kind) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        OnyxIcon(kind.symbol(), tint = theme.secondaryText, size = 15.dp)
                        BasicText(kind.label, style = theme.body.copy(color = theme.textColor))
                        Spacer(Modifier.weight(1f))
                        if (shown.kind == kind) {
                            OnyxIcon(Symbols.Checkmark, tint = shown.markColor(), size = 14.dp)
                        }
                    }
                }
                BasicText(
                    "Films & Shows lists show each title with its poster.",
                    style = theme.caption.copy(color = theme.tertiaryText),
                )
            }
            if (shown.kind == TodayList.Kind.WATCH) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BasicText(
                        "Layout",
                        style = theme.footnote.copy(color = theme.secondaryText, fontWeight = FontWeight.SemiBold),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (layout in FilmLayout.entries) {
                            val active = viewModel.filmLayout(shown.id) == layout
                            Box(
                                Modifier
                                    .weight(1f)
                                    .background(
                                        if (active) shown.markColor() else theme.surfaceColor,
                                        RoundedCornerShape(12.dp),
                                    )
                                    .onyxClickable { viewModel.setFilmLayout(shown.id, layout) }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(
                                    layout.label,
                                    style = theme.footnote.copy(
                                        color = if (active) Color.White else theme.textColor,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            if (shown.groupsByWhen) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BasicText(
                        "Layout",
                        style = theme.footnote.copy(color = theme.secondaryText, fontWeight = FontWeight.SemiBold),
                    )
                    for (layout in TodoLayout.entries) {
                        val active = viewModel.todoLayout(shown.id) == layout
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(
                                    if (active) shown.markColor().copy(alpha = 0.14f) else theme.surfaceColor,
                                    RoundedCornerShape(12.dp),
                                )
                                .onyxClickable { viewModel.setTodoLayout(shown.id, layout) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(layout.label, style = theme.body.copy(color = theme.textColor))
                            Spacer(Modifier.weight(1f))
                            if (active) {
                                OnyxIcon(Symbols.Checkmark, tint = shown.markColor(), size = 14.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

