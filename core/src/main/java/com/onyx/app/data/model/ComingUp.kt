package com.onyx.app.data.model

import java.time.Instant
import java.time.ZoneId

/**
 * Coming Up (1.3.127 ; port d'`Echo/Models/ComingUp.swift`, amont, 2.4) : le
 * prochain jour de ce que les agents feront d'eux-mêmes, le plus tôt d'abord :
 * heads-ups, routines, prochaines lectures des watches, follow-ups, les jobs
 * quotidiens et les check-ins des objectifs. Lu quand la page s'ouvre ; rien
 * ne sonde. Ce qui se décide est ici, testable.
 *
 * Skip passe par-dessus une exécution. Un job qui ne tourne qu'une fois est
 * annulé. Un qui se répète a sa prochaine exécution marquée dans son nom,
 * ` [redde-skip:<epoch>]`, que le plugin Redde (1.15) relève dans la
 * demi-minute : il avance la prochaine exécution du job selon son propre
 * horaire et retire la marque. Ni le Dashboard ni l'API Hermes ne laissent un
 * client poser la prochaine exécution d'un job. Sur le Dashboard, la commande
 * du plugin le fait aussitôt (`/redde-push skip`).
 *
 * Les alertes Leave-By et ce que l'agent a posé sur l'appareil (alarmes,
 * minuteurs, rappels) ne sont pas dans ce port : Leave-By n'existe pas encore
 * sur Android (déclaré hors de la tranche 1.3.127).
 */
object ComingUp {
    /** Jusqu'où il regarde. */
    const val WINDOW_MS: Long = 24 * 3600_000L

    /** Une exécution si proche est trop près pour être sautée par la marque : Pause à la place. */
    const val TOO_SOON_TO_SKIP_MS: Long = 2 * 60_000L

    /** Une marque que le plugin n'a pas relevée ce temps après sa pose : pas de plugin 1.15 pour la relever. */
    const val MARK_UNHEARD_AFTER_MS: Long = 2 * 60_000L

    const val SKIP_TAG: String = "[redde-skip:"
    const val HEADS_UP_TAG: String = "[redde-notify] Heads-up: "
    const val WATCH_TAG: String = "[redde-watch:"
    const val FOLLOW_UP_TAG: String = "[redde-followup:"

    /** Un job du serveur, réduit à ce que Coming Up décide dessus. */
    data class Job(
        val id: String,
        /** Le nom tel que le serveur le porte, marque de skip comprise. */
        val name: String,
        val state: String = "",
        val paused: Boolean = false,
        /** Millisecondes epoch de la prochaine exécution, quand le serveur la dit. */
        val nextRunAt: Long? = null,
        /** L'expression brute (« 30 7 * * * » ou « every 15m »), quand il y en a une. */
        val scheduleExpr: String = "",
        /** Les mots d'horaire du serveur, montrés quand [cadence] ne sait pas lire l'expression. */
        val scheduleWords: String = "",
        val oneOff: Boolean = false,
        val profile: String? = null,
    ) {
        /** La marque de skip du nom, en millisecondes epoch, quand il y en a une. */
        val skipping: Long? get() = unmarked(name).second

        val isCompleted: Boolean get() = state == "completed"
    }

    enum class Kind { HEADS_UP, LEAVE_BY, ROUTINE, WATCH, FOLLOW_UP, DAILY, GOAL }

    data class Item(
        val id: String,
        val kind: Kind,
        val title: String,
        /** Le profil de l'agent ; `null` pour l'appareil. */
        val profile: String?,
        /** Millisecondes epoch : quand ça tourne. */
        val at: Long,
        /** À quelle fréquence, pour un qui se répète : « Every 15 minutes ». */
        val cadence: String? = null,
        val detail: String? = null,
        val job: Job? = null,
        val paused: Boolean = false,
        /** Sa prochaine exécution est marquée pour être passée ; le plugin ne l'a pas encore bougée. */
        val skipping: Boolean = false,
    )

    // MARK: La marque de skip

    /** Le nom d'un job sans marque de skip à sa fin, et l'exécution que la marque nomme (ms epoch). */
    fun unmarked(name: String): Pair<String, Long?> {
        if (!name.endsWith("]")) return name to null
        val open = name.lastIndexOf(" $SKIP_TAG")
        if (open < 0) return name to null
        val epoch = name.substring(open + 1 + SKIP_TAG.length, name.length - 1).toDoubleOrNull() ?: return name to null
        return name.substring(0, open) to (epoch * 1000).toLong()
    }

    /** Le nom d'un job avec son exécution à `runMs` marquée pour être passée. */
    fun marked(name: String, runMs: Long): String =
        unmarked(name).first + " " + SKIP_TAG + (runMs / 1000) + "]"

    /**
     * Une marque que rien n'a relevée : son exécution est venue et passée, ou
     * elle a été posée il y a un moment (`askedMs`) et elle est toujours là.
     */
    fun markUnheard(job: Job, askedMs: Long?, nowMs: Long): Boolean {
        val skipping = job.skipping ?: return false
        if (nowMs >= skipping) return true
        return askedMs != null && nowMs - askedMs >= MARK_UNHEARD_AFTER_MS
    }

    /** La réponse de la commande du plugin veut dire qu'il a sauté l'exécution (1.15 : « Skipped … »). */
    fun pluginSkipped(answer: String): Boolean {
        val said = answer.lowercase()
        return "skipped" in said || "skipping" in said
    }

    // MARK: Ce qui vient

    /** Ce qu'un job est, et son nom tel que la personne le connaît (par [JobDescribe]). */
    fun describe(job: Job): Pair<Kind, String> {
        val (kind, title) = JobDescribe.describe(job.name)
        return when (kind) {
            JobDescribe.Kind.DAILY -> Kind.DAILY to title
            JobDescribe.Kind.HEADS_UP -> Kind.HEADS_UP to title
            JobDescribe.Kind.WATCH -> Kind.WATCH to title
            JobDescribe.Kind.FOLLOW_UP -> Kind.FOLLOW_UP to title
            JobDescribe.Kind.GOAL -> Kind.GOAL to title
            JobDescribe.Kind.ROUTINE -> Kind.ROUTINE to title
        }
    }

    /**
     * Tout ce qui arrivera dans la fenêtre, le plus tôt d'abord, puis ce qui
     * est en pause (les jobs propres de Redde et les routines de la personne ;
     * la prochaine exécution d'un job en pause n'est pas connue).
     */
    fun plan(jobs: List<Job>, nowMs: Long, withinMs: Long = WINDOW_MS): List<Item> {
        val end = if (withinMs >= Long.MAX_VALUE - nowMs) Long.MAX_VALUE else nowMs + withinMs
        val items = mutableListOf<Item>()
        val paused = mutableListOf<Item>()
        for (job in jobs) {
            if (job.isCompleted) continue
            val (kind, title) = describe(job)
            if (job.paused || job.state == "paused") {
                paused += Item(
                    id = "job/" + job.id + "/" + (job.profile ?: ""),
                    kind = kind, title = title, profile = job.profile ?: "default",
                    at = job.nextRunAt ?: Long.MAX_VALUE,
                    cadence = cadence(job.scheduleExpr.ifEmpty { job.scheduleWords }),
                    job = job, paused = true,
                )
                continue
            }
            val next = job.nextRunAt ?: continue
            if (next > end || next <= nowMs - 60_000L) continue
            items += Item(
                id = "job/" + job.id + "/" + (job.profile ?: ""),
                kind = kind, title = title, profile = job.profile ?: "default",
                at = next,
                cadence = if (job.oneOff) null else cadence(job.scheduleExpr.ifEmpty { job.scheduleWords }),
                job = job,
                skipping = job.skipping?.let { Math.abs(it - next) < 60_000L } ?: false,
            )
        }
        items.sortWith(compareBy({ it.at }, { it.title }, { it.id }))
        paused.sortBy { it.title.lowercase() }
        return items + paused
    }

    /**
     * À quelle fréquence un horaire tourne, en mots ; `null` pour un que ceci
     * ne sait pas lire (les mots propres d'Hermes sont montrés alors, par la
     * page du job).
     */
    fun cadence(schedule: String): String? {
        val text = schedule.trim()
        val lower = text.lowercase()
        if (lower.startsWith("every ")) {
            // Les horaires d'intervalle d'Hermes : « every 15m », « every 2h », « every 1d ».
            val amount = lower.drop("every ".length)
            val n = amount.dropLast(1).toIntOrNull()
            if (n != null && n > 0) {
                when (amount.lastOrNull()) {
                    'm' -> return if (n == 1) "Every minute" else "Every $n minutes"
                    'h' -> return if (n == 1) "Every hour" else "Every $n hours"
                    'd' -> return if (n == 1) "Every day" else "Every $n days"
                }
            }
            return null
        }
        val parts = text.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (parts.size != 5) return null
        val (minute, hour, dom, month, dow) = parts
        if (dom != "*" || month != "*") return null
        if (minute.startsWith("*/") && hour == "*" && dow == "*") {
            minute.drop(2).toIntOrNull()?.let { return "Every $it minutes" }
        }
        if (minute.toIntOrNull() != null && hour.startsWith("*/") && dow == "*") {
            return hour.drop(2).toIntOrNull()?.let { if (it == 1) "Every hour" else "Every $it hours" }
        }
        if (minute.toIntOrNull() != null && hour == "*" && dow == "*") return "Every hour"
        if (minute.toIntOrNull() != null && hour.toIntOrNull() != null) {
            return when (dow) {
                "*" -> "Every day"
                "1-5" -> "Weekdays"
                "0", "7" -> "Sundays"
                "1" -> "Mondays"
                else -> "Some days"
            }
        }
        return null
    }

    /** Ce que Skip fait pour un élément, maintenant. */
    enum class SkipWay { LEAVE, CANCEL, MARK, PAUSE_INSTEAD, NONE }

    fun skipWay(item: Item, nowMs: Long): SkipWay {
        if (item.kind == Kind.LEAVE_BY) return SkipWay.LEAVE
        val job = item.job ?: return SkipWay.NONE
        if (item.paused || item.skipping) return SkipWay.NONE
        if (job.oneOff) return SkipWay.CANCEL
        return if (item.at - nowMs < TOO_SOON_TO_SKIP_MS) SkipWay.PAUSE_INSTEAD else SkipWay.MARK
    }

    /** La semaine de Planned, par jour : aujourd'hui d'abord. Les en pause n'y sont pas. */
    fun byDay(items: List<Item>, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): List<Pair<Long, List<Item>>> {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        return items.filter { !it.paused }
            .groupBy { item ->
                maxOf(
                    today,
                    Instant.ofEpochMilli(item.at).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli(),
                )
            }
            .entries.sortedBy { it.key }
            .map { it.key to it.value }
    }

    /** L'envergure de Planned. */
    const val WEEK_MS: Long = 7 * 24 * 3600_000L

    /** Les compteurs au-dessus de la ligne de temps de Planned. */
    data class Counts(
        val today: Int = 0,
        val tomorrow: Int = 0,
        val ahead: Int = 0,
        val jobs: Int = 0,
        val paused: Int = 0,
    )

    fun counts(items: List<Item>, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Counts {
        val todayDate = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val today = todayDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val tomorrow = todayDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        var counts = Counts()
        val jobs = mutableSetOf<String>()
        for (item in items) {
            item.job?.let { jobs += (it.profile ?: "") + "/" + it.id }
            if (item.paused) {
                counts = counts.copy(paused = counts.paused + 1)
                continue
            }
            var todayCount = counts.today
            var tomorrowCount = counts.tomorrow
            val day = maxOf(
                today,
                Instant.ofEpochMilli(item.at).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli(),
            )
            if (day == today) todayCount += 1 else if (day == tomorrow) tomorrowCount += 1
            counts = counts.copy(today = todayCount, tomorrow = tomorrowCount, ahead = counts.ahead + 1)
        }
        return counts.copy(jobs = jobs.size)
    }

    /** Celui à montrer comme le prochain : le plus tôt encore à venir, ni sauté ni en pause. */
    fun nextUp(items: List<Item>, nowMs: Long): Item? =
        items.filter { !it.paused && !it.skipping && it.at >= nowMs }
            .minWithOrNull(compareBy({ it.at }, { it.title }))
}
