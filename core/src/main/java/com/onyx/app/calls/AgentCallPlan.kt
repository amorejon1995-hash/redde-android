package com.onyx.app.calls

/**
 * Una llamada de un agente a esta persona, tal como llega: la nota sellada `call` del plugin
 * redde-push (`calls.py`: su herramienta `call_user` timbra el teléfono como una llamada).
 * Distinta del protocolo `phone_call_me` de [AgentCallProtocol] (un plugin compañero que en
 * este servidor no está): esta es la llamada que viaja por el relay de notificaciones.
 */
data class AgentCall(
    /** El perfil que llama; «default», el agente principal. */
    val profile: String,
    /** Cómo se llama quien llama, para la pantalla de llamada y la perdida. */
    val name: String,
    /** Lo que dice primero al descolgar; una llamada perdida muestra lo mismo. */
    val line: String,
    /** La conversación de la que llamó (un id de sesión de Hermes), si la dijo. */
    val session: String?,
    /** El id propio de la llamada (la `i` de la nota); la compartida con su perdida. */
    val callId: String?,
)

/**
 * Port de `AgentCallPlan` (Echo/Services/AgentCalls.swift): en qué queda el aviso de una
 * llamada antes de timbrar — una llamada que timbra, o por qué no. Lógica pura, sin Android.
 */
sealed interface AgentCallPlan {

    data class Ring(val call: AgentCall) : AgentCallPlan

    data class Refuse(val why: String) : AgentCallPlan

    companion object {

        /** Una nota más vieja que esto ya no timbra: la persona ha pasado a otra cosa. */
        const val STALE_SECONDS = 120L

        /** Cuánto timbra una llamada del agente antes de ser una perdida. */
        const val RING_SECONDS = 30L

        /**
         * Decide sobre los campos de la nota abierta. [localName] da cómo llama este teléfono
         * al agente de un perfil, si lo sabe; si no, manda el nombre que la nota trae.
         */
        fun decide(
            kind: String,
            profile: String,
            noteName: String,
            line: String,
            session: String,
            callId: String,
            atSeconds: Long,
            callsOn: Boolean,
            busy: Boolean,
            nowSeconds: Long,
            localName: (String) -> String?,
        ): AgentCallPlan {
            if (kind != "call") return Refuse("not a call: $kind")
            if (!callsOn) return Refuse("calls are off")
            if (busy) return Refuse("on a call already")
            if (atSeconds > 0 && nowSeconds - atSeconds > STALE_SECONDS) return Refuse("too late to ring")
            val who = profile.ifEmpty { "default" }
            val named = localName(who) ?: noteName.ifEmpty { null } ?: "Your agent"
            return Ring(
                AgentCall(
                    profile = who,
                    name = named,
                    line = line,
                    session = session.ifEmpty { null },
                    callId = callId.ifEmpty { null },
                ),
            )
        }

        /**
         * El comando del plugin que dice que esta llamada se descolgó, para que su agente
         * pueda volver a llamar al minuto en vez de a los cinco. Null si la nota no trae un
         * id de llamada válido (hexadecimal, como lo acuña el plugin).
         */
        fun answeredCommand(callId: String?): String? {
            val id = callId?.takeIf { it.isNotEmpty() && it.all { c -> c.isDigit() || c in 'a'..'f' || c in 'A'..'F' } }
                ?: return null
            return "calls answered $id"
        }

        /**
         * El comando del plugin que dice qué agentes pueden llamar a este teléfono
         * (`calls.py`): para cada emparejamiento suyo, los perfiles, o «none». Null sin
         * emparejamiento para el que decirlo. Los nombres con coma o espacio no pueden
         * viajar en el comando y se dejan fuera, como en la referencia.
         */
        fun command(pairingIds: List<String>, callers: List<String>): String? {
            if (pairingIds.isEmpty()) return null
            val agents = callers.filter { it.isNotEmpty() && !it.contains(",") && !it.contains(" ") }
            return "calls " + pairingIds.joinToString(",") + " " +
                (if (agents.isEmpty()) "none" else agents.joinToString(","))
        }

        /**
         * Si una llamada descolgada escucha ya: no con el candado propio de la app puesto, y
         * en un teléfono bloqueado solo con «Talk While Locked».
         */
        fun listens(appLocked: Boolean, phoneLocked: Boolean, whileLocked: Boolean): Boolean =
            !appLocked && (whileLocked || !phoneLocked)
    }
}
