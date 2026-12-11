package com.onyx.app

import com.onyx.app.push.PushNote
import com.onyx.app.push.plain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Les notes : leur lecture, le texte que la notification en montre (les règles de la
 * référence), et l'identité de repliement — la même dérivation que le greffon, pour qu'une
 * note fraîche remplace celle qu'elle supersède au lieu de s'empiler.
 */
class PushNoteTest {

    private val key = ByteArray(32) { (it * 7).toByte() }

    @Test
    fun `la note du vecteur se lit entierement`() {
        val note = PushNote.parse(
            "{\"v\":1,\"k\":\"reply\",\"at\":1791330000,\"n\":\"studio\",\"s\":\"20261006_101500_ab12cd\"," +
                "\"t\":\"Nightly build\",\"b\":\"The build is **green**.\\n\\nAll 381 tests pass.\"}",
        )!!
        assertEquals("reply", note.kind)
        assertEquals("20261006_101500_ab12cd", note.session)
        assertEquals("Nightly build", note.title)
        assertEquals("studio", note.host)
        assertEquals(1791330000L, note.at)
        val filled = note.filled("Hermes")!!
        assertEquals("Nightly build", filled.title)
        assertEquals("The build is green.\n\nAll 381 tests pass.", filled.body)
    }

    @Test
    fun `le texte des notifications suit les regles par genre`() {
        fun note(json: String) = PushNote.parse(json)!!
        assertEquals(
            "A task finished",
            note("{\"k\":\"task\",\"t\":\"Nightly\",\"b\":\"done\"}").filled("H")!!.title,
        )
        val approval = note("{\"k\":\"approval\",\"t\":\"Deploy\",\"d\":\"Runs a command\",\"b\":\"rm -rf build\",\"h\":\"17f69ae2697b61fd\",\"s\":\"s1\"}")
            .filled("H")!!
        assertEquals("Redde needs your approval", approval.title)
        assertEquals("Deploy", approval.subtitle)
        assertEquals("Runs a command\nrm -rf build", approval.body)
        val question = note("{\"k\":\"question\",\"b\":\"Which branch?\",\"d\":\"main or dev\",\"h\":\"54e912433ad05e6b\",\"s\":\"s1\",\"c\":[\"main\",\"dev\"]}")
        assertEquals("Redde has a question", question.filled("H")!!.title)
        assertEquals(listOf("main", "dev"), question.choices)
        assertEquals("Open Redde to enter it.", note("{\"k\":\"sudo\"}").filled("H")!!.body)
        assertEquals("Paired with studio", note("{\"k\":\"paired\",\"n\":\"studio\"}").filled("H")!!.title)
        assertEquals("Redde · studio", note("{\"k\":\"test\",\"n\":\"studio\",\"b\":\"It works\"}").filled("H")!!.title)
        // Un genre inconnu n'a pas de texte propre : l'appelant poste la ligne générique.
        assertNull(note("{\"k\":\"work\",\"t\":\"T\",\"b\":\"B\"}").filled("H"))
        // Une réponse vide ne remplit pas non plus.
        assertNull(note("{\"k\":\"reply\",\"b\":\"\"}").filled("H"))
    }

    @Test
    fun `plain defait le markdown leger et borne a 300`() {
        assertEquals("The build is green.", plain("The build is **green**."))
        assertEquals("• one\n• two", plain("- one\n- two"))
        assertEquals("run ls now", plain("run `ls` now"))
        assertEquals(300, plain("x".repeat(400)).length)
    }

    @Test
    fun `le repliement distingue ce que le greffon distingue`() {
        fun note(json: String) = PushNote.parse(json)!!
        val reply = note("{\"k\":\"reply\",\"s\":\"s1\",\"b\":\"one\"}")
        val task = note("{\"k\":\"task\",\"s\":\"s1\",\"b\":\"two\"}")
        // reply et task ferment le même tour : même identité, la fraîche remplace l'autre.
        assertEquals(PushNote.collapseId(key, reply), PushNote.collapseId(key, task))
        // Deux approbations sur des commandes différentes ne se remplacent pas.
        val a1 = note("{\"k\":\"approval\",\"s\":\"s1\",\"b\":\"rm -rf build\"}")
        val a2 = note("{\"k\":\"approval\",\"s\":\"s1\",\"b\":\"ls\"}")
        assertNotEquals(PushNote.collapseId(key, a1), PushNote.collapseId(key, a2))
        // Une autre session non plus.
        val other = note("{\"k\":\"reply\",\"s\":\"s2\",\"b\":\"one\"}")
        assertNotEquals(PushNote.collapseId(key, reply), PushNote.collapseId(key, other))
        assertTrue(PushNote.collapseId(key, reply).matches(Regex("[0-9a-f]{32}")))
    }

    @Test
    fun `un clear nomme ses notes`() {
        val clear = PushNote.parse("{\"k\":\"clear\",\"b\":\"abc123, def456\"}")!!
        assertEquals(listOf("abc123", "def456"), clear.clearedIds)
        val reply = PushNote.parse("{\"k\":\"reply\",\"b\":\"abc\"}")!!
        assertTrue(reply.clearedIds.isEmpty())
    }

    @Test
    fun `une note de briefing porte son job, sa session, son lieu et son tiroir`() {
        // La forme que `core.routine_note` du plugin envoie pour un briefing (R4).
        val note = PushNote.parse(
            "{\"v\":1,\"k\":\"routine\",\"at\":1800000000,\"n\":\"dchermes\",\"p\":\"default\",\"d\":\"Sol\"," +
                "\"t\":\"Weather before your day\",\"b\":\"Rain by noon.\",\"x\":\"brief\",\"i\":\"wx1\"," +
                "\"j\":\"cron_wx1_20270115_080000\",\"e\":\"Orlando, FL\",\"z\":\"drawer\",\"m\":\"a1b2c3d4e5f6\"}",
        )!!
        assertEquals("routine", note.kind)
        assertEquals("brief", note.ref)
        assertEquals("wx1", note.jobId)
        assertEquals("cron_wx1_20270115_080000", note.runSession)
        assertEquals("Orlando, FL", note.weatherPlace)
        assertTrue(note.drawer)
        assertEquals("", note.goal)
        // Un heads-up : son heure et son lieu.
        val headsUp = PushNote.parse(
            "{\"k\":\"routine\",\"x\":\"brief\",\"i\":\"h1\",\"t\":\"Heads-up: Dentist\",\"b\":\"Bring the card.\"," +
                "\"u\":\"2027-01-15T13:30:00Z\",\"r\":\"Downtown Dental\"}",
        )!!
        assertEquals("2027-01-15T13:30:00Z", headsUp.eventStart)
        assertEquals("Downtown Dental", headsUp.place)
        // Le bilan d'un goal n'est pas un briefing : il porte son goal.
        val goal = PushNote.parse("{\"k\":\"routine\",\"x\":\"brief\",\"i\":\"g1\",\"o\":\"goal-9\",\"t\":\"Goal\"}")!!
        assertEquals("goal-9", goal.goal)
    }

    @Test
    fun `un json qui n'est pas une note ne se lit pas`() {
        assertNull(PushNote.parse("not json"))
        assertNull(PushNote.parse("{\"v\":1}"))
        assertNull(PushNote.parse("{}"))
    }
}
