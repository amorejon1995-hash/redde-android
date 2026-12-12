package com.onyx.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onyx.app.data.local.AgentCallersStore
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.serve.BotProfile
import com.onyx.app.di.AppContainer
import com.onyx.app.push.AgentCallsSync
import com.onyx.app.ui.bots.botProfileName
import com.onyx.app.ui.design.OnyxFormSection
import com.onyx.app.ui.design.OnyxPageHeader
import com.onyx.app.ui.design.OnyxRow
import com.onyx.app.ui.design.OnyxRowDivider
import com.onyx.app.ui.design.OnyxToggleRow
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import kotlinx.coroutines.launch

/**
 * Réglages → Phone → **Calls from Agents** (Redde 1.3.118, R7).
 *
 * El interruptor maestro (« Let Agents Call Me » de la referencia), quién puede llamar
 * en la conexión activa, y « Talk While Locked ». Quién puede llamar se guarda por
 * conexión ([AgentCallersStore]) y se le dice a su Hermes con el comando `calls` del
 * plugin ([AgentCallsSync]): es el plugin quien lo hace cumplir; esta pantalla es la
 * palabra, y dice en voz alta qué fue de ella (la línea de estado bajo la lista).
 *
 * Todo dibujado en casa, como el resto de Réglages.
 */
@Composable
fun AgentCallsScreen(
    bots: List<BotProfile>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalOnyxTheme.current
    val context = LocalContext.current
    val settings = AppContainer.settings
    val scope = rememberCoroutineScope()

    val agentCalls by settings.agentCalls.collectAsStateWithLifecycle()
    val callsWhileLocked by settings.callsWhileLocked.collectAsStateWithLifecycle()
    val server = AppContainer.servers.activeServer.collectAsStateWithLifecycle().value
    val allServers = AppContainer.servers.servers.collectAsStateWithLifecycle().value
    val pairings by AppContainer.push.pairings.collectAsStateWithLifecycle()

    val store = remember { AgentCallersStore(context) }
    var callers by remember(server.id) { mutableStateOf(store.callers(server.id)) }
    var status by remember { mutableStateOf<String?>(null) }
    val pairedHere = pairings.any { it.serverId == server.id }

    /** La palabra a un Hermes, y su resultado en palabras para la línea de estado. */
    suspend fun publish(target: ServerConfig, enabled: Boolean) {
        status = when (val said = AgentCallsSync(target, store).publish(pairings, enabled)) {
            AgentCallsSync.Status.Current -> "Already told ${target.displayName}."
            AgentCallsSync.Status.Said -> "Told ${target.displayName} who may call."
            AgentCallsSync.Status.NoPairing ->
                "This phone isn't paired with ${target.displayName} for notifications, so there's no one to tell yet."
            AgentCallsSync.Status.Missing ->
                "${target.displayName} doesn't have the calls plugin (or it's too old to know calls)."
            is AgentCallsSync.Status.Failed -> "Couldn't tell ${target.displayName}: ${said.message}"
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(theme.formPageColor),
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            OnyxPageHeader(title = "Calls from Agents", onBack = onBack)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 40.dp),
        ) {
            OnyxFormSection(
                header = "Calls from Agents",
                footer = "When something can't wait, an agent you allow here rings this phone " +
                    "like a call and says its line. Off, no agent can ring it — whatever it asks.",
            ) {
                OnyxToggleRow(
                    label = "Let agents call me",
                    checked = agentCalls,
                    onCheckedChange = { value ->
                        scope.launch {
                            settings.setAgentCalls(value)
                            // The word goes to every Hermes this phone is paired with:
                            // off means «none» everywhere, not just here.
                            allServers.forEach { publish(it, value) }
                        }
                    },
                )
            }

            if (agentCalls) {
                OnyxFormSection(
                    header = "Answering",
                    footer = "On: a call you answer on a locked phone starts listening straight " +
                        "away. Off: answering asks for your unlock first, so nobody who picks " +
                        "the phone up can talk to your agent.",
                ) {
                    OnyxToggleRow(
                        label = "Talk While Locked",
                        checked = callsWhileLocked,
                        onCheckedChange = { value -> scope.launch { settings.setCallsWhileLocked(value) } },
                    )
                }

                OnyxFormSection(
                    header = "Who can call — ${server.displayName}",
                    footer = when {
                        !pairedHere ->
                            "This phone isn't paired with ${server.displayName} for notifications " +
                                "yet: pair it under Settings → Notifications, then say who may call."
                        bots.isEmpty() ->
                            "No bots on this connection yet."
                        else ->
                            "Your Hermes keeps this list and enforces it: an agent who isn't " +
                                "here can't ring this phone, whatever it asks."
                    },
                ) {
                    if (bots.isEmpty()) {
                        OnyxRow {
                            BasicText(
                                text = "No bots yet",
                                style = theme.body.copy(color = theme.secondaryText),
                            )
                        }
                    }
                    bots.forEachIndexed { index, bot ->
                        if (index > 0) OnyxRowDivider()
                        val profile = botProfileName(bot)
                        OnyxToggleRow(
                            label = bot.label(server.displayName),
                            checked = profile in callers,
                            onCheckedChange = { allowed ->
                                val next = if (allowed) callers + profile else callers - profile
                                callers = next
                                store.setCallers(server.id, next)
                                scope.launch { publish(server, enabled = true) }
                            },
                        )
                    }
                }

                status?.let { line ->
                    BasicText(
                        text = line,
                        localize = false,
                        style = theme.footnote.copy(color = theme.secondaryText),
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 7.dp),
                    )
                }
            }
        }
    }
}
