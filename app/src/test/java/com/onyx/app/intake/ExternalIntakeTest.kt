package com.onyx.app.intake

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalIntakeTest {

    private fun accepts(scheme: String?, authority: String?) =
        ExternalIntake.acceptsFile(scheme, authority, "com.onyx.app")

    @Test
    fun `another app's content is accepted`() {
        assertTrue(accepts("content", "com.android.providers.downloads.documents"))
        assertTrue(accepts("content", "com.onyx.apprentice.files"))
    }

    @Test
    fun `private storage cannot be asked for`() {
        assertFalse(accepts("file", null))
        assertFalse(accepts("content", "com.onyx.app.files"))
        assertFalse(accepts("content", "0@com.onyx.app.files"))
        assertFalse(accepts("content", "com.onyx.app"))
        assertFalse(accepts("content", null))
        assertFalse(accepts(null, "x"))
    }

    @Test
    fun `external text joins the draft`() {
        assertEquals("hello", ExternalIntake.intoDraft("", "hello"))
        assertEquals("typed\nhello", ExternalIntake.intoDraft("typed", "hello"))
    }
}
