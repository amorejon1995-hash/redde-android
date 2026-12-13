package com.onyx.app.ui.chat.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onyx.app.data.local.CardAnswers
import com.onyx.app.data.model.ReplyCard
import com.onyx.app.data.model.key
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.tapLabel
import com.onyx.app.ui.design.socleTitleInk
import com.onyx.app.ui.design.OnyxTextField
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * Les cartes d'information R2 (port des vues de la référence, une par famille) : le score, la
 * recette, le colis, le vol, les films, la conversion, la bourse, la comparaison, l'agenda, la
 * boîte de réception et la demande de clé. Plusieurs portent une pastille « Refresh » — ou une
 * demande de suite — qui repart à l'agent dans ses mots exacts ; une carte répondue montre
 * « Asked for the latest » au lieu de la pastille.
 */

// MARK: - Les mots des pastilles d'information

internal object InfoWords {

    fun scoreRefresh(card: ReplyCard.Scores): Pair<String, String> {
        val games = card.games.joinToString("; ") { game ->
            "${game.away.name} at ${game.home.name}" + (game.league?.let { " ($it)" } ?: "")
        }
        return "Update the score" to
            "the user tapped Refresh on the score card: look up $games again with your tools and show a fresh 'score' card; never guess a score"
    }

    fun deliveryRefresh(card: ReplyCard.Delivery): Pair<String, String> {
        val named = listOfNotNull(card.carrier, card.tracking?.let { "tracking $it" }, card.title?.let { "($it)" })
            .joinToString(" ")
        return "Check on the package" to
            "the user tapped Refresh on the delivery card: look up $named again with your tools and show a fresh 'delivery' card; " +
            "never guess a status, a place or a date"
    }

    fun flightRefresh(card: ReplyCard.Trip): Pair<String, String> {
        val flights = card.legs.joinToString("; ") { leg ->
            val named = listOfNotNull(leg.airline, leg.number).joinToString(" ")
            val route = "${leg.from.code ?: leg.from.city ?: "?"}→${leg.to.code ?: leg.to.city ?: "?"}"
            val when_ = leg.departs?.let { " departing ${cardIso(it.date, it.zoneId)}" } ?: ""
            (if (named.isEmpty()) route else "$named ($route)") + when_
        }
        val shown = if (card.legs.size > 1) "Check on my flights" else "Check on my flight"
        return shown to "the user tapped Refresh on the flight card: look up $flights again with your tools and show a fresh 'flight' card; " +
            "never guess a time, a gate or a status"
    }

    fun stockRefresh(card: ReplyCard.Quotes): Pair<String, String> {
        val symbols = card.items.joinToString(", ") { it.symbol }
        return OnyxLocalization.format("Update %1\$s", symbols) to
            "the user tapped Refresh on the stock card: look up $symbols again with your tools and show a fresh 'stock' card with its " +
            "'as_of' time; never guess a price, and never buy or sell anything"
    }
}

/** La pastille Refresh d'une carte d'information, ou sa ligne répondue. */
@Composable
private fun RefreshChip(whole: ReplyCard, busy: Boolean, make: () -> Pair<String, String>, answer: CardAnswer?) {
    val answered = CardAnswers.said[whole.key]
    if (answered != null) {
        if (answered.contains("tapped Refresh")) {
            AnsweredLine(text = "Asked for the latest", modifier = Modifier.padding(start = 6.dp))
        }
    } else if (answer != null) {
        CardChipsRow {
            CardChip(title = "Refresh", symbol = Symbols.ArrowClockwise, enabled = !busy) {
                val (shown, said) = make()
                answer(whole, shown, said)
            }
        }
    }
}

// MARK: - Le score

@Composable
internal fun ScoreCardView(card: ReplyCard.Scores, whole: ReplyCard, answer: CardAnswer?, busy: Boolean) {
    val theme = LocalOnyxTheme.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CardBox {
            card.games.forEachIndexed { index, game ->
                if (index > 0) CardDivider()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TeamLine(game.away, game.status == ReplyCard.Scores.Game.Status.FINAL && game.winner == ReplyCard.Scores.Team.Side.AWAY)
                        TeamLine(game.home, game.status == ReplyCard.Scores.Game.Status.FINAL && game.winner == ReplyCard.Scores.Team.Side.HOME)
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val status = when (game.status) {
                            ReplyCard.Scores.Game.Status.FINAL -> OnyxLocalization["Final"]
                            ReplyCard.Scores.Game.Status.LIVE ->
                                listOfNotNull(game.period, game.clock).joinToString(" · ").ifEmpty { OnyxLocalization["Live"] }

                            ReplyCard.Scores.Game.Status.UPCOMING ->
                                game.start?.let { cardDayTime(it) } ?: ""
                        }
                        BasicText(text = status, localize = false, style = theme.footnote.copy(fontWeight = FontWeight.SemiBold, color = if (game.status == ReplyCard.Scores.Game.Status.LIVE) theme.error else theme.secondaryText))
                        listOfNotNull(game.league, game.venue, game.broadcast).joinToString(" · ").ifEmpty { null }?.let {
                            BasicText(text = it, localize = false, style = theme.caption2.copy(color = theme.tertiaryText), maxLines = 1)
                        }
                    }
                }
            }
            card.note?.let {
                BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText))
            }
        }
        if (card.games.any { it.status != ReplyCard.Scores.Game.Status.FINAL }) {
            RefreshChip(whole, busy, make = { InfoWords.scoreRefresh(card) }, answer = answer)
        }
    }
}

@Composable
private fun TeamLine(team: ReplyCard.Scores.Team, won: Boolean) {
    val theme = LocalOnyxTheme.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(teamColor(team.color)),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(text = team.mark, localize = false, style = theme.caption2.copy(fontWeight = FontWeight.Bold, color = Color.White))
        }
        BasicText(
            text = team.name,
            localize = false,
            style = theme.subheadline.copy(fontWeight = if (won) FontWeight.Bold else FontWeight.Normal),
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        team.record?.let {
            BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.tertiaryText))
        }
        BasicText(
            text = team.score?.toString() ?: "–",
            localize = false,
            style = theme.headline.copy(fontWeight = if (won) FontWeight.Bold else FontWeight.Normal, color = socleTitleInk(theme)),
        )
    }
}

/** La couleur d'une équipe, comme l'agent l'a donnée (« #0077C0 ») ; gris sinon. */
private fun teamColor(hex: String?): Color {
    if (hex == null) return Color.Gray
    return runCatching {
        val cleaned = hex.trim().removePrefix("#")
        val value = cleaned.toLong(16)
        if (cleaned.length == 6) {
            Color(
                ((value shr 16) and 0xFF).toInt(),
                ((value shr 8) and 0xFF).toInt(),
                (value and 0xFF).toInt(),
            )
        } else {
            Color.Gray
        }
    }.getOrDefault(Color.Gray)
}

// MARK: - La recette

/** Une quantité de recette en mots de cuisine : « 1 ½ », « ⅔ », « 2 ». */
internal fun recipeQuantity(value: Double): String {
    val whole = Math.floor(value).toLong()
    val rest = value - whole
    val fractions = listOf(
        0.125 to "⅛", 0.25 to "¼", 1.0 / 3 to "⅓", 0.375 to "⅜",
        0.5 to "½", 0.625 to "⅝", 2.0 / 3 to "⅔", 0.75 to "¾", 0.875 to "⅞",
    )
    val glyph = fractions.minByOrNull { abs(it.first - rest) }?.takeIf { abs(it.first - rest) < 0.04 }?.second
    return when {
        glyph != null && whole > 0 -> "$whole $glyph"
        glyph != null -> glyph
        rest < 0.04 -> whole.toString()
        else -> plainNumber((Math.round(value * 100) / 100.0))
    }
}

/** Un ingrédient échelonné, en une ligne : « 1 ½ cups flour ». */
internal fun ingredientLine(ingredient: ReplyCard.Recipe.Ingredient, scale: Double): String {
    val amount = ingredient.amount?.let { base ->
        val scaled = base * scale
        val top = ingredient.upTo?.let { it * scale }
        if (top != null && top != scaled) "${recipeQuantity(scaled)}–${recipeQuantity(top)}" else recipeQuantity(scaled)
    }
    return listOfNotNull(amount, ingredient.unit, ingredient.name).joinToString(" ")
}

@Composable
internal fun RecipeCardView(card: ReplyCard.Recipe, whole: ReplyCard, answer: CardAnswer?, busy: Boolean) {
    val theme = LocalOnyxTheme.current
    val context = LocalContext.current
    val key = whole.key
    val answered = CardAnswers.said[key]
    var servings by remember(card) { mutableStateOf(card.servings ?: 1) }
    val scale = if (card.servings != null && card.servings!! > 0) servings.toDouble() / card.servings!! else 1.0
    // **1.3.127 — les unités et le mode cuisson** : le système propre de la recette,
    // celui que la personne choisit, et la ligne d'un ingrédient dans ce système-là
    // (converti seulement quand il diffère du sien ; sinon seulement échelonné).
    val ownUnits = remember(card) { com.onyx.app.data.model.RecipeUnits.unitsOf(card) }
    var pickedUnits by remember(card) { mutableStateOf<com.onyx.app.data.model.RecipeUnits.Units?>(null) }
    val units = pickedUnits ?: ownUnits
    val converting = units != null && units != ownUnits
    var cooking by remember(card) { mutableStateOf(false) }
    val lineOf: (ReplyCard.Recipe.Ingredient) -> String = { ingredient ->
        if (converting) {
            ingredientLine(com.onyx.app.data.model.RecipeUnits.converted(ingredient, scale, units!!), 1.0)
        } else {
            ingredientLine(ingredient, scale)
        }
    }
    val ticksKey = "$key#ingredients"
    val ticked: Set<Int> = CardAnswers.ticks[ticksKey]?.toSet() ?: emptySet()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CardBox {
            card.image?.let { CardImage(url = it, modifier = Modifier.fillMaxWidth().height(150.dp)) }
            BasicText(text = card.title, localize = false, style = theme.headline.copy(fontWeight = FontWeight.Bold, color = socleTitleInk(theme)))
            card.summary?.let {
                BasicText(text = it, localize = false, style = theme.subheadline.copy(color = theme.secondaryText))
            }
            val times = mutableListOf<Pair<String, String>>()
            card.prep?.let { times.add("Prep" to cardDuration(it)) }
            card.cook?.let { times.add("Cook" to cardDuration(it)) }
            if (card.allTime != null && (card.total != null || times.size == 2)) {
                times.add("Total" to cardDuration(card.allTime!!))
            }
            if (times.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    times.forEach { (name, value) ->
                        Column {
                            BasicText(text = name, style = theme.caption2.copy(color = theme.tertiaryText))
                            BasicText(text = value, localize = false, style = theme.footnote.copy(fontWeight = FontWeight.SemiBold))
                        }
                    }
                }
            }
            if (card.servings != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BasicText(text = "Servings", style = theme.footnote.copy(color = theme.secondaryText))
                    StepperButton2(symbol = Symbols.MinusCircle, enabled = servings > 1) { servings-- }
                    BasicText(text = "$servings", localize = false, style = theme.footnote.copy(fontWeight = FontWeight.Bold))
                    StepperButton2(symbol = Symbols.PlusCircle, enabled = servings < 100) { servings++ }
                }
            }
            if (ownUnits != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BasicText(text = "Units", style = theme.footnote.copy(color = theme.secondaryText))
                    BasicText(
                        text = "US",
                        localize = false,
                        style = theme.footnote.copy(
                            fontWeight = if (units == com.onyx.app.data.model.RecipeUnits.Units.US) FontWeight.Bold else FontWeight.Normal,
                            color = if (units == com.onyx.app.data.model.RecipeUnits.Units.US) theme.accent else theme.secondaryText,
                        ),
                        modifier = Modifier.onyxClickable { pickedUnits = com.onyx.app.data.model.RecipeUnits.Units.US },
                    )
                    BasicText(
                        text = "Metric",
                        localize = false,
                        style = theme.footnote.copy(
                            fontWeight = if (units == com.onyx.app.data.model.RecipeUnits.Units.METRIC) FontWeight.Bold else FontWeight.Normal,
                            color = if (units == com.onyx.app.data.model.RecipeUnits.Units.METRIC) theme.accent else theme.secondaryText,
                        ),
                        modifier = Modifier.onyxClickable { pickedUnits = com.onyx.app.data.model.RecipeUnits.Units.METRIC },
                    )
                }
            }
            if (card.ingredients.isNotEmpty()) {
                CardDivider()
                var lastSection: String? = null
                var first = true
                card.ingredients.forEachIndexed { index, ingredient ->
                    if (ingredient.section != null && ingredient.section != lastSection) {
                        lastSection = ingredient.section
                        BasicText(
                            text = ingredient.section!!.uppercase(),
                            localize = false,
                            style = theme.caption.copy(fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                            modifier = Modifier.padding(top = if (first) 0.dp else 6.dp, bottom = 2.dp),
                        )
                    }
                    first = false
                    val on = index in ticked
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onyxClickable {
                                val now = if (on) ticked - index else ticked + index
                                CardAnswers.setTicks(ticksKey, now.toList())
                            }
                            .padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        OnyxIcon(
                            symbol = if (on) Symbols.CheckmarkCircle else Symbols.Circle,
                            tint = if (on) theme.success else theme.tertiaryText,
                            size = 17.dp,
                        )
                        BasicText(
                            text = lineOf(ingredient),
                            localize = false,
                            style = theme.subheadline.copy(color = if (on) theme.secondaryText else theme.textColor),
                        )
                    }
                }
            }
            if (card.steps.isNotEmpty()) {
                CardDivider()
                card.steps.forEachIndexed { index, step ->
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        BasicText(
                            text = "${index + 1}",
                            localize = false,
                            style = theme.footnote.copy(fontWeight = FontWeight.Bold, color = theme.accent),
                            modifier = Modifier.width(16.dp),
                        )
                        BasicText(
                            text = if (converting) com.onyx.app.data.model.RecipeUnits.convertedStep(step, units!!) else step,
                            localize = false,
                            style = theme.subheadline,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            val sourceLine = listOfNotNull(card.source, card.url?.let { Uri.parse(it).host }).firstOrNull()
            if (sourceLine != null) {
                BasicText(
                    text = if (card.url != null) OnyxLocalization.format("View Recipe at %1\$s", sourceLine) else sourceLine,
                    localize = false,
                    style = theme.footnote.copy(fontWeight = FontWeight.SemiBold, color = theme.accent),
                    modifier = if (card.url != null) {
                        Modifier.onyxClickable {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(card.url))) }
                        }
                    } else {
                        Modifier
                    },
                )
            }
            card.note?.let {
                BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText))
            }
        }
        if (card.steps.isNotEmpty()) {
            BasicText(
                text = OnyxLocalization["Start Cooking"],
                style = theme.footnote.copy(fontWeight = FontWeight.SemiBold, color = theme.accent),
                modifier = Modifier.padding(start = 6.dp).onyxClickable { cooking = true },
            )
        }
        if (cooking) {
            CookingScreen(
                card = card.copy(
                    servings = servings,
                    ingredients = card.ingredients.map { ingredient ->
                        if (units != null) {
                            com.onyx.app.data.model.RecipeUnits.converted(ingredient, scale, units)
                        } else {
                            ingredient.copy(
                                amount = ingredient.amount?.times(scale),
                                upTo = ingredient.upTo?.times(scale),
                            )
                        }
                    },
                    steps = card.steps.map { step ->
                        if (converting) com.onyx.app.data.model.RecipeUnits.convertedStep(step, units!!) else step
                    },
                ),
                onClose = { cooking = false },
            )
        }
        if (answered != null) {
            val chip = RecipeFollowUp.askedIn(answered)
            AnsweredLine(
                text = chip?.let { OnyxLocalization.format("Asked: %1\$s", OnyxLocalization[it.title]) } ?: OnyxLocalization["Asked"],
                modifier = Modifier.padding(start = 6.dp),
            )
        } else if (answer != null) {
            CardChipsRow {
                RecipeFollowUp.entries.forEach { chip ->
                    CardChip(title = chip.title, enabled = !busy) {
                        val lines = card.ingredients.map { lineOf(it) }
                        val (shown, said) = RecipeWords.ask(chip, card, servings, lines)
                        answer(whole, shown, said)
                    }
                }
            }
        }
    }
}

internal enum class RecipeFollowUp(val title: String, val marker: String) {
    VEGETARIAN("Make it vegetarian", "tapped \"Make it vegetarian\""),
    SHOPPING("Shopping list", "tapped \"Shopping list\""),
    ;

    companion object {
        fun askedIn(said: String): RecipeFollowUp? = entries.firstOrNull { said.contains(it.marker) }
    }
}

internal object RecipeWords {
    fun ask(chip: RecipeFollowUp, card: ReplyCard.Recipe, servings: Int, lines: List<String>): Pair<String, String> {
        val start = "the user ${chip.marker} under the recipe card \"${card.title}\"" +
            (card.url?.let { " ($it)" } ?: "") +
            (if (card.servings != null) ", set to $servings servings: " else ": ")
        return when (chip) {
            RecipeFollowUp.VEGETARIAN ->
                OnyxLocalization.format("Make the %1\$s vegetarian", card.title) to start +
                    "give a vegetarian version, swapping out the meat and fish (and fish sauce, gelatin, meat stock) for what works best " +
                    "in this dish, as a new 'recipe' card with the same servings; say in a line what you swapped. If a real vegetarian " +
                    "recipe for it exists, look it up with your tools and use it; never make up a source or a link"

            RecipeFollowUp.SHOPPING ->
                OnyxLocalization.format("Make a shopping list for the %1\$s", card.title) to start +
                    "show what to buy as a 'checklist' card (its 'items' grouped by the store's 'section', e.g. Produce, Dairy, " +
                    "Pantry, each with its amount as a 'note'; leave out salt, pepper, oil and water unless they matter). The " +
                    "ingredients for these servings: ${lines.joinToString("; ")}. Then answer in a line"
        }
    }
}

// MARK: - Le colis

@Composable
internal fun DeliveryCardView(card: ReplyCard.Delivery, whole: ReplyCard, answer: CardAnswer?, busy: Boolean) {
    val theme = LocalOnyxTheme.current
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CardBox {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OnyxIcon(symbol = Symbols.Tray, tint = theme.accent, size = 20.dp)
                Column(modifier = Modifier.weight(1f)) {
                    card.title?.let {
                        BasicText(text = it, localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.SemiBold))
                    }
                    val fromLine = listOfNotNull(card.from, card.carrier).joinToString(" · ")
                    if (fromLine.isNotEmpty()) {
                        BasicText(text = fromLine, localize = false, style = theme.caption.copy(color = theme.secondaryText))
                    }
                }
                BasicText(
                    text = card.status ?: deliveryStageName(card.stage),
                    localize = false,
                    style = theme.footnote.copy(
                        fontWeight = FontWeight.Bold,
                        color = when {
                            card.problem -> theme.error
                            card.stage == ReplyCard.Delivery.Stage.DELIVERED -> theme.success
                            else -> theme.accent
                        },
                    ),
                )
            }
            // La piste des quatre étapes.
            val stageIndex = when (card.stage) {
                ReplyCard.Delivery.Stage.ORDERED -> 0
                ReplyCard.Delivery.Stage.SHIPPED -> 1
                ReplyCard.Delivery.Stage.OUT_FOR_DELIVERY -> 2
                ReplyCard.Delivery.Stage.DELIVERED -> 3
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                for (step in 0..3) {
                    if (step > 0) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(2.dp)
                                .background(if (step <= stageIndex) theme.accent else theme.separator),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(if (step == stageIndex) 11.dp else 8.dp)
                            .clip(CircleShape)
                            .background(if (step <= stageIndex) theme.accent else theme.separator),
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("Ordered", "Shipped", "Out for delivery", "Delivered").forEachIndexed { index, name ->
                    BasicText(
                        text = name,
                        style = theme.caption2.copy(
                            color = if (index == stageIndex) theme.textColor else theme.tertiaryText,
                            fontWeight = if (index == stageIndex) FontWeight.Bold else FontWeight.Normal,
                        ),
                    )
                }
            }
            val expected = when {
                card.stage == ReplyCard.Delivery.Stage.DELIVERED && card.deliveredAt != null ->
                    OnyxLocalization.format("Delivered %1\$s", cardDayTime(card.deliveredAt!!))

                card.expected != null ->
                    OnyxLocalization.format("Expected %1\$s", if (card.expectedAllDay) cardDay(card.expected!!) else cardDayTime(card.expected!!)) +
                        (card.window?.let { " · $it" } ?: "")

                card.expectedWords != null -> card.expectedWords
                else -> null
            }
            expected?.let {
                BasicText(text = it, localize = false, style = theme.footnote.copy(color = theme.secondaryText))
            }
            if (card.tracking != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(theme.fill)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BasicText(text = card.tracking!!, localize = false, style = theme.footnote.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    OnyxIcon(
                        symbol = Symbols.DocOnDoc,
                        tint = theme.accent,
                        size = 15.dp,
                        modifier = Modifier
                            .tapLabel(OnyxLocalization["Copy tracking number"])
                            .onyxClickable(pressedScale = 0.9f) {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("tracking", card.tracking))
                            },
                    )
                    if (card.url != null) {
                        OnyxIcon(
                            symbol = Symbols.Safari,
                            tint = theme.accent,
                            size = 15.dp,
                            modifier = Modifier
                                .tapLabel(OnyxLocalization["Track on the carrier's page"])
                                .onyxClickable(pressedScale = 0.9f) {
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(card.url))) }
                                },
                        )
                    }
                }
            }
            if (card.events.isNotEmpty()) {
                CardDivider()
                card.events.forEachIndexed { index, scan ->
                    if (index > 0) CardDivider()
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            BasicText(text = scan.text, localize = false, style = theme.footnote.copy(fontWeight = FontWeight.Medium))
                            scan.place?.let {
                                BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText))
                            }
                        }
                        scan.at?.let {
                            BasicText(text = cardDayTime(it), localize = false, style = theme.caption.copy(color = theme.tertiaryText))
                        }
                    }
                }
            }
            card.note?.let {
                BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText))
            }
        }
        if (card.stage != ReplyCard.Delivery.Stage.DELIVERED) {
            RefreshChip(whole, busy, make = { InfoWords.deliveryRefresh(card) }, answer = answer)
        }
    }
}

private fun deliveryStageName(stage: ReplyCard.Delivery.Stage): String = when (stage) {
    ReplyCard.Delivery.Stage.ORDERED -> OnyxLocalization["Ordered"]
    ReplyCard.Delivery.Stage.SHIPPED -> OnyxLocalization["Shipped"]
    ReplyCard.Delivery.Stage.OUT_FOR_DELIVERY -> OnyxLocalization["Out for delivery"]
    ReplyCard.Delivery.Stage.DELIVERED -> OnyxLocalization["Delivered"]
}

// MARK: - Le vol

@Composable
internal fun FlightCardView(card: ReplyCard.Trip, whole: ReplyCard, answer: CardAnswer?, busy: Boolean) {
    val theme = LocalOnyxTheme.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CardBox {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OnyxIcon(symbol = Symbols.Airplane, tint = theme.accent, size = 19.dp)
                Column(modifier = Modifier.weight(1f)) {
                    card.title?.let {
                        BasicText(text = it, localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.SemiBold))
                    }
                    card.confirmation?.let {
                        BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText))
                    }
                }
            }
            card.legs.forEachIndexed { index, leg ->
                if (index > 0) CardDivider()
                FlightLeg(leg)
            }
            card.note?.let {
                BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText))
            }
        }
        if (card.legs.any { it.status != ReplyCard.Trip.Flight.Status.LANDED && it.status != ReplyCard.Trip.Flight.Status.CANCELLED }) {
            RefreshChip(whole, busy, make = { InfoWords.flightRefresh(card) }, answer = answer)
        }
    }
}

@Composable
private fun FlightLeg(leg: ReplyCard.Trip.Flight) {
    val theme = LocalOnyxTheme.current
    val statusName = when (leg.status) {
        ReplyCard.Trip.Flight.Status.SCHEDULED -> OnyxLocalization["Scheduled"]
        ReplyCard.Trip.Flight.Status.ON_TIME -> OnyxLocalization["On time"]
        ReplyCard.Trip.Flight.Status.DELAYED -> OnyxLocalization["Delayed"]
        ReplyCard.Trip.Flight.Status.BOARDING -> OnyxLocalization["Boarding"]
        ReplyCard.Trip.Flight.Status.DEPARTED -> OnyxLocalization["Departed"]
        ReplyCard.Trip.Flight.Status.LANDED -> OnyxLocalization["Landed"]
        ReplyCard.Trip.Flight.Status.CANCELLED -> OnyxLocalization["Cancelled"]
        ReplyCard.Trip.Flight.Status.DIVERTED -> OnyxLocalization["Diverted"]
    }
    val statusColor = when (leg.status) {
        ReplyCard.Trip.Flight.Status.DELAYED, ReplyCard.Trip.Flight.Status.CANCELLED, ReplyCard.Trip.Flight.Status.DIVERTED -> theme.error
        ReplyCard.Trip.Flight.Status.ON_TIME, ReplyCard.Trip.Flight.Status.LANDED -> theme.success
        else -> theme.secondaryText
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText(
                text = listOfNotNull(leg.airline, leg.number).joinToString(" "),
                localize = false,
                style = theme.footnote.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.weight(1f),
            )
            leg.seat?.let {
                BasicText(text = OnyxLocalization.format("Seat %1\$s", it), localize = false, style = theme.caption.copy(color = theme.secondaryText))
            }
            BasicText(
                text = leg.statusWords ?: statusName,
                localize = false,
                style = theme.footnote.copy(fontWeight = FontWeight.SemiBold, color = statusColor),
            )
        }
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AirportEnd(leg.from, leg.departs, leg.departsNew, Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                OnyxIcon(symbol = Symbols.Airplane, tint = theme.tertiaryText, size = 14.dp)
                leg.flightTime?.let {
                    BasicText(text = cardDuration(it), localize = false, style = theme.caption2.copy(color = theme.tertiaryText))
                }
            }
            AirportEnd(leg.to, leg.arrives, leg.arrivesNew, Modifier.weight(1f), end = true)
        }
    }
}

@Composable
private fun AirportEnd(
    airport: ReplyCard.Trip.Airport,
    time: ReplyCard.Trip.Time?,
    newTime: ReplyCard.Trip.Time?,
    modifier: Modifier = Modifier,
    end: Boolean = false,
) {
    val theme = LocalOnyxTheme.current
    Column(modifier = modifier, horizontalAlignment = if (end) Alignment.End else Alignment.Start) {
        BasicText(
            text = airport.code ?: airport.city ?: "",
            localize = false,
            style = theme.headline.copy(fontWeight = FontWeight.Bold, color = socleTitleInk(theme)),
        )
        val cityLine = listOfNotNull(airport.city?.takeIf { it != airport.code }, airport.name?.takeIf { airport.code != null }).joinToString(" · ")
        if (cityLine.isNotEmpty()) {
            BasicText(text = cityLine, localize = false, style = theme.caption.copy(color = theme.secondaryText), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (time != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    text = cardTime(time.date, time.zoneId),
                    localize = false,
                    style = theme.footnote.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = if (newTime != null) theme.secondaryText else theme.textColor,
                    ),
                )
                if (newTime != null) {
                    BasicText(
                        text = "→ " + cardTime(newTime.date, newTime.zoneId),
                        localize = false,
                        style = theme.footnote.copy(fontWeight = FontWeight.Bold, color = theme.error),
                    )
                }
            }
            BasicText(text = cardDay(time.date, time.zoneId), localize = false, style = theme.caption2.copy(color = theme.tertiaryText))
        }
        val gateLine = listOfNotNull(
            airport.terminal?.let { OnyxLocalization.format("Terminal %1\$s", it) },
            airport.gate?.let { OnyxLocalization.format("Gate %1\$s", it) },
        ).joinToString(" · ")
        if (gateLine.isNotEmpty()) {
            BasicText(text = gateLine, localize = false, style = theme.caption.copy(color = theme.secondaryText))
        }
    }
}


// MARK: - Les films et séries

@Composable
internal fun ShowCardView(card: ReplyCard.Shows, whole: ReplyCard, answer: CardAnswer?, busy: Boolean) {
    val theme = LocalOnyxTheme.current
    val context = LocalContext.current
    val key = whole.key
    val answered = CardAnswers.said[key]
    val lead = card.items[card.lead]

    fun open(item: ReplyCard.Shows.Title) {
        val url = item.url ?: item.trailer ?: "https://tv.apple.com/search?term=" +
            Uri.encode(item.name.replace(Regex("\\s*\\((?:19|20)\\d\\d\\)\\s*$"), ""))
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CardBox {
            card.title?.let {
                BasicText(text = it, localize = false, style = theme.footnote.copy(fontWeight = FontWeight.SemiBold, color = theme.secondaryText))
            }
            // Le choix en grand.
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CardImage(url = lead.poster ?: lead.backupPoster, modifier = Modifier.width(76.dp).height(114.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    BasicText(text = lead.name, localize = false, style = theme.headline.copy(fontWeight = FontWeight.Bold, color = socleTitleInk(theme)))
                    val facts = mutableListOf<String>()
                    lead.year?.let { facts.add(if (lead.endYear != null) "$it–${lead.endYear}" else "$it") }
                    facts.add(if (lead.format == ReplyCard.Shows.Title.Format.SERIES) OnyxLocalization["Series"] else OnyxLocalization["Movie"])
                    lead.seasons?.let { facts.add(OnyxLocalization.format("%1\$d seasons", it)) }
                    lead.runtime?.let { facts.add(cardDuration(it)) }
                    BasicText(text = facts.joinToString(" · "), localize = false, style = theme.caption.copy(color = theme.secondaryText))
                    lead.ratings.forEach { rating ->
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            OnyxIcon(symbol = Symbols.StarFill, tint = theme.warning, size = 12.dp)
                            BasicText(
                                text = listOfNotNull(rating.source, rating.value).joinToString(" "),
                                localize = false,
                                style = theme.footnote.copy(fontWeight = FontWeight.Medium),
                            )
                        }
                    }
                    if (lead.genres.isNotEmpty()) {
                        BasicText(text = lead.genres.joinToString(", "), localize = false, style = theme.caption.copy(color = theme.secondaryText))
                    }
                    lead.overview?.let {
                        BasicText(text = it, localize = false, style = theme.footnote.copy(color = theme.secondaryText), maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                    lead.by?.let {
                        BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.tertiaryText), maxLines = 1)
                    }
                    if (lead.watch.isNotEmpty()) {
                        BasicText(
                            text = OnyxLocalization.format("On %1\$s", lead.watch.joinToString(", ")),
                            localize = false,
                            style = theme.footnote.copy(fontWeight = FontWeight.Medium, color = theme.accent),
                        )
                    }
                }
            }
            if (card.items.size > 1) {
                CardDivider()
                card.items.forEachIndexed { index, item ->
                    if (index == card.lead) return@forEachIndexed
                    if (index > 0 && index - 1 != card.lead) CardDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onyxClickable { open(item) }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CardImage(url = item.poster ?: item.backupPoster, modifier = Modifier.width(34.dp).height(50.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            BasicText(text = item.name, localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val facts = mutableListOf<String>()
                            item.year?.let { facts.add(if (item.endYear != null) "$it–${item.endYear}" else "$it") }
                            item.ratings.firstOrNull()?.let { facts.add(it.value) }
                            if (item.watch.isNotEmpty()) facts.add(item.watch.joinToString(", "))
                            BasicText(text = facts.joinToString(" · "), localize = false, style = theme.caption.copy(color = theme.secondaryText), maxLines = 1)
                        }
                        OnyxIcon(
                            symbol = if (item.format == ReplyCard.Shows.Title.Format.SERIES) Symbols.Tv else Symbols.Film,
                            tint = theme.tertiaryText,
                            size = 15.dp,
                        )
                    }
                }
            }
            card.note?.let {
                BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText))
            }
        }
        if (answered != null) {
            val chip = ShowFollowUp.askedIn(answered)
            AnsweredLine(
                text = chip?.let { OnyxLocalization.format("Asked: %1\$s", OnyxLocalization[it.title]) } ?: OnyxLocalization["Asked"],
                modifier = Modifier.padding(start = 6.dp),
            )
        } else if (answer != null) {
            CardChipsRow {
                ShowFollowUp.entries.forEach { chip ->
                    CardChip(
                        title = chip.title,
                        symbol = if (chip == ShowFollowUp.SIMILAR) Symbols.Sparkles else Symbols.Tv,
                        enabled = !busy,
                    ) {
                        val (shown, said) = ShowWords.ask(chip, card)
                        answer(whole, shown, said)
                    }
                }
            }
        }
    }
}

internal enum class ShowFollowUp(val title: String, val marker: String) {
    SIMILAR("Similar picks", "tapped \"Similar picks\""),
    WATCH("Where can I watch it?", "tapped \"Where can I watch it?\""),
    ;

    companion object {
        fun askedIn(said: String): ShowFollowUp? = entries.firstOrNull { said.contains(it.marker) }
    }
}

internal object ShowWords {
    fun ask(chip: ShowFollowUp, card: ReplyCard.Shows): Pair<String, String> {
        val lead = card.items[card.lead]
        val named = "\"${lead.name}\"" + (lead.year?.let { " ($it)" } ?: "")
        val start = "the user ${chip.marker} under the show card: "
        return when (chip) {
            ShowFollowUp.SIMILAR -> {
                val seen = card.items.joinToString(", ") { it.name }
                OnyxLocalization.format("More like %1\$s", lead.name) to start +
                    "suggest a few titles like $named, not these ($seen); look them up with your tools and show them as a new 'show' " +
                    "card, your pick first; never make up a rating, a year or a link. Then answer in a line"
            }

            ShowFollowUp.WATCH ->
                OnyxLocalization.format("Where can I watch %1\$s?", lead.name) to start +
                    "look up where $named is streaming, to rent or to buy now, in the person's country, with your tools, and show it " +
                    "as a 'show' card with 'watch'; never guess a service. Then answer in a line"
        }
    }
}

// MARK: - La conversion

@Composable
internal fun ConversionCardView(card: ReplyCard.Conversion, whole: ReplyCard) {
    val theme = LocalOnyxTheme.current
    var amountText by remember(card) { mutableStateOf(plainNumber(card.amount)) }
    val amount = amountText.replace(",", ".").toDoubleOrNull()
    val result = amount?.let { card.convert(it) }

    CardBox {
        card.title?.let {
            BasicText(text = it, localize = false, style = theme.footnote.copy(fontWeight = FontWeight.SemiBold, color = theme.secondaryText))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(theme.fill)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                OnyxTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    placeholder = plainNumber(card.amount),
                    style = theme.headline.copy(fontWeight = FontWeight.Bold, color = socleTitleInk(theme)),
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal,
                )
            }
            BasicText(text = card.from, localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.SemiBold))
            OnyxIcon(symbol = Symbols.Swap, tint = theme.secondaryText, size = 17.dp)
            Column(modifier = Modifier.weight(1f)) {
                BasicText(
                    text = result?.let { plainNumber(it) } ?: "—",
                    localize = false,
                    style = theme.headline.copy(fontWeight = FontWeight.Bold, color = socleTitleInk(theme)),
                )
                BasicText(text = card.to, localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.SemiBold))
            }
        }
        card.rows.forEach { row ->
            CardFact(label = row.label, value = row.value)
        }
        val under = listOfNotNull(
            if (card.isCurrency && card.rate != null) {
                OnyxLocalization.format("1 %1\$s = %2\$s %3\$s", card.from, plainNumber(card.rate!!), card.to)
            } else {
                null
            },
            card.asOf?.let { OnyxLocalization.format("As of %1\$s", cardDayTime(it)) } ?: card.asOfWords,
            card.source,
        ).joinToString(" · ")
        if (under.isNotEmpty()) {
            BasicText(text = under, localize = false, style = theme.caption.copy(color = theme.tertiaryText))
        }
        card.note?.let {
            BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText))
        }
    }
}

// MARK: - La bourse

@Composable
internal fun StockCardView(card: ReplyCard.Quotes, whole: ReplyCard, answer: CardAnswer?, busy: Boolean) {
    val theme = LocalOnyxTheme.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CardBox {
            card.items.forEachIndexed { index, quote ->
                if (index > 0) CardDivider()
                QuoteRow(quote)
            }
            card.note?.let {
                BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText))
            }
        }
        RefreshChip(whole, busy, make = { InfoWords.stockRefresh(card) }, answer = answer)
    }
}

@Composable
private fun QuoteRow(quote: ReplyCard.Quotes.Quote) {
    val theme = LocalOnyxTheme.current
    val up = quote.direction > 0
    val down = quote.direction < 0
    val moveColor = when {
        up -> theme.success
        down -> theme.error
        else -> theme.secondaryText
    }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                BasicText(text = quote.symbol, localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.Bold))
                listOfNotNull(quote.name, quote.exchange).joinToString(" · ").ifEmpty { null }?.let {
                    BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText), maxLines = 1)
                }
            }
            if (quote.points.size >= 2) {
                Sparkline(points = quote.points, color = moveColor, modifier = Modifier.width(64.dp).height(24.dp))
            }
            Column(horizontalAlignment = Alignment.End) {
                BasicText(
                    text = cardMoney(quote.price, quote.currency) ?: plainNumber(quote.price),
                    localize = false,
                    style = theme.headline.copy(fontWeight = FontWeight.Bold, color = socleTitleInk(theme)),
                )
                val move = listOfNotNull(
                    quote.change?.let { (if (it > 0) "+" else "") + plainNumber(it) },
                    quote.percent?.let { (if (it > 0) "+" else "") + plainNumber(it) + "%" },
                ).joinToString("  ")
                if (move.isNotEmpty()) {
                    BasicText(text = move, localize = false, style = theme.footnote.copy(fontWeight = FontWeight.SemiBold, color = moveColor))
                }
            }
        }
        val facts = mutableListOf<String>()
        if (quote.open != null) facts.add(OnyxLocalization.format("Open %1\$s", plainNumber(quote.open!!)))
        if (quote.low != null && quote.high != null) {
            facts.add(OnyxLocalization.format("Day %1\$s – %2\$s", plainNumber(quote.low!!), plainNumber(quote.high!!)))
        }
        if (quote.yearLow != null && quote.yearHigh != null) {
            facts.add(OnyxLocalization.format("Year %1\$s – %2\$s", plainNumber(quote.yearLow!!), plainNumber(quote.yearHigh!!)))
        }
        quote.marketCap?.let { facts.add(OnyxLocalization.format("Cap %1\$s", bigNumber(it))) }
        quote.volume?.let { facts.add(OnyxLocalization.format("Vol %1\$s", bigNumber(it))) }
        if (facts.isNotEmpty()) {
            BasicText(
                text = facts.joinToString(" · "),
                localize = false,
                style = theme.caption.copy(color = theme.secondaryText),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                maxLines = 1,
            )
        }
        val asOf = listOfNotNull(
            quote.asOf?.let { OnyxLocalization.format("As of %1\$s", cardDayTime(it)) } ?: quote.asOfWords,
            if (quote.delayed == true) OnyxLocalization["Delayed"] else null,
            quote.market,
        ).joinToString(" · ")
        if (asOf.isNotEmpty()) {
            BasicText(text = asOf, localize = false, style = theme.caption2.copy(color = theme.tertiaryText))
        }
    }
}

/** Un grand nombre en lettres de bourse : « 2.71T », « 184.5B », « 932M ». */
internal fun bigNumber(value: Double): String = when {
    abs(value) >= 1e12 -> plainNumber(value / 1e12) + "T"
    abs(value) >= 1e9 -> plainNumber(value / 1e9) + "B"
    abs(value) >= 1e6 -> plainNumber(value / 1e6) + "M"
    abs(value) >= 1e3 -> plainNumber(value / 1e3) + "K"
    else -> plainNumber(value)
}

@Composable
private fun Sparkline(points: List<Double>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val low = points.min()
        val high = points.max()
        val span = (high - low).takeIf { it > 0 } ?: 1.0
        val path = Path()
        points.forEachIndexed { index, point ->
            val x = if (points.size == 1) size.width / 2 else size.width * index / (points.size - 1)
            val y = size.height - ((point - low) / span * (size.height - 4f)).toFloat() - 2f
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path = path, color = color, style = Stroke(width = 1.5.dp.toPx()))
    }
}

// MARK: - La comparaison

@Composable
internal fun CompareCardView(card: ReplyCard.Comparison) {
    val theme = LocalOnyxTheme.current
    CardBox {
        card.title?.let {
            BasicText(text = it, localize = false, style = theme.headline.copy(fontWeight = FontWeight.Bold, color = socleTitleInk(theme)))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            card.options.forEachIndexed { index, option ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (card.pick == index) theme.accent.copy(alpha = 0.10f) else theme.fill)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (card.pick == index) {
                        BasicText(text = "Pick", style = theme.caption2.copy(fontWeight = FontWeight.Bold, color = theme.accent))
                    }
                    BasicText(text = option.name, localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.Bold))
                    option.pros.forEach { pro ->
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            OnyxIcon(symbol = Symbols.Checkmark, tint = theme.success, size = 11.dp)
                            BasicText(text = pro, localize = false, style = theme.caption)
                        }
                    }
                    option.cons.forEach { con ->
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            OnyxIcon(symbol = Symbols.Xmark, tint = theme.error, size = 11.dp)
                            BasicText(text = con, localize = false, style = theme.caption)
                        }
                    }
                }
            }
        }
        card.rows.forEach { row ->
            CardDivider()
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                BasicText(text = row.criterion, localize = false, style = theme.caption.copy(fontWeight = FontWeight.SemiBold, color = theme.secondaryText))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.values.forEachIndexed { index, value ->
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (row.best == index) {
                                OnyxIcon(symbol = Symbols.CheckmarkCircle, tint = theme.success, size = 13.dp)
                            }
                            BasicText(
                                text = value,
                                localize = false,
                                style = theme.footnote.copy(fontWeight = if (row.best == index) FontWeight.SemiBold else FontWeight.Normal),
                            )
                        }
                    }
                }
            }
        }
        card.verdict?.let {
            CardDivider()
            BasicText(text = it, localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.Medium))
        }
    }
}

// MARK: - L'agenda

@Composable
internal fun AgendaCardView(card: ReplyCard.Agenda) {
    val theme = LocalOnyxTheme.current
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    var expanded by remember(card) { mutableStateOf<Set<String>>(emptySet()) }

    CardBox {
        card.title?.let {
            BasicText(text = it, localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.SemiBold))
        }
        if (card.byDay.isEmpty()) {
            BasicText(text = "Nothing on the calendar", style = theme.footnote.copy(color = theme.secondaryText))
        }
        card.byDay.forEachIndexed { dayIndex, (day, events) ->
            if (dayIndex > 0) CardDivider()
            val date = runCatching { LocalDate.parse(day) }.getOrNull()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (date == today) theme.accent else theme.fill),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BasicText(
                            text = date?.format(DateTimeFormatter.ofPattern("EEE", com.onyx.app.localization.OnyxLanguage.preferred))?.uppercase() ?: "",
                            localize = false,
                            style = theme.caption2.copy(fontWeight = FontWeight.Bold, color = if (date == today) theme.userText else theme.secondaryText),
                        )
                        BasicText(
                            text = date?.dayOfMonth?.toString() ?: "",
                            localize = false,
                            style = theme.headline.copy(fontWeight = FontWeight.Bold, color = if (date == today) theme.userText else theme.textColor),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    BasicText(
                        text = when (date) {
                            today -> OnyxLocalization["Today"]
                            today.plusDays(1) -> OnyxLocalization["Tomorrow"]
                            else -> date?.format(DateTimeFormatter.ofPattern("EEEE, MMM d", com.onyx.app.localization.OnyxLanguage.preferred)) ?: day
                        },
                        localize = false,
                        style = theme.subheadline.copy(fontWeight = FontWeight.SemiBold),
                    )
                    BasicText(
                        text = if (events.isEmpty()) OnyxLocalization["Nothing on"]
                        else OnyxLocalization.format("%1\$d events", events.size),
                        localize = false,
                        style = theme.caption.copy(color = theme.secondaryText),
                    )
                }
            }
            if (events.isEmpty()) {
                BasicText(
                    text = "Free",
                    style = theme.footnote.copy(color = theme.tertiaryText),
                    modifier = Modifier.padding(start = 50.dp),
                )
            }
            events.forEach { event ->
                val eventKey = "${event.day}|${event.start}|${event.title}"
                val isOpen = eventKey in expanded
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onyxClickable { expanded = if (isOpen) expanded - eventKey else expanded + eventKey }
                        .padding(start = 50.dp, top = 3.dp, bottom = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(30.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(eventColor(event.color)),
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        BasicText(text = event.title, localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.Medium), maxLines = if (isOpen) 3 else 1, overflow = TextOverflow.Ellipsis)
                        val line = if (event.allDay) {
                            OnyxLocalization["All day"]
                        } else {
                            cardTime(event.start, zone) + (event.end?.let { " – " + cardTime(it, zone) } ?: "")
                        } + (event.location?.let { " · $it" } ?: "")
                        BasicText(text = line, localize = false, style = theme.caption.copy(color = theme.secondaryText), maxLines = 1)
                        if (isOpen) {
                            event.calendar?.let {
                                BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.tertiaryText))
                            }
                            event.notes?.let {
                                BasicText(text = it, localize = false, style = theme.footnote.copy(color = theme.secondaryText))
                            }
                        }
                    }
                    if (event.allDay) {
                        BasicText(text = "All day", style = theme.caption2.copy(color = theme.tertiaryText))
                    }
                }
            }
            // Les trous libres de deux heures et plus, comme la référence les nomme.
            freeStretches(events, zone).forEach { stretch ->
                BasicText(
                    text = stretch,
                    localize = false,
                    style = theme.caption.copy(color = theme.tertiaryText),
                    modifier = Modifier.padding(start = 50.dp, top = 1.dp),
                )
            }
        }
        card.source?.let {
            BasicText(text = it, localize = false, style = theme.caption2.copy(color = theme.tertiaryText))
        }
    }
}

/** Les trous libres ≥ 2 h entre les événements d'un jour (9:00–17:00), en mots. */
private fun freeStretches(events: List<ReplyCard.Agenda.Event>, zone: ZoneId): List<String> {
    val timed = events.filter { !it.allDay }.sortedBy { it.start }
    if (timed.isEmpty()) return emptyList()
    val out = mutableListOf<String>()
    var cursor = timed.first().start
    // Le premier trou compte depuis le premier événement : la référence lit la journée entière,
    // ici on reste entre le premier et le dernier événement pour ne rien inventer.
    for (event in timed) {
        val gapStart = cursor
        if (event.start - gapStart >= 2 * 3_600_000L) {
            out.add(OnyxLocalization.format("Free %1\$s – %2\$s", cardTime(gapStart, zone), cardTime(event.start, zone)))
        }
        cursor = maxOf(cursor, event.end ?: event.start)
    }
    return out
}

/** La couleur d'un calendrier, comme l'outil l'a donnée (« #F7C204 »). */
private fun eventColor(hex: String?): Color = teamColor(hex)

// MARK: - La boîte de réception

@Composable
internal fun InboxCardView(card: ReplyCard.Inbox, onOpenMail: ((String) -> Unit)?) {
    val theme = LocalOnyxTheme.current
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OnyxIcon(symbol = Symbols.Tray, tint = theme.accent, size = 18.dp)
            Column(modifier = Modifier.weight(1f)) {
                BasicText(text = card.title ?: "Your mail", style = theme.subheadline.copy(fontWeight = FontWeight.SemiBold))
                card.account?.let {
                    BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText))
                }
            }
        }
        card.buckets.forEachIndexed { index, pile ->
            if (index > 0) CardDivider()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OnyxIcon(symbol = bucketSymbol(pile.bucket), tint = theme.secondaryText, size = 15.dp)
                BasicText(
                    text = bucketName(pile.bucket),
                    localize = false,
                    style = theme.subheadline.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f),
                )
                BasicText(text = pile.count.toString(), localize = false, style = theme.footnote.copy(fontWeight = FontWeight.Bold, color = theme.secondaryText))
            }
            pile.threads.forEach { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (onOpenMail != null) {
                                Modifier.onyxClickable {
                                    // Pas de lecteur de courrier dans l'app : le tape demande le
                                    // courriel à l'agent, avec son identifiant de fil.
                                    onOpenMail(
                                        OnyxLocalization.format(
                                            "Read the email “%1\$s” from %2\$s (id %3\$s)",
                                            row.subject, row.from, row.id,
                                        ),
                                    )
                                }
                            } else {
                                Modifier
                            },
                        )
                        .padding(start = 25.dp, top = 3.dp, bottom = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (row.unread) {
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(theme.accent).align(Alignment.CenterVertically))
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        BasicText(
                            text = row.from,
                            localize = false,
                            style = theme.footnote.copy(fontWeight = if (row.unread) FontWeight.Bold else FontWeight.Medium),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        BasicText(
                            text = row.subject,
                            localize = false,
                            style = theme.footnote.copy(fontWeight = if (row.unread) FontWeight.SemiBold else FontWeight.Normal),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        row.summary?.let {
                            BasicText(text = it, localize = false, style = theme.caption.copy(color = theme.secondaryText), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

private fun bucketName(bucket: String): String = when (bucket) {
    "important" -> OnyxLocalization["Important"]
    "needs_reply" -> OnyxLocalization["Needs reply"]
    "fyi" -> OnyxLocalization["FYI"]
    "receipts" -> OnyxLocalization["Receipts"]
    "notifications" -> OnyxLocalization["Notifications"]
    "promotions" -> OnyxLocalization["Promotions"]
    "newsletters" -> OnyxLocalization["Newsletters"]
    "unsorted" -> OnyxLocalization["Unsorted"]
    else -> bucket.removePrefix("p-").replace('-', ' ')
}

private fun bucketSymbol(bucket: String): Int = when (bucket) {
    "important" -> Symbols.ExclamationCircle
    "needs_reply" -> Symbols.TextBubble
    "receipts" -> Symbols.Doc
    "notifications" -> Symbols.Bell
    else -> Symbols.Tray
}

// MARK: - La demande de clé

@Composable
internal fun KeyAskCardView(card: ReplyCard.KeyAsk, onKeyAsk: (ReplyCard.KeyAsk) -> Unit) {
    val theme = LocalOnyxTheme.current
    val done = CardAnswers.said["key|${card.id}"]
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(theme.accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                OnyxIcon(symbol = Symbols.Key, tint = theme.accent, size = 16.dp)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                BasicText(
                    text = OnyxLocalization.format("A key is asked for: %1\$s", card.name),
                    localize = false,
                    style = theme.subheadline.copy(fontWeight = FontWeight.SemiBold),
                )
                if (card.why.isNotEmpty()) {
                    BasicText(text = card.why, localize = false, style = theme.caption.copy(color = theme.secondaryText), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                BasicText(
                    text = if (card.profile == "default") OnyxLocalization["Your main agent's .env"]
                    else OnyxLocalization.format("%1\$s's .env", card.profile),
                    localize = false,
                    style = theme.caption.copy(color = theme.tertiaryText),
                )
            }
        }
        if (done != null) {
            AnsweredLine(text = if (done == "set") OnyxLocalization["Saved"] else OnyxLocalization["Declined"])
        } else {
            Row {
                Box(modifier = Modifier.weight(1f))
                FilledCardButton(title = "Add Key…", enabled = true) { onKeyAsk(card) }
            }
        }
    }
}
