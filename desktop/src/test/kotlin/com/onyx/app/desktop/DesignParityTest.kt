package com.onyx.app.desktop

import com.onyx.app.data.model.ReplyCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Las piezas puras del diseño 1.1: los grupos del cajón y las palabras del plan. */
class DesignParityTest {

    private fun millis(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        ZonedDateTime.of(year, month, day, hour, 0, 0, 0, ZoneId.systemDefault())
            .toInstant().toEpochMilli()

    @Test
    fun `los grupos del cajon siguen el orden de la referencia`() {
        val now = millis(2026, 12, 13, 15)
        assertEquals("Today", ConversationGroups.titleFor(millis(2026, 12, 13, 9), now))
        assertEquals("Yesterday", ConversationGroups.titleFor(millis(2026, 12, 12, 23), now))
        assertEquals("This week", ConversationGroups.titleFor(millis(2026, 12, 9, 10), now))
        assertEquals("November", ConversationGroups.titleFor(millis(2026, 11, 20, 10), now))
        assertEquals("March 2025", ConversationGroups.titleFor(millis(2025, 3, 20, 10), now))
        assertEquals("Earlier", ConversationGroups.titleFor(null, now))
    }

    @Test
    fun `la hora de fila es hora hoy dia esta semana y fecha antes`() {
        val now = millis(2026, 12, 13, 15)
        assertTrue(ConversationGroups.rowTime(millis(2026, 12, 13, 9), now).contains("9:00"))
        assertEquals("Thu", ConversationGroups.rowTime(millis(2026, 12, 10, 9), now))
        assertEquals("Nov 20", ConversationGroups.rowTime(millis(2026, 11, 20, 9), now))
    }

    @Test
    fun `agrupar conserva el orden de llegada`() {
        val now = millis(2026, 12, 13, 15)
        val items = listOf(
            "a" to millis(2026, 12, 13, 10),
            "b" to millis(2026, 12, 12, 10),
            "c" to millis(2026, 12, 13, 11),
        )
        val groups = ConversationGroups.group(items, now) { it.second }
        assertEquals(listOf("Today", "Yesterday"), groups.map { it.first })
        assertEquals(listOf("a", "c"), groups[0].second.map { it.first })
    }

    private fun plan(): ReplyCard.Plan = ReplyCard.Plan(
        title = "Evening plan",
        actions = listOf(
            ReplyCard.Plan.Action(title = "Water plants", request = "water the plants", picked = true),
            ReplyCard.Plan.Action(
                title = "Call the bank",
                request = "call the bank",
                at = millis(2026, 12, 18, 7),
                when_ = "Fri 7:00 AM",
            ),
            ReplyCard.Plan.Action(title = "Skip me", request = "skip"),
        ),
    )

    @Test
    fun `do these muestra lo elegido y la nota lleva now later y left`() {
        val (shown, said) = PlanWords.planSend(plan(), setOf(0, 1))
        assertEquals("Do these: Water plants, Call the bank", shown)
        assertTrue(said.startsWith("plan {"))
        assertTrue(said.contains("\"title\":\"Evening plan\""))
        assertTrue(said.contains("\"left\":[\"Skip me\"]"))
        assertTrue(said.contains("\"at\":\"Fri 7:00 AM\""))
    }

    @Test
    fun `lo elegido se relee de la nota`() {
        val (_, said) = PlanWords.planSend(plan(), setOf(0, 1))
        assertEquals(setOf("Water plants", "Call the bank"), PlanWords.planPicked(said))
        assertEquals(emptySet<String>(), PlanWords.planPicked("sin nota"))
    }

    @Test
    fun `el cuando de una accion es Now o su dia y hora`() {
        val card = plan()
        assertEquals("Now", PlanWords.planWhen(card.actions[0]))
        assertEquals("Fri 7:00 AM", PlanWords.planWhen(card.actions[1]))
    }

    @Test
    fun `el saludo sigue la hora del dia`() {
        fun at(hour: Int) = drawerGreeting(LocalDateTime2(2026, 12, 13, hour, 0))
        assertEquals("Good morning", at(9))
        assertEquals("Good afternoon", at(13))
        assertEquals("Good evening", at(19))
        assertEquals("Hello, night owl", at(23))
        assertEquals("Hello, night owl", at(3))
    }

    @Test
    fun `la duracion se formatea compacta`() {
        assertEquals("2.4s", formatSeconds(2.4))
        assertEquals("3s", formatSeconds(3.0))
        assertEquals("1m 5s", formatSeconds(65.0))
    }
}
