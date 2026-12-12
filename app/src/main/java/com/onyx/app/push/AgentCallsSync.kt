package com.onyx.app.push

import com.onyx.app.calls.AgentCallPlan
import com.onyx.app.data.local.AgentCallersStore
import com.onyx.app.data.model.ServerConfig

/**
 * Telling a Hermes **who may call this phone** (Redde 1.3.118, R7): the plugin command
 * `calls <device,...> <profile,...|none>` (`calls.py`), sent through the same
 * [PluginCommands] channel as every other plugin word, and only when what there is to
 * say has changed since it was last said — the reference's `AgentCalls.publish`.
 *
 * Who may call is the plugin's to enforce; this is only the telling. With the master
 * switch off, what is told is «none», whatever the per-connection list keeps.
 */
class AgentCallsSync(
    private val server: ServerConfig,
    private val store: AgentCallersStore,
) {

    /** What a publish came to, in words for the settings screen. */
    sealed interface Status {
        /** The plugin holds the word already; nothing was sent. */
        data object Current : Status

        /** The plugin took the word (`redde-push calls N`). */
        data object Said : Status

        /** No pairing covers this server: there is no phone to speak for. */
        data object NoPairing : Status

        /** The plugin is not on that Hermes (or too old to know calls). */
        data object Missing : Status

        /** The telling itself failed; [message] says how. */
        data class Failed(val message: String) : Status
    }

    /**
     * Publishes for [pairings] (this phone's pairings with this server) the callers the
     * person allows here — or «none» while [enabled] is off. Returns what happened;
     * [Status.Current] when the plugin was already told exactly this.
     */
    suspend fun publish(pairings: List<PushPairing>, enabled: Boolean): Status {
        val mine = pairings.filter { it.serverId == server.id }
        if (mine.isEmpty()) return Status.NoPairing
        val callers = if (enabled) store.callers(server.id) else emptyList()
        val command = AgentCallPlan.command(mine.map { it.id }, callers) ?: return Status.NoPairing
        if (store.published(server.id) == command) return Status.Current
        return when (val reply = PluginCommands(server).dispatchAuto(command)) {
            is PluginReply.Output ->
                if (reply.output.trim().startsWith("redde-push calls")) {
                    store.setPublished(server.id, command)
                    Status.Said
                } else {
                    Status.Failed(reply.output)
                }
            PluginReply.Missing -> Status.Missing
            is PluginReply.Failed -> Status.Failed(reply.message)
            is PluginReply.Refused -> Status.Failed(reply.reason)
        }
    }
}
