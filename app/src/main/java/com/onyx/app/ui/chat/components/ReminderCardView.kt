package com.onyx.app.ui.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onyx.app.data.local.CardAnswers
import com.onyx.app.data.model.ReplyCard
import com.onyx.app.data.model.key
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.socleTitleInk
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.design.OnyxTextField
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import java.time.Instant
import java.time.ZoneId

/**
 * La carte d'un rappel, d'un minuteur, d'une alarme (port de `ReminderCard.swift`) : ce qui a été
 * posé, quand ça sonne, où ça vit — et les demandes de suite (Change, Cancel, Restart pour un
 * minuteur), chacune dans les mots exacts de la référence. Une carte qu'aucun outil n'a posée
 * (pas d'identifiant) le dit, et son bouton « Set It » demande de le poser pour de vrai.
 */

internal object ReminderWords {

    fun kindName(kind: ReplyCard.Reminder.Kind): String = when (kind) {
        ReplyCard.Reminder.Kind.REMINDER -> "reminder"
        ReplyCard.Reminder.Kind.TIMER -> "timer"
        ReplyCard.Reminder.Kind.ALARM -> "alarm"
        ReplyCard.Reminder.Kind.SCHEDULE -> "schedule"
    }

    /** « "Call the dentist" (id rem-42) at 2026-12-10T15:45:00-05:00 ». */
    fun named(card: ReplyCard.Reminder): String =
        "\"${card.title}\"" +
            (card.id?.let { " (id $it)" } ?: "") +
            (card.at?.let { " at ${cardIso(it)}" } ?: "")

    fun setForReal(card: ReplyCard.Reminder, now: Long = System.currentTimeMillis()): Pair<String, String> {
        val time = card.at?.let {
            val zone = ZoneId.systemDefault()
            val sameDay = Instant.ofEpochMilli(it).atZone(zone).toLocalDate() ==
                Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            if (sameDay) cardTime(it) else cardDayTime(it)
        } ?: card.when_ ?: ""
        val shown = if (time.isEmpty()) {
            OnyxLocalization.format("Set the reminder “%1\$s” for real.", card.title)
        } else {
            OnyxLocalization.format("Set the reminder “%1\$s” for %2\$s for real.", card.title, time)
        }
        val how = when (card.kind) {
            ReplyCard.Reminder.Kind.REMINDER ->
                "with phone_reminders_add (Apple Reminders on their iPhone), or a reminders tool of your own that writes to Apple Reminders; " +
                    "only with neither, your cron tool (a job named '[redde-notify] ${card.title}', one run)"

            ReplyCard.Reminder.Kind.TIMER, ReplyCard.Reminder.Kind.ALARM -> "with phone_alarms_set (on their iPhone)"
            ReplyCard.Reminder.Kind.SCHEDULE -> "with your cron tool (one job, at that time)"
        }
        return shown to "the reminder card for ${kindName(card.kind)} ${named(card)} was only a card: nothing was set. Set it now $how, " +
            "then show a fresh 'reminder' card with its id; if that time has passed, ask"
    }

    fun cancel(card: ReplyCard.Reminder): Pair<String, String> {
        val shown = when (card.kind) {
            ReplyCard.Reminder.Kind.REMINDER -> OnyxLocalization.format("Cancel the reminder “%1\$s”", card.title)
            ReplyCard.Reminder.Kind.TIMER -> OnyxLocalization.format("Cancel the timer “%1\$s”", card.title)
            ReplyCard.Reminder.Kind.ALARM -> OnyxLocalization.format("Cancel the alarm “%1\$s”", card.title)
            ReplyCard.Reminder.Kind.SCHEDULE -> OnyxLocalization.format("Cancel the scheduled message “%1\$s”", card.title)
        }
        return shown to "the user tapped Cancel on the reminder card: cancel the ${kindName(card.kind)} ${named(card)} with the tool you set it with, then say in a line that it's cancelled"
    }

    fun change(card: ReplyCard.Reminder, said: String): Pair<String, String> {
        val shown = when (card.kind) {
            ReplyCard.Reminder.Kind.REMINDER -> OnyxLocalization.format("Change the reminder “%1\$s”: %2\$s", card.title, said)
            ReplyCard.Reminder.Kind.TIMER -> OnyxLocalization.format("Change the timer “%1\$s”: %2\$s", card.title, said)
            ReplyCard.Reminder.Kind.ALARM -> OnyxLocalization.format("Change the alarm “%1\$s”: %2\$s", card.title, said)
            ReplyCard.Reminder.Kind.SCHEDULE -> OnyxLocalization.format("Change the scheduled message “%1\$s”: %2\$s", card.title, said)
        }
        return shown to "the user tapped Change on the reminder card for the ${kindName(card.kind)} ${named(card)} and wrote: $said. Change it with the tool you set it with " +
            "(or cancel it and set it again), then show a fresh 'reminder' card"
    }

    fun restart(card: ReplyCard.Reminder, minutes: Int): Pair<String, String> {
        val length = cardDuration(minutes * 60.0)
        return OnyxLocalization.format("Restart the timer “%1\$s” (%2\$s)", card.title, length) to
            "the user tapped Restart on the reminder card for the timer ${named(card)}: cancel it if it is still running, then set it again " +
            "for $minutes minutes from now, with the same title, with the tool you set it with (phone_alarms_set for one on their iPhone), then show a fresh 'reminder' card with its id"
    }

    fun lengthen(card: ReplyCard.Reminder, minutes: Int): Pair<String, String> {
        val length = cardDuration(minutes * 60.0)
        return OnyxLocalization.format("Change the timer “%1\$s” to %2\$s", card.title, length) to
            "the user tapped Change Time on the reminder card for the timer ${named(card)} and picked a new length: cancel it if it is still running, then set it again " +
            "for $minutes minutes from now, with the same title, with the tool you set it with (phone_alarms_set for one on their iPhone), then show a fresh 'reminder' card with its id"
    }

    /** [to] en millisecondes ; [daily] quand c'est une heure du jour qui se répète. */
    fun move(card: ReplyCard.Reminder, to: Long, now: Long = System.currentTimeMillis()): Pair<String, String> {
        val daily = card.repeats != null || (card.at == null && card.when_ != null)
        val zone = ZoneId.systemDefault()
        val sameDay = Instant.ofEpochMilli(to).atZone(zone).toLocalDate() ==
            Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val words = if (daily || sameDay) cardTime(to) else cardDayTime(to)
        val shown = when (card.kind) {
            ReplyCard.Reminder.Kind.REMINDER, ReplyCard.Reminder.Kind.TIMER ->
                OnyxLocalization.format("Move the reminder “%1\$s” to %2\$s", card.title, words)

            ReplyCard.Reminder.Kind.ALARM -> OnyxLocalization.format("Move the alarm “%1\$s” to %2\$s", card.title, words)
            ReplyCard.Reminder.Kind.SCHEDULE -> OnyxLocalization.format("Move the scheduled message “%1\$s” to %2\$s", card.title, words)
        }
        val zoned = Instant.ofEpochMilli(to).atZone(zone)
        val clock = "%02d:%02d".format(zoned.hour, zoned.minute)
        val exact = if (daily) "the time of day $clock, for every time it repeats" else cardIso(to)
        return shown to "the user tapped Change Time on the reminder card for the ${kindName(card.kind)} ${named(card)} and picked a new time: $exact. " +
            "Move it there with the tool you set it with (or cancel it and set it again), keeping its title and how it repeats, then show a fresh 'reminder' card with its id"
    }

    /** Les minutes entières d'un minuteur, au moins une, au plus un jour. */
    fun minutes(seconds: Double?): Int? =
        if (seconds != null && seconds > 0) Math.round(seconds / 60).toInt().coerceIn(1, 24 * 60) else null
}

@Composable
internal fun ReminderCardView(card: ReplyCard.Reminder, whole: ReplyCard, answer: CardAnswer?, busy: Boolean) {
    val theme = LocalOnyxTheme.current
    val key = whole.key
    val answered = CardAnswers.said[key]
    var changing by remember(card) { mutableStateOf(false) }
    var words by remember(card) { mutableStateOf("") }
    var minutes by remember(card) { mutableStateOf(ReminderWords.minutes(card.duration) ?: 20) }
    val isTimer = card.kind == ReplyCard.Reminder.Kind.TIMER
    val symbol = when (card.kind) {
        ReplyCard.Reminder.Kind.TIMER -> Symbols.Clock
        ReplyCard.Reminder.Kind.ALARM -> Symbols.Bell
        else -> Symbols.Bell
    }

    AnswerBox(
        symbol = symbol,
        title = card.title,
        subtitle = null,
        needsYou = answered == null && answer != null && !card.isSet,
    ) {
        // Quand ça sonne : l'heure en grand, et le reste en ligne.
        val whenLine = buildString {
            card.at?.let { at ->
                append(cardDayTime(at))
                val diff = at - System.currentTimeMillis()
                if (diff > 0) append(" · " + OnyxLocalization.format("in %1\$s", cardDuration(diff / 1000.0)))
                else if (diff > -3_600_000) append(" · " + OnyxLocalization.format("%1\$s ago", cardDuration(-diff / 1000.0)))
            } ?: card.when_?.let { append(it) }
            if (isTimer) card.duration?.let { append(" · " + cardDuration(it)) }
        }
        if (whenLine.isNotEmpty()) {
            BasicText(text = whenLine, localize = false, style = theme.headline.copy(fontWeight = FontWeight.Bold, color = socleTitleInk(theme)))
        }
        val under = listOfNotNull(card.repeats, card.place).joinToString(" · ")
        if (under.isNotEmpty()) {
            BasicText(text = under, localize = false, style = theme.caption.copy(color = theme.secondaryText))
        }

        if (answered != null) {
            AnsweredLine(
                text = when {
                    answered.contains("tapped Cancel") -> OnyxLocalization["Asked to cancel"]
                    answered.contains("tapped Restart") -> OnyxLocalization["Asked to restart it"]
                    else -> OnyxLocalization["Asked"]
                },
            )
        } else if (answer != null) {
            if (!card.isSet) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(theme.warning.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OnyxIcon(symbol = Symbols.ExclamationTriangleFill, tint = theme.warning, size = 15.dp)
                    BasicText(
                        text = "Nothing was set",
                        style = theme.footnote.copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.weight(1f),
                    )
                    FilledCardButton(title = "Set It", enabled = !busy) {
                        val (shown, said) = ReminderWords.setForReal(card)
                        answer(whole, shown, said)
                    }
                }
            } else {
                CardChipsRow {
                    CardChip(title = "Change…", symbol = Symbols.SquareAndPencil, enabled = !busy) { changing = !changing }
                    if (isTimer) {
                        CardChip(title = "Restart", symbol = Symbols.ArrowClockwise, enabled = !busy) {
                            ReminderWords.minutes(card.duration)?.let { length ->
                                val (shown, said) = ReminderWords.restart(card, length)
                                answer(whole, shown, said)
                            }
                        }
                    }
                    CardChip(title = "Cancel", symbol = Symbols.Xmark, enabled = !busy) {
                        val (shown, said) = ReminderWords.cancel(card)
                        answer(whole, shown, said)
                    }
                }
                if (changing) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isTimer) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                BasicText(text = "New length", style = theme.footnote.copy(color = theme.secondaryText))
                                StepperButton2(symbol = Symbols.MinusCircle, enabled = !busy && minutes > 1) {
                                    minutes = steppedMinutes(minutes, minutes - 1)
                                }
                                BasicText(text = cardDuration(minutes * 60.0), localize = false, style = theme.footnote.copy(fontWeight = FontWeight.SemiBold))
                                StepperButton2(symbol = Symbols.PlusCircle, enabled = !busy && minutes < 24 * 60) {
                                    minutes = steppedMinutes(minutes, minutes + 1)
                                }
                                Box(modifier = Modifier.weight(1f))
                                FilledCardButton(title = "Set", enabled = !busy) {
                                    val (shown, said) = ReminderWords.lengthen(card, minutes)
                                    answer(whole, shown, said)
                                }
                            }
                        } else {
                            CardChipsRow {
                                listOf(
                                    "In 15 min" to 15 * 60_000L,
                                    "In 1 hour" to 3_600_000L,
                                    "Tomorrow" to 86_400_000L,
                                ).forEach { (label, delta) ->
                                    CardChip(title = label, enabled = !busy) {
                                        val (shown, said) = ReminderWords.move(card, System.currentTimeMillis() + delta)
                                        answer(whole, shown, said)
                                    }
                                }
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(theme.fill)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                OnyxTextField(
                                    value = words,
                                    onValueChange = { words = it },
                                    placeholder = "Or say what to change",
                                    style = theme.callout,
                                    singleLine = false,
                                )
                            }
                            FilledCardButton(title = "Change", enabled = !busy && words.isNotBlank()) {
                                val (shown, said) = ReminderWords.change(card, words.trim())
                                answer(whole, shown, said)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Le pas du compteur d'un minuteur : à la minute jusqu'à dix, de cinq en cinq ensuite. */
private fun steppedMinutes(old: Int, new: Int): Int {
    val up = new > old
    if (old < 10 || (old == 10 && !up)) return new.coerceIn(1, 24 * 60)
    val next = if (up) (old / 5 + 1) * 5 else (old - 1) / 5 * 5
    return next.coerceIn(1, 24 * 60)
}

@Composable
internal fun StepperButton2(symbol: Int, enabled: Boolean, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    OnyxIcon(
        symbol = symbol,
        tint = if (enabled) theme.accent else theme.tertiaryText,
        size = 22.dp,
        modifier = Modifier.onyxClickable(enabled = enabled, pressedScale = 0.9f, onClick = onClick),
    )
}
