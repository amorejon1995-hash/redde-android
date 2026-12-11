package com.onyx.app.ui.proactive

import androidx.compose.foundation.background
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.FollowThrough
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.OnyxPageHeader
import com.onyx.app.ui.design.OnyxSpace
import com.onyx.app.ui.design.OnyxSwitch
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.design.onyxPage
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/** One switch of Follow-Through: its wire name, its words, its face. */
private data class FollowSwitch(val name: String, val title: String, val detail: String, val symbol: Int)

private val FOLLOW_SWITCHES = listOf(
    FollowSwitch(
        "mail", "Promises & Replies",
        "What you said you'd send, questions waiting on an answer, mail you owe a reply or that's being followed up, mail that bounced, and what's open with the people you're about to meet.",
        Symbols.EnvelopeBadge,
    ),
    FollowSwitch(
        "security", "Security Notices",
        "A new sign-in, a password or two-step change, a phone number taken off an account: one card for the ones that come together, asking if it was you. Say it was, and that device's sign-ins go quiet.",
        Symbols.LockShield,
    ),
    FollowSwitch(
        "orders", "Orders, Bills & Renewals",
        "Deliveries running late, return windows closing, trials about to charge, bills before they're due and paid after, and what runs out: a passport, a policy, a warranty.",
        Symbols.Tray,
    ),
    FollowSwitch(
        "trips", "Trips",
        "Packing three days before a flight or a stay, check-in the day before, the receipts once you're home.",
        Symbols.Airplane,
    ),
    FollowSwitch(
        "habits", "Usual Buys",
        "What you tick off a shopping list every so often, offered back when it's about due.",
        Symbols.ArrowClockwise,
    ),
    FollowSwitch(
        "outings", "Days Out",
        "When you say you're off somewhere today, the photos from it afterwards, the best few ready to share. Needs Photos in Phone Tools.",
        Symbols.FigureWalk,
    ),
    FollowSwitch(
        "appointments", "Appointments",
        "A haircut, the dentist or the vet about due by your usual gap with nothing booked, and after a doctor's visit, what to follow up. Needs full access to your calendars.",
        Symbols.Calendar,
    ),
    FollowSwitch(
        "arrivals", "New to Watch",
        "A film on your watch list new on Jellyfin, a new season of a series you finished, and what you've played on Jellyfin ticked off your list.",
        Symbols.Tv,
    ),
)

/** A followed thing's face, by its kind (the reference's own symbols, in the house's set). */
fun FollowThrough.Item.symbol(): Int = when (kind) {
    "promise" -> Symbols.ArrowTurnDownRight
    "waiting" -> Symbols.Clock
    "owed" -> Symbols.ArrowCounterclockwise
    "delivery" -> Symbols.Tray
    "return" -> Symbols.ArrowClockwise
    "trial" -> Symbols.Doc
    "bill" -> Symbols.DocText
    "expiry" -> Symbols.Calendar
    "trip" -> Symbols.Airplane
    "meeting" -> Symbols.Person2
    "planned" -> Symbols.ListBullet
    "security" -> Symbols.LockShield
    "bounce" -> Symbols.EnvelopeBadge
    "followup" -> Symbols.HandRaised
    else -> Symbols.Circle
}

/**
 * **Follow-Through** (Settings › Your Day): what the person's mail says will
 * happen, kept on their Hermes and checked when it should have — its eight
 * switches, where Paperless and Jellyfin were found, and the things being
 * followed now. Only what didn't happen comes back, as an idea card.
 */
@Composable
fun FollowThroughScreen(
    viewModel: ProactiveViewModel,
    onBack: (() -> Unit)? = null,
) {
    val theme = LocalOnyxTheme.current
    val state by viewModel.state.collectAsState()
    val follow = state.follow

    LaunchedEffect(Unit) { viewModel.loadFollow() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onyxPage(theme)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (onBack != null) {
            OnyxPageHeader(title = OnyxLocalization["Follow-Through"], onBack = onBack)
        }
        if (follow == null) {
            BasicText(
                if (state.followLoaded) {
                    state.followProblem ?: ProactiveViewModel.FOLLOW_TOO_OLD
                } else {
                    OnyxLocalization["Reading your Hermes…"]
                },
                style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FOLLOW_SWITCHES.forEach { switch ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                            .background(theme.surfaceColor)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OnyxIcon(switch.symbol, tint = theme.secondaryText, size = 19.dp)
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                OnyxLocalization[switch.title],
                                style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = theme.textColor),
                            )
                            BasicText(
                                OnyxLocalization[switch.detail],
                                style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                            )
                        }
                        OnyxSwitch(
                            checked = follow.switch(switch.name),
                            onCheckedChange = { viewModel.setFollow(switch.name, it) },
                        )
                    }
                }
                follow.paperless?.let { profile ->
                    BasicText(
                        OnyxLocalization.format(
                            "Paperless is read with the keys in %1\$s's settings: new documents are checked for bills and what runs out.",
                            if (profile == "default") OnyxLocalization["your main agent"] else profile,
                        ),
                        style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
                    )
                }
                if (follow.jellyfinFound && follow.jellyfin != null) {
                    BasicText(
                        OnyxLocalization.format(
                            "Jellyfin is reached with the keys in %1\$s's settings.",
                            if (follow.jellyfin == "default") OnyxLocalization["your main agent"] else follow.jellyfin,
                        ),
                        style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
                    )
                } else {
                    BasicText(
                        OnyxLocalization["No Jellyfin found: new seasons still come from your watch lists. To add Jellyfin, ask your agent to request JELLYFIN_URL and JELLYFIN_API_KEY."],
                        style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(
                    OnyxLocalization["Following Now"],
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.secondaryText),
                )
                if (follow.items.isEmpty()) {
                    BasicText(
                        OnyxLocalization["Nothing yet. As mail comes and goes, what needs following shows here."],
                        style = TextStyle(fontSize = 15.sp, color = theme.secondaryText),
                    )
                }
                follow.items.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(OnyxSpace.FormCorner))
                            .background(theme.surfaceColor)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OnyxIcon(item.symbol(), tint = theme.secondaryText, size = 18.dp)
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                item.title(),
                                style = TextStyle(fontSize = 15.sp, color = theme.textColor),
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            val detail = item.detail()
                            if (detail.isNotEmpty()) {
                                BasicText(
                                    detail,
                                    style = TextStyle(fontSize = 12.sp, color = theme.secondaryText),
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        OnyxIcon(
                            Symbols.Xmark, tint = theme.tertiaryText, size = 13.dp,
                            modifier = Modifier.onyxClickable { viewModel.dropFollow(item.id) }.padding(4.dp),
                        )
                    }
                }
                BasicText(
                    OnyxLocalization["Read from your mail on your Hermes, in English, with no model. Only what didn't happen comes back, as an idea card, in the day and at most hourly. Take one off to stop following it."],
                    style = TextStyle(fontSize = 12.sp, color = theme.tertiaryText),
                )
            }
        }
        state.followProblem?.takeIf { follow != null }?.let { problem ->
            BasicText(problem, style = TextStyle(fontSize = 12.sp, color = theme.warning))
        }
    }
}
