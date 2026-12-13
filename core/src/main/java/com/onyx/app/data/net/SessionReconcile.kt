package com.onyx.app.data.net

import com.onyx.app.data.model.ChatMessage
import com.onyx.app.data.model.Role
import com.onyx.app.data.model.ToolActivity
import com.onyx.app.data.model.ToolStatus

/**
 * La réconciliation d'un fil local avec la transcription que l'hôte tient de la même
 * session (erreur #41 du projet Redde, 2026-12-13).
 *
 * **Le défaut.** Sur la route 1:1, le flux se termine — et le tour s'assied à l'écran —
 * sur le dernier segment de texte disponible, qui peut n'être qu'une **annonce**
 * (« Let me use the browser tool… »), pendant que la session continue de travailler
 * chez l'hôte pendant des minutes (46 appels, 45 outils, 640 s mesurés). La vraie
 * réponse est écrite dans la session, mais la bulle locale, elle, est déjà assise sur
 * l'annonce — et rien ne la relève : la récupération existante
 * (`ServeSessionMessages`) ne remplit qu'une bulle **encore en cours ou vide**, et ne
 * porte que du texte, jamais les outils. Au retour sur la conversation, l'hôte a donc
 * raison contre l'écran, et l'écran ne le sait pas.
 *
 * **La règle.** La transcription relue ([SessionTranscript.mapStored] : appels
 * **terminés**, résultats joints) fait foi pour tout ce qu'elle couvre :
 *  - les tours sont appariés par le texte du message de l'utilisateur qui les ouvre
 *    (l'hôte garde exactement ce qui lui a été envoyé) ;
 *  - dans un tour apparié, la bulle locale garde son identité (son `id`, ses cartes,
 *    ses métriques) mais prend le **texte complet du tour chez l'hôte** — les segments
 *    joints comme le flux les aurait peints — au lieu de l'annonce sur laquelle le
 *    flux s'était assis, et ses outils sont **assis** contre ceux de l'hôte : même
 *    nom, dans l'ordre, le statut et le résultat de l'hôte gagnent ; un outil que
 *    l'hôte a dépassé (le tour a une réponse finale) ne peut pas rester « en cours » ;
 *  - les tours que l'hôte a et que le fil local n'a pas (écrits pendant l'absence)
 *    sont ajoutés à la suite ;
 *  - si le dernier tour apparié n'a **pas encore** sa réponse finale chez l'hôte,
 *    [Outcome.serverWorking] le dit : la vue ne doit pas présenter ce tour comme
 *    assis, mais comme en cours.
 *
 * Ce que la transcription ne couvre pas ne bouge pas : un tour sans appariement reste
 * tel quel, mot pour mot. Rien n'est inventé — sans réponse chez l'hôte, le texte
 * local reste, seuls les outils que l'hôte a dépassés s'asseyent.
 */
object SessionReconcile {

    /** Le résultat d'une réconciliation : le fil à montrer, et ce qui a été appris. */
    data class Outcome(
        val messages: List<ChatMessage>,
        /** Le fil a changé (texte complété, outils assis, tours ajoutés). */
        val changed: Boolean,
        /**
         * Le dernier tour du fil n'a pas encore sa réponse finale chez l'hôte : la
         * session travaille encore, la vue doit le dire au lieu d'asseoir l'annonce.
         */
        val serverWorking: Boolean,
    )

    /** Un tour du fil : le message de l'utilisateur qui l'ouvre, puis les lignes qui le servent. */
    private class Segment(val user: ChatMessage?, val body: List<ChatMessage>) {
        val all: List<ChatMessage> get() = listOfNotNull(user) + body
        val assistants: List<ChatMessage> get() = body.filter { it.role == Role.ASSISTANT }
    }

    private fun segments(messages: List<ChatMessage>): List<Segment> {
        val out = mutableListOf<Segment>()
        var user: ChatMessage? = null
        var body = mutableListOf<ChatMessage>()
        fun close() {
            if (user != null || body.isNotEmpty()) out += Segment(user, body)
            body = mutableListOf()
        }
        for (message in messages) {
            if (message.role == Role.USER) {
                close()
                user = message
            } else {
                body += message
            }
        }
        close()
        return out
    }

    /**
     * Le même message de l'utilisateur des deux côtés ? L'hôte garde le texte
     * **envoyé** — qui peut porter une note ajoutée à l'envoi (les pièces jointes, la
     * note d'appel) que la bulle affichée ne montre pas : l'égalité normalisée, ou
     * l'un préfixe de l'autre quand le plus court est assez long pour ne pas être un
     * hasard (« oui » ne préfixe rien).
     */
    private fun userMatches(local: String, server: String): Boolean {
        val a = normalize(local)
        val b = normalize(server)
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        return shorter.length >= PREFIX_MIN && longer.startsWith(shorter)
    }

    private fun normalize(text: String): String =
        text.trim().replace(Regex("\\s+"), " ").lowercase()

    /** Le texte d'un tour chez l'hôte : ses segments joints, comme le flux les aurait peints. */
    private fun joinedText(assistants: List<ChatMessage>): String =
        assistants.map { it.text }.filter { it.isNotBlank() }.joinToString("\n\n")

    /**
     * Le texte à garder pour la bulle d'un tour apparié : celui de l'hôte quand il
     * prolonge ou remplace ce que le flux avait peint (l'annonce), celui du fil quand
     * il est déjà le même ou plus complet (le tour a été lu en entier en direct).
     */
    private fun mergedText(local: String, host: String): String {
        if (host.isBlank()) return local
        if (local.isBlank()) return host
        val a = normalize(local)
        val b = normalize(host)
        return when {
            a == b -> local
            b.startsWith(a) -> host
            a.startsWith(b) -> local
            else -> host
        }
    }

    /**
     * Les outils d'une bulle, assis contre ceux de l'hôte (même nom, dans l'ordre).
     * Le statut et le résultat de l'hôte gagnent ; un outil local que l'hôte ne nomme
     * plus s'assied quand le tour a sa réponse finale ([settled]) — l'hôte l'a dépassé,
     * il ne peut pas tourner pour toujours — et reste en cours sinon. Les outils que
     * l'hôte a et que le fil n'a jamais vus (ils ont tourné après la fin du flux)
     * sont rendus, dans l'ordre de l'hôte.
     */
    private fun settleTools(
        local: List<ToolActivity>,
        host: List<ToolActivity>,
        settled: Boolean,
        settleTime: Long,
    ): Pair<List<ToolActivity>, List<ToolActivity>> {
        val remaining = host.toMutableList()
        val merged = local.map { tool ->
            // L'heure d'assise de l'hôte n'est gardée que si elle peut suivre le
            // départ local : une transcription sans horodatage réel rend des dates
            // d'indice, qui donneraient des durées négatives à l'écran.
            val settledAt = settleTime.takeIf { it >= tool.startedAt } ?: tool.startedAt
            val index = remaining.indexOfFirst { it.name == tool.name }
            if (index < 0) {
                if (tool.isRunning && settled) {
                    tool.copy(status = ToolStatus.COMPLETED, endedAt = tool.endedAt ?: settledAt)
                } else {
                    tool
                }
            } else {
                val stored = remaining.removeAt(index)
                tool.copy(
                    status = stored.status,
                    output = stored.output ?: tool.output,
                    args = tool.args ?: stored.args,
                    endedAt = if (stored.isRunning) tool.endedAt else tool.endedAt ?: settledAt,
                )
            }
        }
        return merged to remaining
    }

    /**
     * Un tour apparié, réécrit : l'identité locale (l'`id` de la bulle, ses cartes,
     * ses métriques) et la vérité de l'hôte (le texte complet, les outils assis).
     * Les bulles antérieures du tour ne prennent que l'assise de leurs outils ; c'est
     * la dernière qui prend le texte — comme en direct, où tout s'accumule dans la
     * bulle du tour.
     */
    private fun mergeSegment(local: Segment, host: Segment): List<ChatMessage> {
        val hostAssistants = host.assistants
        if (hostAssistants.isEmpty()) return local.all
        if (local.assistants.isEmpty()) {
            // Le fil local a perdu la réponse entière : celle de l'hôte la remplace,
            // assise (la transcription ne connaît que des tours finis ou en cours
            // chez l'hôte, jamais un flux à peindre).
            return listOfNotNull(local.user) + host.body.map { message ->
                if (message.role == Role.ASSISTANT) message.copy(isStreaming = false) else message
            }
        }
        val hostText = joinedText(hostAssistants)
        val settled = hostText.isNotBlank()
        val settleTime = hostAssistants.lastOrNull()?.createdAt ?: 0L
        var pool = hostAssistants.flatMap { it.tools }
        val lastAssistant = local.assistants.last()
        val out = mutableListOf<ChatMessage>()
        local.user?.let { out += it }
        for (message in local.body) {
            if (message.role != Role.ASSISTANT) {
                out += message
                continue
            }
            if (message.id != lastAssistant.id) {
                val (tools, rest) = settleTools(message.tools, pool, settled, settleTime)
                pool = rest
                out += if (tools == message.tools) message else message.copy(tools = tools)
                continue
            }
            val (tools, rest) = settleTools(message.tools, pool, settled, settleTime)
            val text = mergedText(message.text, hostText)
            val hostReasoning = hostAssistants.map { it.reasoning }.filter { it.isNotBlank() }.joinToString("\n\n")
            out += message.copy(
                text = text,
                reasoning = if (message.reasoning.isBlank() && hostReasoning.isNotBlank()) hostReasoning else message.reasoning,
                tools = tools + rest,
                isStreaming = false,
                // La réponse est là : l'erreur d'un tour « sans réponse » ne survit pas à sa réponse.
                error = if (text != message.text && hostText.isNotBlank()) null else message.error,
            )
        }
        return out
    }

    /** Ce tour a-t-il sa réponse finale chez l'hôte ? Un texte d'assistant non vide après son ouverture. */
    private fun Segment.hasFinalReply(): Boolean = assistants.any { it.text.isNotBlank() }

    /**
     * Réconcilie le fil [local] avec la transcription [server] de la même session
     * (les messages mappés de [SessionTranscript], du plus ancien au plus récent).
     */
    fun reconcile(local: List<ChatMessage>, server: List<ChatMessage>): Outcome {
        if (local.isEmpty() || server.isEmpty()) return Outcome(local, changed = false, serverWorking = false)
        val localSegments = segments(local)
        val serverSegments = segments(server)
        val out = mutableListOf<ChatMessage>()
        var serverIndex = 0
        var lastMatch = -1
        var working = false
        localSegments.forEachIndexed { index, segment ->
            val user = segment.user
            if (user == null) {
                out += segment.all
                return@forEachIndexed
            }
            var found = -1
            for (candidate in serverIndex until serverSegments.size) {
                val serverUser = serverSegments[candidate].user ?: continue
                if (userMatches(user.text, serverUser.text)) {
                    found = candidate
                    break
                }
            }
            if (found < 0) {
                out += segment.all
                return@forEachIndexed
            }
            serverIndex = found + 1
            lastMatch = found
            val host = serverSegments[found]
            out += mergeSegment(segment, host)
            if (index == localSegments.lastIndex) working = !host.hasFinalReply()
        }
        // Les tours que l'hôte a écrits après le dernier tour connu du fil : ils
        // appartiennent à la même conversation, ils s'ajoutent — assis, jamais en cours.
        if (lastMatch >= 0) {
            for (index in lastMatch + 1 until serverSegments.size) {
                val segment = serverSegments[index]
                out += segment.all.map { message ->
                    if (message.role == Role.ASSISTANT && message.isStreaming) message.copy(isStreaming = false) else message
                }
                if (index == serverSegments.lastIndex && segment.user != null) {
                    working = !segment.hasFinalReply()
                }
            }
        }
        return Outcome(out, changed = out != local, serverWorking = working)
    }

    private const val PREFIX_MIN = 12
}
