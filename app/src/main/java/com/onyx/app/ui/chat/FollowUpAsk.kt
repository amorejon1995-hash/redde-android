package com.onyx.app.ui.chat

import com.onyx.app.data.model.ChatRequest
import com.onyx.app.data.model.ChatTurn
import com.onyx.app.data.model.Role
import com.onyx.app.data.net.TurnEvent
import com.onyx.app.data.net.humanFailure
import kotlinx.coroutines.flow.Flow

/**
 * **The follow-up ask** — the small turn that asks the model for three short
 * questions the person might ask next, whose lines become the chips at the
 * foot of the chat (`FollowUpChips`).
 *
 * **Its session treatment is the main send's (1.3.122, #38).** Until this
 * slice the ask was the one send the 1.3.119 canonical-session fix never
 * touched: it went out as an anonymous completion — no session id, no
 * conversation key — so the gateway derived (or refused) a session of its
 * own for it, the reply never came back down this stream, and the chips
 * silently never painted; the same questions arrived later as a push
 * notification instead, from the server's own suggestion turn. The ask now
 * carries the conversation's session and thread key, exactly as the send
 * that precedes it does, and where no API-side session exists yet it mints
 * one first ([com.onyx.app.data.net.SessionMint], the first turn's own way).
 *
 * **And its failure is no longer swallowed.** The collector used to take the
 * text events and drop everything else (`else -> Unit` inside a bare
 * `runCatching`): a refusal, an error status or an empty reply all ended as
 * the same silent `followUps = []`. [collect] returns the failure in words,
 * and the view model keeps it in the state (`followUpsFailure`) and the log —
 * the chat is never broken by it, but it is never a lie of omission either.
 */
object FollowUpAsk {

    /** The ask itself, word for word — the gateway titles its session by it. */
    const val ASK: String =
        "Suggest three short follow-up questions I might ask next. " +
            "One per line, no numbering, no quotes, at most 60 characters each."

    /** The request, with the session treatment the main send gives its own. */
    fun buildRequest(
        history: List<ChatTurn>,
        model: String?,
        sessionId: String?,
        conversationKey: String?,
    ): ChatRequest = ChatRequest(
        history = history + ChatTurn(role = Role.USER, text = ASK),
        model = model,
        sessionId = sessionId,
        conversationKey = conversationKey,
    )

    /** The reply's lines as chips: bare, short, at most three. */
    fun parseLines(text: String): List<String> = text
        .lineSequence()
        .map { it.trim().trimStart('-', '*', '•').trim().trim('"') }
        .filter { it.isNotEmpty() && it.length <= 80 }
        .take(3)
        .toList()

    /** What the ask came to: its lines, or the failure in words. */
    sealed interface Outcome {
        data class Lines(val lines: List<String>) : Outcome
        data class Failed(val reason: String) : Outcome
    }

    /**
     * Runs the ask over [stream] and says what came of it. A thrown refusal, an
     * error status, or a reply with no usable line are all [Outcome.Failed] —
     * never an empty list pretending to be an answer.
     */
    suspend fun collect(stream: Flow<TurnEvent>): Outcome {
        val builder = StringBuilder()
        var errorStatus: String? = null
        try {
            stream.collect { event ->
                when (event) {
                    is TurnEvent.TextDelta -> builder.append(event.text)
                    is TurnEvent.TextFinal -> {
                        builder.clear()
                        builder.append(event.text)
                    }
                    is TurnEvent.Status -> if (event.isError) errorStatus = event.text
                    else -> Unit
                }
            }
        } catch (error: Exception) {
            // The reason is kept in state: it is worded by the house translator,
            // never the exception's own text (AddressServerLockTest's lock).
            return Outcome.Failed(humanFailure(error))
        }
        val lines = parseLines(builder.toString())
        return when {
            lines.isNotEmpty() -> Outcome.Lines(lines)
            errorStatus != null -> Outcome.Failed(errorStatus!!)
            else -> Outcome.Failed("the gateway answered with no suggestions")
        }
    }
}
