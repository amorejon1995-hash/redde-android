package com.onyx.app.ui.goals

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onyx.app.data.model.GoalReport
import com.onyx.app.data.model.GoalSchedule
import com.onyx.app.data.model.serve.BotProfile
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.HouseSheet
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.OnyxTextField
import com.onyx.app.ui.design.OnyxToggleRow
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A goal's ring: how much of it stands done, the count in the middle (`GoalRing`). */
@Composable
fun GoalRing(
    done: Int,
    total: Int,
    color: Color,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 54.dp,
    showsCount: Boolean = true,
) {
    val theme = LocalOnyxTheme.current
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = 5.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(
                color = color.copy(alpha = 0.18f),
                startAngle = 0f, sweepAngle = 360f, useCenter = false,
                topLeft = Offset(inset, inset), size = arcSize,
                style = Stroke(width = stroke),
            )
            if (total > 0) {
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = 360f * done.toFloat() / total.toFloat(),
                    useCenter = false,
                    topLeft = Offset(inset, inset), size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        if (showsCount && total > 0) {
            if (done >= total) {
                OnyxIcon(Symbols.Checkmark, tint = color, size = 18.dp)
            } else {
                BasicText(
                    "$done/$total",
                    style = theme.caption.copy(fontWeight = FontWeight.Bold, color = theme.textColor),
                    localize = false,
                )
            }
        }
    }
}

/**
 * The name a goal's agent goes by: its bot's label on the roster, the main bot's where the
 * goal is the main profile's, and the profile's own name where no bot carries it.
 */
fun goalAgentLabel(goal: GoalReport, bots: List<BotProfile>, mainName: String): String? {
    val bot = if (goal.profile.isEmpty() || goal.profile == "default") {
        bots.firstOrNull { it.isDefault } ?: bots.firstOrNull()
    } else {
        bots.firstOrNull { it.name == goal.profile }
    }
    return bot?.label(mainName) ?: goal.profile.takeIf { it.isNotEmpty() && it != "default" }
}

/** "Mon, Dec 22" for a goal's target day. */
internal fun goalDayWords(millis: Long): String =
    DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH)
        .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

/** "Dec 10" for a trail or log moment. */
internal fun goalShortDay(millis: Long): String =
    DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
        .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

/**
 * One goal on the chat list (`GoalCard`): its ring, how it stands and what comes next, its
 * agent and its day. A goal gone quiet says so in orange, with the days it has been.
 */
@Composable
fun GoalCard(
    goal: GoalReport,
    agentName: String?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalOnyxTheme.current
    val quiet = goal.goneQuiet()
    val ringColor = if (quiet) theme.warning else theme.accent
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(theme.surfaceColor, RoundedCornerShape(18.dp))
            .onyxClickable { onOpen() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GoalRing(done = goal.doneCount, total = goal.totalCount, color = ringColor, size = 46.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(
                goal.title,
                style = theme.body.copy(fontWeight = FontWeight.SemiBold, color = theme.textColor),
                maxLines = 2,
                localize = false,
            )
            val headline = goal.headline
            if (headline != null) {
                BasicText(
                    headline,
                    style = theme.footnote.copy(color = theme.secondaryText),
                    maxLines = 2,
                    localize = false,
                )
            }
            val next = goal.nextForYou
            if (next != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    OnyxIcon(Symbols.Person, tint = theme.accent, size = 11.dp)
                    BasicText(
                        "Next for you: ${next.title}",
                        style = theme.footnote.copy(color = theme.accentInk, fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        localize = false,
                    )
                }
            } else if (goal.next != null) {
                BasicText(
                    "Next: ${goal.next}",
                    style = theme.footnote.copy(color = theme.secondaryText),
                    maxLines = 1,
                    localize = false,
                )
            }
            if (quiet) {
                BasicText(
                    if (goal.faded) OnyxLocalization["Check-ins paused · gone quiet"]
                    else OnyxLocalization["Gone quiet · %d days"].replace("%d", goal.quietDays.toString()),
                    style = theme.footnote.copy(color = theme.warning, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    localize = false,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (agentName != null) {
                BasicText(
                    agentName,
                    style = theme.caption.copy(color = theme.secondaryText),
                    maxLines = 1,
                    localize = false,
                )
            }
            val targetMillis = goal.targetMillis
            if (targetMillis != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OnyxIcon(Symbols.FlagFill, tint = theme.secondaryText, size = 10.dp)
                    BasicText(
                        goalDayWords(targetMillis),
                        style = theme.caption.copy(color = theme.secondaryText),
                        localize = false,
                    )
                }
            }
        }
    }
}

/**
 * The Goals section of the chat list: at most two goals (the rest wait behind All Goals on
 * the goal's own page flow), and New Goal under them. Nothing at all where the Hermes does
 * not serve goals — the section never stands empty.
 */
@Composable
fun GoalsSection(
    state: GoalsUiState,
    agentName: (GoalReport) -> String?,
    onOpenGoal: (GoalReport) -> Unit,
    onNewGoal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalOnyxTheme.current
    // Nothing where the Hermes does not serve goals; with none yet, the section is the way
    // the first one starts (New Goal alone), as the reference offers it.
    if (state.problem != null) return
    if (state.goals.isEmpty() && state.loading) return
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                OnyxLocalization["Goals"].uppercase(),
                style = theme.caption2.copy(color = theme.secondaryText, fontWeight = FontWeight.Bold),
            )
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.onyxClickable { onNewGoal() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OnyxIcon(Symbols.PlusCircle, tint = theme.accent, size = 14.dp)
                BasicText(
                    "New Goal",
                    style = theme.footnote.copy(color = theme.accentInk, fontWeight = FontWeight.SemiBold),
                )
            }
        }
        for (goal in state.goals.take(2)) {
            GoalCard(goal = goal, agentName = agentName(goal), onOpen = { onOpenGoal(goal) })
        }
        if (state.goals.size > 2) {
            BasicText(
                "+${state.goals.size - 2} more",
                style = theme.footnote.copy(color = theme.secondaryText),
                modifier = Modifier.padding(horizontal = 4.dp),
                localize = false,
            )
        }
    }
}

/**
 * Starting a goal (`NewGoalSheet`): what it is, the day it is aimed at where it has one,
 * how often the agent checks in, and which agent runs it where there is more than one. It
 * starts as words in that agent's chat: the agent proposes the plan there.
 */
@Composable
fun NewGoalSheet(
    bots: List<BotProfile>,
    onStart: (text: String, targetMillis: Long?, schedule: GoalSchedule, bot: BotProfile?) -> Unit,
    onDismiss: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    var words by remember { mutableStateOf("") }
    var hasTarget by remember { mutableStateOf(false) }
    var targetMillis by remember { mutableStateOf<Long?>(null) }
    var schedule by remember { mutableStateOf<GoalSchedule?>(null) }
    var botName by remember { mutableStateOf<String?>(null) }
    val pickedSchedule = schedule ?: GoalSchedule.suggested(
        if (hasTarget) targetMillis else null,
        System.currentTimeMillis(),
    )
    val bot = bots.firstOrNull { it.name == botName } ?: bots.firstOrNull { it.isDefault } ?: bots.firstOrNull()

    HouseSheet(onDismiss = onDismiss, title = OnyxLocalization["New Goal"]) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            OnyxTextField(
                value = words,
                onValueChange = { words = it },
                placeholder = OnyxLocalization["What do you want to get done?"],
                singleLine = false,
                maxLines = 4,
            )
            OnyxToggleRow(
                label = OnyxLocalization["Aim for a day"],
                checked = hasTarget,
                onCheckedChange = { on ->
                    hasTarget = on
                    if (on && targetMillis == null) {
                        targetMillis = System.currentTimeMillis() + 7L * 24 * 3600 * 1000
                    }
                },
            )
            if (hasTarget) {
                GoalDateRow(
                    millis = targetMillis ?: System.currentTimeMillis(),
                    onPick = { targetMillis = it },
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(
                    "Check-ins",
                    style = theme.footnote.copy(color = theme.secondaryText, fontWeight = FontWeight.SemiBold),
                )
                for (option in GoalSchedule.entries) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(
                                if (option == pickedSchedule) theme.accent.copy(alpha = 0.12f) else theme.surfaceColor,
                                RoundedCornerShape(12.dp),
                            )
                            .onyxClickable { schedule = option }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            option.label,
                            style = theme.body.copy(
                                color = theme.textColor,
                                fontWeight = if (option == pickedSchedule) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                        )
                        Spacer(Modifier.weight(1f))
                        if (option == pickedSchedule) {
                            OnyxIcon(Symbols.Checkmark, tint = theme.accent, size = 14.dp)
                        }
                    }
                }
            }
            if (bots.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BasicText(
                        "Agent",
                        style = theme.footnote.copy(color = theme.secondaryText, fontWeight = FontWeight.SemiBold),
                    )
                    for (candidate in bots) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(
                                    if (candidate.name == bot?.name) theme.accent.copy(alpha = 0.12f) else theme.surfaceColor,
                                    RoundedCornerShape(12.dp),
                                )
                                .onyxClickable { botName = candidate.name }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                candidate.displayName?.takeIf { it.isNotEmpty() } ?: candidate.name,
                                style = theme.body.copy(color = theme.textColor),
                                localize = false,
                            )
                            Spacer(Modifier.weight(1f))
                            if (candidate.name == bot?.name) {
                                OnyxIcon(Symbols.Checkmark, tint = theme.accent, size = 14.dp)
                            }
                        }
                    }
                }
            }
            BasicText(
                "Your agent will propose a plan in its chat first — nothing starts until you agree to it there.",
                style = theme.footnote.copy(color = theme.secondaryText),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(
                        if (words.isBlank()) theme.fill else theme.accent,
                        RoundedCornerShape(14.dp),
                    )
                    .onyxClickable(enabled = words.isNotBlank()) {
                        onStart(words, if (hasTarget) targetMillis else null, pickedSchedule, bot)
                    }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    "Start Goal",
                    style = theme.body.copy(
                        color = if (words.isBlank()) theme.secondaryText else theme.userText,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }
    }
}

/** A day to pick, stepped a day at a time (the house has no calendar grid of its own). */
@Composable
internal fun GoalDateRow(millis: Long, onPick: (Long) -> Unit) {
    val theme = LocalOnyxTheme.current
    val day = 24L * 3600 * 1000
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OnyxIcon(Symbols.Calendar, tint = theme.secondaryText, size = 16.dp)
        BasicText(
            goalDayWords(millis),
            style = theme.body.copy(color = theme.textColor, fontWeight = FontWeight.Medium),
            modifier = Modifier.weight(1f),
            localize = false,
        )
        BasicText(
            "−1d",
            style = theme.footnote.copy(color = theme.accentInk, fontWeight = FontWeight.SemiBold),
            modifier = Modifier.onyxClickable { onPick(millis - day) },
            localize = false,
        )
        BasicText(
            "+1d",
            style = theme.footnote.copy(color = theme.accentInk, fontWeight = FontWeight.SemiBold),
            modifier = Modifier.onyxClickable { onPick(millis + day) },
            localize = false,
        )
        BasicText(
            "+1w",
            style = theme.footnote.copy(color = theme.accentInk, fontWeight = FontWeight.SemiBold),
            modifier = Modifier.onyxClickable { onPick(millis + 7 * day) },
            localize = false,
        )
    }
}
