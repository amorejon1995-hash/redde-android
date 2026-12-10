package com.onyx.app.ui.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import com.onyx.app.ui.design.OnyxSwitch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onyx.app.data.local.CardAnswers
import com.onyx.app.data.model.ReplyCard
import com.onyx.app.data.model.key
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import kotlinx.coroutines.delay

/**
 * La carte de la maison (port de `HomeCard.swift`) : les appareils et leur état, chacun avec son
 * contrôle — interrupteur, lecture/pause, ouvrir/fermer, verrouiller, la luminosité et la
 * consigne par pas. Redde ne parle jamais à Home Assistant : chaque tape demande à l'agent, par
 * un message, de le faire avec ses outils et de montrer une carte fraîche. Déverrouiller et
 * ouvrir un garage demandent d'abord confirmation, comme la référence.
 */

internal sealed interface HomeAction {
    data class Power(val on: Boolean) : HomeAction
    data class Brightness(val percent: Int) : HomeAction
    data class Target(val degrees: Double) : HomeAction
    data class Open(val open: Boolean) : HomeAction
    data class Lock(val lock: Boolean) : HomeAction
    data class Play(val play: Boolean) : HomeAction
}

internal object HomeWords {
    private const val DO_IT =
        "Do it now with your Home Assistant tools, then say in a line what changed and show a fresh 'home' card with the new state."

    fun degrees(value: Double): String = plainNumber(value) + "°"

    fun verb(action: HomeAction): String = when (action) {
        is HomeAction.Power -> if (action.on) "Turn on" else "Turn off"
        is HomeAction.Brightness -> OnyxLocalization.format("Set to %1\$d%%", action.percent)
        is HomeAction.Target -> OnyxLocalization.format("Set to %1\$s", degrees(action.degrees))
        is HomeAction.Open -> if (action.open) "Open" else "Close"
        is HomeAction.Lock -> if (action.lock) "Lock" else "Unlock"
        is HomeAction.Play -> if (action.play) "Play" else "Pause"
    }

    fun isRisky(action: HomeAction, device: ReplyCard.Home.Device): Boolean = when (action) {
        is HomeAction.Lock -> !action.lock
        is HomeAction.Open -> action.open && device.risky
        else -> false
    }

    fun message(action: HomeAction, device: ReplyCard.Home.Device): Pair<String, String> {
        val shown = when (action) {
            is HomeAction.Power -> OnyxLocalization.format(if (action.on) "Turn on %1\$s" else "Turn off %1\$s", device.name)
            is HomeAction.Brightness -> OnyxLocalization.format("Set %1\$s to %2\$d%%", device.name, action.percent)
            is HomeAction.Target -> OnyxLocalization.format("Set %1\$s to %2\$s", device.name, degrees(action.degrees))
            is HomeAction.Open -> OnyxLocalization.format(if (action.open) "Open %1\$s" else "Close %1\$s", device.name)
            is HomeAction.Lock -> OnyxLocalization.format(if (action.lock) "Lock %1\$s" else "Unlock %1\$s", device.name)
            is HomeAction.Play -> OnyxLocalization.format(if (action.play) "Play %1\$s" else "Pause %1\$s", device.name)
        }
        val what = when (action) {
            is HomeAction.Power -> if (action.on) "turn on" else "turn off"
            is HomeAction.Brightness -> "set the brightness to ${action.percent}% of"
            is HomeAction.Target -> "set to ${degrees(action.degrees)}${device.unit?.let { " ($it)" } ?: ""} the target temperature of"
            is HomeAction.Open -> if (action.open) "open" else "close"
            is HomeAction.Lock -> if (action.lock) "lock" else "unlock"
            is HomeAction.Play -> if (action.play) "play" else "pause"
        }
        return shown to "the user tapped on the home card: $what \"${device.name}\"" +
            (device.entity?.let { " ($it)" } ?: "") + ". " + DO_IT
    }

    fun allOff(lights: List<ReplyCard.Home.Device>): Pair<String, String> {
        val names = lights.map { it.name }
        val shown = OnyxLocalization.format("Turn off %1\$s", names.joinToString(", "))
        val said = "the user tapped All off on the home card: turn off " +
            lights.joinToString(", ") { "\"${it.name}\"" + (it.entity?.let { e -> " ($e)" } ?: "") } + ". " + DO_IT
        return shown to said
    }

    /** « 3 lights on », sous le titre, quand des lumières sont allumées. */
    fun summary(card: ReplyCard.Home): String? {
        val lit = card.devices.count { it.kind == ReplyCard.Home.Device.Kind.LIGHT && it.isOn }
        return when {
            lit == 1 -> OnyxLocalization["1 light on"]
            lit > 1 -> OnyxLocalization.format("%1\$d lights on", lit)
            else -> null
        }
    }
}

@Composable
internal fun HomeCardView(card: ReplyCard.Home, whole: ReplyCard, answer: CardAnswer?, busy: Boolean) {
    val theme = LocalOnyxTheme.current
    val key = whole.key
    val answered = CardAnswers.said[key]
    var confirming by remember(card) { mutableStateOf<Pair<Int, HomeAction>?>(null) }
    val lightsOn = card.devices.filter { it.kind == ReplyCard.Home.Device.Kind.LIGHT && it.isOn }

    fun send(action: HomeAction, device: ReplyCard.Home.Device) {
        if (answer == null) return
        if (HomeWords.isRisky(action, device)) {
            val index = card.devices.indexOf(device)
            if (confirming != (index to action)) {
                confirming = index to action
                return
            }
        }
        confirming = null
        val (shown, said) = HomeWords.message(action, device)
        answer(whole, shown, said)
    }

    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OnyxIcon(symbol = Symbols.HouseFill, tint = theme.accent, size = 18.dp)
            Column(modifier = Modifier.weight(1f)) {
                card.title?.let {
                    BasicText(text = it, localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.SemiBold))
                }
                HomeWords.summary(card)?.let {
                    BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText))
                }
            }
            if (answered == null && answer != null && lightsOn.size >= 2) {
                CardChip(title = "All off", symbol = Symbols.Power, enabled = !busy) {
                    val (shown, said) = HomeWords.allOff(lightsOn)
                    answer(whole, shown, said)
                }
            }
        }
        card.devices.forEachIndexed { index, device ->
            if (index > 0) CardDivider()
            DeviceRow(
                device = device,
                interactive = answered == null && answer != null,
                busy = busy,
                confirming = confirming?.takeIf { it.first == index }?.second,
                onAction = { action -> send(action, device) },
                onCancelConfirm = { confirming = null },
            )
        }
        if (answered != null) {
            AnsweredLine(text = OnyxLocalization["Asked"])
        }
    }
}

@Composable
private fun DeviceRow(
    device: ReplyCard.Home.Device,
    interactive: Boolean,
    busy: Boolean,
    confirming: HomeAction?,
    onAction: (HomeAction) -> Unit,
    onCancelConfirm: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val kind = device.kind
    val symbol = when (kind) {
        ReplyCard.Home.Device.Kind.LIGHT -> Symbols.Lightbulb
        ReplyCard.Home.Device.Kind.SWITCH -> Symbols.Power
        ReplyCard.Home.Device.Kind.CLIMATE -> Symbols.ThermometerMedium
        ReplyCard.Home.Device.Kind.COVER -> Symbols.SliderHorizontal3
        ReplyCard.Home.Device.Kind.LOCK -> Symbols.Lock
        ReplyCard.Home.Device.Kind.SENSOR -> Symbols.ThermometerMedium
        ReplyCard.Home.Device.Kind.FAN -> Symbols.Wind
        ReplyCard.Home.Device.Kind.MEDIA -> Symbols.Tv
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OnyxIcon(
                symbol = symbol,
                tint = if (device.isOn) theme.warning else theme.secondaryText,
                size = 19.dp,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                BasicText(text = device.name, localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val stateLine = deviceStateLine(device)
                if (stateLine != null) {
                    BasicText(text = stateLine, localize = false, style = theme.caption.copy(color = theme.secondaryText), maxLines = 1)
                }
            }
            DeviceControl(device = device, interactive = interactive, busy = busy, onAction = onAction)
        }
        if (confirming != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(theme.error.copy(alpha = 0.10f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BasicText(
                    text = OnyxLocalization.format("%1\$s %2\$s?", HomeWords.verb(confirming), device.name),
                    localize = false,
                    style = theme.footnote.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f),
                )
                GreyCardButton(title = "Cancel", enabled = !busy, onClick = onCancelConfirm)
                FilledCardButton(title = HomeWords.verb(confirming), enabled = !busy) { onAction(confirming) }
            }
        }
        // La luminosité d'une lumière allumée : par pas de dix, envoyée après le dernier tape.
        if (kind == ReplyCard.Home.Device.Kind.LIGHT && device.brightness != null && device.isOn) {
            BrightnessStepper(device = device, interactive = interactive, busy = busy, onAction = onAction)
        }
        // La consigne d'un thermostat : par pas d'un degré F ou d'un demi C.
        if (kind == ReplyCard.Home.Device.Kind.CLIMATE && device.target != null) {
            TargetStepper(device = device, interactive = interactive, busy = busy, onAction = onAction)
        }
    }
}

/** L'état d'un appareil en une ligne : sa pièce, ce qu'il lit, son état dans les mots de HA. */
private fun deviceStateLine(device: ReplyCard.Home.Device): String? {
    val parts = mutableListOf<String>()
    device.area?.let { parts.add(it) }
    when (device.kind) {
        ReplyCard.Home.Device.Kind.CLIMATE -> {
            device.temperature?.let { parts.add(HomeWords.degrees(it) + (device.unit ?: "")) }
            device.state?.let { parts.add(it) }
        }

        ReplyCard.Home.Device.Kind.SENSOR -> {
            val reading = device.temperature?.let { plainNumber(it) + (device.unit ?: "") } ?: device.state
            reading?.let { parts.add(it) }
        }

        else -> device.state?.let { parts.add(it) }
    }
    return parts.joinToString(" · ").ifEmpty { null }
}

@Composable
private fun DeviceControl(
    device: ReplyCard.Home.Device,
    interactive: Boolean,
    busy: Boolean,
    onAction: (HomeAction) -> Unit,
) {
    val theme = LocalOnyxTheme.current
    when (device.kind) {
        ReplyCard.Home.Device.Kind.LIGHT, ReplyCard.Home.Device.Kind.SWITCH, ReplyCard.Home.Device.Kind.FAN -> {
            OnyxSwitch(
                checked = device.isOn,
                onCheckedChange = { onAction(HomeAction.Power(it)) },
                enabled = interactive && !busy,
            )
        }

        ReplyCard.Home.Device.Kind.MEDIA -> {
            val playing = device.isOn
            CardChip(
                title = if (playing) "Pause" else "Play",
                symbol = if (playing) Symbols.Pause else Symbols.Play,
                enabled = interactive && !busy,
            ) { onAction(HomeAction.Play(!playing)) }
        }

        ReplyCard.Home.Device.Kind.COVER -> {
            val open = device.isOn
            CardChip(
                title = if (open) "Close" else "Open",
                enabled = interactive && !busy,
            ) { onAction(HomeAction.Open(!open)) }
        }

        ReplyCard.Home.Device.Kind.LOCK -> {
            val locked = (device.state ?: "").lowercase() in setOf("locked", "locking")
            CardChip(
                title = if (locked) "Unlock" else "Lock",
                symbol = Symbols.Lock,
                enabled = interactive && !busy,
            ) { onAction(HomeAction.Lock(!locked)) }
        }

        else -> {
            device.state?.let {
                BasicText(text = it, localize = false, style = theme.footnote.copy(color = theme.secondaryText))
            }
        }
    }
}

@Composable
private fun BrightnessStepper(
    device: ReplyCard.Home.Device,
    interactive: Boolean,
    busy: Boolean,
    onAction: (HomeAction) -> Unit,
) {
    val theme = LocalOnyxTheme.current
    var shown by remember(device) { mutableStateOf(device.brightness ?: 0) }
    var touched by remember(device) { mutableStateOf(false) }
    LaunchedEffect(shown, touched) {
        if (!touched) return@LaunchedEffect
        delay(1_200)
        onAction(HomeAction.Brightness(shown))
        touched = false
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(start = 29.dp),
    ) {
        OnyxIcon(symbol = Symbols.Lightbulb, tint = theme.secondaryText, size = 14.dp)
        StepperButton(symbol = Symbols.MinusCircle, enabled = interactive && !busy && shown > 0) {
            shown = (shown - 10).coerceAtLeast(0); touched = true
        }
        BasicText(
            text = "$shown%",
            localize = false,
            style = theme.footnote.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.size(width = 40.dp, height = 18.dp),
        )
        StepperButton(symbol = Symbols.PlusCircle, enabled = interactive && !busy && shown < 100) {
            shown = (shown + 10).coerceAtMost(100); touched = true
        }
    }
}

@Composable
private fun TargetStepper(
    device: ReplyCard.Home.Device,
    interactive: Boolean,
    busy: Boolean,
    onAction: (HomeAction) -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val fahrenheit = (device.unit ?: "").contains("F", ignoreCase = true)
    val step = if (fahrenheit) 1.0 else 0.5
    val range = if (fahrenheit) 45.0..90.0 else 7.0..32.0
    var shown by remember(device) { mutableStateOf(device.target ?: range.start) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(start = 29.dp),
    ) {
        OnyxIcon(symbol = Symbols.ThermometerMedium, tint = theme.secondaryText, size = 14.dp)
        StepperButton(symbol = Symbols.MinusCircle, enabled = interactive && !busy && shown > range.start) {
            shown = (shown - step).coerceAtLeast(range.start)
            onAction(HomeAction.Target(shown))
        }
        BasicText(
            text = HomeWords.degrees(shown) + (device.unit ?: ""),
            localize = false,
            style = theme.footnote.copy(fontWeight = FontWeight.SemiBold),
        )
        StepperButton(symbol = Symbols.PlusCircle, enabled = interactive && !busy && shown < range.endInclusive) {
            shown = (shown + step).coerceAtMost(range.endInclusive)
            onAction(HomeAction.Target(shown))
        }
    }
}

@Composable
private fun StepperButton(symbol: Int, enabled: Boolean, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    OnyxIcon(
        symbol = symbol,
        tint = if (enabled) theme.accent else theme.tertiaryText,
        size = 22.dp,
        modifier = Modifier.onyxClickable(enabled = enabled, pressedScale = 0.9f, onClick = onClick),
    )
}
