package com.onyx.app.ui.sidebar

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.GoalReport
import com.onyx.app.data.model.TodayList
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxPageHeader
import com.onyx.app.ui.design.OnyxSpace
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.design.tapLabel
import com.onyx.app.ui.design.onyxPage
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/**
 * **The Lists place** (R6): every list the Hermes keeps, one row each — the
 * index the four places open. (The drawer's own tiles stay as they were; this
 * is the place's page, as the reference's Lists is.)
 */
@Composable
fun ListsIndexScreen(
    lists: List<TodayList>,
    onOpenList: (TodayList) -> Unit,
    onBack: (() -> Unit)?,
) {
    val theme = LocalOnyxTheme.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .onyxPage(theme)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onBack != null) {
            OnyxPageHeader(title = OnyxLocalization["Lists"], onBack = onBack)
        }
        if (lists.isEmpty()) {
            BasicText(
                OnyxLocalization["No lists yet. Ask your agent to start one."],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
        }
        lists.forEach { list ->
            PlaceRow(
                title = (list.emoji?.let { "$it " } ?: "") + list.title,
                detail = list.kind?.label ?: "",
                onOpen = { onOpenList(list) },
            )
        }
    }
}

/** **The Goals place** (R6): every goal, with how far along it is. */
@Composable
fun GoalsIndexScreen(
    goals: List<GoalReport>,
    onOpenGoal: (GoalReport) -> Unit,
    onBack: (() -> Unit)?,
) {
    val theme = LocalOnyxTheme.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .onyxPage(theme)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onBack != null) {
            OnyxPageHeader(title = OnyxLocalization["Goals"], onBack = onBack)
        }
        if (goals.isEmpty()) {
            BasicText(
                OnyxLocalization["No goals yet. Name something you want to get done, in any chat."],
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
        }
        goals.forEach { goal ->
            val done = goal.steps.count { it.done }
            PlaceRow(
                title = goal.title,
                detail = if (goal.steps.isEmpty()) "" else "$done of ${goal.steps.size}",
                onOpen = { onOpenGoal(goal) },
            )
        }
    }
}

@Composable
private fun PlaceRow(title: String, detail: String, onOpen: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(OnyxSpace.FormCorner))
            .background(theme.surfaceColor)
            .onyxClickable(onClick = onOpen)
            .tapLabel(title)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(
            title,
            style = TextStyle(fontSize = 15.sp, color = theme.primaryText),
            modifier = Modifier.weight(1f),
        )
        if (detail.isNotEmpty()) {
            BasicText(detail, style = TextStyle(fontSize = 12.sp, color = theme.secondaryText))
        }
        BasicText("›", style = TextStyle(fontSize = 15.sp, color = theme.secondaryText))
    }
}
