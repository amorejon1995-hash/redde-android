package com.onyx.app.ui.chat.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.onyx.app.ui.design.OnyxSwitch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onyx.app.data.local.CardAnswers
import com.onyx.app.data.model.ReplyCard
import com.onyx.app.data.model.key
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.socleTitleInk
import com.onyx.app.ui.design.OnyxTextField
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Les cartes que la personne répond (port d'`AnswerCardViews.swift`) : la relecture avant l'acte,
 * le choix, la liste à cocher, le formulaire, le plan. Chacune envoie exactement les mots de la
 * référence — le `shown` que le fil montre, le `said` que l'agent lit, porté par la note de la
 * carte. Une carte répondue se redessine d'après `CardAnswers`, et ses boutons s'éteignent.
 */

// MARK: - Les mots des réponses (purs, éprouvés)

internal object CardWords {

    /** Les titres qu'une réponse de choix a pris, chacun entier (le `picked(in:)` de la référence). */
    fun choicePicked(said: String): Set<String> {
        val mark = said.lastIndexOf("the user picked: ")
        if (mark < 0) return said.split(", ").toSet()
        var list = said.substring(mark + "the user picked: ".length).trim()
        if (!list.startsWith("\"") || !list.endsWith("\"") || list.length < 2) return setOf(list)
        list = list.substring(1, list.length - 1)
        return list.split("\", \"").toSet()
    }

    fun choiceSend(card: ReplyCard.Choice, picked: Set<Int>): Pair<String, String> {
        val titles = picked.sorted().map { card.options[it].title }
        val from = card.title?.let { "from \"$it\"" } ?: "from the options"
        return titles.joinToString(", ") to
            "$from the user picked: ${titles.joinToString(", ") { "\"$it\"" }}"
    }

    fun checklistSend(card: ReplyCard.Checklist, done: Set<Int>): Pair<String, String> {
        val yes = card.items.indices.filter { it in done }.map { card.items[it].text }
        val no = card.items.indices.filter { it !in done }.map { card.items[it].text }
        val said = "\"${card.title}\" now has done (${done.sorted().joinToString(",")}): " +
            "${yes.joinToString("; ")}; not done: ${no.joinToString("; ")}"
        return "${card.title}: ${done.size} of ${card.items.size} done" to said
    }

    fun formSend(card: ReplyCard.Form, values: List<String>): Pair<String, String> {
        val filled = card.fields.indices.map { i ->
            var value = values.getOrNull(i) ?: card.fields[i].value
            if (value.isEmpty() && (card.fields[i].kind == ReplyCard.Form.Entry.Kind.DATE || card.fields[i].kind == ReplyCard.Form.Entry.Kind.TIME)) {
                value = formNowText(card.fields[i].kind)
            }
            "${card.fields[i].label}: ${value.ifEmpty { "(left empty)" }}"
        }
        return "Sent: ${card.title}" to "the user filled in \"${card.title}\" — ${filled.joinToString("; ")}"
    }

    /** Une date ou une heure non touchée se dit comme montrée : aujourd'hui, maintenant (formats POSIX de la référence). */
    fun formNowText(kind: ReplyCard.Form.Entry.Kind): String = when (kind) {
        ReplyCard.Form.Entry.Kind.DATE -> LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US))
        ReplyCard.Form.Entry.Kind.TIME -> LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))
        else -> ""
    }

    /** La note d'un plan : `plan {json}`, les clés triées comme `JSONSerialization` les trie. */
    fun planNote(card: ReplyCard.Plan, picked: Set<Int>): String {
        val nowList = mutableListOf<JsonObject>()
        val laterList = mutableListOf<JsonObject>()
        val leftList = mutableListOf<JsonPrimitive>()
        card.actions.forEachIndexed { index, action ->
            if (index !in picked) {
                leftList.add(JsonPrimitive(action.title))
            } else if (action.when_ != null && action.at != null) {
                laterList.add(
                    buildJsonObject {
                        put("at", action.when_)
                        put("request", action.request)
                        put("title", action.title)
                    },
                )
            } else {
                nowList.add(
                    buildJsonObject {
                        put("request", action.request)
                        put("title", action.title)
                    },
                )
            }
        }
        val body = buildJsonObject {
            put("left", JsonArray(leftList))
            put("later", JsonArray(laterList))
            put("now", JsonArray(nowList))
            put("title", card.title)
        }
        return "plan " + body.toString()
    }

    fun planSend(card: ReplyCard.Plan, picked: Set<Int>): Pair<String, String> {
        val chosen = picked.sorted().map { card.actions[it] }
        return "Do these: ${chosen.joinToString(", ") { it.title }}" to planNote(card, picked)
    }

    /** Les titres qu'une réponse de plan a pris, depuis sa note. */
    fun planPicked(said: String): Set<String> {
        val start = said.indexOf("plan {")
        if (start < 0) return emptySet()
        val body = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(said.substring(start + 5)).jsonObject
        }.getOrNull() ?: return emptySet()
        val rows = ((body["now"] as? JsonArray).orEmpty() + (body["later"] as? JsonArray).orEmpty())
        return rows.mapNotNull { row ->
            (row as? JsonObject)?.get("title")?.jsonPrimitive?.contentOrNull
        }.toSet()
    }

    fun reviewGo(card: ReplyCard.Review, values: List<String>): Pair<String, String> {
        val changed = card.fields.indices.any { (values.getOrNull(it) ?: card.fields[it].value) != card.fields[it].value }
        val details = card.fields.indices.joinToString("; ") { i ->
            "${card.fields[i].label}: ${values.getOrNull(i) ?: card.fields[i].value}"
        }
        val said = "the user tapped \"${card.action}\" on \"${card.title}\"" +
            (if (changed) ", after changing it" else "") + ". Go ahead with exactly this — $details"
        return "${card.action}: ${card.title}" to said
    }

    fun reviewCancel(card: ReplyCard.Review): Pair<String, String> =
        "Cancel: ${card.title}" to "cancelled: the user cancelled \"${card.title}\". Don't do it"
}

// MARK: - La relecture

@Composable
internal fun ReviewCardView(card: ReplyCard.Review, whole: ReplyCard, answer: CardAnswer?, busy: Boolean) {
    val theme = LocalOnyxTheme.current
    val key = whole.key
    val answered = CardAnswers.said[key]
    var values by remember(card) { mutableStateOf<List<String>?>(null) }
    val current = values ?: card.fields.map { it.value }
    var editing by remember(card) { mutableStateOf(false) }
    val kind = card.shownKind
    val layout = card.layout
    val sends = kind == ReplyCard.Review.Kind.EMAIL || kind == ReplyCard.Review.Kind.MESSAGE ||
        card.action.lowercase().startsWith("send")
    val symbol = when (kind) {
        ReplyCard.Review.Kind.EMAIL -> Symbols.EnvelopeOpen
        ReplyCard.Review.Kind.MESSAGE -> Symbols.TextBubble
        ReplyCard.Review.Kind.EVENT -> Symbols.Calendar
        ReplyCard.Review.Kind.PURCHASE -> Symbols.Bag
        ReplyCard.Review.Kind.OTHER -> Symbols.CheckmarkCircle
    }

    fun value(index: Int): String = current.getOrNull(index) ?: card.fields[index].value
    fun setValue(index: Int, new: String) {
        val base = (values ?: card.fields.map { it.value }).toMutableList()
        base[index] = new
        values = base
    }

    AnswerBox(
        symbol = symbol,
        title = card.title,
        subtitle = card.subtitle,
        needsYou = answered == null && answer != null,
    ) {
        // La chose elle-même, sur sa feuille : à qui, les détails, le sujet, les mots.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(theme.surfaceColor)
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            val pieces = mutableListOf<Pair<String, Int>>()
            layout.to?.let { pieces.add("to" to it) }
            layout.rows.forEach { pieces.add("row" to it) }
            layout.subject?.let { pieces.add("subject" to it) }
            layout.body?.let { pieces.add("body" to it) }
            pieces.forEachIndexed { n, (part, index) ->
                if (n > 0) CardDivider()
                val field = card.fields[index]
                when (part) {
                    "body" -> {
                        if (editing && answered == null && answer != null) {
                            OnyxTextField(
                                value = value(index),
                                onValueChange = { setValue(index, it) },
                                placeholder = field.label,
                                style = theme.subheadline,
                                singleLine = false,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            )
                        } else {
                            BasicText(
                                text = value(index),
                                localize = false,
                                style = theme.subheadline,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        }
                    }

                    "to" -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(vertical = 8.dp),
                        ) {
                            BasicText(text = field.label, localize = false, style = theme.footnote.copy(color = theme.secondaryText))
                            val initials = ReplyCard.Review.initials(value(index))
                            Box(
                                modifier = Modifier.size(24.dp).clip(CircleShape).background(theme.accent),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (initials.isEmpty()) {
                                    OnyxIcon(symbol = Symbols.Person, tint = theme.userText, size = 13.dp)
                                } else {
                                    BasicText(
                                        text = initials,
                                        localize = false,
                                        style = theme.caption2.copy(fontWeight = FontWeight.Bold, color = theme.userText),
                                    )
                                }
                            }
                            if (editing && answered == null && answer != null) {
                                OnyxTextField(
                                    value = value(index),
                                    onValueChange = { setValue(index, it) },
                                    placeholder = field.label,
                                    style = theme.subheadline,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                BasicText(text = value(index), localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.Medium))
                            }
                        }
                    }

                    else -> {
                        if (field.long) {
                            Column(modifier = Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                BasicText(text = field.label, localize = false, style = theme.footnote.copy(color = theme.secondaryText))
                                if (editing && answered == null && answer != null) {
                                    OnyxTextField(
                                        value = value(index),
                                        onValueChange = { setValue(index, it) },
                                        placeholder = field.label,
                                        style = theme.subheadline,
                                        singleLine = false,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                } else {
                                    BasicText(text = value(index), localize = false, style = theme.subheadline)
                                }
                            }
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(vertical = 8.dp),
                            ) {
                                BasicText(text = field.label, localize = false, style = theme.footnote.copy(color = theme.secondaryText))
                                if (editing && answered == null && answer != null) {
                                    OnyxTextField(
                                        value = value(index),
                                        onValueChange = { setValue(index, it) },
                                        placeholder = field.label,
                                        style = theme.subheadline,
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    BasicText(
                                        text = value(index),
                                        localize = false,
                                        style = theme.subheadline.copy(fontWeight = FontWeight.Medium),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        card.note?.let { note ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OnyxIcon(symbol = Symbols.InfoCircle, tint = theme.secondaryText, size = 13.dp)
                BasicText(text = note, localize = false, style = theme.caption.copy(color = theme.secondaryText))
            }
        }
        if (answered != null) {
            AnsweredLine(
                text = if (answered.startsWith("cancelled")) OnyxLocalization["Cancelled"]
                else OnyxLocalization.format("Done: %1\$s", card.action),
            )
        } else if (answer != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                GreyCardButton(title = "Cancel", enabled = !busy) {
                    val (shown, said) = CardWords.reviewCancel(card)
                    answer(whole, shown, said)
                }
                GreyCardButton(title = if (editing) "Done" else "Edit", tinted = true, enabled = !busy) { editing = !editing }
                Box(modifier = Modifier.weight(1f))
                FilledCardButton(
                    title = card.action,
                    symbol = if (sends) Symbols.Paperplane else null,
                    enabled = !busy,
                ) {
                    editing = false
                    val (shown, said) = CardWords.reviewGo(card, current)
                    answer(whole, shown, said)
                }
            }
        }
    }
}

// MARK: - Le choix

@Composable
internal fun ChoiceCardView(card: ReplyCard.Choice, whole: ReplyCard, answer: CardAnswer?, busy: Boolean) {
    val theme = LocalOnyxTheme.current
    val key = whole.key
    val answered = CardAnswers.said[key]
    val chosen = answered?.let { CardWords.choicePicked(it) }
    var picked by remember(card) { mutableStateOf<Set<Int>>(emptySet()) }

    fun isPicked(index: Int): Boolean =
        chosen?.contains(card.options[index].title) ?: (index in picked)

    AnswerBox(
        symbol = if (card.multiple) Symbols.ListBullet else Symbols.CheckmarkCircle,
        title = card.title,
        needsYou = answered == null && answer != null,
    ) {
        card.options.forEachIndexed { index, option ->
            val on = isPicked(index)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (on) theme.accent.copy(alpha = 0.12f) else theme.fill)
                    .onyxClickable(enabled = answered == null && answer != null && !busy) {
                        if (card.multiple) {
                            picked = if (index in picked) picked - index else picked + index
                        } else if (answer != null) {
                            val (shown, said) = CardWords.choiceSend(card, setOf(index))
                            answer(whole, shown, said)
                        }
                    }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                option.image?.let { image ->
                    CardImage(url = image, modifier = Modifier.size(52.dp))
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText(text = option.title, localize = false, style = theme.callout.copy(fontWeight = FontWeight.SemiBold))
                    option.detail?.let {
                        BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText), maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
                OnyxIcon(
                    symbol = if (on) Symbols.CheckmarkCircle else if (card.multiple) Symbols.Circle else Symbols.ChevronRight,
                    tint = if (on) theme.accent else theme.secondaryText,
                    size = 20.dp,
                )
            }
        }
        if (answered != null) {
            val titles = card.options.indices.filter { isPicked(it) }.map { card.options[it].title }
            AnsweredLine(text = OnyxLocalization.format("Picked: %1\$s", titles.joinToString(", ")))
        } else if (card.multiple && answer != null) {
            Row {
                Box(modifier = Modifier.weight(1f))
                FilledCardButton(title = "Send", enabled = picked.isNotEmpty() && !busy) {
                    val (shown, said) = CardWords.choiceSend(card, picked)
                    answer(whole, shown, said)
                }
            }
        }
    }
}

// MARK: - La liste à cocher

/** La couleur des coches : un vert franc dans les deux thèmes (celui de la référence, 2026-11-12). */

@Composable
internal fun ChecklistCardView(card: ReplyCard.Checklist, whole: ReplyCard, answer: CardAnswer?, busy: Boolean) {
    val theme = LocalOnyxTheme.current
    val mark = theme.success
    val key = whole.key
    val done: Set<Int> = CardAnswers.ticks[key]?.toSet()
        ?: card.items.indices.filter { card.items[it].done }.toSet()
    val told: Set<Int> = CardAnswers.said[key]?.let { CardAnswers.tickedIn(it)?.toSet() }
        ?: card.items.indices.filter { card.items[it].done }.toSet()
    var folded by remember(card) { mutableStateOf<Set<String>>(emptySet()) }
    var unfolded by remember(card) { mutableStateOf<Set<String>>(emptySet()) }

    fun standing(count: Int): String = card.verb?.let {
        OnyxLocalization.format("%1\$d of %2\$d %3\$s", count, card.items.size, it)
    } ?: OnyxLocalization.format("%1\$d of %2\$d done", count, card.items.size)

    AnswerBox(symbol = Symbols.ListBullet, title = null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ChecklistRing(count = done.size, total = card.items.size, mark = mark)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(text = card.title, localize = false, style = theme.headline.copy(fontWeight = FontWeight.Bold, color = socleTitleInk(theme)), maxLines = 2, overflow = TextOverflow.Ellipsis)
                BasicText(
                    text = listOfNotNull(card.subtitle, standing(done.size)).joinToString(" · "),
                    localize = false,
                    style = theme.footnote.copy(color = theme.secondaryText),
                )
            }
        }
        card.sections.forEach { (sectionTitle, indexes) ->
            val id = sectionTitle ?: ""
            val ticked = indexes.count { it in done }
            val isFolded = sectionTitle != null && id !in unfolded &&
                (id in folded || ticked == indexes.size || card.items.size > 24)
            if (sectionTitle != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onyxClickable {
                            if (isFolded) {
                                unfolded = unfolded + id; folded = folded - id
                            } else {
                                folded = folded + id; unfolded = unfolded - id
                            }
                        }
                        .padding(top = 8.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BasicText(
                        text = sectionTitle.uppercase(),
                        localize = false,
                        style = theme.caption.copy(fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                        modifier = Modifier.weight(1f),
                    )
                    if (isFolded) {
                        if (ticked == indexes.size) OnyxIcon(symbol = Symbols.CheckmarkCircle, tint = mark, size = 14.dp)
                        BasicText(text = "$ticked/${indexes.size}", localize = false, style = theme.caption.copy(color = theme.secondaryText))
                        OnyxIcon(symbol = Symbols.ChevronRight, tint = theme.secondaryText, size = 12.dp)
                    }
                }
            }
            if (!isFolded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(theme.fill),
                ) {
                    indexes.forEachIndexed { n, index ->
                        if (n > 0) CardDivider()
                        val item = card.items[index]
                        val on = index in done
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onyxClickable {
                                    val now = if (on) done - index else done + index
                                    CardAnswers.setTicks(key, now.toList())
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            ChecklistTick(on = on, mark = mark)
                            BasicText(
                                text = item.text,
                                localize = false,
                                style = theme.subheadline.copy(
                                    color = if (on) theme.secondaryText else theme.textColor,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            item.note?.let {
                                BasicText(text = it, localize = false, style = theme.footnote.copy(color = theme.secondaryText), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        if (answer != null && done != told) {
            FilledCardButton(title = "Send", symbol = Symbols.Paperplane, enabled = !busy, onClick = {
                val (shown, said) = CardWords.checklistSend(card, done)
                answer(whole, shown, said)
            })
        }
    }
}

@Composable
private fun ChecklistRing(count: Int, total: Int, mark: Color) {
    val theme = LocalOnyxTheme.current
    Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(43.dp)) {
            val stroke = 5.dp.toPx()
            drawCircle(color = theme.textColor.copy(alpha = 0.12f), style = Stroke(width = stroke))
            if (total > 0) {
                drawArc(
                    color = mark,
                    startAngle = -90f,
                    sweepAngle = 360f * count / total,
                    useCenter = false,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        BasicText(text = "$count", localize = false, style = theme.caption.copy(fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun ChecklistTick(on: Boolean, mark: Color) {
    val theme = LocalOnyxTheme.current
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(if (on) mark else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        if (on) {
            OnyxIcon(symbol = Symbols.Checkmark, tint = if (theme.dark) Color.Black else Color.White, size = 12.dp)
        } else {
            Canvas(modifier = Modifier.size(22.dp)) {
                drawCircle(color = theme.textColor.copy(alpha = 0.35f), style = Stroke(width = 1.5.dp.toPx()))
            }
        }
    }
}

// MARK: - Le formulaire

@Composable
internal fun FormCardView(card: ReplyCard.Form, whole: ReplyCard, answer: CardAnswer?, busy: Boolean) {
    val theme = LocalOnyxTheme.current
    val key = whole.key
    val answered = CardAnswers.said[key]
    var values by remember(card) { mutableStateOf<List<String>?>(null) }
    val current = values ?: card.fields.map { it.value }
    val inert = answered != null || answer == null

    fun value(index: Int): String = current.getOrNull(index) ?: card.fields[index].value
    fun setValue(index: Int, new: String) {
        val base = (values ?: card.fields.map { it.value }).toMutableList()
        base[index] = new
        values = base
    }

    val missing = card.fields.indices.any { card.fields[it].required && value(it).trim().isEmpty() }

    AnswerBox(symbol = Symbols.ListBullet, title = card.title, needsYou = answered == null && answer != null) {
        card.fields.forEachIndexed { index, field ->
            val label = field.label + if (field.required) " *" else ""
            when (field.kind) {
                ReplyCard.Form.Entry.Kind.TOGGLE -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(text = label, localize = false, style = theme.callout, modifier = Modifier.weight(1f))
                        OnyxSwitch(
                            checked = value(index).lowercase() in setOf("true", "yes", "on", "1"),
                            onCheckedChange = { if (!inert) setValue(index, if (it) "yes" else "no") },
                            enabled = !inert,
                        )
                    }
                }

                ReplyCard.Form.Entry.Kind.CHOICE -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BasicText(text = label, localize = false, style = theme.callout)
                        Box(modifier = Modifier.weight(1f))
                        CardChipsRow {
                            if (value(index).isEmpty()) {
                                CardChip(title = "Choose", enabled = false) {}
                            }
                            field.options.forEach { option ->
                                CardChip(
                                    title = option,
                                    tint = if (value(index) == option) theme.accent else null,
                                    enabled = !inert,
                                ) { setValue(index, option) }
                            }
                        }
                    }
                }

                ReplyCard.Form.Entry.Kind.DATE, ReplyCard.Form.Entry.Kind.TIME -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BasicText(text = label, localize = false, style = theme.callout, modifier = Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(theme.fill)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            OnyxTextField(
                                value = value(index),
                                onValueChange = { if (!inert) setValue(index, it) },
                                placeholder = if (field.kind == ReplyCard.Form.Entry.Kind.DATE) "yyyy-MM-dd" else "HH:mm",
                                style = theme.callout,
                                singleLine = true,
                            )
                        }
                    }
                }

                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        BasicText(text = label, localize = false, style = theme.caption.copy(fontWeight = FontWeight.Medium, color = theme.secondaryText))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(theme.fill)
                                .padding(8.dp),
                        ) {
                            OnyxTextField(
                                value = value(index),
                                onValueChange = { if (!inert) setValue(index, it) },
                                placeholder = field.label,
                                style = theme.callout,
                                singleLine = field.kind != ReplyCard.Form.Entry.Kind.LONG,
                                keyboardType = if (field.kind == ReplyCard.Form.Entry.Kind.NUMBER) KeyboardType.Decimal else KeyboardType.Text,
                            )
                        }
                    }
                }
            }
        }
        if (answered != null) {
            AnsweredLine(text = "Sent")
        } else if (answer != null) {
            Row {
                Box(modifier = Modifier.weight(1f))
                FilledCardButton(title = card.action, enabled = !missing && !busy) {
                    val (shown, said) = CardWords.formSend(card, current)
                    answer(whole, shown, said)
                }
            }
        }
    }
}

// MARK: - Le plan

@Composable
internal fun PlanCardView(card: ReplyCard.Plan, whole: ReplyCard, answer: CardAnswer?, busy: Boolean) {
    val theme = LocalOnyxTheme.current
    val key = whole.key
    val answered = CardAnswers.said[key]
    val chosen = answered?.let { CardWords.planPicked(it) }
    var picked by remember(card) {
        mutableStateOf(card.actions.indices.filter { card.actions[it].picked }.toSet())
    }
    val inert = answered != null || answer == null

    AnswerBox(
        symbol = Symbols.DocOnClipboard,
        title = card.title,
        subtitle = card.subtitle ?: "Plan for it",
        needsYou = answered == null && answer != null,
    ) {
        card.actions.forEachIndexed { index, action ->
            val on = chosen?.contains(action.title) ?: (index in picked)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (on) theme.accent.copy(alpha = 0.10f) else theme.fill)
                    .onyxClickable(enabled = !inert && !busy) {
                        picked = if (index in picked) picked - index else picked + index
                    }
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OnyxIcon(
                    symbol = if (on) Symbols.CheckmarkCircle else Symbols.Circle,
                    tint = if (on) theme.accent else theme.secondaryText,
                    size = 22.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText(text = action.title, localize = false, style = theme.callout.copy(fontWeight = FontWeight.SemiBold))
                    action.why?.let {
                        BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText), maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
                BasicText(
                    text = planWhen(action),
                    localize = false,
                    style = theme.caption2.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = if (action.at == null) theme.accent else theme.secondaryText,
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(theme.fill)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        card.note?.let {
            BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText))
        }
        if (chosen != null) {
            val titles = card.actions.map { it.title }.filter { it in chosen }
            AnsweredLine(
                text = if (titles.isEmpty()) OnyxLocalization["None picked"]
                else OnyxLocalization.format("Doing: %1\$s", titles.joinToString(", ")),
            )
        } else if (answer != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    text = OnyxLocalization.format("%1\$d of %2\$d picked", picked.size, card.actions.size),
                    localize = false,
                    style = theme.caption.copy(color = theme.secondaryText),
                    modifier = Modifier.weight(1f),
                )
                FilledCardButton(title = "Do These", enabled = picked.isNotEmpty() && !busy) {
                    val (shown, said) = CardWords.planSend(card, picked)
                    answer(whole, shown, said)
                }
            }
        }
    }
}

/** « Now », ou le jour et l'heure d'une action de plan (« Fri 7:00 AM »). */
internal fun planWhen(action: ReplyCard.Plan.Action): String {
    val at = action.at ?: return OnyxLocalization["Now"]
    val zone = java.time.ZoneId.systemDefault()
    val zoned = java.time.Instant.ofEpochMilli(at).atZone(zone)
    return if (zoned.toLocalDate() == java.time.LocalDate.now(zone)) cardTime(at, zone)
    else zoned.format(DateTimeFormatter.ofPattern("EEE h:mm a", com.onyx.app.localization.OnyxLanguage.preferred))
}
