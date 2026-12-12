package com.onyx.app.push

import com.onyx.app.calls.AgentCall
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A request to open an agent's call, filed when the call is answered or its missed-call note is tapped. */
data class AgentCallOpenRequest(
    /** The call, as it arrived (who, its line, the conversation it called from). */
    val call: AgentCall,
    /** The connection the call belongs to (its pairing's server id). */
    val serverId: String,
    /** True: open in voice mode and say the line (an answer). False: just open the chat (a missed call, tapped). */
    val voice: Boolean,
)

/**
 * **The agent call the person answered** (Redde 1.3.118, R7), filed by the call's own
 * outcome and consumed once by the app — the same deferred-request shape as
 * [BriefingOpenInbox]. The ringing lives in `CallRinger`, in whatever process state the
 * push found; the conversation and the voice live in the app: this is the hand-off
 * between them.
 */
object AgentCallInbox {
    private val _requested = MutableStateFlow<AgentCallOpenRequest?>(null)
    val requested: StateFlow<AgentCallOpenRequest?> = _requested.asStateFlow()

    fun request(request: AgentCallOpenRequest) {
        _requested.value = request
    }

    fun consume() {
        _requested.value = null
    }
}
