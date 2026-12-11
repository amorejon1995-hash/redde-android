package com.onyx.app.ui.chat.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onyx.app.data.model.ReplyCard
import com.onyx.app.localization.OnyxLanguage
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.OnyxSpace
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale

/**
 * Les morceaux des cartes R2 (1.3.103) : le cadre d'une carte qui se répond (`AnswerBox`, miroir
 * de celui de la référence), la ligne d'une carte répondue, les pastilles et les boutons, les
 * formats (l'argent, les heures) et l'image d'une carte, chargée sans bibliothèque — l'app n'en
 * a pas, et une image qui manque ne casse jamais la carte.
 */

/** Ce qu'un tape sur une carte envoie : la carte, le message montré, et ce que l'agent lit. */
typealias CardAnswer = (card: ReplyCard, shown: String, said: String) -> Unit

/** Le cadre d'une carte qui attend sa réponse : sa marque, son titre, et « Needs you » tant qu'elle attend. */
@Composable
internal fun AnswerBox(
    symbol: Int,
    title: String?,
    subtitle: String? = null,
    needsYou: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val theme = LocalOnyxTheme.current
    CardBox {
        if (title != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(theme.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    OnyxIcon(symbol = symbol, tint = theme.accent, size = 16.dp)
                }
                androidx.compose.foundation.layout.Column(modifier = Modifier.weight(1f)) {
                    BasicText(text = title, localize = false, style = theme.subheadline.copy(fontWeight = FontWeight.SemiBold))
                    if (subtitle != null) {
                        BasicText(text = subtitle, localize = false, style = theme.caption.copy(color = theme.secondaryText))
                    }
                }
                if (needsYou) {
                    BasicText(
                        text = "Needs you",
                        style = theme.caption2.copy(
                            fontWeight = FontWeight.Bold,
                            color = theme.warning,
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(theme.warning.copy(alpha = 0.16f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
        }
        content()
    }
}

/** Comment une carte a été répondue, sous elle. */
@Composable
internal fun AnsweredLine(text: String, modifier: Modifier = Modifier) {
    val theme = LocalOnyxTheme.current
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        OnyxIcon(symbol = Symbols.CheckmarkCircle, tint = theme.success, size = 13.dp)
        BasicText(
            text = text,
            localize = false,
            style = theme.caption.copy(fontWeight = FontWeight.Medium, color = theme.secondaryText),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Une pastille sous une carte : une demande de plus à l'agent, en un tape. */
@Composable
internal fun CardChip(
    title: String,
    symbol: Int? = null,
    tint: Color? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val ink = when {
        !enabled -> theme.tertiaryText
        tint != null -> tint
        else -> theme.textColor
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background((tint ?: theme.textColor).copy(alpha = if (tint != null) 0.12f else 0.07f))
            .onyxClickable(enabled = enabled, pressedScale = 0.95f, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (symbol != null) OnyxIcon(symbol = symbol, tint = ink, size = 13.dp)
        BasicText(
            text = title,
            style = theme.footnote.copy(fontWeight = FontWeight.Medium, color = ink),
            maxLines = 1,
        )
    }
}

/** Les pastilles d'une carte, à la suite, qui se replient sur deux lignes au besoin. */
@Composable
internal fun CardChipsRow(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = { content() },
    )
}

/** Le bouton plein d'une carte (son action : Send, Do These, le bouton d'une relecture). */
@Composable
internal fun FilledCardButton(
    title: String,
    symbol: Int? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (enabled) theme.accent else theme.fill)
            .onyxClickable(enabled = enabled, pressedScale = 0.95f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (symbol != null) {
            OnyxIcon(symbol = symbol, tint = if (enabled) theme.userText else theme.secondaryText, size = 13.dp)
        }
        BasicText(
            text = title,
            localize = false,
            style = theme.footnote.copy(
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) theme.userText else theme.secondaryText,
            ),
            maxLines = 1,
        )
    }
}

/** Le bouton gris d'une carte (Cancel, Edit) : à côté du plein, jamais devant lui. */
@Composable
internal fun GreyCardButton(
    title: String,
    tinted: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    BasicText(
        text = title,
        style = theme.footnote.copy(
            fontWeight = FontWeight.SemiBold,
            color = when {
                !enabled -> theme.tertiaryText
                tinted -> theme.accent
                else -> theme.textColor
            },
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(theme.fill)
            .onyxClickable(enabled = enabled, pressedScale = 0.95f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

/** Une ligne d'un fait : son nom en gris, sa valeur à côté. */
@Composable
internal fun CardFact(label: String, value: String, modifier: Modifier = Modifier) {
    val theme = LocalOnyxTheme.current
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicText(
            text = label,
            localize = false,
            style = theme.footnote.copy(color = theme.secondaryText),
            modifier = Modifier.padding(top = 1.dp),
        )
        BasicText(
            text = value,
            localize = false,
            style = theme.subheadline.copy(fontWeight = FontWeight.Medium),
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * What a card image may be loaded from, and how much of it (Redde 1.3.113, audit).
 *
 * The address comes from the agent's card — it is not the user's server and not the user's
 * choice: loading it plainly would have the phone fetch **any** URL the agent names,
 * over plain HTTP included, from the phone's own address. So: **HTTPS only**, and the
 * size is bounded **while reading** — the old code read the whole body into memory first
 * and measured it afterwards, which bounded nothing.
 */
internal object CardImagePolicy {

    /** The largest image a card may carry: 4 MB, as before — now enforced during the read. */
    const val MAX_BYTES = 4_000_000

    /** Only an `https` address with a host may be fetched at all. */
    fun allows(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    }

    /** Reads [stream] up to the cap; `null` as soon as the body runs past it. */
    fun readCapped(stream: java.io.InputStream): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            if (out.size() + read > MAX_BYTES) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}

/** L'image d'une carte (un produit, une affiche, une recette) : chargée au besoin, jamais bloquante. */
@Composable
internal fun CardImage(url: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val theme = LocalOnyxTheme.current
    var bitmap by remember(url) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(url) {
        if (!CardImagePolicy.allows(url)) return@LaunchedEffect
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 8_000
                connection.readTimeout = 8_000
                connection.instanceFollowRedirects = true
                connection.inputStream.use { stream ->
                    CardImagePolicy.readCapped(stream)
                        ?.let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
                }
            }.getOrNull()
        }
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(theme.fill),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            OnyxIcon(symbol = Symbols.Photo, tint = theme.tertiaryText, size = 20.dp)
        }
    }
}

// MARK: - Les formats des cartes

/** L'argent d'une carte, dans sa monnaie : « $99.00 », « 46,00 € » selon la langue du téléphone. */
internal fun cardMoney(amount: Double?, currency: String?): String? {
    if (amount == null) return null
    val code = currency?.uppercase(Locale.US)?.takeIf { it.length == 3 }
    return if (code != null) {
        runCatching {
            val format = NumberFormat.getCurrencyInstance(OnyxLanguage.preferred)
            format.currency = Currency.getInstance(code)
            format.format(amount)
        }.getOrNull() ?: ("$code " + plainNumber(amount))
    } else {
        plainNumber(amount)
    }
}

/** Un nombre comme l'agent l'écrirait : sans zéros de queue (« 99 », « 79.99 »). */
internal fun plainNumber(value: Double): String =
    if (value == Math.floor(value) && Math.abs(value) < 1e15) value.toLong().toString()
    else String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')

/** « ★★★★☆ 4.7 » : les étoiles d'une note, et la note. */
internal fun cardStars(rating: Double): String {
    val full = Math.round(rating).toInt().coerceIn(0, 5)
    return "★".repeat(full) + "☆".repeat(5 - full) + " " + plainNumber(rating)
}

/** L'heure d'un instant, dans le fuseau du téléphone : « 3:45 PM ». */
internal fun cardTime(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(millis).atZone(zone)
        .format(DateTimeFormatter.ofPattern("h:mm a", OnyxLanguage.preferred))

/** Le jour et l'heure d'un instant : « Fri, Dec 12, 3:45 PM » quand ce n'est pas aujourd'hui. */
internal fun cardDayTime(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val zoned = Instant.ofEpochMilli(millis).atZone(zone)
    val today = java.time.LocalDate.now(zone)
    return if (zoned.toLocalDate() == today) {
        cardTime(millis, zone)
    } else {
        zoned.format(DateTimeFormatter.ofPattern("EEE, MMM d, h:mm a", OnyxLanguage.preferred))
    }
}

/** Le jour d'un instant : « Fri, Dec 12 ». */
internal fun cardDay(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(millis).atZone(zone)
        .format(DateTimeFormatter.ofPattern("EEE, MMM d", OnyxLanguage.preferred))

/** Une durée en secondes, en mots courts : « 20 min », « 1 hr, 30 min » (le `length` de la référence). */
internal fun cardDuration(seconds: Double): String {
    val total = Math.round(seconds).toLong()
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val secs = total % 60
    return when {
        hours > 0 && minutes > 0 -> OnyxLocalization.format("%1\$d hr, %2\$d min", hours, minutes)
        hours > 0 -> OnyxLocalization.format("%1\$d hr", hours)
        minutes > 0 -> OnyxLocalization.format("%1\$d min", minutes)
        else -> OnyxLocalization.format("%1\$d sec", secs)
    }
}

/** Un instant en ISO avec son décalage, comme les notes aux agents les écrivent. */
internal fun cardIso(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(millis).atZone(zone)
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX"))
