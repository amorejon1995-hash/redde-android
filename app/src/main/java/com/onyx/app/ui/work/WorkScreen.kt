package com.onyx.app.ui.work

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
import com.onyx.app.data.model.WorkStreams
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxPageHeader
import com.onyx.app.ui.design.OnyxSpace
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.design.onyxPage
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/**
 * **Work** (R6, one of the four places): what the person asked a bot to do —
 * **Planned** (running, or waiting on them), the **Board** (the Kanban, one
 * tap away), and **Made** (what was made, last first). A stream that waits on
 * an approval run by the API is answered here; any other opens its own chat,
 * where its card is. Stop ends a stream that is still going.
 */
@Composable
fun WorkScreen(
    viewModel: WorkViewModel,
    onOpenBoard: () -> Unit,
    onOpenStream: (WorkStreams.Stream) -> Unit,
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
            OnyxPageHeader(title = OnyxLocalization["Work"], onBack = onBack)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                .background(theme.surfaceColor)
                .onyxClickable(onClick = onOpenBoard)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                OnyxLocalization["Board"],
                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.primaryText),
                modifier = Modifier.weight(1f),
            )
            BasicText("›", style = TextStyle(fontSize = 15.sp, color = theme.secondaryText))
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
                OnyxLocalization["This server can't list work yet — its Redde plugin is older than 1.54."],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
            else -> {
                val listing = state.listing
                if (listing != null) {
                    SectionTitle("Planned")
                    if (listing.planned.isEmpty()) {
                        EmptyLine("Nothing is planned right now.")
                    } else {
                        listing.planned.forEach { stream ->
                            StreamRow(
                                stream = stream,
                                onOpen = { onOpenStream(stream) },
                                onStop = { viewModel.stop(stream) },
                                onAnswer = { choice -> viewModel.answer(stream, choice) },
                            )
                        }
                    }
                    SectionTitle("Made")
                    if (listing.made.isEmpty()) {
                        EmptyLine("Nothing has been made yet.")
                    } else {
                        listing.made.forEach { stream ->
                            StreamRow(
                                stream = stream,
                                onOpen = { onOpenStream(stream) },
                                onStop = null,
                                onAnswer = { choice -> viewModel.answer(stream, choice) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    val theme = LocalOnyxTheme.current
    BasicText(
        OnyxLocalization[text],
        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
    )
}

@Composable
private fun EmptyLine(text: String) {
    val theme = LocalOnyxTheme.current
    BasicText(
        OnyxLocalization[text],
        style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
    )
}

@Composable
private fun StreamRow(
    stream: WorkStreams.Stream,
    onOpen: () -> Unit,
    onStop: (() -> Unit)?,
    onAnswer: (String) -> Unit,
) {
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
                stream.id,
                style = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = theme.secondaryText),
            )
            BasicText(
                stream.title,
                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.primaryText),
                modifier = Modifier.weight(1f),
            )
            BasicText(
                stream.status.replace('_', ' '),
                style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
            )
        }
        if (stream.needsAnswer) {
            BasicText(
                stream.asked.orEmpty(),
                style = TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = theme.primaryText),
            )
            if (stream.viaAPI) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Action("Approve") { onAnswer("once") }
                    Action("Deny") { onAnswer("deny") }
                }
            } else {
                Row(modifier = Modifier.onyxClickable(onClick = onOpen)) { Action("Answer") {} }
            }
        } else if (stream.last.isNotEmpty()) {
            BasicText(
                stream.last,
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
                maxLines = 4,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (stream.planned) {
                Row(modifier = Modifier.onyxClickable(onClick = onOpen)) { Action("Open") {} }
                if (onStop != null) Action("Stop", onStop)
            } else {
                Row(modifier = Modifier.onyxClickable(onClick = onOpen)) { Action("Open") {} }
            }
        }
    }
}

@Composable
private fun Action(label: String, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    BasicText(
        OnyxLocalization[label],
        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.accent),
        modifier = Modifier.onyxClickable(onClick = onClick),
    )
}
