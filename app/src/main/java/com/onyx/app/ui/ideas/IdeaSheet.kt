package com.onyx.app.ui.ideas

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.AgentIdea
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.briefings.briefingWhen
import com.onyx.app.ui.design.BotAvatar
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/**
 * **An idea in full** (`IdeaDetail` in the reference): who offered it and when,
 * every word of it, the message Do It sends that agent — shown before anything is
 * decided, as the person asked — and Do It, Not Now, Done and Later, with More or
 * Fewer Like This and Don't Suggest This in its actions.
 */
@Composable
fun IdeaSheet(
    viewModel: IdeasViewModel,
    idea: AgentIdea,
    onClose: () -> Unit,
    onTake: (AgentIdea) -> Unit,
) {
    val theme = LocalOnyxTheme.current
    var laterOpen by remember(idea.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BotAvatar(name = idea.agent, size = 34.dp, blinks = false)
            Column(Modifier.weight(1f)) {
                BasicText(
                    idea.agent,
                    style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.textColor),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    OnyxLocalization["has an idea"] + " · " + briefingWhen(idea.at),
                    style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                )
            }
            OnyxIcon(Symbols.Lightbulb, tint = theme.secondaryText, size = 18.dp)
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .padding(2.dp)
                    .onyxClickable(onClick = onClose)
                    .padding(6.dp),
                contentAlignment = Alignment.Center,
            ) {
                OnyxIcon(Symbols.ChevronDown, tint = theme.secondaryText, size = 18.dp)
            }
        }

        BasicText(
            idea.title,
            style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = theme.textColor),
        )
        idea.why?.takeIf { it.isNotEmpty() }?.let { why ->
            BasicText(
                why,
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BasicText(
                OnyxLocalization.format(
                    "Do It sends %1\$s this",
                    idea.agent.ifEmpty { OnyxLocalization["Your agent"] },
                ).uppercase(),
                style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
            )
            BasicText(
                idea.request,
                style = TextStyle(fontSize = 15.sp, color = theme.textColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(theme.fill)
                    .padding(14.dp),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            IdeaSheetAction(OnyxLocalization["Later…"]) { laterOpen = true }
            IdeaSheetAction(OnyxLocalization["More Like This"]) { viewModel.said(idea, true) }
            IdeaSheetAction(OnyxLocalization["Fewer Like This"]) { viewModel.said(idea, false) }
            IdeaSheetAction(OnyxLocalization["Don't Suggest This"], warning = true) { viewModel.block(idea) }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IdeaSheetButton(OnyxLocalization["Not Now"], theme.warning, Modifier.weight(1f)) {
                viewModel.putAway(idea)
            }
            IdeaSheetButton(OnyxLocalization["Done"], theme.accentInk, Modifier.weight(1f)) {
                viewModel.putAway(idea)
            }
            IdeaSheetButton(OnyxLocalization["Do It"], theme.success, Modifier.weight(1.2f)) {
                onTake(idea)
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    if (laterOpen) {
        IdeaLaterSheet(
            onDismiss = { laterOpen = false },
            onPick = { until ->
                laterOpen = false
                viewModel.later(idea, until)
            },
        )
    }
}

@Composable
private fun IdeaSheetAction(label: String, warning: Boolean = false, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onyxClickable(onClick = onClick)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            label,
            style = TextStyle(
                fontSize = 15.sp, fontWeight = FontWeight.Medium,
                color = if (warning) theme.warning else theme.accentInk,
            ),
        )
    }
}

@Composable
private fun IdeaSheetButton(label: String, tint: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(theme.fill)
            .onyxClickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = tint),
        )
    }
}
