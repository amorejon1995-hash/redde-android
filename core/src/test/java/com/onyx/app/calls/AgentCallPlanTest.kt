package com.onyx.app.calls

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * El plan de una llamada del agente (`AgentCallPlan`), tal como la referencia lo decide
 * (Echo/Services/AgentCalls.swift): cuándo timbra y cuándo no, los comandos que la app le
 * devuelve al plugin, y cuándo una llamada descolgada escucha.
 */
class AgentCallPlanTest {

    private fun decide(
        kind: String = "call",
        profile: String = "default",
        noteName: String = "Hermes",
        line: String = "The oven is still on.",
        session: String = "api-123",
        callId: String = "0123abcd",
        at: Long = 1_000L,
        callsOn: Boolean = true,
        busy: Boolean = false,
        now: Long = 1_030L,
        localName: (String) -> String? = { null },
    ): AgentCallPlan = AgentCallPlan.decide(
        kind, profile, noteName, line, session, callId, at, callsOn, busy, now, localName,
    )

    @Test
    fun `una llamada fresca y permitida timbra con todo lo suyo`() {
        val plan = decide()
        assertTrue(plan is AgentCallPlan.Ring)
        val call = (plan as AgentCallPlan.Ring).call
        assertEquals("default", call.profile)
        assertEquals("Hermes", call.name)
        assertEquals("The oven is still on.", call.line)
        assertEquals("api-123", call.session)
        assertEquals("0123abcd", call.callId)
    }

    @Test
    fun `el nombre local del perfil manda sobre el de la nota`() {
        val plan = decide(localName = { profile -> if (profile == "helper-a") "Helper A" else null })
        assertEquals("Hermes", (plan as AgentCallPlan.Ring).call.name)
        val plan2 = decide(profile = "helper-a", localName = { "Helper A" })
        assertEquals("Helper A", (plan2 as AgentCallPlan.Ring).call.name)
    }

    @Test
    fun `sin nombre en ningun sitio se dice Your agent`() {
        val plan = decide(noteName = "")
        assertEquals("Your agent", (plan as AgentCallPlan.Ring).call.name)
    }

    @Test
    fun `perfil vacio es el principal y sesion vacia es ninguna`() {
        val call = (decide(profile = "", session = "") as AgentCallPlan.Ring).call
        assertEquals("default", call.profile)
        assertNull(call.session)
    }

    @Test
    fun `con las llamadas apagadas no timbra`() {
        val plan = decide(callsOn = false)
        assertEquals(AgentCallPlan.Refuse("calls are off"), plan)
    }

    @Test
    fun `con otra llamada en curso no timbra`() {
        assertEquals(AgentCallPlan.Refuse("on a call already"), decide(busy = true))
    }

    @Test
    fun `una nota vieja no timbra y una al limite si`() {
        val now = 10_000L
        assertEquals(
            AgentCallPlan.Refuse("too late to ring"),
            decide(at = now - AgentCallPlan.STALE_SECONDS - 1, now = now),
        )
        assertTrue(decide(at = now - AgentCallPlan.STALE_SECONDS, now = now) is AgentCallPlan.Ring)
    }

    @Test
    fun `otra clase de nota no es una llamada`() {
        assertEquals(AgentCallPlan.Refuse("not a call: reply"), decide(kind = "reply"))
    }

    @Test
    fun `el comando de descolgada exige un id hexadecimal`() {
        assertEquals("calls answered 0123abcdEF", AgentCallPlan.answeredCommand("0123abcdEF"))
        assertNull(AgentCallPlan.answeredCommand(null))
        assertNull(AgentCallPlan.answeredCommand(""))
        assertNull(AgentCallPlan.answeredCommand("not-an-id"))
        assertNull(AgentCallPlan.answeredCommand("12 34"))
    }

    @Test
    fun `el comando de quien puede llamar`() {
        assertEquals(
            "calls dev1,dev2 default,helper-a",
            AgentCallPlan.command(listOf("dev1", "dev2"), listOf("default", "helper-a")),
        )
        assertEquals("calls dev1 none", AgentCallPlan.command(listOf("dev1"), emptyList()))
        assertNull(AgentCallPlan.command(emptyList(), listOf("default")))
    }

    @Test
    fun `el comando deja fuera nombres que no pueden viajar`() {
        assertEquals(
            "calls dev1 default",
            AgentCallPlan.command(listOf("dev1"), listOf("default", "two words", "a,b", "")),
        )
    }

    @Test
    fun `escucha al descolgar segun los candados`() {
        assertTrue(AgentCallPlan.listens(appLocked = false, phoneLocked = false, whileLocked = false))
        assertTrue(AgentCallPlan.listens(appLocked = false, phoneLocked = true, whileLocked = true))
        assertFalse(AgentCallPlan.listens(appLocked = false, phoneLocked = true, whileLocked = false))
        assertFalse(AgentCallPlan.listens(appLocked = true, phoneLocked = false, whileLocked = true))
    }
}
