package com.onyx.app.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import java.awt.Dimension

/**
 * Entrada de Redde para Linux (R0).
 *
 * Modos sin GUI (pruebas y aprovisionamiento, nunca imprimen secretos):
 * - `--seed-api <nombre> <baseUrl> <modelo>`: alta de un servidor API; la clave se lee
 *   del entorno `REDDE_SEED_SECRET`.
 * - `--seed-dashboard <nombre> <baseUrl> <usuario>`: alta Dashboard; la contraseña va en
 *   `REDDE_SEED_SECRET` y la clave API opcional en `REDDE_SEED_APIKEY`.
 * - `--selftest-chat [prompt]`: manda un mensaje al servidor activo por el transporte
 *   API, imprime la respuesta en streaming y termina con `SELFTEST_OK chars=N`.
 */
fun main(args: Array<String>) {
    when {
        args.firstOrNull() == "--seed-api" -> {
            val store = ServerStore()
            val secret = System.getenv("REDDE_SEED_SECRET").orEmpty()
            store.add(
                StoredServer(
                    name = args.getOrNull(1) ?: "Hermes",
                    kind = ServerKind.API,
                    baseUrl = args.getOrNull(2).orEmpty(),
                    model = args.getOrNull(3).orEmpty(),
                ),
                secret,
            )
            println("SEEDED_API_OK")
            return
        }
        args.firstOrNull() == "--seed-dashboard" -> {
            val store = ServerStore()
            val server = StoredServer(
                name = args.getOrNull(1) ?: "Hermes",
                kind = ServerKind.DASHBOARD,
                baseUrl = args.getOrNull(2).orEmpty(),
                username = args.getOrNull(3).orEmpty(),
            )
            store.add(server, System.getenv("REDDE_SEED_SECRET").orEmpty())
            System.getenv("REDDE_SEED_APIKEY")?.takeIf { it.isNotEmpty() }?.let {
                store.putSecret(server.id + ":api", it)
            }
            println("SEEDED_DASHBOARD_OK")
            return
        }
        args.firstOrNull() == "--selftest-chat" -> {
            val prompt = args.getOrNull(1) ?: "Di exactamente: REDDE-LINUX-R0-OK"
            val store = ServerStore()
            val server = store.active ?: run {
                println("SELFTEST_FAIL sin servidor activo")
                return
            }
            val key = when (server.kind) {
                ServerKind.API -> store.secretFor(server.id)
                ServerKind.DASHBOARD -> store.secretFor(server.id + ":api")
            }
            if (key.isEmpty()) {
                println("SELFTEST_FAIL sin clave API para el servidor activo")
                return
            }
            val client = ApiChatClient(server, key)
            val total = StringBuilder()
            runBlocking {
                client.streamReply(listOf(UiMessage("user", prompt))).collect { delta ->
                    total.append(delta)
                    print(delta)
                    System.out.flush()
                }
            }
            println()
            println("SELFTEST_OK chars=${total.length}")
            return
        }
    }

    application {
        val windowState = rememberWindowState(width = 1120.dp, height = 780.dp)
        var showSettings by remember { mutableStateOf(false) }
        var reloadToken by remember { mutableStateOf(0) }

        Window(
            onCloseRequest = ::exitApplication,
            title = "Redde",
            state = windowState,
        ) {
            // Mínimo de la app de Mac: 760×520 (mapa §1).
            window.minimumSize = Dimension(760, 520)
            // Subconjunto R0 de MacCommands (mapa §1): File→New Conversation (Ctrl+N),
            // Settings (Ctrl+,) y Conversation→Stop (Ctrl+.); en Linux, Ctrl en vez de ⌘.
            MenuBar {
                Menu("File") {
                    Item(
                        "New Conversation",
                        shortcut = KeyShortcut(Key.N, ctrl = true),
                        onClick = { AppCommands.newConversation() },
                    )
                }
                Menu("Redde") {
                    Item(
                        "Settings…",
                        shortcut = KeyShortcut(Key.Comma, ctrl = true),
                        onClick = { showSettings = true },
                    )
                }
                Menu("Conversation") {
                    Item(
                        "Stop",
                        shortcut = KeyShortcut(Key.Period, ctrl = true),
                        onClick = { AppCommands.stop() },
                    )
                }
            }
            AppRoot(onOpenSettings = { showSettings = true })
        }

        if (showSettings) {
            val settingsState = rememberWindowState(width = 640.dp, height = 760.dp)
            Window(
                onCloseRequest = { showSettings = false },
                title = "Redde — Settings",
                state = settingsState,
            ) {
                SettingsContent(onChanged = { reloadToken++ })
            }
        }
    }
}
