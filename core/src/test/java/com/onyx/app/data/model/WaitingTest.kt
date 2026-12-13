package com.onyx.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **Waiting on You, read from the plugin's one reply** — and, since the
 * 1.3.122 (#37), the wait's own identity: the reply carries Hermes's request
 * id and the session's platform, and the parser keeps them, because the
 * Waiting surface answers an approval from the card itself — for a session
 * this phone may not list as a conversation at all — and an answer must
 * name the very wait it settles.
 */
class WaitingTest {

    private fun reply(asks: String, waiting: String = "[]"): String =
        """redde-push waiting {"waiting": $waiting, "asks": $asks}"""

    @Test
    fun `an ask keeps its request id and its platform`() {
        val listing = Waiting.parse(
            reply(
                """[{"id": "req-42", "kind": "approval", "session": "20261126_031443_f761597c",
                    "platform": "mattermost", "title": "Confirmar recepción",
                    "text": "python3 check.py", "at": 1000, "until": 1300, "profile": "default"}]""",
            ),
        )
        assertNotNull(listing)
        val ask = listing!!.asks!!.single()
        assertEquals("req-42", ask.requestId)
        assertEquals("mattermost", ask.platform)
        assertEquals("20261126_031443_f761597c", ask.session)
        assertEquals(Waiting.Ask.Kind.APPROVAL, ask.kind)
        assertTrue(ask.showsCommand)
    }

    @Test
    fun `an older plugin without id or platform still parses, with them empty`() {
        val listing = Waiting.parse(
            reply(
                """[{"kind": "question", "session": "s1", "text": "Which store?",
                    "at": 10, "until": 900}]""",
            ),
        )
        val ask = listing!!.asks!!.single()
        assertEquals("", ask.requestId)
        assertNull(ask.platform)
    }

    @Test
    fun `one ask a session, the newest, and a spent window is dropped`() {
        val listing = Waiting.parse(
            reply(
                """[
                  {"id": "old", "kind": "approval", "session": "s1", "text": "rm a", "at": 100, "until": 400},
                  {"id": "new", "kind": "approval", "session": "s1", "text": "rm b", "at": 200, "until": 500},
                  {"id": "spent", "kind": "approval", "session": "s2", "text": "rm c", "at": 300, "until": 300}
                ]""",
            ),
        )
        val asks = listing!!.asks!!
        assertEquals(1, asks.size)
        assertEquals("new", asks.single().requestId)
        assertEquals("rm b", asks.single().text)
    }
}
