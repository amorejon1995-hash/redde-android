package com.onyx.app.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.MailMessage
import com.onyx.app.data.model.MailThread
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxPageHeader
import com.onyx.app.ui.design.OnyxSpace
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.design.onyxPage
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * **The Inbox** (R8, 1.3.127): the piles as tabs with their counts, the threads of
 * the pile shown, and one email whole — read and acted on through the plugin, as
 * the reference's inbox does. A reply is not composed here: « Reply with Agent »
 * asks the agent in the chat to draft it, and the draft comes back on a review
 * card, where it is read, edited and sent by its hash.
 */
@Composable
fun InboxScreen(
    viewModel: InboxViewModel,
    onReplyWithAgent: (MailMessage) -> Unit,
    onBack: (() -> Unit)?,
) {
    val theme = LocalOnyxTheme.current
    val state by viewModel.state.collectAsState()

    LaunchedEffect(Unit) { viewModel.load() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onyxPage(theme)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        if (onBack != null) {
            OnyxPageHeader(title = OnyxLocalization["Inbox"], onBack = onBack)
        }
        val open = state.open
        if (open != null) {
            MessageView(
                message = open,
                onBack = { viewModel.closeMessage() },
                onAct = { action -> viewModel.act(action, listOf(open.asThread())) },
                onReplyWithAgent = { onReplyWithAgent(open) },
            )
            return@Column
        }
        when {
            state.loading && state.status == null -> BasicText(
                OnyxLocalization["Reading your mail…"],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
            state.problem != null -> BasicText(
                state.problem!!,
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
            state.status == null -> Unit
            state.status!!.usableAccounts.isEmpty() -> {
                BasicText(
                    OnyxLocalization["No mailbox can be read yet."],
                    style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.primaryText),
                )
                state.status!!.accounts.forEach { account ->
                    BasicText(
                        (account.address ?: account.name) +
                            (account.problem?.let { " — $it" } ?: ""),
                        style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                    )
                }
            }
            else -> {
                val status = state.status!!
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    status.offered { status.count(it) }.forEach { pile ->
                        val count = status.count(pile)
                        PileChip(
                            label = OnyxLocalization[status.tabOf(pile)] + if (count > 0) " $count" else "",
                            selected = pile == state.pile,
                            onClick = { viewModel.select(pile) },
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.threads.isEmpty()) {
                        BasicText(
                            OnyxLocalization["Nothing here."],
                            style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
                        )
                    }
                    state.threads.forEach { thread ->
                        ThreadRow(thread = thread, onOpen = { viewModel.open(thread) })
                    }
                    if (state.more) {
                        BasicText(
                            OnyxLocalization["Show more"],
                            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.accent),
                            modifier = Modifier
                                .onyxClickable { viewModel.loadMore() }
                                .padding(vertical = 8.dp),
                        )
                    }
                }
            }
        }
        if (state.notice != null) {
            BasicText(
                state.notice!!,
                style = TextStyle(fontSize = 12.sp, color = theme.error),
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (state.undoLog != null) {
            BasicText(
                OnyxLocalization["Undo"],
                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.accent),
                modifier = Modifier
                    .onyxClickable { viewModel.undo() }
                    .padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun PileChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    BasicText(
        label,
        style = TextStyle(
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) theme.primaryText else theme.secondaryText,
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) theme.fill else theme.surfaceColor)
            .onyxClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun ThreadRow(thread: MailThread, onOpen: () -> Unit) {
    val theme = LocalOnyxTheme.current
    val zone = ZoneId.systemDefault()
    val whenText = thread.date?.let { epoch ->
        Instant.ofEpochSecond(epoch).atZone(zone)
            .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))
    } ?: ""
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(OnyxSpace.FormCorner))
            .background(theme.surfaceColor)
            .onyxClickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText(
                thread.from ?: thread.address ?: "",
                style = TextStyle(
                    fontSize = 15.sp,
                    fontWeight = if (thread.unread) FontWeight.SemiBold else FontWeight.Normal,
                    color = theme.primaryText,
                ),
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            BasicText(
                (if (thread.flagged) "★ " else "") + whenText,
                style = TextStyle(fontSize = 11.sp, color = theme.secondaryText),
            )
        }
        BasicText(
            thread.subject ?: "",
            style = TextStyle(
                fontSize = 15.sp,
                fontWeight = if (thread.unread) FontWeight.SemiBold else FontWeight.Normal,
                color = theme.primaryText,
            ),
            maxLines = 1,
        )
        val snippet = thread.summary ?: thread.snippet
        if (!snippet.isNullOrEmpty()) {
            BasicText(
                snippet,
                style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun MessageView(
    message: MailMessage,
    onBack: () -> Unit,
    onAct: (String) -> Unit,
    onReplyWithAgent: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val zone = ZoneId.systemDefault()
    Column(modifier = Modifier.fillMaxSize()) {
        BasicText(
            OnyxLocalization["Back"],
            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.accent),
            modifier = Modifier
                .onyxClickable(onClick = onBack)
                .padding(vertical = 8.dp),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicText(
                message.subject ?: "",
                style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.primaryText),
            )
            val formattedDate = message.date?.let { epoch ->
                Instant.ofEpochSecond(epoch).atZone(zone)
                    .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
            }
            BasicText(
                listOfNotNull((message.from ?: message.address)?.takeIf { it.isNotBlank() }, formattedDate)
                    .joinToString(" · "),
                style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
            )
            if (message.attachments.isNotEmpty()) {
                BasicText(
                    message.attachments.joinToString(", ") { it.name },
                    style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                )
            }
            val body = message.text?.takeIf { it.isNotBlank() }
                ?: message.html?.replace(Regex("<[^>]+>"), " ")?.replace(Regex("\\s+"), " ")?.trim()
                ?: ""
            BasicText(
                body,
                style = TextStyle(fontSize = 15.sp, color = theme.primaryText),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ActionLabel(OnyxLocalization["Reply with Agent"], onReplyWithAgent)
            ActionLabel(OnyxLocalization["Archive"]) { onAct("archive") }
            ActionLabel(OnyxLocalization["Delete"]) { onAct("trash") }
            ActionLabel(if (message.id.isNotEmpty()) OnyxLocalization["Flag"] else "") { onAct("flag") }
        }
    }
}

@Composable
private fun ActionLabel(text: String, onClick: () -> Unit) {
    if (text.isEmpty()) return
    val theme = LocalOnyxTheme.current
    BasicText(
        text,
        style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.accent),
        modifier = Modifier.onyxClickable(onClick = onClick),
    )
}

/** A read message stands in for its thread where an act names threads. */
private fun MailMessage.asThread(): MailThread = MailThread(
    id = id,
    thread = null,
    from = from,
    address = address,
    subject = subject,
    snippet = null,
    date = date ?: 0L,
    unread = false,
    bucket = null,
    summary = null,
    hasAttachments = attachments.isNotEmpty(),
    canUnsubscribe = canUnsubscribe,
    receipt = false,
    flagged = false,
)
