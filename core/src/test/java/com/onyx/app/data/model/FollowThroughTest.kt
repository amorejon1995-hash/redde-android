package com.onyx.app.data.model

import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Follow-through, Things to Keep in Mind and the Agents Bring Up dial (R5, the
 * reference's `FollowThrough`, `KeptFacts` and `AgentsBringUp`, ported): the
 * plugin's answers parsed as redde-push 1.62 writes them (read from its
 * `followthrough.py`, `facts.py` and `proactive.py`), an item's words made by its
 * kind's own formula, and the command lines the phone sends back.
 */
class FollowThroughTest {

    private val zone = ZoneId.of("America/New_York")

    @Test
    fun `the follow list answer parses whole, switches, findings and items`() {
        val reply = """
            redde-push follow {"switches":{"mail":true,"orders":false,"trips":true,"arrivals":true,"habits":true,"outings":true,"appointments":true,"security":false},"paperless":{"found":true,"profile":"default"},"jellyfin":{"found":false,"profile":null},"items":[{"id":"m1","kind":"promise","name":"Ana Ruiz","subject":"The photos","said":"I'll send the photos","day":"2026-12-01"},{"id":"b1","kind":"bill","shop":"FPL","amount":"$82.10","day":"2026-12-20","pay_by":"2026-12-18"}]}
        """.trimIndent()
        val follow = FollowThrough.parse(reply)!!
        assertTrue(follow.mail)
        assertTrue(!follow.orders)
        assertTrue(!follow.security)
        assertEquals("default", follow.paperless)
        assertTrue(!follow.jellyfinFound)
        assertNull(follow.jellyfin)
        assertEquals(2, follow.items.size)
        assertEquals(LocalDate.of(2026, 12, 1), follow.items[0].day)
        assertEquals(LocalDate.of(2026, 12, 18), follow.items[1].payBy)
    }

    @Test
    fun `a switch the plugin doesn't know stays on, and another answer isn't follow`() {
        val follow = FollowThrough.parse("""redde-push follow {"switches":{"mail":false},"items":[]}""")!!
        assertTrue(!follow.mail)
        assertTrue(follow.security)
        assertNull(FollowThrough.parse("redde-push jobs e30"))
        assertNull(FollowThrough.parse("redde-push follow not json"))
        assertNull(FollowThrough.parse(""))
    }

    @Test
    fun `an item's words are its kind's own formula`() {
        fun item(kind: String, vararg fields: Pair<String, Any?>): FollowThrough.Item {
            val base = FollowThrough.Item(id = "x", kind = kind)
            var made = base
            for ((key, value) in fields) {
                made = when (key) {
                    "name" -> made.copy(name = value as String?)
                    "subject" -> made.copy(subject = value as String?)
                    "said" -> made.copy(said = value as String?)
                    "shop" -> made.copy(shop = value as String?)
                    "what" -> made.copy(what = value as String?)
                    "thing" -> made.copy(thing = value as String?)
                    "place" -> made.copy(place = value as String?)
                    "flight" -> made.copy(flight = value as String?)
                    "amount" -> made.copy(amount = value as String?)
                    "price" -> made.copy(price = value as String?)
                    "draft" -> made.copy(draft = value as String?)
                    "title" -> made.copy(meetingTitle = value as String?)
                    "day" -> made.copy(day = value as LocalDate?)
                    "back" -> made.copy(back = value as LocalDate?)
                    "payBy" -> made.copy(payBy = value as LocalDate?)
                    "due" -> made.copy(due = value as Long?)
                    "start" -> made.copy(start = value as Long?)
                    else -> made
                }
            }
            return made
        }
        val day = LocalDate.of(2026, 12, 20) // a Sunday
        assertEquals("Send Ana what you promised", item("promise", "name" to "Ana Ruiz", "said" to "the photos").title())
        assertEquals("the photos", item("promise", "name" to "Ana Ruiz", "said" to "the photos").detail(zone))
        assertEquals("Waiting on Ana", item("waiting", "name" to "Ana Ruiz", "subject" to "Re: keys").title())
        assertEquals("Reply to Ana", item("owed", "name" to "Ana Ruiz").title())
        assertEquals("From Amazon, due Sun, Dec 20", item("delivery", "what" to "A cable", "shop" to "Amazon", "day" to day).detail(zone))
        assertEquals("A cable", item("delivery", "what" to "A cable").title())
        assertEquals("Return A cable", item("return", "what" to "A cable").title())
        assertEquals("Amazon, by Sun, Dec 20", item("return", "what" to "A cable", "shop" to "Amazon", "day" to day).detail(zone))
        assertEquals("Netflix renews", item("trial", "shop" to "Netflix").title())
        assertEquals("Sun, Dec 20 · $15.99", item("trial", "shop" to "Netflix", "day" to day, "price" to "$15.99").detail(zone))
        assertEquals("FPL bill", item("bill", "shop" to "FPL").title())
        assertEquals("$82.10 · pay by Fri, Dec 18",
            item("bill", "shop" to "FPL", "amount" to "$82.10", "day" to day, "payBy" to LocalDate.of(2026, 12, 18)).detail(zone))
        assertEquals("$82.10 · due Sun, Dec 20",
            item("bill", "shop" to "FPL", "amount" to "$82.10", "day" to day).detail(zone))
        assertEquals("Passport", item("expiry", "what" to "Passport").title())
        assertEquals("Expires Sun, Dec 20", item("expiry", "what" to "Passport", "day" to day).detail(zone))
        assertEquals("Trip to Madrid", item("trip", "place" to "Madrid").title())
        assertEquals("A trip", item("trip").title())
        assertEquals("Was this you?", item("security", "shop" to "Google").title())
        assertEquals("Google", item("security", "shop" to "Google").detail(zone))
        assertEquals("Bounced: Ana", item("bounce", "name" to "Ana Ruiz", "subject" to "Hi").title())
        assertEquals("Ana is following up", item("followup", "name" to "Ana Ruiz", "subject" to "Ping", "draft" to "redde").title())
        assertEquals("Ping · Draft waiting", item("followup", "name" to "Ana Ruiz", "subject" to "Ping", "draft" to "redde").detail(zone))
        assertEquals("Dentist", item("meeting", "title" to "Dentist").title())
    }

    @Test
    fun `the set and drop lines are the plugin's own`() {
        assertEquals("follow list", FollowThrough.LIST_LINE)
        assertEquals("follow set orders off", FollowThrough.setLine("orders", false))
        assertEquals("follow set mail on", FollowThrough.setLine("mail", true))
        assertEquals("follow drop m1", FollowThrough.dropLine("m1"))
        val follow = FollowThrough().withSwitch("orders", false)
        assertTrue(!follow.switch("orders"))
        assertTrue(follow.switch("mail"))
    }

    @Test
    fun `the facts ride base64url, and a change's answer is read`() {
        val line = KeptFacts.line("add", "Driving into France, I need 3-day car insurance")
        assertTrue(line.startsWith("facts add "))
        assertEquals(
            "Driving into France, I need 3-day car insurance",
            String(Base64.getUrlDecoder().decode(line.removePrefix("facts add ")), Charsets.UTF_8),
        )
        val json = "[\"One fact\",\"Another\"]"
        val reply = "redde-push facts " + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(json.toByteArray(Charsets.UTF_8))
        assertEquals(listOf("One fact", "Another"), KeptFacts.parse(reply))
        assertNull(KeptFacts.parse("redde-push facts added"))
        assertNull(KeptFacts.changeProblem("redde-push facts added", "add"))
        assertNull(KeptFacts.changeProblem("redde-push facts removed", "remove"))
        assertEquals("too long", KeptFacts.changeProblem("redde-push facts refused too long", "add"))
        assertTrue(KeptFacts.changeProblem("redde-push paired home", "add")!!.contains("1.36"))
    }

    @Test
    fun `the dial parses only its exact answer`() {
        assertEquals(ProactiveLevel.LESS, ProactiveLevel.parse("redde-push proactive less"))
        assertEquals(ProactiveLevel.OFF, ProactiveLevel.parse("  redde-push proactive off  "))
        assertNull(ProactiveLevel.parse("redde-push proactive loud"))
        assertNull(ProactiveLevel.parse("redde-push proactive"))
        assertNull(ProactiveLevel.parse("redde-push jobs e30"))
        assertEquals("proactive set more", ProactiveLevel.setLine(ProactiveLevel.MORE))
        assertEquals("proactive", ProactiveLevel.READ_LINE)
    }
}
