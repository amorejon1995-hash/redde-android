package com.onyx.app.data.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Up Next sur Today (1.3.127 ; port de la logique pure
 * d'`Echo/Models/CalendarUpNext.swift`, amont `bef1df5`) : le prochain
 * événement des calendriers de l'appareil, et ce qui reste du jour. La lecture
 * de l'appareil (`CalendarContract`) est dans l'app ; ce qui se décide est ici.
 */
object UpNext {
    data class Event(
        val id: String,
        val title: String,
        /** Millisecondes epoch. */
        val start: Long,
        val end: Long,
        val location: String? = null,
        /** La couleur du calendrier, en ARGB, quand l'appareil la donne. */
        val color: Int? = null,
    ) {
        /** En cours à `now`. */
        fun isOn(now: Long): Boolean = start <= now && end > now
    }

    /**
     * L'événement à montrer : le premier qui n'est pas fini, par son début. Un
     * événement en cours depuis plus de trois heures (une journée de travail,
     * un voyage) est le fond du jour, pas ce qui vient ensuite.
     */
    fun pick(events: List<Event>, now: Long): Event? =
        events.filter { it.end > now && !(it.start <= now && it.end - it.start > 3 * 3600_000L) }
            .minWithOrNull(compareBy({ it.start }, { it.end }))

    /**
     * Ce qui reste du jour : les événements d'aujourd'hui qui ne sont pas
     * finis, en cours d'abord par leur début (l'ordre de tri de la référence
     * est par début puis fin ; les en-cours viennent naturellement premiers).
     */
    fun restOfDay(events: List<Event>, now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Event> {
        val tomorrow = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1)
            .atStartOfDay(zone).toInstant().toEpochMilli()
        return events.filter { it.end > now && it.start < tomorrow }
            .sortedWith(compareBy({ it.start }, { it.end }))
    }

    /**
     * Up Next sur Today : ce qui est en cours et le prochain à commencer, et le
     * reste du jour à part, pour une ligne « N more ». Un long événement en
     * cours est le fond du jour : avec le reste, sauf si c'est tout ce qu'il y a.
     */
    fun upNext(events: List<Event>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Pair<List<Event>, List<Event>> {
        val today = restOfDay(events, now, zone)
        fun background(event: Event): Boolean = event.isOn(now) && event.end - event.start > 3 * 3600_000L
        val shown = today.filter { it.isOn(now) && !background(it) }.toMutableList()
        today.firstOrNull { it.start > now }?.let { shown += it }
        if (shown.isEmpty()) today.firstOrNull()?.let { shown += it }
        return shown to today.filter { it !in shown }
    }

    /**
     * Combien de temps avant lui, pour une pastille à côté : « until 3:00 PM »
     * pendant qu'il est en cours, « in 25 min » ou « in 3 hr » aujourd'hui,
     * sinon « Tomorrow » ou le jour de la semaine.
     */
    fun pill(event: Event, now: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val startDate = Instant.ofEpochMilli(event.start).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        if (event.isOn(now) || event.start - now < 3600_000L) return when_(event, now, zone, locale)
        if (startDate == today) {
            val hours = (event.start - now) / 3600_000.0
            val whole = Math.floor(hours).toInt()
            return "in $whole hr"
        }
        if (startDate == today.plusDays(1)) return "Tomorrow"
        return DateTimeFormatter.ofPattern("EEEE", locale).format(Instant.ofEpochMilli(event.start).atZone(zone))
    }

    /**
     * Quand il est, en quelques mots : « until 3:00 PM » pendant qu'il est en
     * cours, « in 25 min » dans l'heure, une heure aujourd'hui, « Tomorrow
     * 9:00 AM », sinon le jour et l'heure.
     */
    fun when_(event: Event, now: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val timeFormat = DateTimeFormatter.ofPattern("h:mm a", locale)
        val startZoned = Instant.ofEpochMilli(event.start).atZone(zone)
        val time = timeFormat.format(startZoned)
        if (event.isOn(now)) {
            return "until " + timeFormat.format(Instant.ofEpochMilli(event.end).atZone(zone))
        }
        val minutes = ((event.start - now) / 60_000L).toInt()
        if (minutes < 60) return "in ${maxOf(1, minutes)} min"
        val startDate = startZoned.toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        if (startDate == today) return time
        if (startDate == today.plusDays(1)) return "Tomorrow $time"
        return DateTimeFormatter.ofPattern("EEE h:mm a", locale).format(startZoned)
    }
}
