package com.onyx.app.ui.waiting

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.Waiting
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.OnyxPageHeader
import com.onyx.app.ui.design.OnyxSpace
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.design.onyxPage
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/** How long something has waited, for the drawer and this page: "4 min. ago". */
fun waitingAge(sinceMillis: Long, now: Long = System.currentTimeMillis()): String =
    DateUtils.getRelativeTimeSpanString(
        minOf(sinceMillis, now), now, DateUtils.MINUTE_IN_MILLIS,
    ).toString()

/**
 * **Waiting on you** (R6, the reference's drawer section as a page): every
 * conversation's open ask first — a tap opens that conversation, where its
 * card is — then what each bot waits for, a tap opening its chat and saying
 * its word. A bot wait can be put away with ✕, on this device only. The list
 * is re-read while it stands open, as the reference re-reads its drawer.
 */
@Composable
fun WaitingScreen(
    viewModel: WaitingViewModel,
    onOpenAsk: (Waiting.Ask) -> Unit,
    onOpenWait: (Waiting.BotWait) -> Unit,
    onBack: (() -> Unit)?,
) {
    val theme = LocalOnyxTheme.current
    val state by viewModel.state.collectAsState()

    LaunchedEffect(Unit) { viewModel.load() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onyxPage(theme)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (onBack != null) {
            OnyxPageHeader(title = OnyxLocalization["Waiting on You"], onBack = onBack)
        }
        when {
            state.loading && state.listing == null -> BasicText(
                OnyxLocalization["Reading your Hermes…"],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
            state.unreachable -> BasicText(
                OnyxLocalization["Your Hermes didn't answer. Check the connection and try again."],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
            state.tooOld -> BasicText(
                OnyxLocalization["This server can't say what waits yet — its Redde plugin is older than 1.60."],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
            state.count == 0 -> BasicText(
                OnyxLocalization["Nothing is waiting on you."],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
            else -> {
                state.asks?.forEach { ask ->
                    AskRow(
                        ask,
                        answering = ask.id in state.answering,
                        note = state.answerNotes[ask.id],
                        onOpen = { onOpenAsk(ask) },
                        onAnswer = { approve -> viewModel.answer(ask, approve) },
                    )
                }
                if (state.asks == null && state.waits.isNotEmpty()) {
                    BasicText(
                        OnyxLocalization["This server can list what its bots wait for, but not its conversations' asks."],
                        style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                    )
                }
                state.waits.forEach { wait ->
                    BotWaitRow(wait, onOpen = { onOpenWait(wait) }, onDismiss = { viewModel.dismiss(wait) })
                }
            }
        }
    }
}

@Composable
private fun AskRow(
    ask: Waiting.Ask,
    answering: Boolean = false,
    note: String? = null,
    onOpen: () -> Unit,
    onAnswer: (Boolean) -> Unit = {},
) {
    val theme = LocalOnyxTheme.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(OnyxSpace.FormCorner))
            .background(theme.surfaceColor)
            .onyxClickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText(
                ask.title ?: ask.profile ?: OnyxLocalization["A conversation"],
                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.primaryText),
                modifier = Modifier.weight(1f),
            )
            BasicText(
                waitingAge(ask.since * 1000),
                style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
            )
        }
        if (ask.showsCommand) {
            BasicText(
                ask.text,
                style = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = theme.primaryText),
            )
        } else {
            BasicText(
                ask.what(),
                style = TextStyle(fontSize = 15.sp, color = theme.primaryText),
            )
        }
        if (note != null) {
            BasicText(
                note,
                style = TextStyle(fontSize = 12.sp, color = theme.warning),
            )
        }
        if (ask.kind == Waiting.Ask.Kind.APPROVAL) {
            // **The answer lives on the card itself (1.3.122, #37).** An approval
            // is answered here — Approve / Deny, the pair the gateway offers —
            // whatever session it waits in, listed as a conversation or not.
            // Opening the conversation stays as the card's tap, for the waits
            // whose answer needs the thread (and as the fallback when the
            // digest no longer matches what the session waits on).
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                AnswerPill(
                    label = if (answering) "Answering…" else "Approve",
                    enabled = !answering,
                    onClick = { onAnswer(true) },
                )
                AnswerPill(
                    label = "Deny",
                    enabled = !answering,
                    onClick = { onAnswer(false) },
                )
            }
        } else {
            Pill(if (ask.kind == Waiting.Ask.Kind.QUESTION) "Answer" else "Take a Look")
        }
    }
}

@Composable
private fun AnswerPill(label: String, enabled: Boolean, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    BasicText(
        OnyxLocalization[label],
        style = TextStyle(
            // 12 sp: the meta body — the same size this file's own Pill uses.
            // (13 sp was off the socle scale; OnyxBaseLockTest holds the six.)
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) theme.accent else theme.secondaryText,
        ),
        modifier = if (enabled) Modifier.onyxClickable(onClick = onClick) else Modifier,
    )
}

@Composable
private fun BotWaitRow(wait: Waiting.BotWait, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(OnyxSpace.FormCorner))
            .background(theme.surfaceColor)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText(
                wait.title,
                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.primaryText),
                modifier = Modifier.weight(1f),
            )
            BasicText(
                waitingAge(wait.at * 1000),
                style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
            )
            OnyxIcon(
                Symbols.Xmark, tint = theme.secondaryText, size = 14.dp,
                modifier = Modifier.onyxClickable(onClick = onDismiss),
            )
        }
        if (wait.detail.isNotEmpty()) {
            BasicText(wait.detail, style = TextStyle(fontSize = 15.sp, color = theme.secondaryText))
        }
        Row(modifier = Modifier.onyxClickable(onClick = onOpen)) { Pill("Take a Look") }
    }
}

@Composable
private fun Pill(label: String) {
    val theme = LocalOnyxTheme.current
    BasicText(
        OnyxLocalization[label],
        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.accent),
    )
}

/**
 * The drawer's own line for what waits (the reference's section head): how
 * much waits, and the first of it. A tap opens the Waiting page.
 */
@Composable
fun WaitingLine(count: Int, first: String?, onOpen: () -> Unit) {
    if (count <= 0) return
    val theme = LocalOnyxTheme.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onyxClickable(onClick = onOpen)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        BasicText(
            "${OnyxLocalization["Waiting on You"]} · $count",
            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.accent),
        )
        if (!first.isNullOrEmpty()) {
            BasicText(
                first,
                style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
            )
        }
    }
}
