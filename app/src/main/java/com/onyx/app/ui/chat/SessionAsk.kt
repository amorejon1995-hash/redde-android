package com.onyx.app.ui.chat

import com.onyx.app.data.model.Waiting

/**
 * La petición que una conversación espera de la persona (error #45).
 *
 * Una aprobación de Hermes vive en el servidor como una **espera** (la lista
 * `waiting` del plugin), no como un mensaje del hilo: abrir la conversación no la
 * traía, y la tarjeta de «Waiting on You» decía «abre la conversación para
 * responder» sobre una conversación que no mostraba nada. La conversación lee
 * ahora esa misma lista y se queda con la espera **de su sesión**: ésta es la
 * selección, pura y fijada por `SessionAskTest`.
 */
object SessionAsks {

    /**
     * La aprobación viva que la sesión [sessionId] espera, o `null`: la de su
     * sesión, de tipo aprobación, y con la ventana aún abierta en [nowEpochSec]
     * (las vencidas no se pintan: responderlas es imposible y el servidor las
     * retira de la lista en la siguiente lectura).
     */
    fun pendingApproval(
        asks: List<Waiting.Ask>?,
        sessionId: String?,
        nowEpochSec: Long,
    ): Waiting.Ask? {
        if (sessionId.isNullOrBlank()) return null
        return asks?.firstOrNull {
            it.session == sessionId &&
                it.kind == Waiting.Ask.Kind.APPROVAL &&
                it.until > nowEpochSec
        }
    }
}
