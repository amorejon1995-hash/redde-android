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
import androidx.work.workDataOf
import com.onyx.app.MainActivity
import com.onyx.app.core.R
import com.onyx.app.data.local.IdeaStore
import java.util.concurrent.TimeUnit

/**
 * **An idea put off, coming back** ("Later" on an idea card, R5): a quiet
 * notification when its time comes, so the person knows to look — the reference's
 * `LaterReminder.idea`. The house has no local-notification scheduler of its own;
 * WorkManager is its clock (the reply watcher keeps the same hours). Gone if the
 * idea is dealt with first: putting it away cancels the work, and the work itself
 * checks the deck before it speaks.
 */
object LaterReturnScheduler {

    /** The work's name per idea — the reference's own prefix, `redde.later.`. */
    fun workName(ideaId: String): String = "redde.later.$ideaId"

    /** A quiet word when [ideaId] comes back at [until] (epoch milliseconds). */
    fun schedule(context: Context, scope: String, ideaId: String, agent: String, title: String, until: Long) {
        val delay = until - System.currentTimeMillis()
        if (delay <= 0) return
        val request = OneTimeWorkRequestBuilder<LaterReturnWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(
                workDataOf(
                    LaterReturnWorker.KEY_SCOPE to scope,
                    LaterReturnWorker.KEY_ID to ideaId,
                    LaterReturnWorker.KEY_AGENT to agent,
                    LaterReturnWorker.KEY_TITLE to title,
                ),
            )
            .addTag(workName(ideaId))
            .build()
        runCatching {
            WorkManager.getInstance(context)
                .enqueueUniqueWork(workName(ideaId), ExistingWorkPolicy.REPLACE, request)
        }
    }

    /** Dealt with first: no word when its time comes. */
    fun cancel(context: Context, ideaId: String) {
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(workName(ideaId)) }
    }
}

/** The word itself: posted only where the idea is still on the deck, undealt-with. */
class LaterReturnWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        runCatching { post() }
        return Result.success()
    }

    private fun post() {
        val context = applicationContext
        val scope = inputData.getString(KEY_SCOPE) ?: return
        val id = inputData.getString(KEY_ID) ?: return
        val agent = inputData.getString(KEY_AGENT).orEmpty()
        val title = inputData.getString(KEY_TITLE).orEmpty()
        // Gone if it was dealt with first: the deck is the say.
        val idea = IdeaStore(context).ideas(scope).firstOrNull { it.id == id } ?: return
        if ((idea.snoozedUntil ?: 0) > System.currentTimeMillis()) return

        TurnNotification.ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(
            context, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, TurnService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(if (agent.isEmpty()) "An idea, back" else "$agent's idea, back")
            .setContentText(title)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        manager.notify(id.hashCode(), notification)
    }

    companion object {
        const val KEY_SCOPE = "scope"
        const val KEY_ID = "id"
        const val KEY_AGENT = "agent"
        const val KEY_TITLE = "title"
    }
}
