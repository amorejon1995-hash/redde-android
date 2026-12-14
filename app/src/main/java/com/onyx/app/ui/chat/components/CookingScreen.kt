package com.onyx.app.ui.chat.components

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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.onyx.app.data.model.CookingSteps
import com.onyx.app.data.model.ReplyCard
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.design.onyxPage
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import kotlinx.coroutines.delay

/**
 * **Cooking mode** (1.3.127): one step at a time, large, with the ingredients the
 * step names beside it and its times as countdowns a tap starts — the screen kept
 * awake while it is up, as the reference's cooking mode keeps it. The recipe it is
 * handed is already in the units and servings the card was showing.
 *
 * The reference's hands-free voice commands are **not** here: they ride an
 * always-listening service Android does not have in this app (declared in
 * PROYECTO.md with the rest of what 1.3.127 leaves out).
 */
@Composable
fun CookingScreen(card: ReplyCard.Recipe, onClose: () -> Unit) {
    val theme = LocalOnyxTheme.current
    var index by remember(card) { mutableStateOf(0) }
    val step = card.steps.getOrNull(index)

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val view = LocalView.current
        DisposableEffect(view) {
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = false }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .onyxPage(theme)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                BasicText(
                    card.title,
                    style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = theme.primaryText),
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                BasicText(
                    OnyxLocalization["Done"],
                    style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.accent),
                    modifier = Modifier.onyxClickable(onClick = onClose),
                )
            }
            if (step == null) {
                BasicText(
                    OnyxLocalization["This recipe has no steps."],
                    style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
                    modifier = Modifier.padding(top = 16.dp),
                )
            } else {
                BasicText(
                    OnyxLocalization.format("Step %1\$d of %2\$d", index + 1, card.steps.size),
                    style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                    modifier = Modifier.padding(top = 8.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    BasicText(
                        step,
                        localize = false,
                        style = TextStyle(fontSize = 16.sp, color = theme.primaryText),
                    )
                    val timers = remember(step) { CookingSteps.timers(step) }
                    if (timers.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            timers.forEach { timer -> TimerChip(timer) }
                        }
                    }
                    val used = remember(step, card.ingredients) {
                        CookingSteps.uses(step, card.ingredients.map { it.name })
                    }
                    if (used.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            BasicText(
                                OnyxLocalization["For this step"],
                                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                            )
                            card.ingredients.filterIndexed { index, _ -> index in used }.forEach { ingredient ->
                                BasicText(
                                    ingredientLine(ingredient, 1.0),
                                    localize = false,
                                    style = TextStyle(fontSize = 15.sp, color = theme.primaryText),
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (index > 0) {
                        BasicText(
                            OnyxLocalization["Back"],
                            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.accent),
                            modifier = Modifier.onyxClickable { index-- },
                        )
                    }
                    if (index < card.steps.lastIndex) {
                        BasicText(
                            OnyxLocalization["Next"],
                            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = theme.accent),
                            modifier = Modifier.onyxClickable { index++ },
                        )
                    }
                }
            }
        }
    }
}

/** A step's time, as a countdown: a tap starts or pauses it; at zero it rests there. */
@Composable
private fun TimerChip(timer: CookingSteps.Timer) {
    val theme = LocalOnyxTheme.current
    var left by remember(timer) { mutableStateOf(timer.seconds) }
    var running by remember(timer) { mutableStateOf(false) }
    LaunchedEffect(running, left) {
        if (running && left > 0.0) {
            delay(1000)
            left -= 1.0
            if (left <= 0.0) {
                left = 0.0
                running = false
            }
        }
    }
    val label = if (left == timer.seconds && !running) {
        timer.said
    } else {
        val whole = left.toInt()
        val minutes = whole / 60
        val seconds = whole % 60
        (if (minutes > 0) "$minutes:" else "") + seconds.toString().padStart(2, '0') +
            if (left == 0.0) " · " + OnyxLocalization["Done"] else ""
    }
    BasicText(
        label,
        localize = false,
        style = TextStyle(
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (running) theme.accent else theme.primaryText,
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(theme.surfaceColor)
            .onyxClickable {
                if (left <= 0.0) {
                    left = timer.seconds
                    running = false
                } else {
                    running = !running
                }
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}
