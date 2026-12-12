package com.onyx.app

import com.onyx.app.data.local.AgentCallersStore
import com.onyx.app.data.local.TextStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Quién puede llamar, por conexión (R7): la lista guardada y la última palabra publicada. */
class AgentCallersStoreTest {

    private class MemoryTextStore : TextStore {
        val values = mutableMapOf<String, String>()
        override fun get(key: String): String? = values[key]
        override fun put(key: String, value: String) {
            values[key] = value
        }
    }

    @Test
    fun `nothing kept means nobody can call`() {
        val store = AgentCallersStore(MemoryTextStore())
        assertEquals(emptyList<String>(), store.callers("server-a"))
        assertNull(store.published("server-a"))
    }

    @Test
    fun `callers round trip, cleaned and deduplicated`() {
        val store = AgentCallersStore(MemoryTextStore())
        store.setCallers("server-a", listOf(" default ", "helper-a", "default", ""))
        assertEquals(listOf("default", "helper-a"), store.callers("server-a"))
    }

    @Test
    fun `the list is per connection`() {
        val store = AgentCallersStore(MemoryTextStore())
        store.setCallers("server-a", listOf("default"))
        assertEquals(listOf("default"), store.callers("server-a"))
        assertEquals(emptyList<String>(), store.callers("server-b"))
    }

    @Test
    fun `the published word survives beside the list`() {
        val store = AgentCallersStore(MemoryTextStore())
        store.setCallers("server-a", listOf("default"))
        store.setPublished("server-a", "calls dev1 default")
        assertEquals("calls dev1 default", store.published("server-a"))
        // Writing the list again does not spend the word, and the other way round.
        store.setCallers("server-a", listOf("default", "helper-a"))
        assertEquals("calls dev1 default", store.published("server-a"))
        assertEquals(listOf("default", "helper-a"), store.callers("server-a"))
    }

    @Test
    fun `a corrupt kept value reads as nobody, never a crash`() {
        val text = MemoryTextStore()
        text.put("agent-callers:server-a", "not json at all")
        val store = AgentCallersStore(text)
        assertEquals(emptyList<String>(), store.callers("server-a"))
        assertNull(store.published("server-a"))
    }
}
