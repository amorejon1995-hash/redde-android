package com.onyx.app.ui.briefings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.AgentBriefing
import com.onyx.app.data.model.JobNoticeChoice
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.OnyxPageHeader
import com.onyx.app.ui.design.onyxPage
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/**
 * **Every briefing kept, by its job** (`BriefingsList`): each job's runs together,
 * a job's runs taken away from its row, and the jobs told not to reach the person
 * at the bottom, to be shown again.
 */
@Composable
fun BriefingsListScreen(
    viewModel: BriefingsViewModel,
    briefings: List<AgentBriefing>,
    onOpen: (AgentBriefing) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val theme = LocalOnyxTheme.current
    var confirmingJob by remember { mutableStateOf<String?>(null) }
    val groups = remember(briefings) { AgentBriefing.byJob(briefings) }
    val hidden = remember(briefings, groups) {
        groups.filter { viewModel.notice(it.briefing) == JobNoticeChoice.HIDDEN }
    }
    val shown = groups.filter { it !in hidden }

    Column(Modifier.fillMaxSize().onyxPage(theme)) {
        if (onBack != null) {
            OnyxPageHeader(title = OnyxLocalization["Briefings"], onBack = onBack)
        }
        if (briefings.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                OnyxIcon(Symbols.Tray, tint = theme.tertiaryText, size = 34.dp)
                BasicText(
                    OnyxLocalization["No briefings yet"],
                    style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.textColor),
                    modifier = Modifier.padding(top = 12.dp),
                )
                BasicText(
                    OnyxLocalization["When your agent sums up your day, or a scheduled job runs, its briefing lands here and stays for a week."],
                    style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            return
        }

        LazyColumn(Modifier.fillMaxSize()) {
            items(shown, key = { it.jobKey }) { group ->
                val newest = group.briefing
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        BriefingRow(
                            briefing = newest,
                            runs = group.runs,
                            quiet = viewModel.notice(newest) == JobNoticeChoice.DRAWER_ONLY,
                            onOpen = { onOpen(newest) },
                        )
                    }
                    if (confirmingJob == group.jobKey) {
                        Row(
                            modifier = Modifier.padding(end = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            BasicText(
                                OnyxLocalization["Delete"],
                                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = theme.warning),
                                modifier = Modifier.onyxClickable {
                                    confirmingJob = null
                                    viewModel.removeJob(newest)
                                },
                            )
                            BasicText(
                                OnyxLocalization["Keep"],
                                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                                modifier = Modifier.onyxClickable { confirmingJob = null },
                            )
                        }
                    } else {
                        OnyxIcon(
                            Symbols.Trash,
                            tint = theme.tertiaryText,
                            size = 16.dp,
                            modifier = Modifier
                                .padding(end = 14.dp)
                                .onyxClickable { confirmingJob = group.jobKey },
                        )
                    }
                }
            }
            if (hidden.isNotEmpty()) {
                item(key = "hidden-head") {
                    BasicText(
                        OnyxLocalization["Hidden Jobs"],
                        style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
                items(hidden, key = { "hidden-" + it.jobKey }) { group ->
                    val newest = group.briefing
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(11.dp),
                    ) {
                        OnyxIcon(Symbols.BellSlash, tint = theme.tertiaryText, size = 17.dp)
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                newest.heading,
                                style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.textColor),
                            )
                            BasicText(
                                newest.kindName() + " · " + briefingWhen(newest.at),
                                style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                            )
                        }
                        BasicText(
                            OnyxLocalization["Show Again"],
                            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.accentInk),
                            modifier = Modifier.onyxClickable { viewModel.showAgain(group.jobKey) },
                        )
                    }
                }
            }
        }
    }
}
