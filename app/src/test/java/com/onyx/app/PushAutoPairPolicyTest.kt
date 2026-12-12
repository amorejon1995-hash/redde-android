package com.onyx.app

import com.onyx.app.push.shouldAutoPair
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Opening the app pairs the phone** (1.3.119, #27). The pairing used to be
 * attempted only from the settings screen, so a person who never opened it
 * stayed unregistered forever — the plugin's device store empty, no call able
 * to ring. The attempt now runs when a server becomes active, once per
 * session per server, and only when there is something to pair with and the
 * phone is not already covered.
 */
class PushAutoPairPolicyTest {

    @Test
    fun `it pairs when it can and has not`() {
        assertTrue(shouldAutoPair(hasCredentials = true, covered = false, attempted = false))
    }

    @Test
    fun `it does not pair without credentials, when covered, or twice`() {
        assertFalse(shouldAutoPair(hasCredentials = false, covered = false, attempted = false))
        assertFalse(shouldAutoPair(hasCredentials = true, covered = true, attempted = false))
        assertFalse(shouldAutoPair(hasCredentials = true, covered = false, attempted = true))
    }
}
