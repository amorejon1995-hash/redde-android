package com.onyx.app.ui.briefings

import com.onyx.app.data.local.BriefingStore
import com.onyx.app.data.local.TextStore
import com.onyx.app.data.model.AgentBriefing
import com.onyx.app.data.model.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Error #44 — the job sheet that would not answer: composing the sheet called
 * `earlier()` (and `notice()`, `all`, `totalCount`, `open`), and each call
 * re-read and re-parsed the whole briefing store on the main thread. The fix
 * keeps the parsed briefings in the ViewModel's memory, parsed once per
 * reload; this test pins it with the store's own parse counter: after the
 * initial load, reading everything a sheet reads raises the count by zero.
 */
class BriefingsViewModelCacheTest {

    private class MemoryText : TextStore {
        val values = mutableMapOf<String, String>()
        override fun get(key: String): String? = values[key]
        override fun put(key: String, value: String) {
            values[key] = value
        }
    }

    private val scope = "server-1"

    private fun briefing(atMillis: Long, body: String) = AgentBriefing(
        id = AgentBriefing.id("job1", atMillis),
        title = "When you've gone quiet",
        agent = "Sol",
        text = body,
        at = atMillis,
        failed = false,
        profile = "default",
        job = "job1",
    )

    @Test
    fun `composing the sheet never re-parses the store`() {
        val now = System.currentTimeMillis()
        val store = BriefingStore(MemoryText())
        val older = briefing(now - 60_000, "Earlier words.")
        val newer = briefing(now, "Newest words.")
        store.saveBriefings(scope, listOf(newer, older))

        val viewModel = BriefingsViewModel(ServerConfig(id = "s"), store, scope)
        val parsesAfterLoad = store.briefingsParseCount
        assertTrue("the initial load parses the store", parsesAfterLoad > 0)

        // Everything BriefingSheet / the deck read while composing, repeatedly:
        repeat(5) {
            assertEquals(listOf(older), viewModel.earlier(newer))
            assertEquals(2, viewModel.totalCount)
            assertEquals(2, viewModel.all.size)
            viewModel.notice(newer)
            viewModel.open
            viewModel.deck
        }
        assertEquals(
            "composition must not re-parse the store (error #44)",
            parsesAfterLoad,
            store.briefingsParseCount,
        )

        // A reload is the one place a fresh parse happens — and it sees new data.
        val third = briefing(now + 60_000, "Just arrived.")
        store.saveBriefings(scope, listOf(third, newer, older))
        viewModel.reload()
        assertTrue(store.briefingsParseCount > parsesAfterLoad)
        assertEquals(3, viewModel.totalCount)
        assertEquals(listOf(newer, older), viewModel.earlier(third))
    }
}
