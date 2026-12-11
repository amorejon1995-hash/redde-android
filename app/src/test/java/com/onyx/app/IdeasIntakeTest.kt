package com.onyx.app

import com.onyx.app.push.IdeasIntake
import com.onyx.app.push.PushNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ideas intake (R5): a note read as the agents' offered cards, against the
 * shape redde-push 1.62 itself seals (`core.py::ideas_note`, read from the
 * installed plugin) — and the bad cases planted with it: a routine note wearing
 * an ideas payload is no ideas note, an idea with no request keeps nothing, and
 * the notification's words are the reference's.
 */
class IdeasIntakeTest {

    /** An ideas note as the plugin seals it: offer id in `i`, the agent in `d`, its profile in `p`. */
    private val sealed = """
        {"v":1,"k":"ideas","at":1797000000,"n":"studio","p":"default","d":"Sol","i":"offer-42",
         "y":[{"t":"Book the vet for Pickles","w":"His jab is due Friday","r":"Book Pickles in at the vet on Thursday afternoon"},
              {"t":"Move the dentist","r":"Ask the dentist to move my appointment to next week"},
              {"t":"No request here","w":"an idea the plugin's cleaner would have dropped"}],
         "z":"away"}
    """.trimIndent()

    @Test
    fun `an ideas note is read whole, its ids the offer's and its place in it`() {
        val note = PushNote.parse(sealed)!!
        assertTrue(IdeasIntake.isIdeas(note))
        val ideas = IdeasIntake.ideasFrom(note)!!
        assertEquals(2, ideas.size)
        val first = ideas[0]
        assertEquals("offer-42/0", first.id)
        assertEquals("default", first.profile)
        assertEquals("Sol", first.agent)
        assertEquals("Book the vet for Pickles", first.title)
        assertEquals("His jab is due Friday", first.why)
        assertEquals("Book Pickles in at the vet on Thursday afternoon", first.request)
        assertEquals(1797000000_000L, first.at)
        assertEquals("offer-42/1", ideas[1].id)
        assertNull(ideas[1].why)
    }

    @Test
    fun `a heading missing falls back to the request, and a profile missing is the main agent's`() {
        val note = PushNote.parse("""{"k":"ideas","i":"o1","y":[{"r":"Just do the thing"}]}""")!!
        val ideas = IdeasIntake.ideasFrom(note)!!
        assertEquals("Just do the thing", ideas[0].title)
        assertEquals("default", ideas[0].profile)
        assertEquals("", ideas[0].agent)
    }

    @Test
    fun `bad cases - a briefing wearing ideas, an empty offer, another kind entirely`() {
        // A routine/brief note with an ideas-shaped payload is NOT an ideas note:
        // the deck must not take it (the planted bad case of this slice).
        val routine = PushNote.parse(
            """{"k":"routine","x":"brief","i":"job1","y":[{"t":"Fake","r":"Do the fake thing"}]}""",
        )!!
        assertNull(IdeasIntake.ideasFrom(routine))
        // An ideas note whose every idea lacks a request keeps nothing.
        val empty = PushNote.parse("""{"k":"ideas","i":"o2","y":[{"t":"Only a heading"}]}""")!!
        assertNull(IdeasIntake.ideasFrom(empty))
        // No `y` at all, and a kind that is not ideas.
        assertNull(IdeasIntake.ideasFrom(PushNote.parse("""{"k":"ideas","i":"o3"}""")!!))
        assertNull(IdeasIntake.ideasFrom(PushNote.parse("""{"k":"reply","b":"hi"}""")!!))
    }

    @Test
    fun `the notification's words are the reference's - the agent, how many, the first few as bullets`() {
        val filled = PushNote.parse(sealed)!!.filled("Hermes")!!
        assertEquals("Sol has 3 ideas for you", filled.title)
        assertEquals("• Book the vet for Pickles\n• Move the dentist\n• No request here", filled.body)
        val unnamed = PushNote.parse("""{"k":"ideas","y":[{"r":"One ask"}]}""")!!.filled("Hermes")!!
        assertEquals("Your agent has 1 ideas for you", unnamed.title)
        assertEquals("• One ask", unnamed.body)
    }
}
