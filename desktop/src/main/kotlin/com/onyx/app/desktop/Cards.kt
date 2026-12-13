package com.onyx.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.ReplyCard
import com.onyx.app.data.model.key
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Las tarjetas de respuesta de la app de escritorio. La de plan es la completa, como
 * en la original y en el puerto Android (`AnswerCardViews.PlanCardView`): casillas
 * marcables, estados Now/hora, contador «N of M picked» y el botón «Do These», que
 * responde al agente con las mismas palabras que la referencia (`CardWords.planSend`:
 * lo mostrado «Do these: …» y la nota `plan {json}` que el agente lee, llevada por
 * `CardNote`). Las demás tarjetas se pintan como una ficha oscura con su título: su
 * render completo es el de las tarjetas ricas, fuera de esta capa visual.
 */

// MARK: - Las palabras de la respuesta de un plan (puras, probadas)

object PlanWords {
    /** La nota de un plan: `plan {json}`, las claves como `JSONSerialization` las ordena. */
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

    /** (lo que el hilo muestra, lo que el agente lee) al pulsar «Do These». */
    fun planSend(card: ReplyCard.Plan, picked: Set<Int>): Pair<String, String> {
        val chosen = picked.sorted().map { card.actions[it] }
        return "Do these: ${chosen.joinToString(", ") { it.title }}" to planNote(card, picked)
    }

    /** Los títulos que una respuesta de plan eligió, desde su nota. */
    fun planPicked(said: String): Set<String> {
        val start = said.indexOf("plan {")
        if (start < 0) return emptySet()
        val body = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(said.substring(start + 5)) as? JsonObject
        }.getOrNull() ?: return emptySet()
        val rows = ((body["now"] as? JsonArray).orEmpty() + (body["later"] as? JsonArray).orEmpty())
        return rows.mapNotNull { row ->
            ((row as? JsonObject)?.get("title") as? JsonPrimitive)?.contentOrNullCompat
        }.toSet()
    }

    /** «Now», o el día y la hora de una acción («Fri 7:00 AM»). */
    fun planWhen(action: ReplyCard.Plan.Action): String {
        val at = action.at ?: return "Now"
        val zone = ZoneId.systemDefault()
        val zoned = Instant.ofEpochMilli(at).atZone(zone)
        return if (zoned.toLocalDate() == LocalDate.now(zone)) {
            zoned.format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
        } else {
            zoned.format(DateTimeFormatter.ofPattern("EEE h:mm a", Locale.US))
        }
    }
}

private val JsonPrimitive.contentOrNullCompat: String?
    get() = if (isString) content else null

// MARK: - La tarjeta de plan

/**
 * La tarjeta de plan de la foto oficial: cabecera con el icono de la lista, el título,
 * el subtítulo y la pastilla NEEDS YOU; las acciones como filas marcables; el pie con
 * el contador y «Do These». [answered] (los títulos ya elegidos en una respuesta
 * anterior) la deja inerte, con su línea «Doing: …».
 */
@Composable
fun PlanCardView(
    card: ReplyCard.Plan,
    answered: Set<String>?,
    busy: Boolean,
    onDoThese: (card: ReplyCard.Plan, picked: Set<Int>) -> Unit,
) {
    var picked by remember(card) {
        mutableStateOf(card.actions.indices.filter { card.actions[it].picked }.toSet())
    }
    val inert = answered != null
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = Modifier.fillMaxWidth()
            .clip(shape)
            .background(RP.Surface)
            .border(1.dp, RP.Warm.copy(alpha = if (inert) 0.15f else 0.4f), shape)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(RP.Accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Text("☰", color = RP.AccentText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    card.title,
                    color = RP.Text,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    card.subtitle ?: "Plan for it",
                    color = RP.Text4,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!inert) {
                Text(
                    "NEEDS YOU",
                    color = RP.Warm,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(RP.Warm.copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        card.actions.forEachIndexed { index, action ->
            val on = answered?.contains(action.title) ?: (index in picked)
            Row(
                modifier = Modifier.fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (on) RP.Accent.copy(alpha = 0.10f) else RP.Surface2)
                    .clickable(enabled = !inert && !busy) {
                        picked = if (index in picked) picked - index else picked + index
                    }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(22.dp)
                        .clip(CircleShape)
                        .background(if (on) RP.Accent else Color.Transparent)
                        .border(if (on) 0.dp else 1.5.dp, RP.Text4, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (on) CheckIcon(Color.White, Modifier.size(13.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        action.title,
                        color = RP.Text,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    action.why?.let {
                        Text(
                            it,
                            color = RP.Text4,
                            fontSize = 12.5.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    PlanWords.planWhen(action),
                    color = if (action.at == null) RP.AccentText else RP.Text4,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(RP.Surface3)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        card.note?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = RP.Text4, fontSize = 12.5.sp)
        }
        Spacer(Modifier.height(10.dp))
        if (answered != null) {
            val titles = card.actions.map { it.title }.filter { it in answered }
            Text(
                if (titles.isEmpty()) "None picked" else "Doing: ${titles.joinToString(", ")}",
                color = RP.Text4,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${picked.size} of ${card.actions.size} picked",
                    color = RP.Text4,
                    fontSize = 12.5.sp,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier.height(40.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (picked.isNotEmpty() && !busy) RP.Accent else RP.Surface3)
                        .clickable(enabled = picked.isNotEmpty() && !busy) { onDoThese(card, picked) }
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Do These",
                        color = if (picked.isNotEmpty() && !busy) Color.White else RP.Text5,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

// MARK: - Las demás tarjetas (ficha oscura con su título)

/** El título que una tarjeta enseña, para la ficha genérica. */
fun ReplyCard.displayTitle(): String? = when (this) {
    is ReplyCard.Plan -> title
    is ReplyCard.Choice -> title
    is ReplyCard.Checklist -> title
    is ReplyCard.Form -> title
    is ReplyCard.Review -> title
    is ReplyCard.Reminder -> title
    else -> null
}

/**
 * Una tarjeta que no es de plan: la ficha oscura mínima (la tarjeta rica completa
 * necesita la capa de tarjetas de la referencia; aquí no se pierde de vista).
 */
@Composable
fun GenericCardView(card: ReplyCard) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(shape)
            .background(RP.Surface)
            .border(1.dp, RP.Line, shape)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(RP.Accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Text("▦", color = RP.AccentText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Text(
            card.displayTitle() ?: card::class.simpleName ?: "Card",
            color = RP.Text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Todas las tarjetas de una respuesta: el plan entero, las demás como ficha. */
@Composable
fun ReplyCardsView(
    cards: List<ReplyCard>,
    answeredFor: (ReplyCard) -> Set<String>?,
    busy: Boolean,
    onDoThese: (card: ReplyCard.Plan, picked: Set<Int>) -> Unit,
) {
    for (card in cards) {
        Spacer(Modifier.height(8.dp))
        when (card) {
            is ReplyCard.Plan -> PlanCardView(card, answeredFor(card), busy, onDoThese)
            else -> GenericCardView(card)
        }
    }
}

/** La clave estable de una tarjeta (la misma que usa `CardNote`). */
val ReplyCard.answerKey: String get() = key
