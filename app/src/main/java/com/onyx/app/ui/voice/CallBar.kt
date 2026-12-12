package com.onyx.app.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onyx.app.ui.design.BotAvatar
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.theme.LocalOnyxTheme
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.voice.VoicePhase
import kotlinx.coroutines.delay

/**
 * **The call bar** (Redde 1.3.118, R7; the reference's `CallBar`): while a call is put
 * away, the conversation wears this bar — the caller's face and name, what the call is
 * doing with its timer, the level the person is making, and the two acts that matter:
 * mute the microphone and hang up. The bar itself reopens the call. It holds no state
 * of its own beyond the clock: the session underneath is the call, and putting it away
 * or bringing it back never touches it.
 */
@Composable
fun CallBar(
    name: String,
    phase: VoicePhase,
    level: Float,
    micMuted: Boolean,
    startedAtMs: Long,
    onOpen: () -> Unit,
    onToggleMic: () -> Unit,
    onHangUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalOnyxTheme.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    val status = when {
        micMuted -> "Muted"
        phase == VoicePhase.LISTENING -> "Listening"
        phase == VoicePhase.THINKING -> "Thinking"
        phase == VoicePhase.SPEAKING -> "Speaking"
        else -> "On call"
    }
    val elapsed = callBarClock(startedAtMs, now)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(theme.surfaceColor)
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BotAvatar(name = name, size = 38.dp, blinks = false)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                text = name,
                localize = false,
                style = theme.body.copy(color = theme.textColor, fontWeight = FontWeight.SemiBold),
                // Un libellé ne se coupe pas sur une ligne : il se replie.
                maxLines = 2,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    text = "$status · $elapsed",
                    style = theme.footnote.copy(
                        color = if (phase == VoicePhase.LISTENING && !micMuted) theme.accent else theme.secondaryText,
                    ),
                )
                if (phase == VoicePhase.LISTENING && !micMuted) {
                    Spacer(Modifier.width(8.dp))
                    // The level the person is making, as five bars: proof the mic hears.
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (index in 0 until 5) {
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .height((4 + index * 2).dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(
                                        if (level * 5f > index) theme.accent else theme.secondaryText.copy(alpha = 0.3f),
                                    ),
                            )
                        }
                    }
                }
            }
        }
        CallBarButton(
            symbol = Symbols.Mic,
            label = if (micMuted) "Unmute the microphone" else "Mute the microphone",
            tint = if (micMuted) Color.White else theme.textColor,
            background = if (micMuted) theme.error else theme.formSurfaceColor,
            onClick = onToggleMic,
        )
        Spacer(Modifier.width(8.dp))
        CallBarButton(
            symbol = Symbols.Phone,
            label = "Hang up",
            tint = Color.White,
            background = theme.error,
            onClick = onHangUp,
        )
    }
}

@Composable
private fun CallBarButton(
    symbol: Int,
    label: String,
    tint: Color,
    background: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        OnyxIcon(symbol = symbol, tint = tint, size = 17.dp, contentDescription = label)
    }
}

/** The bar's clock: `m:ss` under an hour, `h:mm:ss` past it; never negative. */
fun callBarClock(startedAtMs: Long, nowMs: Long): String {
    val totalSeconds = maxOf(0L, (nowMs - startedAtMs) / 1000)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}
