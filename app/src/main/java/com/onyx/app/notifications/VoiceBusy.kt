package com.onyx.app.notifications

/**
 * Whether the person is **on a call already** for the purposes of a new one ringing
 * (Redde 1.3.118, R7): the app's voice session is live (listening, thinking or speaking)
 * in the open conversation. The voice session lives in the app's composition; the push
 * intake runs wherever the push found the process — this flag is the bridge, kept by
 * the app as its session's phase changes. A ringing call says the rest (`CallRinger`).
 */
object VoiceBusy {
    @Volatile
    var active: Boolean = false
}
