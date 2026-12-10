package com.onyx.app.ui.chat.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onyx.app.data.local.CardAnswers
import com.onyx.app.data.model.ReplyCard
import com.onyx.app.data.model.ReplyCards
import com.onyx.app.data.model.homeCurrency
import com.onyx.app.data.model.key
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.socleTitleInk
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/**
 * La carte d'achat (port de `PurchaseCard.swift`, dessin « F ») : le choix de l'agent en grand —
 * sa photo, son prix, où il se vend, ce qu'il vaut d'habitude (la jauge d'aubaine), pourquoi lui —
 * puis les autres, repliés, qui s'ouvrent sur leurs pour, contre et fiches ; quand les prix ont
 * été lus ; « Watch price » au pied ; et les pastilles qui demandent la suite à l'agent. Rien
 * n'achète : le bouton ouvre la page du magasin.
 */

internal enum class PurchaseFollowUp(val title: String, val marker: String, val symbol: Int) {
    CHEAPER("Cheaper options", "tapped \"Cheaper options\"", Symbols.Tag),
    COMPARE("Compare the top two", "tapped \"Compare the top two\"", Symbols.SliderHorizontal3),
    WHY("Why this one?", "tapped \"Why this one?\"", Symbols.InfoCircle),
    WATCH("Watch price", "tapped \"Watch price\"", Symbols.Bell),
    ;

    companion object {
        fun askedIn(said: String): PurchaseFollowUp? = entries.firstOrNull { said.contains(it.marker) }

        /** Les pastilles d'une carte : Compare avec deux produits distincts, Why avec un choix. */
        fun followUps(card: ReplyCard.Purchase): List<PurchaseFollowUp> = entries.filter { chip ->
            when (chip) {
                CHEAPER -> true
                COMPARE -> card.items.size >= 2 && !oneProduct(card)
                WHY -> card.hasPick
                WATCH -> false
            }
        }

        /** Un même produit en plusieurs magasins : mêmes noms, ou un numéro de modèle partagé. */
        fun oneProduct(card: ReplyCard.Purchase): Boolean {
            if (card.items.size < 2 || card.items.any { it.retailer.isNullOrEmpty() }) return false
            val names = card.items.map { it.name.lowercase() }
            if (names.toSet().size == 1) return true
            fun models(name: String): Set<String> =
                name.split(Regex("[^\\p{L}\\p{N}-]+")).filter {
                    it.length >= 3 && it.any { c -> c.isDigit() } && it.any { c -> c.isLetter() }
                }.toSet()
            val first = models(names.first())
            return names.drop(1).fold(first) { acc, name -> acc intersect models(name) }.isNotEmpty()
        }
    }
}

internal object PurchaseWords {

    /** Le choix d'abord, puis les autres comme l'agent les a donnés. */
    fun order(card: ReplyCard.Purchase): List<Int> =
        listOf(card.lead) + card.items.indices.filter { it != card.lead }

    fun ask(chip: PurchaseFollowUp, card: ReplyCard.Purchase): Pair<String, String> {
        val ordered = order(card).map { card.items[it] }
        val title = card.title ?: "the recommendations"
        fun named(product: ReplyCard.Purchase.Product): String =
            "\"${product.name}\"" + (product.price?.let {
                " (${plainNumber(it)} ${product.currency ?: ReplyCards.homeCurrency()})"
            } ?: "")
        val start = "the user ${chip.marker} under the purchase card \"$title\": "
        return when (chip) {
            PurchaseFollowUp.CHEAPER ->
                "Show me cheaper options" to start +
                    "look up cheaper ones than these (${ordered.joinToString(", ") { named(it) }}) with your tools and show them as a " +
                    "new 'purchase' card, the pick first; never make up prices, ratings or links. Then answer in a line"

            PurchaseFollowUp.COMPARE -> {
                val a = ordered[0]
                val b = ordered[minOf(1, ordered.size - 1)]
                "Compare the ${a.name} and the ${b.name}" to start +
                    "compare ${named(a)} and ${named(b)} side by side in a few lines: the price, what each does better, who each suits, " +
                    "and which to get"
            }

            PurchaseFollowUp.WHY -> {
                val pick = ordered[0]
                "Why the ${pick.name}?" to start +
                    "say in a few lines why you picked ${named(pick)} over the others, and what would make another one the better buy"
            }

            PurchaseFollowUp.WATCH -> {
                val pick = ordered[0]
                val at = (pick.retailer?.let { " at $it" } ?: "") + (pick.url?.let { " ($it)" } ?: "")
                "Watch the price of the ${pick.name}" to start +
                    "keep an eye on the price of ${named(pick)}$at with keep_an_eye_on (find it with tool_search if it isn't loaded), " +
                    "each morning for 30 days, and tell me only when it drops below what it is now or goes out of stock. Then answer in a line"
            }
        }
    }
}

/** Le vert d'une bonne affaire, et l'orange d'une mauvaise (les teintes de la référence). */

@Composable
internal fun PurchaseCardView(card: ReplyCard.Purchase, whole: ReplyCard, answer: CardAnswer?, busy: Boolean) {
    val theme = LocalOnyxTheme.current
    val context = LocalContext.current
    val key = whole.key
    val answered = CardAnswers.said[key]
    var showsAll by remember(card) { mutableStateOf(false) }
    var open by remember(card) { mutableStateOf<Set<Int>>(emptySet()) }
    val ordered = remember(card) { PurchaseWords.order(card) }
    val lead = card.items[card.lead]
    val byStore = remember(card) { PurchaseFollowUp.oneProduct(card) }
    val good = theme.success
    val bad = theme.warning

    fun openUrl(url: String?) {
        if (url == null) return
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CardBox {
            // L'en-tête : la photo, le nom, la marque et le stock, les étoiles.
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CardImage(url = lead.image, modifier = Modifier.size(64.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (!byStore) {
                        card.title?.let {
                            BasicText(text = it, localize = false, style = theme.footnote.copy(fontWeight = FontWeight.SemiBold, color = theme.secondaryText), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    BasicText(
                        text = if (byStore) (card.title ?: lead.name) else lead.name,
                        localize = false,
                        style = theme.headline.copy(color = socleTitleInk(theme)),
                    )
                    val line = listOfNotNull(
                        lead.brand,
                        when (lead.availability) {
                            ReplyCard.Purchase.Availability.IN_STOCK -> OnyxLocalization["In stock"]
                            ReplyCard.Purchase.Availability.OUT_OF_STOCK -> OnyxLocalization["Out of stock"]
                            null -> null
                        },
                    )
                    if (line.isNotEmpty()) {
                        BasicText(text = line.joinToString(" · "), localize = false, style = theme.subheadline.copy(color = theme.secondaryText), maxLines = 1)
                    }
                    if (!byStore && lead.rating != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BasicText(text = cardStars(lead.rating!!), localize = false, style = theme.footnote.copy(color = theme.warning))
                            lead.reviews?.let {
                                BasicText(text = "($it)", localize = false, style = theme.footnote.copy(color = theme.secondaryText))
                            }
                        }
                    }
                }
            }

            // Le verdict : le mot de l'agent, le prix en grand, où, et l'ancien prix.
            val priceText = cardMoney(lead.price, lead.currency ?: ReplyCards.homeCurrency()) ?: lead.priceWords
            if (priceText != null) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (card.hasPick) {
                        (lead.badge ?: "Pick")?.let { badge ->
                            BasicText(
                                text = badge.uppercase(),
                                localize = false,
                                style = theme.caption.copy(fontWeight = FontWeight.Bold, color = theme.accent),
                                maxLines = 1,
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BasicText(text = priceText, localize = false, style = theme.largeTitle.copy(fontWeight = FontWeight.Bold, color = socleTitleInk(theme)))
                        lead.retailer?.let {
                            BasicText(
                                text = OnyxLocalization.format("at %1\$s", it),
                                localize = false,
                                style = theme.body.copy(color = theme.secondaryText),
                                maxLines = 1,
                            )
                        }
                    }
                    val usual = card.usual
                    val was = lead.wasPrice
                    when {
                        usual != null && lead.price != null && usual > 0 -> {
                            val off = Math.round((usual - lead.price!!) / usual * 100).toInt()
                            DealMeter(fraction = (lead.price!! / usual).toFloat().coerceIn(0f, 1f), good = off >= 0, goodColor = good, badColor = bad)
                            BasicText(
                                text = if (off >= 1) {
                                    OnyxLocalization.format("Usually %1\$s — %2\$d%% less here", cardMoney(usual, lead.currency ?: ReplyCards.homeCurrency()) ?: "", off)
                                } else if (off <= -1) {
                                    OnyxLocalization.format("Usually %1\$s — %2\$d%% more here", cardMoney(usual, lead.currency ?: ReplyCards.homeCurrency()) ?: "", -off)
                                } else {
                                    OnyxLocalization.format("Usually %1\$s", cardMoney(usual, lead.currency ?: ReplyCards.homeCurrency()) ?: "")
                                },
                                localize = false,
                                style = theme.subheadline.copy(color = if (off >= 1) good else if (off <= -1) bad else theme.secondaryText),
                            )
                        }

                        was != null && lead.price != null && was > lead.price!! -> {
                            val off = Math.round((was - lead.price!!) / was * 100).toInt()
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                BasicText(
                                    text = cardMoney(was, lead.currency ?: ReplyCards.homeCurrency()) ?: "",
                                    localize = false,
                                    style = theme.subheadline.copy(color = theme.secondaryText, textDecoration = TextDecoration.LineThrough),
                                )
                                if (off >= 1) {
                                    BasicText(
                                        text = OnyxLocalization.format("Save %1\$d%%", off),
                                        localize = false,
                                        style = theme.subheadline.copy(fontWeight = FontWeight.SemiBold, color = good),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            lead.why?.let {
                BasicText(text = it, localize = false, style = theme.subheadline.copy(color = theme.secondaryText))
            }
            if (lead.url != null) {
                FilledCardButton(
                    title = lead.retailer?.let { OnyxLocalization.format("View at %1\$s", it) } ?: OnyxLocalization["View Product"],
                    enabled = true,
                ) { openUrl(lead.url) }
            }

            // Les autres, repliés en une rangée.
            if (ordered.size > 1) {
                CardDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onyxClickable { showsAll = !showsAll }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OnyxIcon(symbol = Symbols.SquareStack3dUp, tint = theme.secondaryText, size = 18.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        BasicText(
                            text = if (byStore) OnyxLocalization.format("%1\$d stores checked", ordered.size)
                            else OnyxLocalization.format("%1\$d options", ordered.size),
                            localize = false,
                            style = theme.subheadline.copy(fontWeight = FontWeight.SemiBold),
                        )
                        val range = priceRange(card)
                        if (range != null) {
                            BasicText(text = range, localize = false, style = theme.caption.copy(color = theme.secondaryText), maxLines = 1)
                        }
                    }
                    OnyxIcon(symbol = if (showsAll) Symbols.ChevronUp else Symbols.ChevronDown, tint = theme.secondaryText, size = 14.dp)
                }
                if (showsAll) {
                    ordered.drop(1).forEach { index ->
                        val product = card.items[index]
                        CardDivider()
                        ProductRow(
                            product = product,
                            expanded = index in open,
                            onToggle = { open = if (index in open) open - index else open + index },
                            onOpen = { openUrl(product.url) },
                        )
                    }
                }
            }

            // Le pied : quand les prix ont été lus, et Watch price.
            val note = card.note ?: card.checked?.let {
                OnyxLocalization.format("Prices checked %1\$s", cardDayTime(it))
            }
            if (note != null || (answered == null && answer != null)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (note != null) {
                        BasicText(text = note, localize = false, style = theme.caption.copy(color = theme.tertiaryText), modifier = Modifier.weight(1f))
                    } else {
                        Box(modifier = Modifier.weight(1f))
                    }
                    if (answered == null && answer != null) {
                        CardChip(title = PurchaseFollowUp.WATCH.title, symbol = Symbols.Bell, enabled = !busy) {
                            val (shown, said) = PurchaseWords.ask(PurchaseFollowUp.WATCH, card)
                            answer(whole, shown, said)
                        }
                    }
                }
            }
        }

        // Les pastilles de suite, ou la ligne de ce qui a été demandé.
        if (answered != null) {
            val chip = PurchaseFollowUp.askedIn(answered)
            AnsweredLine(
                text = chip?.let { OnyxLocalization.format("Asked: %1\$s", OnyxLocalization[it.title]) }
                    ?: OnyxLocalization["Asked"],
                modifier = Modifier.padding(start = 6.dp),
            )
        } else if (answer != null) {
            CardChipsRow {
                PurchaseFollowUp.followUps(card).forEach { chip ->
                    CardChip(title = chip.title, symbol = chip.symbol, enabled = !busy) {
                        val (shown, said) = PurchaseWords.ask(chip, card)
                        answer(whole, shown, said)
                    }
                }
            }
        }
    }
}

/** La jauge d'aubaine : où le prix se tient face à son prix habituel. */
@Composable
private fun DealMeter(fraction: Float, good: Boolean, goodColor: Color, badColor: Color) {
    val theme = LocalOnyxTheme.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(theme.fill),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(if (good) goodColor else badColor),
        )
    }
}

/** « $79.99 – $129.00 » quand les prix, d'une même monnaie, s'étalent. */
private fun priceRange(card: ReplyCard.Purchase): String? {
    val priced = card.items.mapNotNull { product ->
        product.price?.let { it to (product.currency ?: ReplyCards.homeCurrency()) }
    }
    if (priced.size < 2 || priced.map { it.second }.toSet().size != 1) return null
    val low = priced.minOf { it.first }
    val high = priced.maxOf { it.first }
    if (low >= high) return null
    val currency = priced.first().second
    return "${cardMoney(low, currency)} – ${cardMoney(high, currency)}"
}

@Composable
private fun ProductRow(
    product: ReplyCard.Purchase.Product,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val out = product.availability == ReplyCard.Purchase.Availability.OUT_OF_STOCK
    Column(
        modifier = Modifier.padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().onyxClickable(onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CardImage(url = product.image, modifier = Modifier.size(40.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                BasicText(
                    text = product.name,
                    localize = false,
                    style = theme.subheadline.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = if (out) theme.tertiaryText else theme.textColor,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val facts = listOfNotNull(
                    product.rating?.let { "${plainNumber(it)} (${product.reviews ?: ""})".trim() },
                    product.retailer,
                    if (out) OnyxLocalization["Out of stock"] else null,
                )
                if (facts.isNotEmpty()) {
                    BasicText(text = facts.joinToString(" · "), localize = false, style = theme.caption.copy(color = theme.secondaryText), maxLines = 1)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                (cardMoney(product.price, product.currency ?: ReplyCards.homeCurrency()) ?: product.priceWords)?.let {
                    BasicText(text = it, localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.Bold))
                }
                product.wasPrice?.let { was ->
                    if (product.price != null && was > product.price!!) {
                        BasicText(
                            text = cardMoney(was, product.currency ?: ReplyCards.homeCurrency()) ?: "",
                            localize = false,
                            style = theme.caption.copy(color = theme.tertiaryText, textDecoration = TextDecoration.LineThrough),
                        )
                    }
                }
            }
            OnyxIcon(symbol = if (expanded) Symbols.ChevronUp else Symbols.ChevronDown, tint = theme.secondaryText, size = 12.dp)
        }
        if (expanded) {
            product.why?.let {
                BasicText(text = it, localize = false, style = theme.footnote.copy(color = theme.secondaryText))
            }
            if (product.pros.isNotEmpty()) {
                product.pros.forEach { pro ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OnyxIcon(symbol = Symbols.Checkmark, tint = theme.success, size = 12.dp)
                        BasicText(text = pro, localize = false, style = theme.footnote)
                    }
                }
            }
            if (product.cons.isNotEmpty()) {
                product.cons.forEach { con ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OnyxIcon(symbol = Symbols.Xmark, tint = theme.error, size = 12.dp)
                        BasicText(text = con, localize = false, style = theme.footnote)
                    }
                }
            }
            product.specs.forEach { spec ->
                CardFact(label = spec.name, value = spec.value)
            }
            if (product.url != null) {
                CardChip(
                    title = product.retailer?.let { OnyxLocalization.format("View at %1\$s", it) } ?: OnyxLocalization["View Product"],
                    symbol = Symbols.Safari,
                ) { onOpen() }
            }
        }
    }
}
