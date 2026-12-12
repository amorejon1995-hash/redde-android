package com.onyx.app.ui.proactive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.KeptFacts
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.OnyxPageHeader
import com.onyx.app.ui.design.OnyxSpace
import com.onyx.app.ui.design.OnyxTextField
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.design.onyxPage
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/**
 * **Things to Keep in Mind** (Settings › Your Day): what's always true for the
 * person, said once, kept on their Hermes for every agent. Heads-Ups, Morning
 * Ideas and the Week Ahead check each one against the days around every event,
 * and tell them when something is missing or runs out.
 */
@Composable
fun KeepInMindScreen(
    viewModel: ProactiveViewModel,
    onBack: (() -> Unit)? = null,
) {
    val theme = LocalOnyxTheme.current
    val state by viewModel.state.collectAsState()
    var draft by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { viewModel.loadFacts() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onyxPage(theme)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (onBack != null) {
            OnyxPageHeader(title = OnyxLocalization["Things to Keep in Mind"], onBack = onBack)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            (state.facts ?: emptyList()).forEach { fact ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                        .background(theme.surfaceColor)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BasicText(
                        fact,
                        style = TextStyle(fontSize = 15.sp, color = theme.textColor),
                        modifier = Modifier.weight(1f),
                    )
                    OnyxIcon(
                        Symbols.Xmark, tint = theme.tertiaryText, size = 13.dp,
                        modifier = Modifier.onyxClickable { viewModel.removeFact(fact) }.padding(4.dp),
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    OnyxTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = OnyxLocalization["Driving into France, I need 3-day car insurance"],
                        singleLine = false,
                    )
                }
                BasicText(
                    OnyxLocalization["Add"],
                    style = TextStyle(
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        color = if (draft.trim().length >= KeptFacts.MIN_LENGTH && !state.factsWorking) {
                            theme.accentInk
                        } else {
                            theme.tertiaryText
                        },
                    ),
                    modifier = Modifier.onyxClickable(
                        enabled = draft.trim().length >= KeptFacts.MIN_LENGTH && !state.factsWorking,
                    ) {
                        viewModel.addFact(draft)
                        draft = ""
                    },
                )
            }
            BasicText(
                OnyxLocalization["What's always true for you, said once. Heads-Ups, Morning Ideas and the Week Ahead check each one against the days around every event, and tell you when something is missing or runs out: a policy that ends before you're back, a booking you haven't made. Your agents add to this list when you tell them something like it. Kept on your Hermes, for all your agents."],
                style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
            )
            if (state.factsLoaded && state.facts == null) {
                BasicText(
                    OnyxLocalization["Your Hermes can't say. Things to Keep in Mind takes the Redde plugin 1.36."],
                    style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
                )
            }
            state.factsProblem?.let { problem ->
                BasicText(problem, style = TextStyle(fontSize = 12.sp, color = theme.warning))
            }
        }
    }
}

/**
 * **Agents Bring Up** (Settings › Your Day, its first section): one dial for
 * what every agent brings up on its own, kept on the server, so every device
 * shows the same. What the person asked for always comes.
 */
@Composable
fun AgentsBringUpSection(viewModel: ProactiveViewModel) {
    val theme = LocalOnyxTheme.current
    val state by viewModel.state.collectAsState()

    LaunchedEffect(Unit) { viewModel.loadDial() }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText(
            OnyxLocalization["Agents Bring Up"],
            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                .background(theme.surfaceColor)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            com.onyx.app.data.model.ProactiveLevel.entries.forEach { level ->
                val picked = (state.dial ?: com.onyx.app.data.model.ProactiveLevel.NORMAL) == level
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(if (picked) theme.accent else theme.fill)
                        .onyxClickable(enabled = state.dial != null && !state.dialSaving) {
                            viewModel.chooseDial(level)
                        }
                        .padding(horizontal = 6.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        OnyxLocalization[level.title],
                        style = TextStyle(
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            color = if (picked) androidx.compose.ui.graphics.Color.White else theme.secondaryText,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
        BasicText(
            when (state.dialRead) {
                ProactiveViewModel.DialRead.LEVEL -> (state.dial?.about ?: "") +
                    " " + OnyxLocalization["What you ask for always comes: replies, reminders, briefings, Heads-Ups and watches."]
                ProactiveViewModel.DialRead.TOO_OLD ->
                    OnyxLocalization["Agents Bring Up takes the Redde plugin 1.58: update it in Settings › Redde Plugin."]
                ProactiveViewModel.DialRead.UNREACHABLE ->
                    OnyxLocalization["Couldn't reach your Hermes. Try again in a moment."]
                ProactiveViewModel.DialRead.LOADING ->
                    OnyxLocalization["How much your agents bring up on their own."]
            },
            style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
        )
        // A change that did not take says so here, in words (1.3.119, #20) —
        // the dial no longer just snaps back.
        state.dialProblem?.let { problem ->
            BasicText(
                OnyxLocalization[problem],
                style = TextStyle(fontSize = 12.sp, color = theme.warning),
            )
        }
    }
}
