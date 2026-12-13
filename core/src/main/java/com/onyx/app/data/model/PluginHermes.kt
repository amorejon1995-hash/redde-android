package com.onyx.app.data.model

/**
 * Le routage des données ACP (1.3.127 ; port d'`8760ca6` côté iOS,
 * `PushService.pluginHermes`) : les commandes du plugin Redde — le courrier,
 * les listes, les objectifs, les idées… — ne vivent que sur un serveur Hermes.
 * Quand le serveur actif n'en est pas un (sur Android : un serveur
 * `CHAT_COMPLETIONS`, le transport générique), ces commandes partent vers le
 * premier serveur Hermes enregistré, sur sa propre connexion enregistrée.
 * Tout le reste (les surfaces du Dashboard : Kanban, Cron) reste sur le
 * serveur actif.
 */
object PluginHermes {
    /** Les transports qui sont des Hermes : leurs serveurs portent le plugin. */
    fun isHermes(transport: Transport): Boolean = when (transport) {
        Transport.HERMES_SESSIONS, Transport.HERMES_SERVE -> true
        Transport.CHAT_COMPLETIONS -> false
    }

    /**
     * Le serveur vers lequel les commandes du plugin partent : l'actif quand
     * c'est un Hermes, sinon le premier Hermes de `servers`, sinon l'actif
     * (rien de mieux n'existe — l'appel échouera comme avant, au grand jour).
     */
    fun resolve(active: ServerConfig, servers: List<ServerConfig>): ServerConfig {
        if (isHermes(active.transport)) return active
        return servers.firstOrNull { isHermes(it.transport) } ?: active
    }

    /** Le plugin peut-il être joint du tout : un Hermes est-il à portée ? */
    fun canAskPlugin(active: ServerConfig, servers: List<ServerConfig>): Boolean =
        isHermes(active.transport) || servers.any { isHermes(it.transport) }
}
