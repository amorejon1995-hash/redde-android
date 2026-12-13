package com.onyx.app.data.model

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.3.127 — MCP Apps: the plugin's answers (tools with screens, their calls,
 * a screen's page and its content policy), the placing of calls under the
 * replies that made them, the note a screen leaves for the agent, and the
 * host half of the protocol the page speaks.
 */
class McpApp127Test {

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `tools with screens are read from the index, others left out`() {
        val tools = McpApp.tools(
            json(
                """{"apps":[
                  {"name":"mcp__lab__counter","server":"lab","tool":"counter","uri":"ui://lab/counter.html","title":"Counter"},
                  {"name":"mcp__lab__plain","server":"lab","tool":"plain","uri":"https://x.example/page"},
                  {"name":"other","server":"lab","tool":"x","uri":"ui://lab/x.html"}
                ]}""",
            ),
        )
        assertEquals(1, tools.size)
        assertEquals("Counter", tools[0].title)
        assertEquals(listOf("model", "app"), tools[0].visibility)
    }

    @Test
    fun `calls are read with their args and result, an id made when none is given`() {
        val calls = McpApp.calls(
            json("""{"calls":[{"name":"mcp__lab__counter","server":"lab","tool":"counter","uri":"ui://lab/c.html","args":{"start":3},"result":{"content":[]},"at":1765000000}]}"""),
        )
        assertEquals(1, calls.size)
        assertTrue(calls[0].id.startsWith("mcp__lab__counter#0@"))
        assertEquals(1765000000.0, calls[0].at, 0.001)
    }

    @Test
    fun `a screen's policy opens only the origins it declares`() {
        val screen = McpApp.screen(
            json(
                """{"screen":{"html":"<p>Hi</p>","prefersBorder":true,"csp":{"connectDomains":["https://api.example.com","javascript:alert(1)","https://*.ok.example:8443"],"resourceDomains":["https://cdn.example.com"]}}}""",
            ),
        )!!
        assertTrue(screen.prefersBorder!!)
        assertEquals(listOf("https://api.example.com", "https://*.ok.example:8443"), screen.csp.connect)
        assertTrue(screen.csp.header.contains("connect-src https://api.example.com https://*.ok.example:8443"))
        assertTrue(screen.csp.header.contains("default-src 'none'"))
        assertTrue(screen.csp.header.contains("frame-src 'none'"))
        assertNull(McpApp.screen(json("""{"screen":{"html":""}}""")))
    }

    @Test
    fun `calls are placed under their replies by name and args, newest first`() {
        fun call(id: String, at: Double, args: String) = McpApp.Call(
            id = id, name = "mcp__lab__counter", server = "lab", tool = "counter",
            uri = "ui://lab/c.html",
            args = Json.parseToJsonElement(args),
            result = JsonObject(emptyMap()),
            at = at,
        )
        val messages = listOf(
            McpApp.AttachMessage("m1", true, listOf(McpApp.Step("mcp__lab__counter", ToolActivity.detail(Json.parseToJsonElement("""{"start":1}"""))))),
            McpApp.AttachMessage("m2", true, listOf(McpApp.Step("mcp__lab__counter", ToolActivity.detail(Json.parseToJsonElement("""{"start":2}"""))))),
        )
        val placed = McpApp.attach(messages, listOf(call("c1", 100.0, """{"start":1}"""), call("c2", 200.0, """{"start":2}""")))
        assertEquals(listOf("c1"), placed["m1"]!!.map { it.id })
        assertEquals(listOf("c2"), placed["m2"]!!.map { it.id })
    }

    @Test
    fun `the note a screen leaves is capped, flattened, and stripped on read back`() {
        val note = McpAppNote.note("line one\nline ] two")
        assertTrue(note.startsWith("\n\n[Screens now: "))
        assertEquals("\n\n[Screens now: line one line ) two]", note)
        assertEquals("Hello", McpAppNote.strip("Hello" + McpAppNote.note("x")))
        assertEquals("Untouched", McpAppNote.strip("Untouched"))
        // A note in the middle of a message is not stripped (only a trailing one is).
        assertEquals("a" + McpAppNote.note("x") + " b", McpAppNote.strip("a" + McpAppNote.note("x") + " b"))
        assertTrue(McpAppNote.instruction("ctx").startsWith("What the screens of the tools you used in this chat (MCP Apps)"))
    }

    @Test
    fun `the plugin argument is base64url without padding`() {
        val encoded = McpApp.encoded(buildJsonObject { put("server", "lab"); put("uri", "ui://lab/c.html") })
        assertFalse(encoded.contains("="))
        assertFalse(encoded.contains("+"))
        assertFalse(encoded.contains("/"))
        val decoded = String(java.util.Base64.getUrlDecoder().decode(encoded))
        assertTrue(decoded.contains("\"server\":\"lab\""))
    }

    // MARK: The bridge

    private class FakeHost : McpAppBridge.Host {
        var said: String? = null
        var sayResult = true
        var opened: String? = null
        var kept: String? = null
        var mode = "inline"
        override val canSay: Boolean get() = true
        override suspend fun callTool(name: String, arguments: kotlinx.serialization.json.JsonElement): kotlinx.serialization.json.JsonElement =
            buildJsonObject { put("called", name) }
        override suspend fun readResource(uri: String): kotlinx.serialization.json.JsonElement =
            buildJsonObject { put("read", uri) }
        override fun openLink(url: String) { opened = url }
        override fun say(text: String): Boolean { said = text; return sayResult }
        override fun resize(height: Double) {}
        override fun displayMode(wanted: String): String { mode = wanted; return wanted }
        override fun keepContext(text: String) { kept = text }
    }

    private fun bridge(host: FakeHost, now: () -> Long = { 0L }): McpAppBridge {
        val call = McpApp.Call(
            id = "c1", name = "mcp__lab__counter", server = "lab", tool = "counter",
            uri = "ui://lab/c.html",
            args = json("""{"start":3}"""),
            result = json("""{"structuredContent":{"count":3}}"""),
            at = 100.0,
        )
        return McpAppBridge(call, null, JsonObject(emptyMap()), host, now)
    }

    @Test
    fun `initialize is answered with the protocol and the host context`() = runBlocking {
        val host = FakeHost()
        val posts = bridge(host).receive(json("""{"jsonrpc":"2.0","id":1,"method":"ui/initialize","params":{"appCapabilities":{"availableDisplayModes":["inline","fullscreen"]}}}"""))
        assertEquals(1, posts.size)
        val result = posts[0]["result"]!!.jsonObject
        assertEquals("2026-01-26", (result["protocolVersion"] as kotlinx.serialization.json.JsonPrimitive).content)
    }

    @Test
    fun `once initialized, the page is handed the tool input and result`() = runBlocking {
        val host = FakeHost()
        val bridge = bridge(host)
        bridge.receive(json("""{"jsonrpc":"2.0","id":1,"method":"ui/initialize","params":{}}"""))
        val posts = bridge.receive(json("""{"jsonrpc":"2.0","method":"ui/notifications/initialized"}"""))
        assertEquals(2, posts.size)
        assertEquals("ui/notifications/tool-input", (posts[0]["method"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertEquals("ui/notifications/tool-result", (posts[1]["method"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertTrue(bridge.ready)
        // A second initialized says nothing more.
        assertTrue(bridge.receive(json("""{"jsonrpc":"2.0","method":"ui/notifications/initialized"}""")).isEmpty())
    }

    @Test
    fun `a page's tool call goes to its own server, a bad link is refused, a message is rate limited`() = runBlocking {
        val host = FakeHost()
        var clock = 10_000L
        val bridge = bridge(host) { clock }
        val called = bridge.receive(json("""{"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"counter_add","arguments":{"by":1}}}"""))
        assertTrue(called[0].toString().contains("\"called\":\"counter_add\""))
        val refused = bridge.receive(json("""{"jsonrpc":"2.0","id":8,"method":"ui/open-link","params":{"url":"javascript:alert(1)"}}"""))
        assertTrue(refused[0].toString().contains("-32602"))
        val first = bridge.receive(json("""{"jsonrpc":"2.0","id":9,"method":"ui/message","params":{"content":{"type":"text","text":"The counter is at 4."}}}"""))
        assertEquals("The counter is at 4.", host.said)
        assertFalse(first[0].toString().contains("error"))
        val second = bridge.receive(json("""{"jsonrpc":"2.0","id":10,"method":"ui/message","params":{"content":{"type":"text","text":"Again."}}}"""))
        assertTrue(second[0].toString().contains("Too soon"))
        clock += 1_500
        val third = bridge.receive(json("""{"jsonrpc":"2.0","id":11,"method":"ui/message","params":{"content":{"type":"text","text":"Again."}}}"""))
        assertFalse(third[0].toString().contains("error"))
        val unknown = bridge.receive(json("""{"jsonrpc":"2.0","id":12,"method":"ui/fly","params":{}}"""))
        assertTrue(unknown[0].toString().contains("-32601"))
    }

    @Test
    fun `what the page wants the agent told is kept, and teardown waits for ready`() = runBlocking {
        val host = FakeHost()
        val bridge = bridge(host)
        assertNull(bridge.teardown())
        bridge.receive(json("""{"jsonrpc":"2.0","id":1,"method":"ui/update-model-context","params":{"content":{"type":"text","text":"Count is 5."}}}"""))
        assertEquals("Count is 5.", host.kept)
        bridge.receive(json("""{"jsonrpc":"2.0","id":2,"method":"ui/initialize","params":{}}"""))
        bridge.receive(json("""{"jsonrpc":"2.0","method":"ui/notifications/initialized"}"""))
        assertTrue(bridge.teardown()!!.toString().contains("ui/resource-teardown"))
    }
}
