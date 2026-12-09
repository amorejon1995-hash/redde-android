package com.onyx.app.push

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Answers an approval or a question from a push notification's actions.
 *
 * The notification is withdrawn first — its field must not stay open during the call — then
 * the answer goes through [PushAnswerer], which only answers what the session still waits
 * on, digest-checked. Anything but an answer posts the follow-up notification: the person
 * must never be left believing an answer went through when it did not.
 */
class PushActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ANSWER) return
        val mode = intent.getStringExtra(EXTRA_MODE) ?: return
        val pairingId = intent.getStringExtra(EXTRA_PAIRING_ID) ?: return
        val session = intent.getStringExtra(EXTRA_SESSION) ?: return
        val digest = intent.getStringExtra(EXTRA_DIGEST) ?: return
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)

        val answerText = when (mode) {
            MODE_QUESTION -> intent.getStringExtra(EXTRA_ANSWER)
                ?: RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(PushNotifier.REPLY_KEY)
                    ?.toString()
                    ?.trim()
            else -> null
        }
        if (mode == MODE_QUESTION && answerText.isNullOrEmpty()) return

        context.getSystemService(NotificationManager::class.java).cancel(pairingId, notificationId)

        val pairing = PushVault.peek(context).firstOrNull { it.id == pairingId } ?: return
        val server = serverFor(context, pairing) ?: return
        val approve = intent.getBooleanExtra(EXTRA_APPROVE, false)

        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val answerer = PushAnswerer(server)
                val result = when (mode) {
                    MODE_APPROVAL -> answerer.answerApproval(session, digest, approve)
                    MODE_QUESTION -> answerer.answerQuestion(session, digest, answerText.orEmpty())
                    else -> AnswerResult.FAILED
                }
                if (result != AnswerResult.ANSWERED) PushNotifier.postAnswerFailed(context)
            } finally {
                pending.finish()
            }
        }
    }

    /** The server a pairing belongs to; the active one when the pairing predates the record. */
    private fun serverFor(context: Context, pairing: PushPairing): ServerConfig? {
        if (!AppContainer.isInstalled) return null
        val servers = AppContainer.servers
        return servers.servers.value.firstOrNull { it.id == pairing.serverId }
            ?: servers.activeServer.value.takeIf { pairing.serverId.isEmpty() || it.id == pairing.serverId }
            ?: servers.activeServer.value
    }

    companion object {
        const val ACTION_ANSWER = "com.onyx.app.push.ANSWER"
        const val MODE_APPROVAL = "approval"
        const val MODE_QUESTION = "question"

        const val EXTRA_MODE = "mode"
        const val EXTRA_APPROVE = "approve"
        const val EXTRA_ANSWER = "answer"
        const val EXTRA_PAIRING_ID = "pairing_id"
        const val EXTRA_SESSION = "session"
        const val EXTRA_DIGEST = "digest"
        const val EXTRA_NOTIFICATION_ID = "notification_id"

        /** The intent every push action carries: which pairing, which session, which digest. */
        fun intent(context: Context, pairing: PushPairing, note: PushNote, notificationId: Int): Intent =
            Intent(context, PushActionReceiver::class.java)
                .setAction(ACTION_ANSWER)
                .putExtra(EXTRA_PAIRING_ID, pairing.id)
                .putExtra(EXTRA_SESSION, note.session)
                .putExtra(EXTRA_DIGEST, note.digest)
                .putExtra(EXTRA_NOTIFICATION_ID, notificationId)
    }
}
