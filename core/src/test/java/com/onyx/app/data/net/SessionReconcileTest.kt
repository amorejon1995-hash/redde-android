package com.onyx.app.data.net

import com.onyx.app.data.model.ChatMessage
import com.onyx.app.data.model.Role
import com.onyx.app.data.model.ToolActivity
import com.onyx.app.data.model.ToolStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La réconciliation d'un fil avec la transcription de l'hôte (erreur #41 du
 * projet Redde, 2026-12-13).
 *
 * Le cas planté est celui du diagnostic, réduit à ses lignes : une session
 * `api_server` dont le tour mère a tourné 640 s chez l'hôte (46 appels, 45
 * outils) pendant que le flux de l'app s'asseyait à ~30 s sur une annonce
 * (« Let me use the browser tool… »), ses cartes d'outils restées creuses. La
 * transcription de l'hôte, elle, tient la réponse entière et les appels
 * terminés : c'est elle qui doit relever la bulle — sans rien inventer quand
 * elle n'a pas encore la réponse.
 */
class SessionReconcileTest {

    private fun user(id: String, text: String) =
        ChatMessage(id = id, role = Role.USER, text = text, createdAt = 1_000L)

    private fun assistant(
        id: String,
        text: String = "",
        tools: List<ToolActivity> = emptyList(),
        error: String? = null,
    ) = ChatMessage(
        id = id,
        role = Role.ASSISTANT,
        text = text,
        createdAt = 2_000L,
        tools = tools,
        error = error,
    )

    private fun tool(
        name: String,
        status: ToolStatus = ToolStatus.RUNNING,
        output: String? = null,
        endedAt: Long? = null,
    ) = ToolActivity(
        id = "tool-$name",
        name = name,
        status = status,
        startedAt = 1_500L,
        endedAt = endedAt,
        output = output,
    )

    @Test
    fun `le cas plante - la bulle assise sur une annonce prend la reponse entiere et ses outils assis`() {
        val question = "¿Cuándo llegó mi último pedido?"
        val local = listOf(
            user("u1", question),
            assistant(
                "a1",
                text = "Let me use the browser tool to access Amazon order history.",
                tools = listOf(tool("terminal"), tool("browser_cdp")),
            ),
        )
        // La transcription de l'hôte, telle que `mapStored` la rend : le message
        // de l'utilisateur porte la note ajoutée à l'envoi, les annonces sont des
        // lignes d'assistant avec leurs appels terminés, et la réponse finale
        // est la dernière ligne du tour.
        val server = listOf(
            user("301", "$question\n\n(note jointe à l'envoi)"),
            assistant(
                "302",
                text = "The SSH connection to the docker VM works. Let me test the cdp.sh script again:",
                tools = listOf(
                    tool("terminal", ToolStatus.COMPLETED, output = "Permission denied (publickey)", endedAt = 2_500L),
                ),
            ),
            assistant(
                "303",
                text = "El sistema de acceso dedicado a Amazon no está disponible en este momento.",
                tools = listOf(
                    tool("browser_cdp", ToolStatus.COMPLETED, output = "ERROR: CDP no responde", endedAt = 2_600L),
                ),
            ),
        )

        val outcome = SessionReconcile.reconcile(local, server)

        assertTrue("le fil a changé", outcome.changed)
        assertFalse("le tour a sa réponse chez l'hôte", outcome.serverWorking)
        assertEquals(2, outcome.messages.size)
        val reply = outcome.messages.last()
        assertEquals("l'identité locale de la bulle est gardée", "a1", reply.id)
        assertTrue(
            "la réponse finale de l'hôte est dans la bulle",
            reply.text.contains("El sistema de acceso dedicado a Amazon"),
        )
        assertFalse("la bulle ne s'assied plus sur la seule annonce", reply.isStreaming)
        val terminal = reply.tools.first { it.name == "terminal" }
        assertEquals(ToolStatus.COMPLETED, terminal.status)
        assertEquals("Permission denied (publickey)", terminal.output)
        val browser = reply.tools.first { it.name == "browser_cdp" }
        assertEquals(ToolStatus.COMPLETED, browser.status)
        assertEquals("ERROR: CDP no responde", browser.output)
    }

    @Test
    fun `le find creux prend son resultat de la transcription`() {
        // Le cas de la deuxième capture du diagnostic : un `find` terminé chez
        // l'hôte en 8,33 s, sa carte restée « en cours » à l'écran.
        val local = listOf(
            user("u1", "¿Estado actual?"),
            assistant(
                "a1",
                text = "Now let me try the browser tool again:",
                tools = listOf(tool("find")),
            ),
        )
        val server = listOf(
            user("401", "¿Estado actual?"),
            assistant(
                "402",
                text = "Now let me try the browser tool again:",
                tools = listOf(
                    tool("find", ToolStatus.COMPLETED, output = "/home/debian/hermes/browser_config.yaml", endedAt = 2_400L),
                ),
            ),
            assistant("403", text = "La conexión SSH falla por una llave que no casa."),
        )

        val outcome = SessionReconcile.reconcile(local, server)

        val find = outcome.messages.last().tools.single()
        assertEquals(ToolStatus.COMPLETED, find.status)
        assertEquals("/home/debian/hermes/browser_config.yaml", find.output)
        assertTrue(outcome.messages.last().text.contains("llave que no casa"))
    }

    @Test
    fun `sans reponse finale chez l hote le tour est dit en cours et rien n est invente`() {
        val local = listOf(
            user("u1", "¿Estado de mi última Amazon?"),
            assistant(
                "a1",
                text = "I found the key config. Let me use the browser tool.",
                tools = listOf(tool("terminal"), tool("browser_exec")),
            ),
        )
        // L'hôte en est encore aux outils : un appel terminé, l'autre pas encore
        // écrit — et aucune ligne de réponse.
        val server = listOf(
            user("501", "¿Estado de mi última Amazon?"),
            assistant(
                "502",
                text = "",
                tools = listOf(tool("terminal", ToolStatus.COMPLETED, output = "cdp_url: http://127.0.0.1:9223", endedAt = 2_500L)),
            ),
        )

        val outcome = SessionReconcile.reconcile(local, server)

        assertTrue("le tour est en cours chez l'hôte", outcome.serverWorking)
        val reply = outcome.messages.last()
        assertEquals(
            "le texte local reste : aucune réponse n'est inventée",
            "I found the key config. Let me use the browser tool.",
            reply.text,
        )
        assertEquals(
            "l'outil que l'hôte a terminé s'assied",
            ToolStatus.COMPLETED,
            reply.tools.first { it.name == "terminal" }.status,
        )
        assertEquals(
            "celui que l'hôte n'a pas encore écrit reste en cours",
            ToolStatus.RUNNING,
            reply.tools.first { it.name == "browser_exec" }.status,
        )
    }

    @Test
    fun `sans message d utilisateur commun le fil ne bouge pas`() {
        val local = listOf(
            user("u1", "Hola"),
            assistant("a1", text = "Una respuesta"),
        )
        val server = listOf(
            user("601", "Otra conversación entera"),
            assistant("602", text = "Otra respuesta"),
        )

        val outcome = SessionReconcile.reconcile(local, server)

        assertFalse(outcome.changed)
        assertFalse(outcome.serverWorking)
        assertEquals(local, outcome.messages)
    }

    @Test
    fun `un tour deja complet en direct ne change pas a la relecture`() {
        val tools = listOf(
            tool("terminal", ToolStatus.COMPLETED, output = "ok", endedAt = 2_500L),
        )
        val local = listOf(
            user("u1", "¿Qué hora es?"),
            assistant("a1", text = "Son las tres.", tools = tools),
        )
        val server = listOf(
            user("701", "¿Qué hora es?"),
            assistant("702", text = "Son las tres.", tools = tools),
        )

        val outcome = SessionReconcile.reconcile(local, server)

        assertFalse("rien à relever : le fil est déjà celui de l'hôte", outcome.changed)
        assertFalse(outcome.serverWorking)
    }

    @Test
    fun `les tours ecrits pendant l absence s ajoutent`() {
        val local = listOf(
            user("u1", "Primera pregunta"),
            assistant("a1", text = "Primera respuesta"),
        )
        val server = listOf(
            user("801", "Primera pregunta"),
            assistant("802", text = "Primera respuesta"),
            user("803", "Segunda pregunta"),
            assistant("804", text = "Segunda respuesta"),
        )

        val outcome = SessionReconcile.reconcile(local, server)

        assertTrue(outcome.changed)
        assertEquals(4, outcome.messages.size)
        assertEquals("Segunda pregunta", outcome.messages[2].text)
        assertEquals("Segunda respuesta", outcome.messages[3].text)
        assertEquals("le premier tour est intact", "a1", outcome.messages[1].id)
    }

    @Test
    fun `une bulle perdue est remplacee par la reponse de l hote`() {
        val local = listOf(user("u1", "¿Y mi pedido?"))
        val server = listOf(
            user("901", "¿Y mi pedido?"),
            assistant(
                "902",
                text = "Llegó el martes.",
                tools = listOf(tool("browser_cdp", ToolStatus.COMPLETED, output = "Delivered", endedAt = 2_500L)),
            ),
        )

        val outcome = SessionReconcile.reconcile(local, server)

        assertTrue(outcome.changed)
        assertEquals(2, outcome.messages.size)
        assertEquals("Llegó el martes.", outcome.messages.last().text)
        assertFalse(outcome.messages.last().isStreaming)
    }

    @Test
    fun `l erreur d un tour sans reponse ne survit pas a sa reponse`() {
        val local = listOf(
            user("u1", "¿Cuándo llegó?"),
            assistant("a1", text = "", error = "The server sent no answer for this turn."),
        )
        val server = listOf(
            user("1001", "¿Cuándo llegó?"),
            assistant("1002", text = "Llegó ayer."),
        )

        val outcome = SessionReconcile.reconcile(local, server)

        assertEquals("Llegó ayer.", outcome.messages.last().text)
        assertEquals(null, outcome.messages.last().error)
    }
}
