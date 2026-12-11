package com.onyx.app.push

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A request to open a briefing, filed by its notification's tap (or the bench seam). */
data class BriefingOpenRequest(
    /** The briefing's store id ("<jobId>/<epochSeconds>"); null opens the newest. */
    val briefingId: String?,
    /** The connection the briefing belongs to. */
    val scope: String?,
    /** The run's session to open instead, where Your Day's tap setting asked for it. */
    val runSession: String? = null,
)

/**
 * **The briefing a tap asked for**, filed by `MainActivity` and consumed once by the
 * app: the same deferred-request shape as the bot shortcuts' inbox. A tap that finds
 * its briefing gone opens the newest, as the reference's does.
 */
object BriefingOpenInbox {
    private val _requested = MutableStateFlow<BriefingOpenRequest?>(null)
    val requested: StateFlow<BriefingOpenRequest?> = _requested.asStateFlow()

    fun request(request: BriefingOpenRequest) {
        _requested.value = request
    }

    fun consume() {
        _requested.value = null
    }
}
