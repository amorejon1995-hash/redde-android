package com.onyx.app.data.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.3.127 — the Hermes 1.0 transcript shape (upstream `52a5ff4`): the call
 * sits on the assistant row (`tool_calls`, with its `id`), and the tool row
 * carries only the call's id and its answer, with no name. Answers are given
 * to their calls **by id** — with parallel calls of one tool, order pairing
 * hands the wrong answer to the wrong step, and a to-do reply loses the
 * checklist its steps settle from.
 */
class TranscriptPairing127Test {

    @Test
    fun `parallel calls of one tool get their own answers, by id`() {
        val rows = SessionTranscript.parseRows(
            """
            {"messages":[
              {"id":"u1","role":"user","content":"Run both checks"},
              {"id":"a1","role":"assistant","content":"","tool_calls":[
                {"id":"call-a","type":"function","function":{"name":"check","arguments":"{\"target\":\"a\"}"}},
                {"id":"call-b","type":"function","function":{"name":"check","arguments":"{\"target\":\"b\"}"}}
              ]},
              {"id":"t2","role":"tool","tool_call_id":"call-b","content":"answer for b"},
              {"id":"t1","role":"tool","tool_call_id":"call-a","content":"answer for a"},
              {"id":"a2","role":"assistant","content":"Both done."}
            ]}
            """.trimIndent(),
        )
        val messages = SessionTranscript.mapStored(rows)
        val assistant = messages.single { it.role == com.onyx.app.data.model.Role.ASSISTANT && it.tools.isNotEmpty() }
        assertEquals(2, assistant.tools.size)
        val byId = assistant.tools.associateBy { it.id }
        assertTrue(byId.getValue("call-a").output!!.contains("answer for a"))
        assertTrue(byId.getValue("call-b").output!!.contains("answer for b"))
    }

    @Test
    fun `a tool row with only an id still lands, and the final text absorbs as one bubble`() {
        val rows = SessionTranscript.parseRows(
            """
            {"messages":[
              {"id":"u1","role":"user","content":"Make the list"},
              {"id":"a1","role":"assistant","content":"","tool_calls":[
                {"id":"call-1","type":"function","function":{"name":"plan","arguments":"{}"}}
              ]},
              {"id":"t1","role":"tool","tool_call_id":"call-1","content":"- [ ] one\n- [ ] two"},
              {"id":"a2","role":"assistant","content":"Here it is."}
            ]}
            """.trimIndent(),
        )
        val messages = SessionTranscript.mapStored(rows)
        assertEquals(2, messages.size)
        val assistant = messages[1]
        assertEquals("Here it is.", assistant.text)
        assertEquals(1, assistant.tools.size)
        assertTrue(assistant.tools[0].output!!.contains("one"))
    }

    @Test
    fun `rows without ids keep the order and name pairing`() {
        val rows = SessionTranscript.parseRows(
            """
            {"messages":[
              {"id":"u1","role":"user","content":"Look"},
              {"id":"a1","role":"assistant","content":"","tool_calls":[
                {"type":"function","function":{"name":"read","arguments":"{}"}},
                {"type":"function","function":{"name":"read","arguments":"{}"}}
              ]},
              {"id":"t1","role":"tool","tool_name":"read","content":"first answer"},
              {"id":"t2","role":"tool","tool_name":"read","content":"second answer"}
            ]}
            """.trimIndent(),
        )
        val assistant = SessionTranscript.mapStored(rows).single { it.tools.isNotEmpty() }
        assertTrue(assistant.tools[0].output!!.contains("first answer"))
        assertTrue(assistant.tools[1].output!!.contains("second answer"))
    }
}
