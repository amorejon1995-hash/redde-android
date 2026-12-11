package com.onyx.app.ui.memory

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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
import com.onyx.app.data.model.ForgetTopic
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxPageHeader
import com.onyx.app.ui.design.OnyxSpace
import com.onyx.app.ui.design.OnyxSwitch
import com.onyx.app.ui.design.OnyxTextField
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.design.onyxPage
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/**
 * **Forget a Topic** (R6): name a topic and see what every agent keeps about
 * it — its standing notes (USER.md), its memory (MEMORY.md), and the facts the
 * memory search keeps — each line picked or left, then forgotten word for
 * word. Blocking the topic too keeps the agents from writing it down again.
 */
@Composable
fun ForgetTopicScreen(
    viewModel: ForgetTopicViewModel,
    onBack: (() -> Unit)?,
) {
    val theme = LocalOnyxTheme.current
    val state by viewModel.state.collectAsState()
    var topic by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onyxPage(theme)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (onBack != null) {
            OnyxPageHeader(title = OnyxLocalization["Forget a Topic"], onBack = onBack)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                .background(theme.surfaceColor)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                OnyxTextField(
                    value = topic,
                    onValueChange = { topic = it },
                    placeholder = OnyxLocalization["A topic: a person, a place, a thing…"],
                )
            }
            BasicText(
                OnyxLocalization["Find"],
                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.accent),
                modifier = Modifier.onyxClickable { viewModel.find(topic) },
            )
        }
        state.result?.let { (removed, missed, blocked) ->
            BasicText(
                buildString {
                    append(OnyxLocalization["Forgot"])
                    append(" $removed ")
                    append(if (removed == 1) OnyxLocalization["line."] else OnyxLocalization["lines."])
                    if (missed > 0) append(" $missed " + OnyxLocalization["had already changed."])
                    if (blocked) append(" " + OnyxLocalization["The topic is blocked: your agents won't write it down again."])
                },
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
        }
        when {
            state.searching -> BasicText(
                OnyxLocalization["Looking through what your agents keep…"],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
            state.unreachable -> BasicText(
                OnyxLocalization["Your Hermes didn't answer. Check the connection and try again."],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
            state.tooOld -> BasicText(
                OnyxLocalization["This server can't search its memory yet — its Redde plugin is older than 1.59."],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
            state.found != null -> {
                val found = state.found!!
                if (found.isEmpty) {
                    BasicText(
                        OnyxLocalization["Nothing is kept about that."],
                        style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
                    )
                } else {
                    found.agents.forEach { agent ->
                        AgentLines(agent, state.unpicked, onToggle = viewModel::toggle)
                    }
                    if (found.facts.isNotEmpty()) {
                        SectionTitle("Facts")
                        found.facts.forEach { fact ->
                            PickLine(
                                text = fact,
                                picked = "fact|$fact" !in state.unpicked,
                                onToggle = { viewModel.toggle("fact|$fact") },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            BasicText(
                                OnyxLocalization["Also stop writing about this"],
                                style = TextStyle(fontSize = 15.sp, color = theme.primaryText),
                            )
                            BasicText(
                                OnyxLocalization["Your agents won't write the topic down again."],
                                style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                            )
                        }
                        OnyxSwitch(checked = state.block, onCheckedChange = viewModel::setBlock)
                    }
                    BasicText(
                        if (state.forgetting) OnyxLocalization["Forgetting…"] else OnyxLocalization["Forget the picked lines"],
                        style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.error),
                        modifier = Modifier.onyxClickable { if (!state.forgetting) viewModel.forget() },
                    )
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
private fun AgentLines(
    agent: ForgetTopic.Agent,
    unpicked: Set<String>,
    onToggle: (String) -> Unit,
) {
    SectionTitle(agent.name)
    agent.user.forEach { line ->
        val key = ForgetTopicViewModel.key(agent, "user", line)
        PickLine(line, picked = key !in unpicked, onToggle = { onToggle(key) })
    }
    agent.memory.forEach { line ->
        val key = ForgetTopicViewModel.key(agent, "memory", line)
        PickLine(line, picked = key !in unpicked, onToggle = { onToggle(key) })
    }
}

@Composable
private fun PickLine(text: String, picked: Boolean, onToggle: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(OnyxSpace.FormCorner))
            .background(theme.surfaceColor)
            .onyxClickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(OnyxSpace.ControlCorner))
                .background(if (picked) theme.accent else theme.fill),
        )
        BasicText(
            text,
            style = TextStyle(
                fontSize = 15.sp,
                color = if (picked) theme.primaryText else theme.secondaryText,
            ),
            modifier = Modifier.weight(1f),
        )
    }
}
