package com.onyx.app.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import java.awt.Dimension
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener

/**
 * Entrada de Redde para Linux (1.0, compilación única).
 *
 * Modos sin GUI (pruebas y aprovisionamiento, nunca imprimen secretos):
 * - `--seed-api <nombre> <baseUrl> <modelo>`: alta de un servidor API; la clave se lee
 *   del entorno `REDDE_SEED_SECRET`.
 * - `--seed-dashboard <nombre> <baseUrl> <usuario>`: alta Dashboard; la contraseña va en
 *   `REDDE_SEED_SECRET` y la clave API opcional en `REDDE_SEED_APIKEY`.
 * - `--selftest-chat [prompt]`: manda un mensaje al servidor activo por el transporte
 *   API, imprime la respuesta en streaming y termina con `SELFTEST_OK chars=N`.
 * - `--selftest-serve-chat [prompt]`: lo mismo por el chat del Dashboard (WebSocket),
 *   en una sesión nueva del servidor.
 * - `--selftest-surfaces`: contra el servidor Dashboard activo: login, sesiones,
 *   kanban, cron, skills, toolsets, gateway, logs y archivos; una línea por superficie.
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
            val prompt = args.getOrNull(1) ?: "Di exactamente: REDDE-LINUX-1.0-OK"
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
        args.firstOrNull() == "--selftest-serve-chat" -> {
            val prompt = args.getOrNull(1) ?: "Di exactamente: REDDE-LINUX-1.0-SERVE-OK"
            val store = ServerStore()
            val server = store.active ?: run {
                println("SELFTEST_FAIL sin servidor activo")
                return
            }
            if (server.kind != ServerKind.DASHBOARD) {
                println("SELFTEST_FAIL el servidor activo no es Dashboard")
                return
            }
            val gateway = DashboardGateway(server, store.secretFor(server.id), store.secretFor(server.id + ":api"))
            val total = StringBuilder()
            var sessionId: String? = null
            runBlocking {
                gateway.streamServeReply(listOf(UiMessage("user", prompt)), null).collect { event ->
                    when (event) {
                        is com.onyx.app.data.net.TurnEvent.TextDelta -> {
                            total.append(event.text)
                            print(event.text)
                            System.out.flush()
                        }
                        is com.onyx.app.data.net.TurnEvent.TextFinal -> {
                            if (event.text.isNotBlank() && total.isEmpty()) {
                                total.append(event.text)
                                print(event.text)
                                System.out.flush()
                            }
                        }
                        is com.onyx.app.data.net.TurnEvent.SessionId -> sessionId = event.id
                        else -> Unit
                    }
                }
            }
            println()
            println("SELFTEST_OK chars=${total.length} session=${sessionId ?: "-"}")
            return
        }
        args.firstOrNull() == "--selftest-messages" -> {
            val store = ServerStore()
            val server = store.active ?: run {
                println("MESSAGES_FAIL sin servidor activo")
                return
            }
            if (server.kind != ServerKind.DASHBOARD) {
                println("MESSAGES_FAIL el servidor activo no es Dashboard")
                return
            }
            val gateway = DashboardGateway(server, store.secretFor(server.id), store.secretFor(server.id + ":api"))
            runBlocking {
                val sessions = gateway.sessions(30)
                // La primera sesión con historial de verdad (la más reciente con mensajes).
                var opened: String? = null
                for (candidate in sessions) {
                    val messages = runCatching { gateway.sessionMessages(candidate.id) }.getOrNull()
                    if (!messages.isNullOrEmpty()) {
                        opened = candidate.id
                        println(
                            "MESSAGES_OK session=${candidate.id.take(24)} n=${messages.size} " +
                                "primero=${messages.first().role} ultimo=${messages.last().role}",
                        )
                        break
                    }
                }
                if (opened == null) println("MESSAGES_FAIL ninguna sesión con mensajes")
            }
            return
        }
        args.firstOrNull() == "--selftest-mutate" -> {
            val store = ServerStore()
            val server = store.active ?: run {
                println("MUTATE_FAIL sin servidor activo")
                return
            }
            if (server.kind != ServerKind.DASHBOARD) {
                println("MUTATE_FAIL el servidor activo no es Dashboard")
                return
            }
            val gateway = DashboardGateway(server, store.secretFor(server.id), store.secretFor(server.id + ":api"))
            runBlocking {
                val all = gateway.sessions(50)
                val tests = all.filter {
                    it.displayTitle.contains("REDDE-LINUX") ||
                        (it.preview?.contains("REDDE-LINUX") == true)
                }
                println("MUTATE encontradas=${tests.size}")
                for (test in tests) {
                    runCatching { gateway.renameSession(test.id, "REDDE-LINUX — borrar") }
                        .onSuccess { println("MUTATE rename OK ${test.id.take(24)}") }
                        .onFailure { println("MUTATE rename FAIL ${it.message}") }
                    runCatching { gateway.deleteSession(test.id) }
                        .onSuccess { println("MUTATE delete OK ${test.id.take(24)}") }
                        .onFailure { println("MUTATE delete FAIL ${it.message}") }
                }
            }
            return
        }
        args.firstOrNull() == "--selftest-surfaces" -> {
            val store = ServerStore()
            val server = store.active ?: run {
                println("SURFACES_FAIL sin servidor activo")
                return
            }
            if (server.kind != ServerKind.DASHBOARD) {
                println("SURFACES_FAIL el servidor activo no es Dashboard")
                return
            }
            val gateway = DashboardGateway(server, store.secretFor(server.id), store.secretFor(server.id + ":api"))
            var failures = 0
            runBlocking {
                suspend fun report(name: String, block: suspend () -> String) {
                    try {
                        println("SURFACE $name OK ${block()}")
                    } catch (error: Exception) {
                        failures++
                        println("SURFACE $name FAIL ${error.message ?: error.toString()}")
                    }
                }
                report("login") { gateway.login(); "sesion abierta" }
                report("sessions") { "n=${gateway.sessions(20).size}" }
                report("kanban") { "cards=${gateway.kanban().cards.size}" }
                report("cron") { "jobs=${gateway.cronJobs().size}" }
                report("skills") { "n=${gateway.skills().size}" }
                report("toolsets") { "n=${gateway.toolsets().size}" }
                report("gateway") { "version=${gateway.gatewayStatus().version}" }
                report("mcp") { "n=${gateway.mcpServers().size}" }
                report("logs") { "lines=${gateway.logs(50).size}" }
                report("files") {
                    val home = gateway.filesHome()
                    val entries = gateway.filesList(home).size
                    "home=$home entries=$entries"
                }
            }
            println(if (failures == 0) "SURFACES_OK" else "SURFACES_FAIL failures=$failures")
            return
        }
    }

    application {
        // UNA sola instancia del almacén y de los ajustes para las dos ventanas:
        // es la mitad del arreglo del error #1 (la otra mitad es serversVersion).
        val store = remember { ServerStore() }
        val settings = remember { AppSettings() }
        val windowState = rememberWindowState(width = 1120.dp, height = 780.dp)
        var showSettings by remember { mutableStateOf(false) }
        var serversVersion by remember { mutableStateOf(0) }
        var windowFocused by remember { mutableStateOf(true) }
        val zoomIndexState = remember { mutableStateOf(settings.zoomIndex) }
        var zoomIndex by zoomIndexState

        fun applyZoom(index: Int) {
            zoomIndex = index.coerceIn(TEXT_ZOOM_STEPS.indices)
            settings.zoomIndex = zoomIndex
            settings.save()
        }
        DisposableEffect(Unit) {
            AppCommands.zoomIn = { applyZoom(zoomIndexState.value + 1) }
            AppCommands.zoomOut = { applyZoom(zoomIndexState.value - 1) }
            AppCommands.zoomReset = { applyZoom(2) }
            onDispose { }
        }

        Window(
            onCloseRequest = ::exitApplication,
            title = "Redde",
            state = windowState,
            icon = appIcon()?.let { androidx.compose.ui.graphics.painter.BitmapPainter(it) },
        ) {
            // Mínimo de la app de Mac: 760×520 (mapa §1).
            window.minimumSize = Dimension(760, 520)
            DisposableEffect(window) {
                val listener = object : WindowFocusListener {
                    override fun windowGainedFocus(event: WindowEvent?) {
                        windowFocused = true
                    }

                    override fun windowLostFocus(event: WindowEvent?) {
                        windowFocused = false
                    }
                }
                window.addWindowFocusListener(listener)
                onDispose { window.removeWindowFocusListener(listener) }
            }
            // La tabla de menús y atajos de la app de Mac (MacCommands.swift, mapa §1),
            // con Ctrl en vez de ⌘ como manda KDE.
            MenuBar {
                Menu("File") {
                    Item(
                        "New Conversation",
                        shortcut = KeyShortcut(Key.N, ctrl = true),
                        onClick = { AppCommands.newConversation() },
                    )
                    Item(
                        "New Incognito Chat",
                        shortcut = KeyShortcut(Key.N, ctrl = true, shift = true),
                        onClick = { AppCommands.newIncognito() },
                    )
                    Item(
                        "Export as Markdown…",
                        shortcut = KeyShortcut(Key.E, ctrl = true, shift = true),
                        onClick = { AppCommands.exportMarkdown() },
                    )
                }
                Menu("Redde") {
                    Item(
                        "Settings…",
                        shortcut = KeyShortcut(Key.Comma, ctrl = true),
                        onClick = { showSettings = true },
                    )
                }
                Menu("Edit") {
                    Item(
                        "Find in Conversation",
                        shortcut = KeyShortcut(Key.F, ctrl = true),
                        onClick = { AppCommands.findInConversation() },
                    )
                }
                Menu("View") {
                    Item(
                        "Actual Size",
                        shortcut = KeyShortcut(Key.Zero, ctrl = true),
                        onClick = { AppCommands.zoomReset() },
                    )
                    Item(
                        "Zoom In",
                        shortcut = KeyShortcut(Key.Equals, ctrl = true),
                        onClick = { AppCommands.zoomIn() },
                    )
                    Item(
                        "Zoom Out",
                        shortcut = KeyShortcut(Key.Minus, ctrl = true),
                        onClick = { AppCommands.zoomOut() },
                    )
                }
                Menu("Conversation") {
                    Item(
                        "Message Field",
                        shortcut = KeyShortcut(Key.L, ctrl = true),
                        onClick = { AppCommands.focusComposer() },
                    )
                    Item(
                        "Choose Model…",
                        shortcut = KeyShortcut(Key.M, ctrl = true, shift = true),
                        onClick = { AppCommands.chooseModel() },
                    )
                    Item(
                        "Session Details",
                        shortcut = KeyShortcut(Key.I, ctrl = true),
                        onClick = { AppCommands.sessionDetails() },
                    )
                    Item(
                        "Stop Reply",
                        shortcut = KeyShortcut(Key.Period, ctrl = true),
                        onClick = { AppCommands.stop() },
                    )
                }
            }
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, TEXT_ZOOM_STEPS[zoomIndex]),
            ) {
                AppRoot(
                    store = store,
                    settings = settings,
                    serversVersion = serversVersion,
                    onOpenSettings = { showSettings = true },
                    windowFocused = { windowFocused },
                )
            }
        }

        if (showSettings) {
            val settingsState = rememberWindowState(width = 640.dp, height = 760.dp)
            Window(
                onCloseRequest = { showSettings = false },
                title = "Redde — Settings",
                state = settingsState,
                icon = appIcon()?.let { androidx.compose.ui.graphics.painter.BitmapPainter(it) },
            ) {
                SettingsContent(
                    store = store,
                    settings = settings,
                    onChanged = { serversVersion++ },
                )
            }
        }
    }
}
