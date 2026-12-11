package com.onyx.app.data.local

import com.onyx.app.data.model.AgentIdea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the phone keeps for Ideas (the store behind the reference's `AgentIdea`
 * cases): an offer kept whole and read back, a snooze kept, a card gone here gone
 * by its clear id too, and nothing older than three days — on an in-memory
 * [TextStore], a second store over the same support standing in for a relaunch.
 */
class IdeaStoreTest {

    private class MemoryText : TextStore {
        val values = mutableMapOf<String, String>()
        override fun get(key: String): String? = values[key]
        override fun put(key: String, value: String) {
            values[key] = value
        }
    }

    private val text = MemoryText()
    private val store = IdeaStore(text)
    private val scope = "server-1"

    // Real now: the store's own day-window runs on the wall clock, like the house's
    // BriefingStore tests — a fixed past epoch would age every card out at read time.
    private val t0 = System.currentTimeMillis()

    private fun idea(id: String, at: Long = t0) = AgentIdea(
        id = id, profile = "default", agent = "Sol", title = "Title $id",
        why = "Why $id", request = "Do $id", at = at,
    )

    @Test
    fun `an offer is kept whole, and read back by a fresh store`() {
        assertTrue(store.take(scope, listOf(idea("o/0"), idea("o/1")), t0))
        val back = IdeaStore(text).ideas(scope, t0)
        assertEquals(listOf("o/0", "o/1"), back.map { it.id })
        assertEquals("Why o/0", back[0].why)
        assertEquals("Do o/1", back[1].request)
    }

    @Test
    fun `a scope keeps its own ideas only`() {
        store.take(scope, listOf(idea("o/0")), t0)
        assertTrue(store.ideas("server-2", t0).isEmpty())
    }

    @Test
    fun `a snooze is kept, and the card shows again when its time comes`() {
        store.take(scope, listOf(idea("o/0")), t0)
        store.snooze(scope, "o/0", t0 + 3_600_000L)
        val kept = store.ideas(scope, t0)
        assertEquals(t0 + 3_600_000L, kept[0].snoozedUntil)
        assertTrue(AgentIdea.showing(kept, t0).isEmpty())
        assertEquals(1, AgentIdea.showing(store.ideas(scope, t0 + 3_700_000L), t0 + 3_700_000L).size)
    }

    @Test
    fun `a card gone here is gone, and one cleared elsewhere goes by its clear id`() {
        store.take(scope, listOf(idea("a/0"), idea("b/0")), t0)
        assertTrue(store.remove(scope, "a/0"))
        assertFalse(store.remove(scope, "a/0"))
        val kept = store.ideas(scope, t0)
        assertTrue(store.removeCleared(scope, setOf(kept[0].clearID)))
        assertTrue(store.ideas(scope, t0).isEmpty())
        assertFalse(store.removeCleared(scope, setOf("0123456789ab")))
    }

    @Test
    fun `an offer of nothing that survives keeps nothing, and old cards fall away`() {
        assertFalse(store.take(scope, listOf(idea("o/0").copy(request = " ")), t0))
        store.take(scope, listOf(idea("old/0", at = t0 - 4 * 86_400_000L), idea("new/0")), t0)
        assertEquals(listOf("new/0"), store.ideas(scope, t0).map { it.id })
    }
}
