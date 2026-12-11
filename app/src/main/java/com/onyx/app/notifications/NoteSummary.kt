package com.onyx.app.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.onyx.app.MainActivity
import com.onyx.app.core.R
import com.onyx.app.data.local.NoteLevelsStore
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * **The summary's clock** (R6 ; « How Notifications Come », référence 2.8) :
 * les notes qu'un niveau met « In the Summary » attendent dans
 * [NoteLevelsStore] ; ce travail, posé pour la prochaine heure de résumé,
 * les dit ensemble — une notification par connexion, qui nomme ce qui a
 * attendu — puis vide le tiroir et repose l'horloge pour l'heure suivante.
 * WorkManager est l'horloge de la maison (le même que `LaterReturn`).
 */
object NoteSummaryScheduler {

    const val WORK_NAME = "redde.notes.summary"

    /** Pose (ou repose) le résumé pour [at]. */
    fun schedule(context: Context, at: Instant) {
        val delay = at.toEpochMilli() - System.currentTimeMillis()
        if (delay <= 0) return
        val request = OneTimeWorkRequestBuilder<NoteSummaryWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        runCatching {
            WorkManager.getInstance(context)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

/** Le résumé lui-même : ce qui a attendu, dit ensemble, puis l'horloge reposée. */
class NoteSummaryWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        runCatching { post() }
        return Result.success()
    }

    private fun post() {
        val context = applicationContext
        val store = NoteLevelsStore(context)
        val zone = java.time.ZoneId.systemDefault()
        var next: Instant? = null
        for (scope in store.heldScopes()) {
            val held = store.held(scope)
            val levels = store.levels(scope)
            val following = levels.nextSummary(Instant.now(), zone)
            if (next == null || following.isBefore(next)) next = following
            if (held.isEmpty()) continue
            val lines = held.takeLast(8).joinToString("\n") { note ->
                "• " + note.title.ifEmpty { note.kind.wire }
            }
            val more = if (held.size > 8) "\n• …and ${held.size - 8} more" else ""
            TurnNotification.ensureChannel(context)
            val intent = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val pending = PendingIntent.getActivity(
                context, scope.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, TurnService.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("Your summary — ${held.size} waiting")
                .setContentText(held.lastOrNull()?.title ?: "Notes that waited for the summary")
                .setStyle(NotificationCompat.BigTextStyle().bigText(lines + more))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            manager.notify(scope.hashCode(), notification)
            store.clearHeld(scope)
        }
        next?.let { NoteSummaryScheduler.schedule(context, it) }
    }
}
