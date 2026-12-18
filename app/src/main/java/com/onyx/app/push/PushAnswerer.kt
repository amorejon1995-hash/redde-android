package com.onyx.app.push

import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.net.ServeInterruptRpc
import com.onyx.app.data.net.ServeRpc
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** What a session is still waiting on, matched against the digest a notification showed. */
sealed interface Waiting {
    /** The canonical owner lists it in `prompts`: answer by `approval.respond`. */
    data class ApprovalCanonical(
        val runtimeId: String,
        val promptId: String,
        val generation: Long,
        val choices: List<String>,
    ) : Waiting

    /** Hermes 0.21.0's `pending_approval`: answer by `approval.respond` with its request id. */
    data class ApprovalLegacy(val runtimeId: String, val requestId: String, val choices: List<String>) : Waiting

    /** The canonical owner lists it in `prompts`: answer by `clarify.respond`. */
    data class ClarifyCanonical(val runtimeId: String, val promptId: String, val generation: Long) : Waiting

    /** An open request asked as a list of one: answer by `clarify.lock`, question by question. */
    data class ClarifyLock(val requestId: String, val questionId: String) : Waiting

    /** Nothing is waiting any more. */
    data object None : Waiting

    /** Something is waiting, but not what the notification showed ("command" / "question"). */
    data class Other(val what: String) : Waiting

    /**
     * The very thing is waiting, but it arrived as a JSON-RPC request whose answer is a
     * response frame — and this app's Dashboard channel only places calls, it cannot answer
     * a server's request frame. Reported as nothing waiting, so the person is told the answer
     * did not go through rather than left believing it did.
     */
    data object Unanswerable : Waiting
}

/**
 * Finds, in a `session.resume` snapshot, the prompt a notification was about — the reference's
 * rules (`answerWaitingApproval` / `answerWaitingQuestion`): the digest decides, never the
 * position alone, so an answer meant for one command or question is never given to another.
 */
object WaitingFinder {

    fun findApproval(resume: JsonObject, digest: String): Waiting {
        val runtime = resume.str("session_id")
        val prompts = resume.arr("prompts")
        val prompt = prompts.firstOrNull { it.str("kind") == "approval" }
        if (prompt != null) {
            if (PushCrypto.digestOf(prompt.str("command")) != digest) return Waiting.Other("command")
            return Waiting.ApprovalCanonical(
                runtimeId = runtime,
                promptId = prompt.str("prompt_id").ifEmpty { prompt.str("request_id") },
                generation = prompt.long("execution_generation") ?: 0,
                choices = choicesOf(prompt),
            )
        }
        val open = resume.arr("open_requests").firstOrNull { it.str("method") == "approval" }
        if (open != null) {
            val params = open["params"] as? JsonObject ?: JsonObject(emptyMap())
            if (PushCrypto.digestOf(params.str("command")) != digest) return Waiting.Other("command")
            return Waiting.Unanswerable
        }
        val pending = resume["pending_approval"] as? JsonObject
        if (pending != null && pending.str("request_id").isNotEmpty()) {
            if (PushCrypto.digestOf(pending.str("command")) != digest) return Waiting.Other("command")
            return Waiting.ApprovalLegacy(runtime, pending.str("request_id"), choicesOf(pending))
        }
        return Waiting.None
    }

    /**
     * Localiza la espera viva por su `requestId` / `prompt_id` (Ficha #50): las tarjetas en la
     * app leen `pending.py`, que recorta `text` a 300 caracteres, así que el digest del texto
     * recortado nunca coincide con el comando completo en comandos >300 chars; el `id` sí es exacto.
     */
    fun findApprovalById(resume: JsonObject, requestId: String): Waiting {
        if (requestId.isBlank()) return Waiting.None
        val runtime = resume.str("session_id")
        val approvalPrompts = resume.arr("prompts").filter { it.str("kind") == "approval" }
        if (approvalPrompts.isNotEmpty()) {
            val match = approvalPrompts.firstOrNull { prompt ->
                prompt.str("prompt_id") == requestId || prompt.str("request_id") == requestId
            } ?: return Waiting.Other("command")
            return Waiting.ApprovalCanonical(
                runtimeId = runtime,
                promptId = match.str("prompt_id").ifEmpty { match.str("request_id") },
                generation = match.long("execution_generation") ?: 0,
                choices = choicesOf(match),
            )
        }
        val approvalOpens = resume.arr("open_requests").filter { it.str("method") == "approval" }
        if (approvalOpens.isNotEmpty()) {
            val match = approvalOpens.firstOrNull { open ->
                val params = open["params"] as? JsonObject ?: JsonObject(emptyMap())
                open.str("id") == requestId ||
                    params.str("request_id") == requestId ||
                    params.str("prompt_id") == requestId
            } ?: return Waiting.Other("command")
            return Waiting.Unanswerable
        }
        val pending = resume["pending_approval"] as? JsonObject
        if (pending != null && pending.str("request_id").isNotEmpty()) {
            if (pending.str("request_id") != requestId) return Waiting.Other("command")
            return Waiting.ApprovalLegacy(runtime, pending.str("request_id"), choicesOf(pending))
        }
        return Waiting.None
    }

    fun findQuestion(resume: JsonObject, digest: String): Waiting {
        val runtime = resume.str("session_id")
        val prompts = resume.arr("prompts")
        val prompt = prompts.firstOrNull { it.str("kind") == "clarify" }
        if (prompt != null) {
            if (PushCrypto.digestOf(prompt.str("question")) != digest) return Waiting.Other("question")
            return Waiting.ClarifyCanonical(
                runtimeId = runtime,
                promptId = prompt.str("prompt_id").ifEmpty { prompt.str("request_id") },
                generation = prompt.long("execution_generation") ?: 0,
            )
        }
        val open = resume.arr("open_requests").firstOrNull { it.str("method") == "clarify" }
        if (open != null) {
            val params = open["params"] as? JsonObject ?: JsonObject(emptyMap())
            val questions = clarifyQuestions(params)
            if (questions.size != 1) return Waiting.Other("question")
            val (qid, question) = questions.single()
            if (PushCrypto.digestOf(question) != digest) return Waiting.Other("question")
            val key = open.str("id").ifEmpty { open.long("id")?.toString().orEmpty() }
            return if (qid.isEmpty()) Waiting.Unanswerable else Waiting.ClarifyLock(key, qid)
        }
        return Waiting.None
    }

    /** A prompt's choices, with the defaults the host implies when it sends none. */
    fun choicesOf(prompt: JsonObject): List<String> {
        val listed = prompt.strList("choices")
        if (listed.isNotEmpty()) return listed
        val built = mutableListOf("once")
        if (prompt.bool("allow_session") != false) built += "session"
        if (prompt.bool("allow_permanent") != false) built += "always"
        built += "deny"
        return built
    }

    /** The approve/deny pair a pair of buttons can give, when the choices offer both. */
    fun yesNo(choices: List<String>): Pair<String, String>? {
        if ("deny" !in choices) return null
        val approve = if ("once" in choices) "once" else choices.firstOrNull { it != "deny" } ?: return null
        return approve to "deny"
    }

    /** A clarify payload's questions: the batch form, or the single question as a list of one. */
    private fun clarifyQuestions(params: JsonObject): List<Pair<String, String>> {
        val batch = params.arr("questions")
        if (batch.isNotEmpty()) return batch.map { it.str("qid") to it.str("question") }
        return listOf("" to params.str("question"))
    }
}

/** How an answer from a notification ended. */
enum class AnswerResult { ANSWERED, NOTHING_WAITING, ANOTHER, FAILED }

/**
 * Answers an approval or a question from a notification, on a session this process did not
 * have open: resume it, check the digest against what it still waits on, answer only that.
 * The Dashboard channel is the app's own [ServeRpc] — the same one its bridges use.
 */
class PushAnswerer(private val server: ServerConfig) {

    suspend fun answerApproval(stored: String, digest: String, approve: Boolean): AnswerResult {
        val rpc = ServeRpc(server)
        return try {
            val resume = resume(rpc, stored)
            respondApproval(rpc, WaitingFinder.findApproval(resume, digest), approve)
        } catch (error: Exception) {
            AnswerResult.FAILED
        } finally {
            rpc.close()
        }
    }

    /**
     * Responde una aprobación por su `requestId` (Ficha #50), con fallback al digest si un plugin
     * antiguo no incluyó `id`.
     */
    suspend fun answerApprovalById(
        stored: String,
        requestId: String,
        approve: Boolean,
        fallbackDigest: String? = null,
    ): AnswerResult {
        if (requestId.isBlank() && fallbackDigest != null) {
            return answerApproval(stored, fallbackDigest, approve)
        }
        val rpc = ServeRpc(server)
        return try {
            val resume = resume(rpc, stored)
            val waiting = WaitingFinder.findApprovalById(resume, requestId)
            respondApproval(rpc, waiting, approve)
        } catch (error: Exception) {
            AnswerResult.FAILED
        } finally {
            rpc.close()
        }
    }

    private suspend fun respondApproval(rpc: ServeRpc, waiting: Waiting, approve: Boolean): AnswerResult {
        return when (waiting) {
            is Waiting.ApprovalCanonical -> {
                val pair = WaitingFinder.yesNo(waiting.choices)
                val choice = if (approve) pair?.first ?: "once" else pair?.second ?: "deny"
                rpc.call(
                    "approval.respond",
                    buildJsonObject {
                        put("session_id", waiting.runtimeId)
                        put("prompt_id", waiting.promptId)
                        put("execution_generation", waiting.generation)
                        put("choice", choice)
                    },
                    timeoutMillis = 30_000,
                )
                AnswerResult.ANSWERED
            }
            is Waiting.ApprovalLegacy -> {
                val pair = WaitingFinder.yesNo(waiting.choices)
                val choice = if (approve) pair?.first ?: "once" else pair?.second ?: "deny"
                rpc.call(
                    "approval.respond",
                    buildJsonObject {
                        put("session_id", waiting.runtimeId)
                        put("request_id", waiting.requestId)
                        put("choice", choice)
                    },
                    timeoutMillis = 30_000,
                )
                AnswerResult.ANSWERED
            }
            is Waiting.Other -> AnswerResult.ANOTHER
            else -> AnswerResult.NOTHING_WAITING
        }
    }

    suspend fun answerQuestion(stored: String, digest: String, answer: String): AnswerResult {
        val rpc = ServeRpc(server)
        return try {
            val resume = resume(rpc, stored)
            when (val waiting = WaitingFinder.findQuestion(resume, digest)) {
                is Waiting.ClarifyCanonical -> {
                    rpc.call(
                        "clarify.respond",
                        buildJsonObject {
                            put("session_id", waiting.runtimeId)
                            put("prompt_id", waiting.promptId)
                            put("execution_generation", waiting.generation)
                            put("answer", answer)
                        },
                        timeoutMillis = 30_000,
                    )
                    AnswerResult.ANSWERED
                }
                is Waiting.ClarifyLock -> {
                    ServeInterruptRpc(rpc).clarify(waiting.requestId, waiting.questionId, answer)
                    AnswerResult.ANSWERED
                }
                is Waiting.Other -> AnswerResult.ANOTHER
                else -> AnswerResult.NOTHING_WAITING
            }
        } catch (error: Exception) {
            AnswerResult.FAILED
        } finally {
            rpc.close()
        }
    }

    private suspend fun resume(rpc: ServeRpc, stored: String): JsonObject {
        val result = rpc.call(
            "session.resume",
            buildJsonObject {
                put("session_id", stored)
                put("omit_messages", true)
            },
            timeoutMillis = 30_000,
        ) as? JsonObject ?: throw IllegalStateException("resume gave no snapshot")
        if (result.str("session_id").isEmpty()) throw IllegalStateException("resume gave no session id")
        return result
    }
}

private fun JsonObject.str(key: String): String =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonObject.long(key: String): Long? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.toLongOrNull()

private fun JsonObject.int(key: String): Int? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.intOrNull

private fun JsonObject.bool(key: String): Boolean? =
    (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.let {
        if (it == "true") true else if (it == "false") false else null
    }

private fun JsonObject.arr(key: String): List<JsonObject> =
    (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

private fun JsonObject.strList(key: String): List<String> =
    (this[key] as? JsonArray)?.mapNotNull {
        (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    } ?: emptyList()
