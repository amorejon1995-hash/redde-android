package com.onyx.app.ui.ideas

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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.AgentIdea
import com.onyx.app.data.model.LaterChoice
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.briefings.briefingWhen
import com.onyx.app.ui.design.BotAvatar
import com.onyx.app.ui.design.HouseSheet
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * **The agents' ideas, over the chat list** (`IdeasSection` in the reference): a
 * deck of the cards an agent offered — drag the top one right, or Do It, and its
 * request goes to that agent as the person's message; left, or Not Now, it is put
 * away; Done, for one they saw to themselves. A tap reads it whole first
 * ([IdeaSheet]); a hold offers Later, More or Fewer Like This, and Don't Suggest
 * This. The deck's shape is the briefings' own (R4), as the reference's two decks
 * share theirs.
 */
@Composable
fun IdeasSection(
    viewModel: IdeasViewModel,
    onTake: (AgentIdea) -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val state by viewModel.state.collectAsState()
    val ideas = state.ideas
    var open by remember { mutableStateOf(true) }
    var laterFor by remember { mutableStateOf<AgentIdea?>(null) }
    var menuFor by remember { mutableStateOf<AgentIdea?>(null) }

    if (ideas.isNotEmpty()) {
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
                    OnyxLocalization["Ideas for you"],
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(theme.accent)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        ideas.size.toString(),
                        style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White),
                    )
                }
                Spacer(Modifier.weight(1f))
                OnyxIcon(if (open) Symbols.ChevronDown else Symbols.ChevronRight, tint = theme.tertiaryText, size = 13.dp)
            }
            if (open) {
                IdeaDeckPile(
                    ideas = ideas,
                    onShow = { viewModel.show(it) },
                    onTake = onTake,
                    onPutAway = { viewModel.putAway(it) },
                    onMenu = { menuFor = it },
                )
            }
        }
    }

    menuFor?.let { idea ->
        IdeaMenuSheet(
            idea = idea,
            onDismiss = { menuFor = null },
            onLater = {
                menuFor = null
                laterFor = idea
            },
            onSaid = { liked ->
                menuFor = null
                viewModel.said(idea, liked)
            },
            onBlock = {
                menuFor = null
                viewModel.block(idea)
            },
        )
    }
    laterFor?.let { idea ->
        IdeaLaterSheet(
            onDismiss = { laterFor = null },
            onPick = { until ->
                laterFor = null
                viewModel.later(idea, until)
            },
        )
    }
}

/** The pile itself: the top card drags; the next waits under it, a little smaller. */
@Composable
private fun IdeaDeckPile(
    ideas: List<AgentIdea>,
    onShow: (AgentIdea) -> Unit,
    onTake: (AgentIdea) -> Unit,
    onPutAway: (AgentIdea) -> Unit,
    onMenu: (AgentIdea) -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val top = ideas.firstOrNull() ?: return
    val offset = remember(top.id) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var widthPx by remember { mutableStateOf(0) }

    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Box(Modifier.fillMaxWidth().onSizeChanged { widthPx = it.width }) {
            ideas.getOrNull(1)?.let { under ->
                IdeaCard(
                    idea = under,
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
                    .pointerInput(top.id) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                val limit = (widthPx * 0.32f).coerceAtLeast(90f)
                                scope.launch {
                                    when {
                                        offset.value > limit -> {
                                            offset.animateTo(widthPx + 60f)
                                            onTake(top)
                                        }
                                        offset.value < -limit -> {
                                            offset.animateTo(-(widthPx + 60f))
                                            onPutAway(top)
                                        }
                                        else -> offset.animateTo(0f)
                                    }
                                }
                            },
                            onDragCancel = { scope.launch { offset.animateTo(0f) } },
                        ) { _, dragAmount -> scope.launch { offset.snapTo(offset.value + dragAmount) } }
                    },
            ) {
                IdeaCard(
                    idea = top,
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { onShow(top) },
                            onLongClick = { onMenu(top) },
                        ),
                )
                if (offset.value > 24f) {
                    IdeaStamp(OnyxLocalization["Do It"], theme.success, -12f, Modifier.align(Alignment.TopStart))
                } else if (offset.value < -24f) {
                    IdeaStamp(OnyxLocalization["Not Now"], theme.warning, 12f, Modifier.align(Alignment.TopEnd))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IdeaDeckButton(OnyxLocalization["Not Now"], Symbols.Xmark, theme.warning, Modifier.weight(1f)) { onPutAway(top) }
            IdeaDeckButton(OnyxLocalization["Do It"], Symbols.Bolt, theme.success, Modifier.weight(1.2f)) { onTake(top) }
            IdeaDeckButton(OnyxLocalization["Done"], Symbols.Checkmark, theme.accentInk, Modifier.weight(1f)) { onPutAway(top) }
        }
        BasicText(
            if (ideas.size > 1) "1 of ${ideas.size} · " + OnyxLocalization["Tap to read, swipe right to do it"]
            else OnyxLocalization["Tap to read, swipe right to do it"],
            style = TextStyle(fontSize = 11.sp, color = theme.tertiaryText),
            modifier = Modifier.padding(top = 6.dp).align(Alignment.CenterHorizontally),
        )
    }
}

/** One idea's face: who offered it, its heading, and why it would. */
@Composable
fun IdeaCard(idea: AgentIdea, modifier: Modifier = Modifier, showsBody: Boolean = true) {
    val theme = LocalOnyxTheme.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(theme.surfaceColor)
            .border(1.dp, theme.separator, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            BotAvatar(name = idea.agent, size = 30.dp, blinks = false)
            Column(Modifier.weight(1f)) {
                BasicText(
                    idea.agent,
                    style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.textColor),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    OnyxLocalization["has an idea"],
                    style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                    maxLines = 2,
                )
            }
            OnyxIcon(Symbols.Lightbulb, tint = theme.secondaryText, size = 17.dp)
        }
        if (showsBody) {
            BasicText(
                idea.title,
                style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold, color = theme.textColor),
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            idea.why?.takeIf { it.isNotEmpty() }?.let { why ->
                BasicText(
                    why,
                    style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun IdeaStamp(text: String, color: Color, rotation: Float, modifier: Modifier = Modifier) {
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
private fun IdeaDeckButton(label: String, symbol: Int, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(theme.fill)
            .onyxClickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OnyxIcon(symbol, tint = tint, size = 13.dp)
        Spacer(Modifier.size(5.dp))
        BasicText(
            label,
            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.textColor),
        )
    }
}

// -- Later, and an idea's menu -----------------------------------------------------------

/** Put off until when? The reference's four, each with the day it lands on. */
@Composable
fun IdeaLaterSheet(
    onDismiss: () -> Unit,
    onPick: (Long) -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val now = remember { System.currentTimeMillis() }
    HouseSheet(onDismiss = onDismiss, title = OnyxLocalization["Later"]) {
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
 * **An idea's menu** (a hold on its card): putting it off, the word on it for the
 * agent, and never suggesting its like again.
 */
@Composable
fun IdeaMenuSheet(
    idea: AgentIdea,
    onDismiss: () -> Unit,
    onLater: () -> Unit,
    onSaid: (Boolean) -> Unit,
    onBlock: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    HouseSheet(onDismiss = onDismiss, title = idea.title) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            IdeaMenuRow(Symbols.Clock, OnyxLocalization["Later"]) { onLater() }
            IdeaMenuRow(Symbols.HandThumbsUp, OnyxLocalization["More Like This"]) { onSaid(true) }
            IdeaMenuRow(Symbols.HandThumbsDown, OnyxLocalization["Fewer Like This"]) { onSaid(false) }
            IdeaMenuRow(Symbols.XmarkOctagonFill, OnyxLocalization["Don't Suggest This"], tint = theme.warning) { onBlock() }
        }
    }
}

@Composable
private fun IdeaMenuRow(symbol: Int, label: String, tint: Color? = null, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onyxClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OnyxIcon(symbol, tint = tint ?: theme.secondaryText, size = 17.dp)
        BasicText(
            label,
            style = TextStyle(fontSize = 16.sp, color = tint ?: theme.textColor),
            modifier = Modifier.weight(1f),
        )
    }
}
