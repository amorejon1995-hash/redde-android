package com.onyx.app.data.model

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The agents' ideas (R5, the reference's `AgentIdea` and its tests, ported): an
 * offer kept whole and ahead of the ones before, the ones back from Later first,
 * the three-day and twenty-card limits, the message Do It sends, and the clear id
 * every device reckons the same way — against the wire redde-push 1.62 itself
 * seals (read from its `core.py::ideas_note` and `ideas.cleaned`).
 */
class AgentIdeaTest {

    private val t0 = 1_700_000_000_000L

    private fun idea(id: String, title: String = "Title $id", request: String = "Do $id", at: Long = t0) =
        AgentIdea(id = id, profile = "default", agent = "Sol", title = title, why = null, request = request, at = at)

    @Test
    fun `an offer is kept ahead of the ones before, and a re-offer replaces its own cards`() {
        val before = listOf(idea("old/0"), idea("offer1/0", title = "Stale"))
        val offered = listOf(idea("offer1/0", title = "Fresh"), idea("offer1/1"))
        val kept = AgentIdea.takeInto(before, offered, t0)!!
        assertEquals(listOf("offer1/0", "offer1/1", "old/0"), kept.map { it.id })
        assertEquals("Fresh", kept[0].title)
    }

    @Test
    fun `an idea with no request is no idea, and an offer of only those keeps nothing`() {
        assertNull(AgentIdea.takeInto(emptyList(), listOf(idea("o/0", request = "  ")), t0))
        val kept = AgentIdea.takeInto(emptyList(), listOf(idea("o/0", request = ""), idea("o/1")), t0)!!
        assertEquals(listOf("o/1"), kept.map { it.id })
    }

    @Test
    fun `at most twenty are kept, the newest offer first`() {
        val before = (0 until 15).map { idea("old/$it") }
        val offered = (0 until 10).map { idea("new/$it") }
        val kept = AgentIdea.takeInto(before, offered, t0)!!
        assertEquals(20, kept.size)
        assertEquals("new/0", kept.first().id)
        assertEquals("old/9", kept.last().id)
    }

    @Test
    fun `none older than three days is kept, by when it last showed`() {
        val old = idea("old/0", at = t0 - 4 * 86_400_000L)
        val back = idea("old/1", at = t0 - 4 * 86_400_000L).copy(snoozedUntil = t0 - 3_600_000L)
        assertEquals(listOf("old/1"), AgentIdea.kept(listOf(old, back), t0).map { it.id })
        assertEquals(emptyList<AgentIdea>(), AgentIdea.kept(listOf(old), t0))
    }

    @Test
    fun `the ones back from Later show first, by when they came back`() {
        val plain = idea("a/0", at = t0)
        val backLate = idea("b/0", at = t0 - 1000).copy(snoozedUntil = t0 - 500)
        val backEarly = idea("c/0", at = t0 - 2000).copy(snoozedUntil = t0 - 1500)
        val stillOff = idea("d/0", at = t0 - 100).copy(snoozedUntil = t0 + 60_000)
        val showing = AgentIdea.showing(listOf(plain, backEarly, stillOff, backLate), t0)
        assertEquals(listOf("b/0", "c/0", "a/0"), showing.map { it.id })
        assertEquals(t0 + 60_000L, AgentIdea.nextBack(listOf(stillOff), t0))
    }

    @Test
    fun `the message Do It sends is the request, with the reason where there is one`() {
        val bare = idea("o/0", request = "Book the vet")
        assertEquals("Book the vet", AgentIdea.message(bare))
        val withWhy = bare.copy(title = "Book the vet for Pickles", why = "His jab is due Friday")
        assertEquals(
            "Book the vet\n\n(Your idea, \"Book the vet for Pickles\": His jab is due Friday.)",
            AgentIdea.message(withWhy),
        )
        val punctuated = bare.copy(title = "T", why = "Already ends!")
        assertEquals("Book the vet\n\n(Your idea, \"T\": Already ends!)", AgentIdea.message(punctuated))
    }

    @Test
    fun `the clear id is the plugin's own reckoning, twelve hex of the digest`() {
        // sha256("idea:offer1/0") — the same derivation on every device (the
        // reference's `clearID`), so a clear from one phone names the card on all.
        val id = idea("offer1/0").clearID
        assertEquals(12, id.length)
        assertTrue(id.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(id, idea("offer1/0").clearID)
        assertTrue(idea("offer1/1").clearID != id)
    }

    @Test
    fun `cards cleared on another device go, by their clear ids`() {
        val kept = listOf(idea("a/0"), idea("b/0"))
        val left = AgentIdea.removedCleared(kept, setOf(kept[0].clearID))!!
        assertEquals(listOf("b/0"), left.map { it.id })
        assertNull(AgentIdea.removedCleared(kept, setOf("0123456789ab")))
        assertNull(AgentIdea.removedCleared(kept, emptySet()))
    }

    @Test
    fun `the blocked headings ride base64url, and their list reads back`() {
        val line = IdeasBlocked.line("block", "Move the dentist to next week")
        assertTrue(line.startsWith("ideas block "))
        val payload = line.removePrefix("ideas block ")
        assertEquals(
            "Move the dentist to next week",
            String(Base64.getUrlDecoder().decode(payload), Charsets.UTF_8),
        )
        val json = "[\"One thing\",\"Another\"]"
        val reply = "redde-push ideas blocked " + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(json.toByteArray(Charsets.UTF_8))
        assertEquals(listOf("One thing", "Another"), IdeasBlocked.parse(reply))
        assertNull(IdeasBlocked.parse("redde-push ideas blocked"))
        assertNull(IdeasBlocked.parse("redde-push jobs e30"))
        assertTrue(IdeasBlocked.blockedAnswer("redde-push ideas blocked"))
        assertTrue(IdeasBlocked.unblockedAnswer("redde-push ideas unblocked"))
        assertEquals("ideas touched scout", IdeasBlocked.touchedLine("scout"))
        assertEquals("ideas touched default", IdeasBlocked.touchedLine(""))
    }
}
