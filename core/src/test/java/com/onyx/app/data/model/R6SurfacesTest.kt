package com.onyx.app.data.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 2.8 closing surfaces (R6), against the wire as redde-push 1.62 writes it:
 * Waiting on You, Work, Forget a Topic, the note levels, the routine note, the
 * side chats, the designs, and Due Today — each with its planted bad cases
 * (an expired ask, a session-less stream, a state nobody knows, prose where
 * JSON was promised).
 */
class R6SurfacesTest {

    // -- Waiting ---------------------------------------------------------------

    @Test
    fun `waiting parses the bots waits and the asks, newest per session`() {
        val reply = """
            redde-push waiting {"waiting":[{"id":"w1","title":"Scout is waiting","detail":"Needs the word","word":"go","at":1765000000,"profile":"scout"}],"asks":[{"id":"a1","kind":"approval","session":"s1","platform":"cli","title":"Deploy","text":"rm -rf build","at":100,"until":200,"profile":"default"},{"id":"a2","kind":"question","session":"s1","platform":"cli","title":null,"text":"Which one?","at":150,"until":250,"profile":"default"},{"id":"a3","kind":"question","session":"s2","platform":"cli","title":null,"text":"Expired","at":300,"until":300,"profile":"default"},{"id":"a4","kind":"question","session":"","platform":"cli","title":null,"text":"No session","at":100,"until":200,"profile":"default"}]}
        """.trimIndent()
        val waits = Waiting.parseWaits(reply)!!
        assertEquals(1, waits.size)
        assertEquals("go", waits[0].word)
        val asks = Waiting.parseAsks(reply)!!
        // One per session (the newest wins), the expired and the session-less left out.
        assertEquals(1, asks.size)
        assertEquals("question", asks[0].kind.wire)
        assertEquals(150L, asks[0].since)
        assertNull(Waiting.parseWaits("redde-push waiting not json"))
        assertNull(Waiting.parseWaits("some other answer"))
    }

    @Test
    fun `an approval ask shows its command, a question does not`() {
        val reply = """
            redde-push waiting {"waiting":[],"asks":[{"id":"a1","kind":"approval","session":"s1","title":null,"text":"ls -la","at":100,"until":200,"profile":null},{"id":"a2","kind":"question","session":"s2","title":null,"text":"ls -la","at":100,"until":200,"profile":null}]}
        """.trimIndent()
        val asks = Waiting.parseAsks(reply)!!
        assertTrue(asks.first { it.session == "s1" }.showsCommand)
        assertFalse(asks.first { it.session == "s2" }.showsCommand)
    }

    // -- Work -------------------------------------------------------------------

    @Test
    fun `work parses its streams, and an unknown state reads as working`() {
        val reply = """
            redde-push work {"profile":"default","engine":"api","work":[{"id":"W1","title":"Research","status":"needs_you","session":"sess1","engine":"api","chat":"c1","last":"Waiting","asked":"deploy?","created":100,"updated":200,"ended":null},{"id":"W2","title":"Old","status":"done","session":"sess2","engine":"cli","chat":"c1","last":"Done","asked":null,"created":50,"updated":90,"ended":95},{"id":"W3","title":"No chat","status":"working","session":"","engine":"api","chat":"c1","last":"","asked":null,"created":1,"updated":2,"ended":null},{"id":"W4","title":"Odd state","status":"paused","session":"sess4","engine":"api","chat":"c1","last":"","asked":null,"created":1,"updated":2,"ended":null}]}
        """.trimIndent()
        val listing = WorkStreams.parse(reply)!!
        assertEquals(3, listing.streams.size)
        assertEquals(2, listing.planned.size)
        assertEquals(1, listing.made.size)
        val needs = listing.streams.first { it.id == "W1" }
        assertTrue(needs.needsAnswer)
        assertTrue(needs.viaAPI)
        assertEquals("working", listing.streams.first { it.id == "W4" }.status)
        assertNull(WorkStreams.parse("redde-push work not json"))
        assertNull(WorkStreams.parse("redde-push waiting {}"))
    }

    // -- Forget a Topic -----------------------------------------------------------

    @Test
    fun `forget a topic parses the found lines and builds its request`() {
        val reply = """
            redde-push memory found {"topic":"dentist","agents":[{"profile":"default","name":"Hermes","user":["Goes to Dr. Lee"],"memory":["Dentist in May"]}],"facts":["Likes tea"]}
        """.trimIndent()
        val found = ForgetTopic.parse(reply)!!
        assertEquals("dentist", found.topic)
        assertEquals(1, found.agents.size)
        assertEquals(listOf("Goes to Dr. Lee"), found.agents[0].user)
        assertEquals(listOf("Likes tea"), found.facts)
        val request = ForgetTopic.request(
            found,
            agents = found.agents.map { it.copy(user = emptyList(), memory = emptyList()) },
            facts = emptyList(),
            block = true,
        )
        val decoded = String(
            java.util.Base64.getUrlDecoder().decode(request),
            Charsets.UTF_8,
        )
        assertTrue(decoded.contains("\"block\":true"))
        assertTrue(decoded.contains("\"topic\":\"dentist\""))
        assertEquals("dentist", ForgetTopic.encodeTopic("dentist").let {
            String(java.util.Base64.getUrlDecoder().decode(it), Charsets.UTF_8)
        })
        assertNull(ForgetTopic.parse("redde-push memory found not json"))
    }

    @Test
    fun `the forgot answer reads its counts`() {
        assertEquals(
            Triple(2, 1, true),
            ForgetTopic.parseForgot("""redde-push memory forgot {"removed":2,"missed":1,"blocked":true}"""),
        )
        assertNull(ForgetTopic.parseForgot("redde-push memory forgot nope"))
    }

    // -- Note levels ---------------------------------------------------------------

    @Test
    fun `note groups follow the wire, and needs-you never waits for a summary`() {
        assertEquals(NoteGroup.NEEDS_YOU, NoteGroup.of("approval", null, null, null))
        assertEquals(NoteGroup.NEEDS_YOU, NoteGroup.of("reply", "now", null, null))
        assertEquals(NoteGroup.REPLIES, NoteGroup.of("reply", null, null, null))
        assertEquals(NoteGroup.GROUPS, NoteGroup.of("group", null, null, null))
        assertEquals(NoteGroup.FINDS, NoteGroup.of("watch", null, null, null))
        assertEquals(NoteGroup.NEEDS_YOU, NoteGroup.of("work", null, "needs", null))
        assertEquals(NoteGroup.FINDS, NoteGroup.of("work", null, "done", null))
        assertEquals(NoteGroup.BACKGROUND, NoteGroup.of("routine", null, null, null))
        assertEquals(NoteGroup.FINDS, NoteGroup.of("routine", "look", null, null))
        assertEquals(NoteGroup.BACKGROUND, NoteGroup.of("ideas", null, null, null))
        assertNull(NoteGroup.of("widget", null, null, null))
        assertNull(NoteGroup.of("clear", null, null, null))

        val levels = NoteLevels.fromText("""{"chosen":{"needsYou":"summary","background":"sound"},"summaries":[600]}""")
        // A summary level chosen for Needs You falls back to its standard.
        assertEquals(NoteLevel.SOUND, levels.level(NoteGroup.NEEDS_YOU))
        assertEquals(NoteLevel.SOUND, levels.level(NoteGroup.BACKGROUND))
        assertEquals(listOf(600), levels.times)
        assertEquals(NoteLevels(), NoteLevels.fromText("not json"))
        // The JSON round trip keeps the words.
        assertEquals(levels, NoteLevels.fromText(levels.text))
    }

    @Test
    fun `the next summary is the first time after now`() {
        val zone = ZoneId.of("America/New_York")
        val levels = NoteLevels(summaries = listOf(480, 1080))
        val morning = Instant.parse("2026-12-11T12:00:00Z") // 07:00 in New York
        assertEquals(
            Instant.parse("2026-12-11T13:00:00Z"), // 08:00 the same day
            levels.nextSummary(morning, zone),
        )
        val evening = Instant.parse("2026-12-12T00:30:00Z") // 19:30 in New York
        assertEquals(
            Instant.parse("2026-12-12T13:00:00Z"), // 08:00 the next day
            levels.nextSummary(evening, zone),
        )
    }

    @Test
    fun `a held note's kind follows its wire`() {
        assertEquals(HeldNote.Kind.IDEAS, HeldNote.kindOf("ideas", null, null))
        assertEquals(HeldNote.Kind.REPLY, HeldNote.kindOf("failed", null, null))
        assertEquals(HeldNote.Kind.CHECKIN, HeldNote.kindOf("routine", "goal-1", null))
        assertEquals(HeldNote.Kind.BRIEFING, HeldNote.kindOf("routine", null, "brief"))
        assertEquals(HeldNote.Kind.SCHEDULE, HeldNote.kindOf("routine", null, null))
    }

    // -- Routines -------------------------------------------------------------------

    @Test
    fun `a routine's slug, name, note and schedule are the reference's`() {
        assertEquals("morning-report", RoutineNote.slug("Morning Report"))
        assertEquals("cafe-ole", RoutineNote.slug("Café Olé!"))
        assertEquals("routine", RoutineNote.slug("!!!"))
        assertEquals("What's on my calendar tomorrow", RoutineNote.nameFrom("What's on my calendar tomorrow, and remind me about the dentist appointment too"))
        assertEquals("Short ask", RoutineNote.nameFrom("Short ask"))
        assertEquals(
            "Routine \"Tea\": use your skill \"tea\" (open it with skill_view first) and do what it says, for now. " +
                "Your answer is what the user reads, as a notification: keep it short. If the skill isn't there, say so in one line.",
            RoutineNote.jobPrompt("Tea", "tea"),
        )
        val note = RoutineNote.note("Tea", "tea", "every day at 08:00", "make tea")
        assertTrue(note.contains("what you did to answer their request \"make tea\""))
        assertTrue(note.contains("it will run every day at 08:00"))
        val bare = RoutineNote.note("Tea", "tea", null, null)
        assertTrue(bare.contains("what you did in this conversation"))
        assertFalse(bare.contains("it will run"))
        assertEquals("30 8 * * *" to "every day at 08:30", RoutineNote.schedule(RoutineNote.Often.DAILY, 8, 30, 2))
        assertEquals("0 9 * * 1-5" to "on weekdays at 09:00", RoutineNote.schedule(RoutineNote.Often.WEEKDAYS, 9, 0, 2))
        assertEquals("0 9 * * 0" to "every Sunday at 09:00", RoutineNote.schedule(RoutineNote.Often.WEEKLY, 9, 0, 1))
        assertNull(RoutineNote.schedule(RoutineNote.Often.ASKED, 9, 0, 1))
        // A sent routine message strips back to the person's own words.
        val sent = "Make tea" + RoutineNote.note("Tea", "tea", null, null)
        assertEquals("Make tea", RoutineNote.strip(sent))
    }

    // -- Side chats -------------------------------------------------------------------

    @Test
    fun `side chat quotes are cut, and the first message carries the quote`() {
        val long = "x".repeat(1500)
        val quote = SideChats.quote(long)
        assertTrue(quote.length <= 1201)
        assertTrue(quote.endsWith("…"))
        assertEquals("A short one", SideChats.quote("A short one"))
        assertEquals("First line", SideChats.about("First line\nSecond line"))
        val first = SideChats.firstMessage("The quoted words", "Tell me more")
        assertTrue(first.startsWith("> The quoted words"))
        assertTrue(first.endsWith("Tell me more"))
    }

    @Test
    fun `side chat links are kept per connection and read back from their text`() {
        var links = SideChats.Links()
        links = links.add("side1", "conn", SideChats.Link(parent = "parent1", title = "Parent", about = "About the quote", at = 5L))
        assertTrue(links.isSide("side1", "conn"))
        assertFalse(links.isSide("side1", "other"))
        assertEquals("parent1", links.linkOf("side1", "conn")?.parent)
        assertEquals(1, links.sidesOf("parent1", "conn").size)
        assertEquals(setOf("side1"), links.sideSessions("conn"))
        val roundTrip = SideChats.Links.fromText(links.text)
        assertEquals(links, roundTrip)
        assertEquals(SideChats.Links(), SideChats.Links.fromText("garbage"))
    }

    // -- Designs -----------------------------------------------------------------------

    @Test
    fun `designs open drawn, fragments offer, and fronts pair with backs`() {
        assertEquals(true, DesignDoc.opensDrawn("svg", "<svg viewBox=\"0 0 10 10\"></svg>"))
        assertEquals(true, DesignDoc.opensDrawn("html", "<!DOCTYPE html><html><body>x</body></html>"))
        assertEquals(false, DesignDoc.opensDrawn("html", "<p>a fragment</p>"))
        assertNull(DesignDoc.opensDrawn("kotlin", "fun x() = 1"))
        assertTrue(DesignDoc.isDesignFile("ticket.svg"))
        assertFalse(DesignDoc.isDesignFile("notes.txt"))
        assertEquals(DesignDoc.Side.FRONT, DesignDoc.sideOf("ticket-front.svg"))
        assertEquals(DesignDoc.Side.BACK, DesignDoc.sideOf("Back.html"))
        assertNull(DesignDoc.sideOf("plain.svg"))
        val groups = DesignDoc.groups(listOf("ticket-back.svg", "ticket-front.svg", "other.svg")) { it }
        assertEquals(2, groups.size)
        assertEquals(listOf("ticket-front.svg", "ticket-back.svg"), groups[0])
        val page = DesignDoc.pageForBlock("svg", "<svg viewBox=\"0 0 10 20\"></svg>")
        assertTrue(page.contains("width=\"10\""))
    }

    // -- Due Today ------------------------------------------------------------------------

    @Test
    fun `due today gathers bills and dated items by their rules`() {
        val zone = ZoneId.of("America/New_York")
        val today = LocalDate.of(2026, 12, 11)
        val bill = FollowThrough.Item(id = "b1", kind = "bill", shop = "FPL", day = today, payBy = today.minusDays(1))
        val autopayBill = FollowThrough.Item(id = "b2", kind = "bill", shop = "FPL", day = today, autopay = true)
        val futureBill = FollowThrough.Item(id = "b3", kind = "bill", shop = "FPL", day = today.plusDays(2))
        val trialToday = FollowThrough.Item(id = "t1", kind = "trial", name = "App", day = today)
        val trialYesterday = FollowThrough.Item(id = "t2", kind = "trial", name = "App", day = today.minusDays(1))
        val due = FollowThroughDue.due(listOf(bill, autopayBill, futureBill, trialToday, trialYesterday), today)
        assertEquals(listOf("b1", "t1"), due.map { it.item.id })
        assertTrue(due.first { it.item.id == "b1" }.overdue)

        val startOfDay = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val list = TodayList(
            id = "l1",
            title = "Home",
            kind = TodayList.Kind.TODO,
            items = listOf(
                TodayList.Item(id = "i1", text = "Yesterday's", whenMillis = startOfDay - 1000),
                TodayList.Item(id = "i2", text = "Today's", whenMillis = startOfDay + 1000),
                TodayList.Item(id = "i3", text = "Tomorrow's", whenMillis = startOfDay + 86_400_000),
                TodayList.Item(id = "i4", text = "Done", done = true, whenMillis = startOfDay - 1000),
                TodayList.Item(id = "i5", text = "No day", whenMillis = null),
            ),
        )
        val watch = TodayList(
            id = "l2",
            title = "Films",
            kind = TodayList.Kind.WATCH,
            items = listOf(TodayList.Item(id = "f1", text = "A film", whenMillis = startOfDay - 1000)),
        )
        val rows = DueItem.gathered(listOf(list, watch), Instant.ofEpochMilli(startOfDay + 5000), zone)
        assertEquals(listOf("i1", "i2"), rows.map { it.item.id })
        assertTrue(rows[0].overdue)
        assertFalse(rows[1].overdue)
    }
}
