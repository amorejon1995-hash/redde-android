package com.onyx.app.data.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * **Due Today** (Redde 2.8, plugin 1.62; `Echo/Views/TodayDue.swift`): what the day
 * itself asks for, gathered on the phone from two sources the app already reads —
 * what Follow-Through keeps (`follow list`, [FollowThrough]) and the person's dated
 * list items ([TodayList]) — and ticked off right on Today: a tracked item with
 * `follow done <id>` (an older plugin without `done` gets `follow drop <id>`), a
 * list item with the lists' own tick. Nothing here talks to the server: the two
 * gatherings are the reference's own rules, line for line.
 */
object FollowThroughDue {

    /** One tracked item that is due, and the day it is due by. */
    data class Due(val item: FollowThrough.Item, val day: LocalDate, val overdue: Boolean)

    /**
     * Of [items], what's due by today: a bill not on autopay on its day to pay by
     * (or due) or after it; a return, a trial or an expiry on its day only (after
     * it, nothing's left to do). Not a delivery (nothing to do) or a reply owed
     * (no day; those come as idea cards).
     */
    fun due(items: List<FollowThrough.Item>, today: LocalDate): List<Due> =
        items.mapNotNull { item ->
            when (item.kind) {
                "bill" -> {
                    if (item.autopay == true) return@mapNotNull null
                    val day = item.payBy ?: item.day ?: return@mapNotNull null
                    if (day.isAfter(today)) return@mapNotNull null
                    Due(item, day, overdue = day.isBefore(today))
                }
                "return", "trial", "expiry" -> {
                    val day = item.day ?: return@mapNotNull null
                    if (day != today) return@mapNotNull null
                    Due(item, day, overdue = false)
                }
                else -> null
            }
        }
}

/**
 * A dated item due today or before, wherever it is (the reference's `DueItem`,
 * `Shared/TodayList.swift`): every open item with a date before tomorrow, not a
 * watch list's (a film night is on the calendar, and Today lists it with the
 * events). Its day is past is [overdue] (earlier today is still today).
 */
data class DueItem(val list: TodayList, val item: TodayList.Item, val overdue: Boolean) {
    val id: String get() = list.id + "/" + item.id

    companion object {
        fun gathered(lists: List<TodayList>, now: Instant, zone: ZoneId): List<DueItem> {
            val today = now.atZone(zone).toLocalDate()
            val tomorrowStart = today.plusDays(1).atStartOfDay(zone).toInstant()
            val todayStart = today.atStartOfDay(zone).toInstant()
            return lists.filter { it.kind != TodayList.Kind.WATCH }
                .flatMap { list ->
                    list.open.mapNotNull { item ->
                        val whenMillis = item.whenMillis ?: return@mapNotNull null
                        val at = Instant.ofEpochMilli(whenMillis)
                        if (!at.isBefore(tomorrowStart)) return@mapNotNull null
                        DueItem(list, item, overdue = at.isBefore(todayStart))
                    }
                }
                .sortedBy { it.item.whenMillis ?: Long.MIN_VALUE }
        }
    }
}

/** A row of Today's Due Today: a dated item on a list, or what Follow-Through keeps. */
sealed interface TodayDueRow {
    val day: LocalDate
    val overdue: Boolean
    val id: String
    val title: String

    data class FromList(val due: DueItem) : TodayDueRow {
        override val id: String get() = "list/" + due.id
        override val day: LocalDate get() = due.item.whenMillis?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
        } ?: LocalDate.now()
        override val overdue: Boolean get() = due.overdue
        override val title: String get() = due.item.text
    }

    data class FromTracked(val due: FollowThroughDue.Due) : TodayDueRow {
        override val id: String get() = "follow/" + due.item.id
        override val day: LocalDate get() = due.day
        override val overdue: Boolean get() = due.overdue
        override val title: String get() = due.item.title()
    }

    companion object {
        /** Both together, soonest first (overdue first), the same order each time. */
        fun gathered(
            lists: List<TodayList>,
            tracked: List<FollowThrough.Item>,
            now: Instant,
            zone: ZoneId,
        ): List<TodayDueRow> {
            val today = now.atZone(zone).toLocalDate()
            val fromLists = DueItem.gathered(lists, now, zone).map { FromList(it) }
            val fromMail = FollowThroughDue.due(tracked, today).map { FromTracked(it) }
            return (fromLists + fromMail).sortedWith(compareBy({ it.day }, { it.id }))
        }
    }
}
