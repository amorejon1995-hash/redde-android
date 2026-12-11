package com.onyx.app.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.onyx.app.MainActivity
import com.onyx.app.data.local.GoalListCache
import com.onyx.app.data.local.WaitingStore
import com.onyx.app.data.model.DueItem
import com.onyx.app.data.model.GoalsParse
import com.onyx.app.data.model.TodayListsParse
import com.onyx.app.ui.theme.OnyxSystem
import java.time.Instant
import java.time.ZoneId

/**
 * **The Home Screen widgets of 2.8 (R6)** — Needs You, Lists, Goals and
 * Your Day, beside the reply widget the house already keeps. A widget
 * cannot ask the server, so each reads what the app last kept on this
 * phone: the Waiting page's listing snapshot, and the lists/goals channel
 * outputs the pages keep (`GoalListCache`). Empty means the page has not
 * been opened yet — the widget says so rather than invent a count.
 */

private data class WidgetLines(val title: String, val lines: List<String>, val empty: String)

@Composable
private fun LinesContent(snapshot: WidgetLines) {
    val dark = true
    val background = OnyxSystem.background.resolve(dark)
    val textColor = OnyxSystem.label.resolve(dark)
    val secondary = OnyxSystem.secondaryLabel.resolve(dark)
    val accent = OnyxSystem.green.resolve(dark)
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(background))
            .padding(14.dp)
            .clickable(actionStartActivity<MainActivity>()),
    ) {
        Text(
            text = snapshot.title,
            style = TextStyle(color = ColorProvider(accent), fontSize = 12.sp, fontWeight = FontWeight.Bold),
        )
        Spacer(modifier = GlanceModifier.height(8.dp))
        if (snapshot.lines.isEmpty()) {
            Text(
                text = snapshot.empty,
                style = TextStyle(color = ColorProvider(secondary), fontSize = 12.sp),
                maxLines = 3,
            )
        } else {
            snapshot.lines.take(6).forEach { line ->
                Text(
                    text = line,
                    style = TextStyle(color = ColorProvider(textColor), fontSize = 12.sp),
                    maxLines = 1,
                )
                Spacer(modifier = GlanceModifier.height(3.dp))
            }
        }
    }
}

/** The first scope a store keeps keys for (the phone's one live connection, in practice). */
private fun firstScope(context: Context, preferences: String, prefix: String): String? =
    context.getSharedPreferences(preferences, Context.MODE_PRIVATE)
        .all.keys.firstOrNull { it.startsWith(prefix) && !it.startsWith("$prefix-") }
        ?.removePrefix(prefix)

private fun needsYouLines(context: Context): WidgetLines {
    val scope = firstScope(context, WaitingStore.PREFERENCES, "waiting:")
        ?: return WidgetLines("Needs You", emptyList(), "Nothing waiting — open Redde to check.")
    val listing = WaitingStore(context).listing(scope)
        ?: return WidgetLines("Needs You", emptyList(), "Nothing waiting — open Redde to check.")
    val dismissed = WaitingStore(context).dismissed(scope)
    val waits = listing.waits.filter { it.id !in dismissed }
    val asks = listing.asks.orEmpty()
    val lines = asks.map { "• " + (it.title?.takeIf { t -> t.isNotEmpty() } ?: it.text.take(60)) } +
        waits.map { "• " + it.title }
    return WidgetLines(
        "Needs You — ${asks.size + waits.size}",
        lines,
        "Nothing waiting on you.",
    )
}

private fun listsLines(context: Context): WidgetLines {
    val scope = firstScope(context, GoalListCache.PREFERENCES, "lists:")
    val output = scope?.let { GoalListCache(context).lists(it) }
    val lists = output?.let { TodayListsParse.parse(it)?.lists } ?: emptyList()
    if (lists.isEmpty()) {
        return WidgetLines("Lists", emptyList(), "No lists read yet — open Lists in Redde.")
    }
    val lines = lists.map { list ->
        val open = list.items.count { !it.done }
        "• ${list.title} — $open open"
    }
    val total = lists.sumOf { list -> list.items.count { !it.done } }
    return WidgetLines("Lists — $total open", lines, "Everything is done.")
}

private fun goalsLines(context: Context): WidgetLines {
    val scope = firstScope(context, GoalListCache.PREFERENCES, "goals:")
    val output = scope?.let { GoalListCache(context).goals(it) }
    val goals = output?.let { GoalsParse.parse(it) } ?: emptyList()
    if (goals.isEmpty()) {
        return WidgetLines("Goals", emptyList(), "No goals read yet — open Goals in Redde.")
    }
    val lines = goals.map { goal ->
        val done = goal.steps.count { it.done }
        "• ${goal.title} — $done/${goal.steps.size} steps"
    }
    return WidgetLines("Goals — ${goals.size}", lines, "No goals yet.")
}

private fun yourDayLines(context: Context): WidgetLines {
    val scope = firstScope(context, GoalListCache.PREFERENCES, "lists:")
    val output = scope?.let { GoalListCache(context).lists(it) }
    val lists = output?.let { TodayListsParse.parse(it)?.lists } ?: emptyList()
    val due = DueItem.gathered(lists, Instant.now(), ZoneId.systemDefault())
    if (due.isEmpty()) {
        return WidgetLines("Your Day", emptyList(), "Nothing due today.")
    }
    val lines = due.map { row ->
        "• " + (if (row.overdue) "Overdue: " else "") + row.item.text
    }
    return WidgetLines("Your Day — ${due.size} due", lines, "Nothing due today.")
}

class NeedsYouWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = needsYouLines(context)
        provideContent { LinesContent(snapshot) }
    }
}

class ListsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = listsLines(context)
        provideContent { LinesContent(snapshot) }
    }
}

class GoalsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = goalsLines(context)
        provideContent { LinesContent(snapshot) }
    }
}

class YourDayWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = yourDayLines(context)
        provideContent { LinesContent(snapshot) }
    }
}

class NeedsYouWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NeedsYouWidget()
}

class ListsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ListsWidget()
}

class GoalsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GoalsWidget()
}

class YourDayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = YourDayWidget()
}
