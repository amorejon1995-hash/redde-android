package com.onyx.app.push

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.onyx.app.MainActivity
import com.onyx.app.core.R
import com.onyx.app.notifications.ApprovalNotifier
import com.onyx.app.notifications.CallRinger
import com.onyx.app.notifications.NotificationCopy
import com.onyx.app.notifications.TurnService

/**
 * Posts what an opened note says, on the channels the app already keeps: the approvals
 * channel for the notes that wait on the person, the answers channel for the rest, the
 * calls channel for a call. Collapse follows the plugin's own derivation, so a fresher
 * note replaces the one it supersedes instead of stacking beside it.
 */
object PushNotifier {

    private val WAITING_KINDS = setOf("approval", "question", "sudo", "secret")

    /** A note, posted. Approvals and questions carry the actions that answer them. */
    fun post(context: Context, pairing: PushPairing, note: PushNote) = post(context, pairing, note, quiet = false)

    /**
     * A note, posted; [quiet] is a briefing kept to the drawer (its job set to Drawer
     * Only): it lands in the shade with no sound and no banner, as the reference's
     * quiet delivery does.
     */
    fun post(context: Context, pairing: PushPairing, note: PushNote, quiet: Boolean) {
        val key = pairing.keyBytes() ?: return
        val collapse = PushNote.collapseId(key, note)
        val id = PushNote.notificationId(collapse)
        val filled = note.filled(unnamedHost = pairing.host.ifEmpty { "your Hermes" })

        // **How this note comes (R6)** — the person's levels for its group, kept
        // on this phone (`NoteLevels`, keyed by the pairing's server). A note
        // whose level is the summary is not posted at all: it is held, and the
        // summary worker says it with the others at the next summary time.
        // Kinds the levels don't know (null) keep the road they had.
        val levelsStore = com.onyx.app.data.local.NoteLevelsStore(context)
        val levels = levelsStore.levels(pairing.serverId)
        val level = levels.levelOf(
            note.kind,
            note.levelMark.ifEmpty { null },
            note.who.ifEmpty { null },
            note.eventStart.ifEmpty { null },
        )
        if (level == com.onyx.app.data.model.NoteLevel.SUMMARY) {
            levelsStore.hold(
                pairing.serverId,
                com.onyx.app.data.model.HeldNote(
                    com.onyx.app.data.model.HeldNote.kindOf(
                        note.kind,
                        note.goal.ifEmpty { null },
                        note.ref.ifEmpty { null },
                    ),
                    filled?.title ?: note.title,
                    System.currentTimeMillis(),
                ),
            )
            levelsStore.noteScope(pairing.serverId)
            com.onyx.app.notifications.NoteSummaryScheduler.schedule(
                context,
                levels.nextSummary(java.time.Instant.now(), java.time.ZoneId.systemDefault()),
            )
            return
        }
        val silentLevel = level == com.onyx.app.data.model.NoteLevel.SILENT

        val waiting = note.kind in WAITING_KINDS
        val channel = when {
            silentLevel && waiting -> ApprovalNotifier.SILENT_CHANNEL_ID
            waiting && soundOn(context) -> ApprovalNotifier.CHANNEL_ID
            waiting -> ApprovalNotifier.SILENT_CHANNEL_ID
            else -> TurnService.CHANNEL_ID
        }
        if (waiting) ApprovalNotifier.ensureChannel(context)
        else com.onyx.app.notifications.TurnNotification.ensureChannel(context)

        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(filled?.title ?: "Redde")
            .setContentText(filled?.body ?: "Open Redde to see what's new")
            .setStyle(NotificationCompat.BigTextStyle().bigText(filled?.body ?: "Open Redde to see what's new"))
            .setContentIntent(briefingIntent(context, pairing, note) ?: openAppIntent(context, id))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(
                when {
                    quiet -> NotificationCompat.PRIORITY_LOW
                    silentLevel -> NotificationCompat.PRIORITY_LOW
                    waiting -> NotificationCompat.PRIORITY_HIGH
                    else -> NotificationCompat.PRIORITY_DEFAULT
                },
            )
        filled?.subtitle?.let { builder.setSubText(it) }

        if (note.digest != null && note.session.isNotEmpty()) {
            when (note.kind) {
                "approval" -> {
                    builder.addAction(unlockedAction(NotificationCopy.APPROVE, answerIntent(context, pairing, note, id, approve = true)))
                    builder.addAction(0, NotificationCopy.DENY, answerIntent(context, pairing, note, id, approve = false))
                }
                "question" -> {
                    val reply = RemoteInput.Builder(REPLY_KEY)
                        .setLabel(NotificationCopy.REPLY)
                        .build()
                    builder.addAction(
                        NotificationCompat.Action.Builder(0, NotificationCopy.REPLY, replyIntent(context, pairing, note, id))
                            .addRemoteInput(reply)
                            .setAuthenticationRequired(true)
                            .build(),
                    )
                    note.choices.take(4).forEach { choice ->
                        builder.addAction(unlockedAction(choice, choiceIntent(context, pairing, note, id, choice)))
                    }
                }
            }
        }

        manager(context).notify(pairing.id, id, builder.build())
        note.id?.let { PushVault(context).noteNotification(it, pairing.id, id) }
    }

    /**
     * A **missed** agent call (Redde 1.3.118, R7): the call rang and was not answered, or
     * was declined, or the quiet hours kept it from ringing — what is left is a plain
     * notification with the agent's line, which opens its chat. Declined, it names itself
     * a call the person saw («Call from …»), as the reference's does. The call itself
     * rings through `CallRinger` from [AgentCallIntake]; this is only its remainder.
     */
    fun postMissedCall(
        context: Context,
        pairing: PushPairing,
        note: PushNote,
        call: com.onyx.app.calls.AgentCall,
        declined: Boolean,
    ) {
        com.onyx.app.notifications.TurnNotification.ensureChannel(context)
        val key = pairing.keyBytes() ?: return
        val id = PushNote.notificationId(PushNote.collapseId(key, note))
        val title = if (declined) "Call from ${call.name}" else "Missed call from ${call.name}"
        val body = call.line.ifEmpty { "Open Redde to see what it was about." }
        val open = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_CALL)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_CALL_SESSION, call.session)
                .putExtra(EXTRA_CALL_PROFILE, call.profile)
                .putExtra(EXTRA_CALL_NAME, call.name)
                .putExtra(EXTRA_CALL_LINE, call.line)
                .putExtra(EXTRA_CALL_ID, call.callId)
                .putExtra(EXTRA_CALL_SCOPE, pairing.serverId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, TurnService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        manager(context).notify(pairing.id, id, notification)
        note.id?.let { PushVault(context).noteNotification(it, pairing.id, id) }
    }

    /** Something arrived that no pairing could open: the generic line, and nothing guessed. */
    fun postGeneric(context: Context) {
        com.onyx.app.notifications.TurnNotification.ensureChannel(context)
        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        val notification = NotificationCompat.Builder(context, TurnService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Redde")
            .setContentText("Open Redde to see what's new")
            .setContentIntent(openAppIntent(context, id))
            .setAutoCancel(true)
            .build()
        manager(context).notify(null, id, notification)
    }

    /** The second notification: an answer from a notification did not reach Hermes. */
    fun postAnswerFailed(context: Context) {
        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        val channel = if (soundOn(context)) ApprovalNotifier.CHANNEL_ID else ApprovalNotifier.SILENT_CHANNEL_ID
        ApprovalNotifier.ensureChannel(context)
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(NotificationCopy.UNANSWERED_TITLE)
            .setContentText(NotificationCopy.UNANSWERED_TEXT)
            .setContentIntent(openAppIntent(context, id))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        manager(context).notify(null, id, notification)
    }

    /** A "clear" note: withdraws the notifications it names, silently. */
    fun clearNotes(context: Context, vault: PushVault, note: PushNote) {
        withdrawNotes(context, vault, note.clearedIds)
    }

    /**
     * Takes these notes' notifications out of the shade: the ones cleared on another
     * of the person's devices, learned of late (`cleared since`, NoteClears' catch-up).
     */
    fun withdrawNotes(context: Context, vault: PushVault, noteIds: List<String>) {
        val manager = manager(context)
        for (noteId in noteIds) {
            val (tag, id) = vault.takeNoteNotification(noteId) ?: continue
            manager.cancel(tag, id)
        }
    }

    // -- Intents ---------------------------------------------------------------------

    /**
     * A briefing's tap: it opens **that** briefing (its sheet over the chat list), or —
     * with Your Day's "Briefing Taps Open the Run" on, and a main agent's run to open —
     * the run's own chat. Any other note keeps the plain open-the-app intent.
     */
    private fun briefingIntent(context: Context, pairing: PushPairing, note: PushNote): PendingIntent? {
        val storeId = BriefingIntake.storeId(note) ?: return null
        val store = com.onyx.app.data.local.BriefingStore(context)
        val briefing = store.briefings(pairing.serverId).firstOrNull { it.id == storeId }
        val run = if (store.briefingTapsOpenRun(pairing.serverId)) briefing?.openableRun else null
        val intent = Intent(context, MainActivity::class.java)
            .setAction(ACTION_BRIEFING)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_BRIEFING_ID, storeId)
            .putExtra(EXTRA_BRIEFING_SCOPE, pairing.serverId)
        if (run != null) intent.putExtra(EXTRA_BRIEFING_RUN, run)
        return PendingIntent.getActivity(
            context,
            storeId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openAppIntent(context: Context, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            requestCode,
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** A button that answers the agent: Android 12+ asks to unlock before firing it. */
    private fun unlockedAction(title: CharSequence, intent: PendingIntent): NotificationCompat.Action =
        NotificationCompat.Action.Builder(0, title, intent)
            .setAuthenticationRequired(true)
            .build()

    private fun answerIntent(
        context: Context,
        pairing: PushPairing,
        note: PushNote,
        notificationId: Int,
        approve: Boolean,
    ): PendingIntent {
        val intent = PushActionReceiver.intent(context, pairing, note, notificationId)
            .putExtra(PushActionReceiver.EXTRA_MODE, PushActionReceiver.MODE_APPROVAL)
            .putExtra(PushActionReceiver.EXTRA_APPROVE, approve)
        return PendingIntent.getBroadcast(
            context,
            notificationId * 4 + if (approve) 1 else 2,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun replyIntent(
        context: Context,
        pairing: PushPairing,
        note: PushNote,
        notificationId: Int,
    ): PendingIntent {
        val intent = PushActionReceiver.intent(context, pairing, note, notificationId)
            .putExtra(PushActionReceiver.EXTRA_MODE, PushActionReceiver.MODE_QUESTION)
        return PendingIntent.getBroadcast(
            context,
            notificationId * 4 + 3,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
    }

    private fun choiceIntent(
        context: Context,
        pairing: PushPairing,
        note: PushNote,
        notificationId: Int,
        choice: String,
    ): PendingIntent {
        val intent = PushActionReceiver.intent(context, pairing, note, notificationId)
            .putExtra(PushActionReceiver.EXTRA_MODE, PushActionReceiver.MODE_QUESTION)
            .putExtra(PushActionReceiver.EXTRA_ANSWER, choice)
        return PendingIntent.getBroadcast(
            context,
            notificationId * 4 + 4 + (choice.hashCode() and 0x3FF),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun soundOn(context: Context): Boolean = runCatching {
        com.onyx.app.di.AppContainer.settings.notificationSound.value
    }.getOrDefault(true)

    private fun manager(context: Context): NotificationManager =
        context.getSystemService(NotificationManager::class.java)

    const val REPLY_KEY = "com.onyx.app.push.REPLY"

    /** A briefing notification's tap (see [briefingIntent]); MainActivity files the request. */
    const val ACTION_BRIEFING = "com.onyx.app.action.BRIEFING"
    const val EXTRA_BRIEFING_ID = "onyx.briefingId"
    const val EXTRA_BRIEFING_SCOPE = "onyx.briefingScope"
    const val EXTRA_BRIEFING_RUN = "onyx.briefingRun"

    /** A missed agent call, tapped: open that agent's chat (R7). */
    const val ACTION_CALL = "com.onyx.app.action.CALL"
    const val EXTRA_CALL_SESSION = "onyx.callSession"
    const val EXTRA_CALL_PROFILE = "onyx.callProfile"
    const val EXTRA_CALL_NAME = "onyx.callName"
    const val EXTRA_CALL_LINE = "onyx.callLine"
    const val EXTRA_CALL_ID = "onyx.callId"
    const val EXTRA_CALL_SCOPE = "onyx.callScope"
}
