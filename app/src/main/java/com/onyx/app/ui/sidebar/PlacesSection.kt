package com.onyx.app.ui.sidebar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxSpace
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.design.tapLabel
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import com.onyx.app.ui.waiting.WaitingLine

/**
 * **The four places** (R6, Redde 2.8): Today, Lists, Goals and Work, at the
 * top of the drawer — where the day is, everything kept in lists, the goals
 * as a trail, and the work asked of a bot (its Planned, its Board, what it
 * Made). Under them, the line of what waits on the person, when anything does.
 */
@Composable
fun PlacesSection(
    waitingCount: Int,
    waitingFirst: String?,
    onOpenToday: () -> Unit,
    onOpenLists: () -> Unit,
    onOpenGoals: () -> Unit,
    onOpenWork: () -> Unit,
    onOpenWaiting: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PlaceButton("Today", Modifier.weight(1f), onOpenToday)
            PlaceButton("Lists", Modifier.weight(1f), onOpenLists)
            PlaceButton("Goals", Modifier.weight(1f), onOpenGoals)
            PlaceButton("Work", Modifier.weight(1f), onOpenWork)
        }
        WaitingLine(count = waitingCount, first = waitingFirst, onOpen = onOpenWaiting)
    }
}

@Composable
private fun PlaceButton(label: String, modifier: Modifier, onOpen: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(OnyxSpace.FormCorner))
            .background(theme.surfaceColor)
            .onyxClickable(onClick = onOpen)
            .tapLabel(label)
            .padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            OnyxLocalization[label],
            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.primaryText),
        )
    }
}
