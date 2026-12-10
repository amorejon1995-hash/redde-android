package com.onyx.app.ui.goals

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onyx.app.data.model.GoalLog
import com.onyx.app.data.model.GoalPlan
import com.onyx.app.data.model.GoalReport
import com.onyx.app.data.model.GoalSchedule
import com.onyx.app.data.model.GoalTrail
import com.onyx.app.data.model.GoalTrailNode
import com.onyx.app.data.model.WaitingCard
import com.onyx.app.data.model.serve.KanbanCard
import com.onyx.app.data.model.serve.KanbanStatus
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.AlertAction
import com.onyx.app.ui.design.HouseSheet
import com.onyx.app.ui.design.OnyxAlert
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.OnyxPageHeader
import com.onyx.app.ui.design.OnyxPrompt
import com.onyx.app.ui.design.OnyxTextField
import com.onyx.app.ui.design.OnyxToggleRow
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.OnyxSpace
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.design.onyxPage
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/** A goal page's layouts, the reference's five (`GoalView.Layout`). */
enum class GoalLayout(val wire: String, val label: String) {
    TRAIL("trail", "Trail"),
    WEEK("week", "This Week"),
    LANES("lanes", "Who Does What"),
    LOG("log", "Check-in Log"),
    LIST("list", "List"),
    ;

    companion object {
        fun fromWire(raw: String?): GoalLayout = entries.firstOrNull { it.wire == raw } ?: TRAIL
    }
}

/**
 * A goal's own page (`GoalView`): how it stands, what waits on the person (its plan's cards,
 * approved or answered here), its steps with their ticks, the last check-in's word, its
 * question with its choices, a note for the agent, and the check-in controls.
 *
 * Five layouts of the same facts, as the reference draws them; Trail is the default. The
 * question and the note composer stand on every layout here — on the reference they live in
 * the Week and Log layouts and behind its question banner; the actions are the same.
 */
@Composable
fun GoalScreen(
    viewModel: GoalsViewModel,
    layoutOf: (String) -> GoalLayout,
    onLayout: (String, GoalLayout) -> Unit,
    agentName: (GoalReport) -> String?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalOnyxTheme.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val goal = state.openGoal

    Column(modifier.fillMaxSize().onyxPage(theme).statusBarsPadding()) {
        OnyxPageHeader(title = OnyxLocalization["Goal"], onBack = onBack)
        if (goal == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BasicText(
                    if (state.loading) OnyxLocalization["Loading…"] else OnyxLocalization["This goal has ended."],
                    style = theme.body.copy(color = theme.secondaryText),
                )
            }
            return
        }
        GoalPage(
            state = state,
            goal = goal,
            viewModel = viewModel,
            layoutOf = layoutOf,
            onLayout = onLayout,
            agentName = agentName(goal),
        )
    }
}

@Composable
private fun GoalPage(
    state: GoalsUiState,
    goal: GoalReport,
    viewModel: GoalsViewModel,
    layoutOf: (String) -> GoalLayout,
    onLayout: (String, GoalLayout) -> Unit,
    agentName: String?,
) {
    val theme = LocalOnyxTheme.current
    var layout by remember(goal.id) { mutableStateOf(layoutOf(goal.id)) }
    var answering by remember { mutableStateOf<KanbanCard?>(null) }
    var changing by remember { mutableStateOf<KanbanCard?>(null) }
    var answerWords by remember { mutableStateOf("") }
    var changeWords by remember { mutableStateOf("") }
    var otherWords by remember { mutableStateOf("") }
    var askingOther by remember { mutableStateOf(false) }
    var confirmingEnd by remember { mutableStateOf(false) }
    var pickingSchedule by remember { mutableStateOf(false) }
    var noteWords by remember { mutableStateOf("") }

    val plan = state.plan
    val counts = plan?.count(goal) ?: (goal.doneCount to goal.totalCount)
    val job = state.job
    val schedule = GoalSchedule.fromCron(job?.schedule)
    val paused = job?.paused ?: goal.jobPaused

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // The summary: its ring, how it stands, its agent and its day.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            GoalRing(done = counts.first, total = counts.second, color = theme.accent, size = 64.dp)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                BasicText(
                    goal.title,
                    style = theme.title3.copy(fontWeight = FontWeight.Bold, color = theme.textColor),
                    maxLines = 3,
                    localize = false,
                )
                BasicText(
                    when {
                        counts.second > 0 && counts.first >= counts.second -> OnyxLocalization["All done"]
                        counts.second > 0 -> OnyxLocalization["%d of %d done"]
                            .replaceFirst("%d", counts.first.toString()).replaceFirst("%d", counts.second.toString())
                        else -> OnyxLocalization["Just started"]
                    },
                    style = theme.footnote.copy(color = theme.secondaryText),
                    localize = false,
                )
                val words = listOfNotNull(
                    agentName,
                    goal.targetMillis?.let { goalDayWords(it) },
                )
                if (words.isNotEmpty()) {
                    BasicText(
                        words.joinToString(" · "),
                        style = theme.footnote.copy(color = theme.secondaryText),
                        localize = false,
                    )
                }
            }
        }

        state.notice?.let { notice ->
            BasicText(
                notice,
                style = theme.footnote.copy(color = theme.warning),
                localize = false,
            )
        }

        // Gone quiet: worth a word, with its two ways out.
        if (goal.goneQuiet()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(theme.warning.copy(alpha = 0.12f), RoundedCornerShape(OnyxSpace.TileCorner))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OnyxIcon(Symbols.MoonFill, tint = theme.warning, size = 15.dp)
                    BasicText(
                        if (goal.faded) OnyxLocalization["This goal has gone quiet — its check-ins are paused."]
                        else OnyxLocalization["This goal has gone quiet — nothing heard for %d days."]
                            .replace("%d", goal.quietDays.toString()),
                        style = theme.body.copy(color = theme.textColor, fontWeight = FontWeight.Medium),
                        localize = false,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GoalButton("Keep Going", filled = true) { viewModel.keep(goal) }
                    GoalButton("End Goal", filled = false) { confirmingEnd = true }
                }
            }
        }

        // Needs You: the plan's cards that wait on the person.
        if (plan != null && plan.waiting.isNotEmpty()) {
            GoalSectionTitle("Needs You")
            for (waiting in plan.waiting) {
                WaitingCardRow(
                    waiting = waiting,
                    working = state.working == waiting.card.id,
                    onApprove = { viewModel.approve(waiting.card) },
                    onAnswer = { answering = waiting.card },
                    onChanges = { changing = waiting.card },
                )
            }
        } else if (state.boardProblem != null && goal.steps.any { it.cardId != null }) {
            BasicText(
                state.boardProblem,
                style = theme.footnote.copy(color = theme.secondaryText),
                localize = false,
            )
        }

        // The layout picker.
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (option in GoalLayout.entries) {
                val active = option == layout
                Box(
                    Modifier
                        .background(
                            if (active) theme.accent else theme.surfaceColor,
                            RoundedCornerShape(50),
                        )
                        .onyxClickable {
                            layout = option
                            onLayout(goal.id, option)
                        }
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                ) {
                    BasicText(
                        option.label,
                        style = theme.footnote.copy(
                            color = if (active) theme.userText else theme.textColor,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
            }
        }

        when (layout) {
            GoalLayout.TRAIL -> TrailLayout(state, goal, viewModel)
            GoalLayout.LIST -> ListLayout(state, goal, viewModel)
            GoalLayout.WEEK -> WeekLayout(state, goal, viewModel)
            GoalLayout.LANES -> LanesLayout(state, goal, viewModel, agentName)
            GoalLayout.LOG -> LogLayout(goal)
        }

        // The last check-in's word.
        val last = goal.lastCheckIn
        val lastHeadline = last?.headline
        if (last != null && lastHeadline != null) {
            GoalSectionTitle("Last Check-in")
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(theme.surfaceColor, RoundedCornerShape(OnyxSpace.TileCorner))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BasicText(
                    lastHeadline,
                    style = theme.body.copy(color = theme.textColor, fontWeight = FontWeight.SemiBold),
                    localize = false,
                )
                if (last.next != null) {
                    BasicText(
                        "Next: ${last.next}",
                        style = theme.footnote.copy(color = theme.secondaryText),
                        localize = false,
                    )
                }
                last.details?.let { details ->
                    BasicText(
                        details,
                        style = theme.footnote.copy(color = theme.secondaryText),
                        localize = false,
                    )
                }
                last.atMillis?.let { at ->
                    BasicText(
                        goalShortDay(at),
                        style = theme.caption.copy(color = theme.tertiaryText),
                        localize = false,
                    )
                }
            }
        }

        // Its question, with its choices as buttons.
        val question = goal.question
        if (question != null) {
            GoalSectionTitle("Your Agent Asks")
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(theme.surfaceColor, RoundedCornerShape(OnyxSpace.TileCorner))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BasicText(
                    question.text,
                    style = theme.body.copy(color = theme.textColor, fontWeight = FontWeight.Medium),
                    localize = false,
                )
                for (choice in question.choices) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(theme.accent.copy(alpha = 0.12f), RoundedCornerShape(OnyxSpace.FormCorner))
                            .onyxClickable { viewModel.tell(goal, choice, answering = true) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        BasicText(
                            choice,
                            style = theme.body.copy(color = theme.accentInk, fontWeight = FontWeight.SemiBold),
                            localize = false,
                        )
                    }
                }
                BasicText(
                    "Something Else…",
                    style = theme.footnote.copy(color = theme.accentInk, fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.onyxClickable { askingOther = true },
                )
            }
        }

        // A note for the agent.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GoalSectionTitle("Tell Your Agent")
            OnyxTextField(
                value = noteWords,
                onValueChange = { noteWords = it },
                placeholder = OnyxLocalization["Anything it should know…"],
                singleLine = false,
                maxLines = 3,
            )
            if (noteWords.isNotBlank()) {
                GoalButton("Send", filled = true) {
                    viewModel.tell(goal, noteWords, answering = false)
                    noteWords = ""
                }
            }
        }

        // The check-in controls.
        GoalSectionTitle("Check-ins")
        Column(
            Modifier
                .fillMaxWidth()
                .background(theme.surfaceColor, RoundedCornerShape(OnyxSpace.TileCorner))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (goal.jobId != null && state.job != null) {
                GoalButton("Check In Now", filled = true) { viewModel.runNow(goal) }
            }
            Row(
                Modifier.fillMaxWidth().onyxClickable(enabled = state.job != null) { pickingSchedule = true },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    BasicText(
                        "Check-ins",
                        style = theme.body.copy(color = theme.textColor),
                    )
                    BasicText(
                        schedule?.label ?: goal.every?.let { everyWords(it) } ?: OnyxLocalization["Not scheduled"],
                        style = theme.footnote.copy(color = theme.secondaryText),
                        localize = false,
                    )
                }
                if (state.job != null) {
                    OnyxIcon(Symbols.ChevronRight, tint = theme.tertiaryText, size = 13.dp)
                }
            }
            OnyxToggleRow(
                label = OnyxLocalization["Pause Check-ins"],
                checked = paused,
                onCheckedChange = { viewModel.setPaused(goal, it) },
                enabled = state.job != null,
            )
            if (state.job == null) {
                BasicText(
                    GoalsViewModel.BOARD_NEEDS_DASHBOARD,
                    style = theme.caption.copy(color = theme.tertiaryText),
                    localize = false,
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(theme.error.copy(alpha = 0.10f), RoundedCornerShape(OnyxSpace.FormCorner))
                    .onyxClickable { confirmingEnd = true }
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    "End Goal",
                    style = theme.body.copy(color = theme.error, fontWeight = FontWeight.SemiBold),
                )
            }
        }
        Spacer(Modifier.size(8.dp))
    }

    answering?.let { card ->
        OnyxPrompt(
            title = OnyxLocalization["Answer"],
            message = card.title,
            placeholder = OnyxLocalization["What should it know?"],
            value = answerWords,
            onValueChange = { answerWords = it },
            confirmLabel = OnyxLocalization["Send"],
            onConfirm = {
                viewModel.answer(card, answerWords)
                answerWords = ""
                answering = null
            },
            onDismiss = { answering = null },
            confirmEnabled = answerWords.isNotBlank(),
        )
    }
    changing?.let { card ->
        OnyxPrompt(
            title = OnyxLocalization["Ask for Changes"],
            message = card.title,
            placeholder = OnyxLocalization["What should change?"],
            value = changeWords,
            onValueChange = { changeWords = it },
            confirmLabel = OnyxLocalization["Send"],
            onConfirm = {
                viewModel.askChanges(card, changeWords)
                changeWords = ""
                changing = null
            },
            onDismiss = { changing = null },
            confirmEnabled = changeWords.isNotBlank(),
        )
    }
    if (askingOther) {
        OnyxPrompt(
            title = goal.question?.text ?: OnyxLocalization["Your Answer"],
            placeholder = OnyxLocalization["Your answer…"],
            value = otherWords,
            onValueChange = { otherWords = it },
            confirmLabel = OnyxLocalization["Send"],
            onConfirm = {
                viewModel.tell(goal, otherWords, answering = true)
                otherWords = ""
                askingOther = false
            },
            onDismiss = { askingOther = false },
            confirmEnabled = otherWords.isNotBlank(),
        )
    }
    if (confirmingEnd) {
        OnyxAlert(
            title = OnyxLocalization["End this goal?"],
            message = OnyxLocalization["Its check-ins stop, and it leaves your goals. Its cards stay on the board."],
            actions = listOf(
                AlertAction(OnyxLocalization["Cancel"]) { confirmingEnd = false },
                AlertAction(OnyxLocalization["End Goal"], destructive = true) {
                    confirmingEnd = false
                    viewModel.end(goal)
                },
            ),
            onDismiss = { confirmingEnd = false },
        )
    }
    if (pickingSchedule) {
        HouseSheet(onDismiss = { pickingSchedule = false }, title = OnyxLocalization["Check-ins"]) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in GoalSchedule.entries) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(
                                if (option == schedule) theme.accent.copy(alpha = 0.12f) else theme.surfaceColor,
                                RoundedCornerShape(OnyxSpace.FormCorner),
                            )
                            .onyxClickable {
                                viewModel.setSchedule(goal, option)
                                pickingSchedule = false
                            }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(option.label, style = theme.body.copy(color = theme.textColor))
                        Spacer(Modifier.weight(1f))
                        if (option == schedule) OnyxIcon(Symbols.Checkmark, tint = theme.accent, size = 14.dp)
                    }
                }
            }
        }
    }
}

/** The plugin's cadence word, spoken (`every` on the goal's report). */
private fun everyWords(every: String): String = when (every) {
    "daily" -> "Every morning"
    "other_day" -> "Every other morning"
    "weekly" -> "Every Monday"
    "twice" -> "Mondays and Thursdays"
    else -> every
}

@Composable
internal fun GoalSectionTitle(text: String) {
    val theme = LocalOnyxTheme.current
    BasicText(
        OnyxLocalization[text],
        style = theme.title3.copy(fontWeight = FontWeight.Bold, color = theme.textColor),
    )
}

@Composable
internal fun GoalButton(label: String, filled: Boolean, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Box(
        Modifier
            .background(
                if (filled) theme.accent else theme.surfaceColor,
                RoundedCornerShape(OnyxSpace.FormCorner),
            )
            .onyxClickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            style = theme.body.copy(
                color = if (filled) theme.userText else theme.accentInk,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}

/** A card that waits on the person: what it is, why it waits, and its answers. */
@Composable
private fun WaitingCardRow(
    waiting: WaitingCard,
    working: Boolean,
    onApprove: () -> Unit,
    onAnswer: () -> Unit,
    onChanges: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val card = waiting.card
    val status = KanbanStatus.fromId(card.status)
    Column(
        Modifier
            .fillMaxWidth()
            .background(theme.warning.copy(alpha = 0.10f), RoundedCornerShape(OnyxSpace.TileCorner))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BasicText(
            card.title,
            style = theme.body.copy(color = theme.textColor, fontWeight = FontWeight.SemiBold),
            localize = false,
        )
        waiting.reason?.let { reason ->
            BasicText(
                reason,
                style = theme.footnote.copy(color = theme.secondaryText),
                localize = false,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (status) {
                KanbanStatus.BLOCKED -> {
                    GoalButton("Answer", filled = true, onClick = onAnswer)
                    GoalButton("Go Ahead", filled = false, onClick = onApprove)
                }
                else -> GoalButton(
                    if (status == KanbanStatus.REVIEW) "Approve" else "Start It",
                    filled = true,
                    onClick = onApprove,
                )
            }
            GoalButton("Ask for Changes", filled = false, onClick = onChanges)
        }
        if (working) {
            BasicText(
                OnyxLocalization["Working…"],
                style = theme.caption.copy(color = theme.secondaryText),
            )
        }
    }
}

/** Trail: what happened, in its order, with what is still to come standing open at the end. */
@Composable
private fun TrailLayout(state: GoalsUiState, goal: GoalReport, viewModel: GoalsViewModel) {
    val theme = LocalOnyxTheme.current
    val nodes = GoalTrail.build(goal, state.cards)
    if (nodes.isEmpty()) {
        BasicText(
            "Nothing yet — the plan and its first steps will stand here.",
            style = theme.footnote.copy(color = theme.secondaryText),
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        nodes.forEachIndexed { index, node ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(26.dp)
                            .background(
                                when {
                                    node.done -> theme.success
                                    node.kind == GoalTrailNode.Kind.YOURS -> theme.accent
                                    else -> theme.fill
                                },
                                RoundedCornerShape(50),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        OnyxIcon(
                            when {
                                node.done -> Symbols.Checkmark
                                node.kind == GoalTrailNode.Kind.YOURS -> Symbols.Person
                                node.kind == GoalTrailNode.Kind.CHECK_IN -> Symbols.Clock
                                else -> Symbols.Bolt
                            },
                            tint = if (node.done || node.kind == GoalTrailNode.Kind.YOURS) theme.userText else theme.secondaryText,
                            size = 13.dp,
                        )
                    }
                    if (index < nodes.lastIndex) {
                        Box(Modifier.size(width = 2.dp, height = 18.dp).background(theme.separator))
                    }
                }
                Column(
                    Modifier.weight(1f).padding(bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    BasicText(
                        node.title,
                        style = theme.body.copy(
                            color = if (node.done) theme.secondaryText else theme.textColor,
                            fontWeight = if (node.done) FontWeight.Normal else FontWeight.Medium,
                            textDecoration = if (node.done && node.kind != GoalTrailNode.Kind.CHECK_IN) TextDecoration.LineThrough else null,
                        ),
                        localize = false,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BasicText(
                            when (node.kind) {
                                GoalTrailNode.Kind.YOURS -> OnyxLocalization["You"]
                                GoalTrailNode.Kind.AGENT -> OnyxLocalization["Your agent"]
                                GoalTrailNode.Kind.CHECK_IN -> OnyxLocalization["Check-in"]
                            },
                            style = theme.caption.copy(color = theme.tertiaryText),
                        )
                        node.atMillis?.let { at ->
                            BasicText(
                                goalShortDay(at),
                                style = theme.caption.copy(color = theme.tertiaryText),
                                localize = false,
                            )
                        }
                        val stepIndex = node.stepIndex
                        if (!node.done && stepIndex != null && node.kind == GoalTrailNode.Kind.YOURS) {
                            BasicText(
                                "Done",
                                style = theme.footnote.copy(color = theme.accentInk, fontWeight = FontWeight.Bold),
                                modifier = Modifier.onyxClickable {
                                    viewModel.tick(goal, stepIndex, true)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** List: the plan's steps in their order, then the agent's other cards for this goal. */
@Composable
private fun ListLayout(state: GoalsUiState, goal: GoalReport, viewModel: GoalsViewModel) {
    val theme = LocalOnyxTheme.current
    val plan = state.plan
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (goal.steps.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GoalSectionTitle("The Plan")
                goal.steps.forEachIndexed { index, step ->
                    val card = step.cardId?.let { id -> state.cards.firstOrNull { it.id == id } }
                    StepRow(
                        title = step.title,
                        done = step.done,
                        yours = step.isYours,
                        statusWords = card?.let { KanbanStatus.fromId(it.status).label },
                        onTick = if (step.isYours) {
                            { viewModel.tick(goal, index, !step.done) }
                        } else null,
                    )
                }
            }
        }
        if (plan != null && plan.extra.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GoalSectionTitle("Also on the Board")
                for (card in plan.extra) {
                    StepRow(
                        title = card.title,
                        done = KanbanStatus.fromId(card.status) == KanbanStatus.DONE,
                        yours = false,
                        statusWords = KanbanStatus.fromId(card.status).label,
                        onTick = null,
                    )
                }
            }
        }
        if (goal.steps.isEmpty() && (plan == null || plan.extra.isEmpty())) {
            BasicText(
                "No plan yet — it stands here once your agent has made one.",
                style = theme.footnote.copy(color = theme.secondaryText),
            )
        }
    }
}

/** One step: its tick where it is the person's, its standing where it is the agent's. */
@Composable
internal fun StepRow(
    title: String,
    done: Boolean,
    yours: Boolean,
    statusWords: String?,
    onTick: (() -> Unit)?,
) {
    val theme = LocalOnyxTheme.current
    Row(
        Modifier
            .fillMaxWidth()
            .background(theme.surfaceColor, RoundedCornerShape(OnyxSpace.FieldCorner))
            .then(if (onTick != null) Modifier.onyxClickable { onTick() } else Modifier)
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Box(
            Modifier
                .size(24.dp)
                .background(
                    if (done) theme.success else Color.Transparent,
                    RoundedCornerShape(50),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (done) {
                OnyxIcon(Symbols.Checkmark, tint = theme.userText, size = 12.dp)
            } else {
                Box(
                    Modifier
                        .size(24.dp)
                        .background(theme.secondaryText.copy(alpha = 0.35f), RoundedCornerShape(50)),
                )
            }
        }
        BasicText(
            title,
            style = theme.body.copy(
                color = if (done) theme.secondaryText else theme.textColor,
                textDecoration = if (done) TextDecoration.LineThrough else null,
            ),
            modifier = Modifier.weight(1f),
            localize = false,
        )
        BasicText(
            when {
                yours -> OnyxLocalization["You"]
                statusWords != null -> statusWords
                else -> OnyxLocalization["Your agent"]
            },
            style = theme.caption.copy(color = theme.tertiaryText),
            localize = false,
        )
    }
}

/** This Week: what is due, and the person's steps still to do, each with its Done. */
@Composable
private fun WeekLayout(state: GoalsUiState, goal: GoalReport, viewModel: GoalsViewModel) {
    val theme = LocalOnyxTheme.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val due = listOfNotNull(
            goal.targetMillis?.let { "By ${goalDayWords(it)}" },
            (state.job?.nextRunAt ?: goal.nextRunMillis)?.let { "Next check-in ${goalShortDay(it)}" },
        )
        if (due.isNotEmpty()) {
            BasicText(
                due.joinToString(" · "),
                style = theme.footnote.copy(color = theme.secondaryText),
                localize = false,
            )
        }
        val yours = goal.steps.withIndex().filter { !it.value.done && it.value.isYours }
        if (yours.isNotEmpty()) {
            GoalSectionTitle("Yours to Do")
            for ((index, step) in yours) {
                StepRow(
                    title = step.title,
                    done = false,
                    yours = true,
                    statusWords = null,
                    onTick = { viewModel.tick(goal, index, true) },
                )
            }
        } else if (goal.steps.isNotEmpty()) {
            BasicText(
                "Nothing of yours outstanding.",
                style = theme.footnote.copy(color = theme.secondaryText),
            )
        }
    }
}

/** Who Does What: two lanes, the person's and the agent's. */
@Composable
private fun LanesLayout(
    state: GoalsUiState,
    goal: GoalReport,
    viewModel: GoalsViewModel,
    agentName: String?,
) {
    val theme = LocalOnyxTheme.current
    val plan = state.plan
    val agentCards = (plan?.let { it.open + it.done + it.extra } ?: emptyList())
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GoalSectionTitle("You")
            val yours = goal.steps.withIndex().filter { it.value.isYours }
            if (yours.isEmpty()) {
                BasicText(
                    "Nothing is yours on this one.",
                    style = theme.footnote.copy(color = theme.secondaryText),
                )
            }
            for ((index, step) in yours) {
                StepRow(
                    title = step.title,
                    done = step.done,
                    yours = true,
                    statusWords = null,
                    onTick = { viewModel.tick(goal, index, !step.done) },
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GoalSectionTitle(agentName ?: "Your Agent")
            val agentSteps = goal.steps.filter { !it.isYours }
            if (agentSteps.isEmpty() && agentCards.isEmpty()) {
                BasicText(
                    "Nothing is theirs on this one.",
                    style = theme.footnote.copy(color = theme.secondaryText),
                )
            }
            for (step in agentSteps) {
                val card = step.cardId?.let { id -> state.cards.firstOrNull { it.id == id } }
                StepRow(
                    title = step.title,
                    done = step.done,
                    yours = false,
                    statusWords = card?.let { KanbanStatus.fromId(it.status).label },
                    onTick = null,
                )
            }
            for (card in agentCards) {
                if (goal.steps.any { it.cardId == card.id }) continue
                StepRow(
                    title = card.title,
                    done = KanbanStatus.fromId(card.status) == KanbanStatus.DONE,
                    yours = false,
                    statusWords = KanbanStatus.fromId(card.status).label,
                    onTick = null,
                )
            }
        }
    }
}

/** Check-in Log: every check-in and note, newest first. */
@Composable
private fun LogLayout(goal: GoalReport) {
    val theme = LocalOnyxTheme.current
    val entries = GoalLog.entries(goal)
    if (entries.isEmpty()) {
        BasicText(
            "No check-ins yet — the first one will stand here.",
            style = theme.footnote.copy(color = theme.secondaryText),
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (entry in entries) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(theme.surfaceColor, RoundedCornerShape(OnyxSpace.FieldCorner))
                    .padding(13.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    OnyxIcon(
                        if (entry.isNote) Symbols.Person else Symbols.Clock,
                        tint = theme.secondaryText,
                        size = 12.dp,
                    )
                    BasicText(
                        if (entry.isNote) OnyxLocalization["You"] else OnyxLocalization["Check-in"],
                        style = theme.caption.copy(color = theme.secondaryText, fontWeight = FontWeight.SemiBold),
                    )
                    entry.atMillis?.let { at ->
                        BasicText(
                            goalShortDay(at),
                            style = theme.caption.copy(color = theme.tertiaryText),
                            localize = false,
                        )
                    }
                }
                entry.question?.let { question ->
                    BasicText(
                        question,
                        style = theme.footnote.copy(color = theme.tertiaryText),
                        localize = false,
                    )
                }
                BasicText(
                    entry.headline,
                    style = theme.body.copy(color = theme.textColor),
                    localize = false,
                )
                entry.body?.let { body ->
                    BasicText(
                        body,
                        style = theme.footnote.copy(color = theme.secondaryText),
                        localize = false,
                    )
                }
            }
        }
    }
}
