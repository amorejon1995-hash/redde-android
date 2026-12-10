package com.onyx.app.ui.lists

import androidx.compose.ui.graphics.Color
import com.onyx.app.data.model.TodayList

/**
 * **The lists' own colours, in one place.** These are not theme colours and cannot be:
 *
 * - a list's **hue** is its identity, chosen on the Hermes and read the same on every
 *   surface — the reference paints it with the system colours, word for word, so a list
 *   is the same colour here as there (the family of [com.onyx.app.ui.design.BotAvatar]'s
 *   identity palette, which the palette lock also exempts);
 * - the **ticket** and the **notepad** are drawn scenes — cinema paper and a yellow pad.
 *   Their paper, ink and stamp are the drawing itself, in light and dark alike, not a
 *   surface of the interface.
 *
 * The palette lock's allow-list names this file for exactly that reason; nothing outside
 * the lists paints from here.
 */

/** The checklists' green: a list's colour where it has none (a plugin older than 1.37). */
val ChecklistGreen = Color(0xFF34C759)

/** A list hue as a colour (the reference's `TodayList.Hue.color`: the system colours). */
fun TodayList.Hue.color(): Color = when (this) {
    TodayList.Hue.RED -> Color(0xFFFF3B30)
    TodayList.Hue.ORANGE -> Color(0xFFFF9500)
    TodayList.Hue.YELLOW -> Color(0xFFFFCC00)
    TodayList.Hue.GREEN -> ChecklistGreen
    TodayList.Hue.MINT -> Color(0xFF00C7BE)
    TodayList.Hue.TEAL -> Color(0xFF30B0C7)
    TodayList.Hue.BLUE -> Color(0xFF007AFF)
    TodayList.Hue.INDIGO -> Color(0xFF5856D6)
    TodayList.Hue.PURPLE -> Color(0xFFAF52DE)
    TodayList.Hue.PINK -> Color(0xFFFF2D55)
    TodayList.Hue.BROWN -> Color(0xFFA2845E)
    TodayList.Hue.GRAY -> Color(0xFF8E8E93)
}

/** The near-black ink read on a light filled card (the reference's `CardInk` on light). */
val InkOnFilledLight = Color(0xFF08120D)

// The ticket: cinema paper, in both appearances, and its two inks.
val TicketPaperLight = Color(0xFFF7F2DF)
val TicketPaperDark = Color(0xFFE8E2D0)
val TicketInk = Color(0xFF2A2620)
val TicketSoftInk = Color(0xFF6E675C)

// A used stub, from the pile: duller paper than a fresh ticket.
val StubPaperLight = Color(0xFFEFE9D8)
val StubPaperDark = Color(0xFF3A372E)
val StubInkLight = Color(0xFF4A4436)
val StubInkDark = Color(0xFFD8D2BE)

/** The pad's paper: the same yellow in light and dark, navy ink, blue rules, a red margin. */
internal object Pad {
    val paper = Color(0xFFFBF0A8)
    val ink = Color(0xFF1B2347)
    val faded = Color(0xFF454B6A)
    val rule = Color(0xFFBFD0DE)
    val margin = Color(0xFFE58B83)
    val binding = Color(0xFF7A2F2B)
    val red = Color(0xFF8F211C)
    val tick = Color(0xFF1F7A3A)
    const val MARGIN_X = 46
}
