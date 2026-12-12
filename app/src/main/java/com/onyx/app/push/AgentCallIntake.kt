package com.onyx.app.push

import android.content.Context
import com.onyx.app.calls.AgentCall
import com.onyx.app.calls.AgentCallPlan
import com.onyx.app.calls.CallOutcome
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.notifications.CallRinger
import com.onyx.app.notifications.VoiceBusy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * An agent's call arriving (Redde 1.3.118, R7): the sealed `call` note the plugin's
 * `call_user` sent through the relay, decided and rung — the port of the reference's
 * `AgentCalls.incoming` for a phone without CallKit.
 *
 * The decision is [AgentCallPlan]'s: calls off, a call already on, or a note too old,
 * and the phone does not ring — a refused call leaves nothing behind, as on the
 * reference. A call that rings and is not answered (or is declined, or the quiet hours
 * kept it from ringing at all) becomes the missed-call notification with the agent's
 * line, which opens its chat. Answered, the plugin is told (`calls answered …`, so the
 * agent may call again sooner) and the app is handed the call through [AgentCallInbox]:
 * voice mode in that agent's chat, the line said first.
 */
object AgentCallIntake {

    /**
     * Handles one opened `call` note. [server] is the pairing's own connection (for the
     * answered word); [callsOn] and [quiet] are the person's settings, read by the caller
     * (the push service) so this stays a plain function of its inputs.
     */
    fun onNote(
        context: Context,
        server: ServerConfig?,
        pairing: PushPairing,
        note: PushNote,
        scope: CoroutineScope,
        callsOn: Boolean,
        quiet: Boolean,
        localName: (String) -> String?,
    ) {
        val plan = AgentCallPlan.decide(
            kind = note.kind,
            profile = note.profile,
            noteName = note.detail,
            line = note.body,
            session = note.session,
            callId = note.jobId,
            atSeconds = note.at,
            callsOn = callsOn,
            busy = CallRinger.isRinging || VoiceBusy.active,
            nowSeconds = System.currentTimeMillis() / 1000,
            localName = localName,
        )
        val call = when (plan) {
            is AgentCallPlan.Refuse -> return
            is AgentCallPlan.Ring -> plan.call
        }
        if (quiet) {
            // The house's quiet hours (Calls settings): an agent's call does not ring
            // either — it lands as its missed call, quietly, like everything else.
            PushNotifier.postMissedCall(context, pairing, note, call, declined = false)
            return
        }
        var declined = false
        val ringing = CallRinger.Ringing(
            id = "agent-" + (call.callId ?: Integer.toHexString(call.hashCode())),
            title = call.name,
            why = call.line.ifEmpty { "A call from your agent" },
            talk = true,
            conversationId = call.session,
            ringMs = AgentCallPlan.RING_SECONDS * 1000L,
            agentCall = call,
            serverId = pairing.serverId,
            onMiss = { PushNotifier.postMissedCall(context, pairing, note, call, declined) },
            onOutcome = { outcome ->
                when (outcome) {
                    CallOutcome.ANSWERED -> {
                        AgentCallPlan.answeredCommand(call.callId)?.let { command ->
                            if (server != null) {
                                scope.launch {
                                    runCatching { PluginCommands(server).dispatchAuto(command) }
                                }
                            }
                        }
                        AgentCallInbox.request(
                            AgentCallOpenRequest(call = call, serverId = pairing.serverId, voice = true),
                        )
                    }
                    CallOutcome.DECLINED -> declined = true
                    else -> Unit
                }
            },
        )
        if (!CallRinger.ring(context, ringing)) {
            // Nowhere to ring (notifications off): the call is its missed call instead.
            PushNotifier.postMissedCall(context, pairing, note, call, declined = false)
        }
    }
}
