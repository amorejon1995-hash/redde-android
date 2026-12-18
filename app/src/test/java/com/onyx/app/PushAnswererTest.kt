package com.onyx.app

import com.onyx.app.data.model.Waiting as ModelWaiting
import com.onyx.app.push.PushCrypto
import com.onyx.app.push.Waiting
import com.onyx.app.push.WaitingFinder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La recherche de ce qu'une session attend encore, dans un `session.resume` : le résumé
 * décide — une réponse destinée à une commande ou une question n'est jamais donnée à une
 * autre (les règles de la référence, `answerWaitingApproval` / `answerWaitingQuestion`).
 */
class PushAnswererTest {

    private fun resume(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private val commandDigest = PushCrypto.digestOf("rm -rf build")
    private val questionDigest = PushCrypto.digestOf("Which branch should I deploy?")

    @Test
    fun `l'approbation canonique se trouve par son resume`() {
        val snapshot = resume(
            """{"session_id":"rt-1","prompts":[{"kind":"approval","prompt_id":"p-9","execution_generation":3,"command":"rm -rf build","choices":["once","session","always","deny"]}]}""",
        )
        val waiting = WaitingFinder.findApproval(snapshot, commandDigest)
        assertTrue(waiting is Waiting.ApprovalCanonical)
        waiting as Waiting.ApprovalCanonical
        assertEquals("rt-1", waiting.runtimeId)
        assertEquals("p-9", waiting.promptId)
        assertEquals(3L, waiting.generation)
        assertEquals("once" to "deny", WaitingFinder.yesNo(waiting.choices))
    }

    @Test
    fun `une autre commande en attente n'est pas la notre`() {
        val snapshot = resume(
            """{"session_id":"rt-1","prompts":[{"kind":"approval","prompt_id":"p-9","execution_generation":3,"command":"ls -la"}]}""",
        )
        assertEquals(Waiting.Other("command"), WaitingFinder.findApproval(snapshot, commandDigest))
    }

    @Test
    fun `l'approbation 0_21 se trouve dans pending_approval`() {
        val snapshot = resume(
            """{"session_id":"rt-1","pending_approval":{"request_id":"r-5","command":"rm -rf build"}}""",
        )
        val waiting = WaitingFinder.findApproval(snapshot, commandDigest)
        assertTrue(waiting is Waiting.ApprovalLegacy)
        assertEquals("r-5", (waiting as Waiting.ApprovalLegacy).requestId)
    }

    @Test
    fun `une approbation en requete ouverte ne peut pas etre repondue ici`() {
        // Elle attend un cadre de réponse JSON-RPC, que le canal Dashboard de cette app ne sait
        // pas émettre : le chercheur le dit, au lieu de prétendre une réponse.
        val snapshot = resume(
            """{"session_id":"rt-1","open_requests":[{"id":"srq-1","method":"approval","params":{"command":"rm -rf build"}}]}""",
        )
        assertEquals(Waiting.Unanswerable, WaitingFinder.findApproval(snapshot, commandDigest))
    }

    @Test
    fun `la question canonique se trouve par son resume`() {
        val snapshot = resume(
            """{"session_id":"rt-1","prompts":[{"kind":"clarify","prompt_id":"p-2","execution_generation":1,"question":"Which branch should I deploy?"}]}""",
        )
        val waiting = WaitingFinder.findQuestion(snapshot, questionDigest)
        assertTrue(waiting is Waiting.ClarifyCanonical)
        assertEquals("p-2", (waiting as Waiting.ClarifyCanonical).promptId)
    }

    @Test
    fun `une autre question en attente n'est pas la notre`() {
        val snapshot = resume(
            """{"session_id":"rt-1","prompts":[{"kind":"clarify","prompt_id":"p-2","question":"Another one?"}]}""",
        )
        assertEquals(Waiting.Other("question"), WaitingFinder.findQuestion(snapshot, questionDigest))
    }

    @Test
    fun `une question par lot d'une se repond par clarify_lock`() {
        val snapshot = resume(
            """{"session_id":"rt-1","open_requests":[{"id":"srq-7","method":"clarify","params":{"questions":[{"qid":"q1","question":"Which branch should I deploy?"}]}}]}""",
        )
        val waiting = WaitingFinder.findQuestion(snapshot, questionDigest)
        assertTrue(waiting is Waiting.ClarifyLock)
        waiting as Waiting.ClarifyLock
        assertEquals("srq-7", waiting.requestId)
        assertEquals("q1", waiting.questionId)
    }

    @Test
    fun `rien en attente donne rien`() {
        val snapshot = resume("""{"session_id":"rt-1"}""")
        assertEquals(Waiting.None, WaitingFinder.findApproval(snapshot, commandDigest))
        assertEquals(Waiting.None, WaitingFinder.findQuestion(snapshot, questionDigest))
    }

    @Test
    fun `les choix par defaut sont ceux que l'hote sous-entend`() {
        val bare = resume("""{"command":"x"}""")
        assertEquals(listOf("once", "session", "always", "deny"), WaitingFinder.choicesOf(bare))
        val noSession = resume("""{"command":"x","allow_session":false}""")
        assertEquals(listOf("once", "always", "deny"), WaitingFinder.choicesOf(noSession))
        val listed = resume("""{"command":"x","choices":["deny"]}""")
        assertEquals(listOf("deny"), WaitingFinder.choicesOf(listed))
        // Sans « deny » offert, une paire de boutons ne peut pas répondre.
        assertEquals(null, WaitingFinder.yesNo(listOf("once", "session")))
    }

    @Test
    fun `ficha 50 espera con comando mayor a 300 chars se localiza por id y selector conserva requestId`() {
        val longCommand = "ssh root@192.168.8.10 " + "a".repeat(360)
        val clipped = longCommand.take(300)
        val clippedDigest = PushCrypto.digestOf(clipped)

        val reply = """redde-push waiting {"waiting":[],"asks":[{"id":"req-50","kind":"approval","session":"sess-1","text":"$clipped","at":1000,"until":2000}]}"""
        val asks = ModelWaiting.parseAsks(reply)!!
        assertEquals(1, asks.size)
        assertEquals("req-50", asks.single().requestId)

        val snapshot = resume(
            """{"session_id":"rt-50","prompts":[{"kind":"approval","prompt_id":"req-50","execution_generation":7,"command":"$longCommand","choices":["once","session","always","deny"]}]}""",
        )
        // Por digest del texto recortado falla (Other); por id sí encuentra la espera viva.
        assertEquals(Waiting.Other("command"), WaitingFinder.findApproval(snapshot, clippedDigest))
        val byId = WaitingFinder.findApprovalById(snapshot, asks.single().requestId)
        assertTrue(byId is Waiting.ApprovalCanonical)
        byId as Waiting.ApprovalCanonical
        assertEquals("rt-50", byId.runtimeId)
        assertEquals("req-50", byId.promptId)
        assertEquals(7L, byId.generation)
    }
}
