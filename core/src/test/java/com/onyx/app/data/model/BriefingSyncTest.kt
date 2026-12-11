package com.onyx.app.data.model

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The plugin lines Briefings sync by (the reference's `JobChoiceSync` and
 * `NoteClears`, and its tests, ported): a choice said as `job …`, every choice read
 * back from `jobs`, the mutes said whole, and clears asked after by time — against
 * the shapes redde-push 1.62 itself answers (read from its code and seen live).
 */
class BriefingSyncTest {

    private fun jobsReply(entries: Map<String, List<String>>): String {
        val json = entries.entries.joinToString(",", "{", "}") { (key, row) ->
            "\"$key\":[\"${row[0]}\",\"${row[1]}\"]"
        }
        return "redde-push jobs " + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(json.toByteArray(Charsets.UTF_8))
    }

    @Test
    fun `a choice is said as the plugin takes it, and a bad key isn't said`() {
        assertEquals(
            "job hidden default|job1 Evening wrap-up",
            JobChoiceProtocol.commandLine(JobNoticeChoice.HIDDEN, "default|job1", "Evening wrap-up"),
        )
        assertEquals(
            "job notify scout|old Old report",
            JobChoiceProtocol.commandLine(JobNoticeChoice.NOTIFY, "scout|old", "Old  report"),
        )
        assertNull(JobChoiceProtocol.commandLine(JobNoticeChoice.HIDDEN, "no bar", ""))
        assertNull(JobChoiceProtocol.commandLine(JobNoticeChoice.HIDDEN, "has space|x", ""))
    }

    @Test
    fun `every choice is read back from jobs, and another answer isn't`() {
        val reply = jobsReply(
            mapOf(
                "default|job1" to listOf("hidden", "Evening wrap-up"),
                "default|wx1" to listOf("drawerOnly", "Weather"),
                "default|odd" to listOf("loud", "Nope"),
            ),
        )
        val found = JobChoiceProtocol.choices(reply)!!
        assertEquals(JobNoticeChoice.HIDDEN, found["default|job1"]?.choice)
        assertEquals("Evening wrap-up", found["default|job1"]?.title)
        assertEquals(JobNoticeChoice.DRAWER_ONLY, found["default|wx1"]?.choice)
        assertEquals(null, found["default|odd"])
        assertNull(JobChoiceProtocol.choices("redde-push refused: no"))
        assertNull(JobChoiceProtocol.choices("redde-push jobs !!!"))
    }

    @Test
    fun `mutes are said whole, the hidden jobs until shown again`() {
        assertEquals(
            "mutes dev1,dev2 j:default|job1=64092211200",
            JobChoiceProtocol.mutesLine(listOf("dev1", "dev2"), setOf("default|job1")),
        )
        assertEquals("mutes dev1", JobChoiceProtocol.mutesLine(listOf("dev1"), emptySet()))
        assertNull(JobChoiceProtocol.mutesLine(emptyList(), setOf("default|job1")))
    }

    @Test
    fun `clears are asked after by time, and said with this device's ids`() {
        assertEquals(
            1_800_000_200L to listOf("a1b2c3d4e5f6"),
            ClearedProtocol.clearedSince("redde-push cleared-since 1800000200 a1b2c3d4e5f6"),
        )
        assertEquals(
            1_800_000_200L to emptyList<String>(),
            ClearedProtocol.clearedSince("redde-push cleared-since 1800000200 -"),
        )
        assertNull(ClearedProtocol.clearedSince("redde-push cleared-since soon a1b2c3d4e5f6"))
        assertEquals(
            "cleared dev1 a1b2c3d4e5f6,ffffffffffff",
            ClearedProtocol.clearedLine(listOf("dev1"), listOf("a1b2c3d4e5f6", "ffffffffffff")),
        )
        assertEquals("cleared - a1b2c3d4e5f6", ClearedProtocol.clearedLine(emptyList(), listOf("a1b2c3d4e5f6")))
        assertTrue(AgentBriefing.isNoteId("ffffffffffff"))
    }
}
