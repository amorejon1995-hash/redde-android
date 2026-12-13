package com.onyx.app.ui.sidebar

import com.onyx.app.data.model.Waiting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **The « Waiting for you » filter's own rows (1.3.122, #37)** — the planted
 * bad case from the owner's phone: a pending approval born in a session the
 * app does not list as a conversation (a Mattermost session), with the
 * filtered chat list empty. The drawer's line counted it ("Waiting on You ·
 * 1") and the filter showed nothing at all. These rows are what the filter
 * now shows for such a wait, and a wait whose session a WAITING-toned row
 * already carries is never doubled.
 */
class SidebarAskRowsTest {

    private fun ask(
        session: String,
        title: String? = "Confirmar recepción de mensaje privado",
        text: String = "python3 check.py",
        since: Long = 1_000,
    ) = Waiting.Ask(
        id = session,
        kind = Waiting.Ask.Kind.APPROVAL,
        title = title,
        text = text,
        session = session,
        since = since,
        until = since + 300,
        profile = "default",
        requestId = "req-$session",
        platform = "mattermost",
    )

    @Test
    fun `a foreign pending with an empty chat list still gets its row`() {
        val rows = sidebarAskRows(
            asks = listOf(ask("20261126_031443_f761597c")),
            keptSessionIds = emptySet(),
            now = 1_060.0,
        )
        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals("ask:20261126_031443_f761597c", row.id)
        assertTrue(isSidebarAskRow(row.id))
        assertEquals(SidebarRowTone.WAITING, row.tone)
        assertEquals("Wants to run a command", row.subtitle)
        assertEquals(60.0, row.age, 0.001)
    }

    @Test
    fun `an ask whose session a waiting row already carries is not doubled`() {
        val rows = sidebarAskRows(
            asks = listOf(ask("s-kept"), ask("s-foreign")),
            keptSessionIds = setOf("s-kept"),
            now = 1_060.0,
        )
        assertEquals(listOf("ask:s-foreign"), rows.map { it.id })
    }

    @Test
    fun `no asks, no rows`() {
        assertTrue(sidebarAskRows(emptyList(), emptySet(), now = 0.0).isEmpty())
    }
}
