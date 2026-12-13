package com.onyx.app.desktop

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.onyx.app.data.net.SessionSummary
import com.onyx.app.data.net.TransportError
import com.onyx.app.data.net.TurnEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Properties
import java.util.UUID
import javax.swing.JFileChooser

/** Versión visible de la app (la marca de la compilación única). */
const val APP_VERSION = "1.0.0"

/** Ganchos que el MenuBar de la ventana invoca sobre el estado de la app. */
object AppCommands {
    var newConversation: () -> Unit = {}
    var newIncognito: () -> Unit = {}
    var exportMarkdown: () -> Unit = {}
    var findInConversation: () -> Unit = {}
    var focusComposer: () -> Unit = {}
    var chooseModel: () -> Unit = {}
    var sessionDetails: () -> Unit = {}
    var stop: () -> Unit = {}
    var openSettings: () -> Unit = {}
    var zoomIn: () -> Unit = {}
    var zoomOut: () -> Unit = {}
    var zoomReset: () -> Unit = {}
}

/** Pasos de zoom de texto de la app de Mac (`Mac/TextZoom.swift`). */
val TEXT_ZOOM_STEPS = listOf(0.8f, 0.9f, 1f, 1.1f, 1.2f, 1.35f, 1.5f, 1.75f, 2f)

/** Ajustes locales de la app de escritorio (fichero propio, sin secretos). */
class AppSettings(private val dir: File = ServerStore.defaultDir()) {
    private val file = File(dir, "settings.properties")

    var enterToSend: Boolean = true
    var notifyOnFinish: Boolean = true
    var zoomIndex: Int = 2 // 1.0 en TEXT_ZOOM_STEPS

    init {
        runCatching {
            if (file.isFile) {
                val props = Properties()
                file.inputStream().use { props.load(it) }
                enterToSend = props.getProperty("enterToSend", "true").toBoolean()
                notifyOnFinish = props.getProperty("notifyOnFinish", "true").toBoolean()
                zoomIndex = props.getProperty("zoomIndex", "2").toIntOrNull()
                    ?.coerceIn(TEXT_ZOOM_STEPS.indices) ?: 2
            }
        }
    }

    fun save() {
        runCatching {
            dir.mkdirs()
            val props = Properties()
            props.setProperty("enterToSend", enterToSend.toString())
            props.setProperty("notifyOnFinish", notifyOnFinish.toString())
            props.setProperty("zoomIndex", zoomIndex.toString())
            file.outputStream().use { props.store(it, "redde-linux") }
        }
    }
}

/** Páginas de la ventana principal (sidebar del Dashboard, mapa §2). */
enum class Page(val label: String) {
    Chat("Chat"),
    Sessions("Sesiones"),
    Board("Board"),
    Scheduled("Programados"),
    Tools("Tools y Skills"),
    Files("Archivos"),
    Server("Servidor"),
}

private class ThreadState(val conversation: UiConversation) {
    val messages = mutableStateListOf<UiMessage>()
    var serverSessionId: String? = null
    var modelOverride: String? = null
    var incognito: Boolean = false
    var summary: SessionSummary? = null
}

private fun friendlyError(error: Throwable): String = when {
    error is TransportError.Http && error.status == 401 ->
        "Credenciales rechazadas por el Dashboard (401). Revisa usuario y contraseña en Settings (Ctrl+,)."
    error is TransportError.Http ->
        "El servidor respondió HTTP ${error.status}."
    else -> error.message ?: error.toString()
}

@Composable
fun AppRoot(
    store: ServerStore,
    settings: AppSettings,
    serversVersion: Int,
    onOpenSettings: () -> Unit,
    windowFocused: () -> Boolean,
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var servers by remember { mutableStateOf(store.servers) }
    var active by remember { mutableStateOf(store.active) }
    var page by remember { mutableStateOf(Page.Chat) }
    var status by remember { mutableStateOf("") }

    // Lista de conversaciones del Dashboard, con su estado de carga y su error
    // (error #1: nada de «Cargando…» infinito — error visible y Reintentar).
    var conversations by remember { mutableStateOf<List<UiConversation>>(emptyList()) }
    var listLoading by remember { mutableStateOf(false) }
    var listError by remember { mutableStateOf<String?>(null) }

    val threads = remember { mutableMapOf<String, ThreadState>() }
    var openThreadId by remember { mutableStateOf<String?>(null) }
    val drafts = remember { mutableStateMapOf<String, String>() }
    var input by remember { mutableStateOf("") }
    var streaming by remember { mutableStateOf(false) }
    var streamJob by remember { mutableStateOf<Job?>(null) }
    var enterToSend by remember { mutableStateOf(settings.enterToSend) }
    var notifyOnFinish by remember { mutableStateOf(settings.notifyOnFinish) }

    var findOpen by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var showModelDialog by remember { mutableStateOf(false) }
    var showDetailsDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<UiConversation?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<UiConversation?>(null) }

    val composerFocus = remember { FocusRequester() }
    val listState = rememberLazyListState()

    val openThread: ThreadState? = openThreadId?.let { threads[it] }

    fun gatewayFor(server: StoredServer): DashboardGateway? {
        if (server.kind != ServerKind.DASHBOARD) return null
        return DashboardGateway(
            server = server,
            password = store.secretFor(server.id),
            apiKey = store.secretFor(server.id + ":api"),
        )
    }

    fun apiClientFor(server: StoredServer, conversationKey: String): ApiChatClient? {
        val key = when (server.kind) {
            ServerKind.API -> store.secretFor(server.id)
            ServerKind.DASHBOARD -> store.secretFor(server.id + ":api")
        }
        if (key.isEmpty()) return null
        return ApiChatClient(server, key, conversationKey)
    }

    fun refreshConversations() {
        val server = active ?: run {
            conversations = emptyList()
            listError = null
            return
        }
        if (server.kind != ServerKind.DASHBOARD) {
            conversations = threads.values.map { it.conversation }.toList()
            listError = null
            return
        }
        val gateway = gatewayFor(server) ?: return
        listLoading = true
        listError = null
        scope.launch {
            runCatching { gateway.sessions(100) }
                .onSuccess { summaries ->
                    conversations = summaries.map { summary ->
                        UiConversation(summary.id, summary.displayTitle, summary.preview.orEmpty())
                    }
                    status = ""
                }
                .onFailure { listError = friendlyError(it) }
            listLoading = false
        }
    }

    fun newConversation() {
        val server = active ?: run {
            status = "Añade primero un servidor (Settings, Ctrl+,)."
            return
        }
        val id = "local-" + UUID.randomUUID().toString().take(8)
        threads[id] = ThreadState(UiConversation(id = id, title = "New conversation"))
        openThreadId = id
        page = Page.Chat
        status = ""
        if (server.kind == ServerKind.API) refreshConversations()
    }

    fun newIncognito() {
        val server = active ?: run {
            status = "Añade primero un servidor (Settings, Ctrl+,)."
            return
        }
        if (apiClientFor(server, "incognito") == null) {
            status = "El chat de incógnito va por el transporte API y este servidor no tiene clave API guardada."
            return
        }
        val id = "incognito-" + UUID.randomUUID().toString().take(8)
        val thread = ThreadState(UiConversation(id = id, title = "Incognito chat"))
        thread.incognito = true
        threads[id] = thread
        openThreadId = id
        page = Page.Chat
        status = ""
    }

    fun stopStreaming() {
        streamJob?.cancel()
        streamJob = null
        streaming = false
    }

    fun notifyFinished() {
        if (!notifyOnFinish || windowFocused()) return
        runCatching {
            ProcessBuilder("notify-send", "Redde", "La respuesta de Hermes terminó.")
                .start()
        }
    }

    fun send() {
        val server = active ?: run { status = "Sin servidor activo."; return }
        val thread = openThread ?: run { status = "Abre o crea una conversación."; return }
        val text = input.trim()
        if (text.isEmpty() || streaming) return

        val useServeChat = server.kind == ServerKind.DASHBOARD && !thread.incognito
        val gateway = if (useServeChat) gatewayFor(server) else null
        val apiClient = if (!useServeChat) {
            apiClientFor(server, if (thread.incognito) "incognito-" + thread.conversation.id else "redde-linux-1.0")
        } else {
            null
        }
        if (useServeChat && gateway == null) {
            status = "No se pudo preparar el cliente del Dashboard."
            return
        }
        if (!useServeChat && apiClient == null) {
            status = if (server.kind == ServerKind.DASHBOARD)
                "Esta entrada Dashboard no tiene clave API guardada para el transporte API."
            else "Este servidor no tiene clave API guardada."
            return
        }

        drafts.remove(thread.conversation.id)
        input = ""
        thread.messages += UiMessage("user", text)
        thread.messages += UiMessage("assistant", "")
        val index = thread.messages.lastIndex
        streaming = true
        val history = thread.messages.dropLast(1)
        streamJob = scope.launch {
            val built = StringBuilder()
            var announcedSession: String? = null
            try {
                if (gateway != null) {
                    gateway.streamServeReply(history, thread.serverSessionId, thread.modelOverride)
                        .collect { event ->
                            when (event) {
                                is TurnEvent.TextDelta -> {
                                    built.append(event.text)
                                    thread.messages[index] = UiMessage("assistant", built.toString())
                                }
                                is TurnEvent.TextFinal -> {
                                    if (event.text.isNotBlank()) {
                                        built.clear()
                                        built.append(event.text)
                                        thread.messages[index] = UiMessage("assistant", event.text)
                                    }
                                }
                                is TurnEvent.SessionId -> announcedSession = event.id
                                is TurnEvent.Status -> if (event.isError) status = event.text
                                else -> Unit
                            }
                        }
                } else if (apiClient != null) {
                    apiClient.streamReply(history, thread.modelOverride).collect { delta ->
                        built.append(delta)
                        thread.messages[index] = UiMessage("assistant", built.toString())
                    }
                }
                if (announcedSession != null && thread.serverSessionId == null) {
                    thread.serverSessionId = announcedSession
                }
                if (built.isBlank()) {
                    thread.messages[index] = UiMessage("assistant", "(sin respuesta del servidor)")
                } else if (server.kind == ServerKind.DASHBOARD && thread.serverSessionId != null &&
                    thread.conversation.id.startsWith("local-")
                ) {
                    // La conversación local ya es una sesión del servidor: entra en la lista.
                    refreshConversations()
                }
                notifyFinished()
            } catch (error: Exception) {
                if (built.isBlank()) {
                    thread.messages[index] =
                        UiMessage("assistant", "(sin respuesta: ${friendlyError(error)})")
                }
                status = "Error: ${friendlyError(error)}"
            } finally {
                streaming = false
                streamJob = null
            }
        }
    }

    fun openDashboardSession(conversation: UiConversation, summary: SessionSummary? = null) {
        val server = active ?: return
        val gateway = gatewayFor(server) ?: return
        page = Page.Chat
        scope.launch {
            status = "Abriendo…"
            runCatching { gateway.sessionMessages(conversation.id) }
                .onSuccess { history ->
                    val thread = threads.getOrPut(conversation.id) { ThreadState(conversation) }
                    thread.messages.clear()
                    thread.messages.addAll(history)
                    thread.serverSessionId = conversation.id
                    thread.summary = summary
                    openThreadId = conversation.id
                    status = ""
                }
                .onFailure { status = "Abrir la conversación: ${friendlyError(it)}" }
        }
    }

    fun exportMarkdown() {
        val thread = openThread ?: run { status = "No hay conversación abierta."; return }
        scope.launch {
            val file = withContext(Dispatchers.Main) {
                val chooser = JFileChooser()
                chooser.selectedFile = File(
                    (thread.conversation.title.ifBlank { "redde" })
                        .replace(Regex("[^A-Za-z0-9-_ ]"), "")
                        .trim().replace(' ', '-') + ".md",
                )
                if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                    chooser.selectedFile
                } else {
                    null
                }
            } ?: return@launch
            val body = buildString {
                appendLine("# ${thread.conversation.title}")
                appendLine()
                for (message in thread.messages) {
                    appendLine("**${if (message.role.equals("user", true)) "You" else "Hermes"}:**")
                    appendLine()
                    appendLine(message.text)
                    appendLine()
                }
            }
            runCatching { withContext(Dispatchers.IO) { file.writeText(body) } }
                .onSuccess { status = "Exportado a ${file.name}" }
                .onFailure { status = "Exportar: ${it.message}" }
        }
    }

    // El error #1, arreglado: cualquier cambio de servidores (alta, edición, baja o
    // cambio de activo) en Settings llega por [serversVersion] y se aplica EN CALIENTE:
    // se relee el almacén y se relanza la carga del servidor activo sin reiniciar.
    LaunchedEffect(serversVersion) {
        servers = store.servers
        active = store.active
        refreshConversations()
    }
    LaunchedEffect(active?.id) { refreshConversations() }
    LaunchedEffect(Unit) {
        AppCommands.newConversation = { newConversation() }
        AppCommands.newIncognito = { newIncognito() }
        AppCommands.exportMarkdown = { exportMarkdown() }
        AppCommands.findInConversation = { findOpen = !findOpen }
        AppCommands.focusComposer = { runCatching { composerFocus.requestFocus() } }
        AppCommands.chooseModel = { showModelDialog = true }
        AppCommands.sessionDetails = { showDetailsDialog = true }
        AppCommands.stop = { stopStreaming() }
        AppCommands.openSettings = onOpenSettings
    }
    LaunchedEffect(openThreadId) {
        input = openThreadId?.let { drafts[it] } ?: ""
    }
    // Auto-scroll al final cuando crece el hilo abierto (streaming incluido).
    val openMessages = openThread?.messages
    LaunchedEffect(openThreadId, openMessages?.size, openMessages?.lastOrNull()?.text?.length) {
        val count = openMessages?.size ?: 0
        if (count > 0) runCatching { listState.scrollToItem(count - 1) }
    }

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Row(modifier = Modifier.fillMaxSize()) {
                // --- Sidebar (layout de Mac: sidebar + chat) -------------------------
                Column(
                    modifier = Modifier.width(300.dp).fillMaxHeight()
                        .background(Color(0x11000000)).padding(10.dp),
                ) {
                    Text("Redde", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Redde para Linux $APP_VERSION", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Text("Servers", style = MaterialTheme.typography.titleSmall)
                    for (server in servers) {
                        val isActive = server.id == active?.id
                        ContextMenuArea(items = {
                            listOf(
                                ContextMenuItem("Set active") {
                                    store.setActive(server.id)
                                    active = store.active
                                },
                                ContextMenuItem("Remove") {
                                    if (!isActive) {
                                        store.remove(server.id)
                                        servers = store.servers
                                        active = store.active
                                    }
                                },
                            )
                        }) {
                            Text(
                                text = (if (isActive) "● " else "○ ") + server.name.ifBlank { server.baseUrl },
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.fillMaxWidth()
                                    .clickable {
                                        store.setActive(server.id)
                                        active = store.active
                                    }
                                    .padding(vertical = 4.dp),
                            )
                        }
                    }
                    OutlinedButton(onClick = onOpenSettings) { Text("Add server… / Settings") }

                    if (active?.kind == ServerKind.DASHBOARD) {
                        Spacer(Modifier.height(10.dp))
                        Text("Dashboard", style = MaterialTheme.typography.titleSmall)
                        for (entry in Page.entries) {
                            Text(
                                text = entry.label,
                                fontWeight = if (page == entry) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.fillMaxWidth()
                                    .background(if (page == entry) Color(0x22000000) else Color.Transparent)
                                    .clickable { page = entry }
                                    .padding(vertical = 4.dp, horizontal = 4.dp),
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text("Conversations", style = MaterialTheme.typography.titleSmall)
                    Button(onClick = { newConversation() }, modifier = Modifier.padding(vertical = 6.dp)) {
                        Text("New Conversation")
                    }
                    when {
                        listLoading -> Text("Cargando conversaciones…", style = MaterialTheme.typography.bodySmall)
                        listError != null -> Column {
                            Text(listError!!, color = Color(0xFFB00020), style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = { refreshConversations() }) { Text("Reintentar") }
                        }
                    }
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(conversations) { conversation ->
                            val isOpen = conversation.id == openThreadId
                            ContextMenuArea(items = {
                                val items = mutableListOf<ContextMenuItem>()
                                items += ContextMenuItem("Open") {
                                    val serverNow = active
                                    if (serverNow?.kind == ServerKind.DASHBOARD &&
                                        !conversation.id.startsWith("local-") &&
                                        !conversation.id.startsWith("incognito-")
                                    ) {
                                        openDashboardSession(conversation)
                                    } else {
                                        if (!threads.containsKey(conversation.id)) {
                                            threads[conversation.id] = ThreadState(conversation)
                                        }
                                        openThreadId = conversation.id
                                        page = Page.Chat
                                    }
                                }
                                items += ContextMenuItem("Rename…") {
                                    renameTarget = conversation
                                    renameText = conversation.title
                                }
                                if (active?.kind == ServerKind.DASHBOARD &&
                                    !conversation.id.startsWith("local-")
                                ) {
                                    items += ContextMenuItem("Archive") {
                                        val gateway = gatewayFor(active!!)
                                        scope.launch {
                                            runCatching { gateway?.archiveSession(conversation.id) }
                                                .onSuccess { refreshConversations() }
                                                .onFailure { status = "Archivar: ${friendlyError(it)}" }
                                        }
                                    }
                                    items += ContextMenuItem("Delete…") { deleteTarget = conversation }
                                }
                                items
                            }) {
                                Column(
                                    modifier = Modifier.fillMaxWidth()
                                        .background(if (isOpen) Color(0x22000000) else Color.Transparent)
                                        .clickable {
                                            val serverNow = active
                                            if (serverNow?.kind == ServerKind.DASHBOARD &&
                                                !conversation.id.startsWith("local-") &&
                                                !conversation.id.startsWith("incognito-")
                                            ) {
                                                openDashboardSession(conversation)
                                            } else {
                                                if (!threads.containsKey(conversation.id)) {
                                                    threads[conversation.id] = ThreadState(conversation)
                                                }
                                                openThreadId = conversation.id
                                                page = Page.Chat
                                            }
                                        }
                                        .padding(vertical = 6.dp, horizontal = 4.dp),
                                ) {
                                    Text(conversation.title, fontWeight = if (isOpen) FontWeight.Bold else FontWeight.Normal)
                                    if (conversation.preview.isNotBlank()) {
                                        Text(conversation.preview.take(90), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }

                Divider(modifier = Modifier.width(1.dp).fillMaxHeight())

                // --- Panel principal: chat o superficie del Dashboard ----------------
                val activeServer = active
                if (activeServer?.kind == ServerKind.DASHBOARD && page != Page.Chat) {
                    val gateway = remember(activeServer.id, serversVersion) { gatewayFor(activeServer) }
                    if (gateway == null) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Sin cliente del Dashboard para este servidor.")
                        }
                    } else {
                        when (page) {
                            Page.Sessions -> SessionsPage(gateway) { summary ->
                                openDashboardSession(
                                    UiConversation(summary.id, summary.displayTitle, summary.preview.orEmpty()),
                                    summary,
                                )
                            }
                            Page.Board -> KanbanPage(gateway)
                            Page.Scheduled -> CronPage(gateway)
                            Page.Tools -> ToolsPage(gateway)
                            Page.Files -> FilesPage(gateway)
                            Page.Server -> ServerPage(gateway)
                            Page.Chat -> Unit
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                        Text(
                            text = openThread?.conversation?.title ?: "Redde",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = active?.let {
                                "${it.name} · ${it.baseUrl}" +
                                    (openThread?.modelOverride?.let { m -> " · modelo: $m" } ?: "") +
                                    (if (openThread?.incognito == true) " · incógnito" else "")
                            } ?: "Sin servidor",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(8.dp))
                        if (findOpen) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = findQuery, onValueChange = { findQuery = it },
                                    label = { Text("Buscar en la conversación") },
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                val matches = if (findQuery.isBlank()) 0 else
                                    openThread?.messages?.count { it.text.contains(findQuery, ignoreCase = true) } ?: 0
                                Text("$matches coincidencias", style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.width(8.dp))
                                OutlinedButton(onClick = {
                                    val msgs = openThread?.messages ?: return@OutlinedButton
                                    val idx = msgs.indexOfFirst {
                                        it.text.contains(findQuery, ignoreCase = true)
                                    }
                                    if (idx >= 0) scope.launch { runCatching { listState.scrollToItem(idx) } }
                                }) { Text("Ir") }
                                TextButton(onClick = { findOpen = false; findQuery = "" }) { Text("Cerrar") }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        val thread = openThread
                        if (thread == null) {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text("Crea una conversación (Ctrl+N) o abre una de la lista.")
                            }
                        } else {
                            SelectionContainer(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                                    items(thread.messages) { message ->
                                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = if (message.role.equals("user", true)) "You" else "Hermes",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                TextButton(onClick = {
                                                    clipboard.setText(AnnotatedString(message.text))
                                                }) { Text("Copiar", style = MaterialTheme.typography.labelSmall) }
                                            }
                                            if (message.role.equals("user", true)) {
                                                Text(message.text, style = MaterialTheme.typography.bodyMedium)
                                            } else {
                                                MarkdownText(message.text)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (status.isNotBlank()) {
                            Text(status, style = MaterialTheme.typography.bodySmall, color = Color(0xFFB00020))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = input,
                                onValueChange = { value ->
                                    input = value
                                    openThreadId?.let { drafts[it] = value }
                                },
                                modifier = Modifier.weight(1f)
                                    .focusRequester(composerFocus)
                                    .onPreviewKeyEvent { event ->
                                        if (enterToSend && event.type == KeyEventType.KeyUp && event.key == Key.Enter) {
                                            send()
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                placeholder = { Text("Message…") },
                                minLines = 1,
                                maxLines = 5,
                            )
                            Spacer(Modifier.width(8.dp))
                            if (streaming) {
                                Button(onClick = { stopStreaming() }) { Text("Stop") }
                            } else {
                                Button(onClick = { send() }) { Text("Send") }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = enterToSend,
                                onCheckedChange = {
                                    enterToSend = it
                                    settings.enterToSend = it
                                    settings.save()
                                },
                            )
                            Text("Enter para enviar", style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.width(12.dp))
                            Checkbox(
                                checked = notifyOnFinish,
                                onCheckedChange = {
                                    notifyOnFinish = it
                                    settings.notifyOnFinish = it
                                    settings.save()
                                },
                            )
                            Text("Avisar al terminar", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        // --- Diálogos -------------------------------------------------------------
        if (showModelDialog) {
            var models by remember { mutableStateOf<List<String>?>(null) }
            LaunchedEffect(Unit) {
                val server = active
                models = if (server != null) {
                    val client = apiClientFor(server, "models")
                    runCatching { client?.models() }.getOrNull() ?: emptyList()
                } else {
                    emptyList()
                }
            }
            AlertDialog(
                onDismissRequest = { showModelDialog = false },
                title = { Text("Choose Model") },
                text = {
                    Column {
                        Text(
                            "Modelo de esta conversación (vacío = el del servidor: " +
                                (active?.model?.ifBlank { "—" } ?: "—") + ")",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        val list = models
                        if (list == null) {
                            Text("Cargando modelos…")
                        } else if (list.isEmpty()) {
                            Text(
                                "El servidor no devolvió catálogo por /v1/models (o esta entrada no tiene clave API). " +
                                    "El modelo por defecto se cambia editando el servidor en Settings.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            LazyColumn(modifier = Modifier.height(300.dp)) {
                                items(list) { model ->
                                    Text(
                                        model,
                                        modifier = Modifier.fillMaxWidth()
                                            .clickable {
                                                openThread?.modelOverride = model
                                                showModelDialog = false
                                                status = "Modelo de la conversación: $model"
                                            }
                                            .padding(vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        openThread?.modelOverride = null
                        showModelDialog = false
                    }) { Text("Usar el del servidor") }
                },
                dismissButton = { TextButton(onClick = { showModelDialog = false }) { Text("Cerrar") } },
            )
        }

        if (showDetailsDialog) {
            val thread = openThread
            AlertDialog(
                onDismissRequest = { showDetailsDialog = false },
                title = { Text("Session Details") },
                text = {
                    Column {
                        if (thread == null) {
                            Text("No hay conversación abierta.")
                        } else {
                            Text("Título: ${thread.conversation.title}")
                            Text("ID local: ${thread.conversation.id}")
                            thread.serverSessionId?.let { Text("Sesión del servidor: $it") }
                            Text("Mensajes: ${thread.messages.size}")
                            Text("Modelo: ${thread.modelOverride ?: active?.model?.ifBlank { "(el del servidor)" } ?: "—"}")
                            thread.summary?.let { summary ->
                                Text("Origen: ${summary.sourceLabel}")
                                summary.usageLine?.let { Text("Uso: $it") }
                                summary.cwd?.let { Text("Carpeta: $it") }
                            }
                            if (thread.incognito) Text("Incógnito: el hilo no se guarda en la lista.")
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showDetailsDialog = false }) { Text("Cerrar") } },
            )
        }

        renameTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { renameTarget = null },
                title = { Text("Renombrar conversación") },
                text = { OutlinedTextField(renameText, { renameText = it }, label = { Text("Título") }) },
                confirmButton = {
                    Button(onClick = {
                        val server = active
                        val newTitle = renameText.trim()
                        if (server?.kind == ServerKind.DASHBOARD &&
                            !target.id.startsWith("local-") && !target.id.startsWith("incognito-")
                        ) {
                            val gateway = gatewayFor(server)
                            scope.launch {
                                runCatching { gateway?.renameSession(target.id, newTitle) }
                                    .onSuccess { renameTarget = null; refreshConversations() }
                                    .onFailure { status = "Renombrar: ${friendlyError(it)}" }
                            }
                        } else {
                            threads[target.id]?.let { old ->
                                val renamed = ThreadState(target.copy(title = newTitle))
                                renamed.messages.addAll(old.messages)
                                renamed.serverSessionId = old.serverSessionId
                                threads[target.id] = renamed
                            }
                            conversations = conversations.map {
                                if (it.id == target.id) it.copy(title = newTitle) else it
                            }
                            renameTarget = null
                        }
                    }) { Text("Guardar") }
                },
                dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancelar") } },
            )
        }

        deleteTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                title = { Text("Borrar conversación") },
                text = { Text("«${target.title}» saldrá del registro del servidor para todos los clientes. No se puede deshacer.") },
                confirmButton = {
                    Button(onClick = {
                        val server = active
                        val gateway = server?.let { gatewayFor(it) }
                        scope.launch {
                            runCatching { gateway?.deleteSession(target.id) }
                                .onSuccess {
                                    deleteTarget = null
                                    if (openThreadId == target.id) openThreadId = null
                                    threads.remove(target.id)
                                    refreshConversations()
                                }
                                .onFailure { status = "Borrar: ${friendlyError(it)}" }
                        }
                    }) { Text("Borrar") }
                },
                dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancelar") } },
            )
        }
    }
}

/**
 * Ventana de ajustes de la 1.0: servidores con alta, EDICIÓN y baja (paridad Mac),
 * y los ajustes generales (Enter para enviar, avisos, zoom). Todo cambio llama a
 * [onChanged], que la ventana principal escucha para aplicarlo en caliente (error #1).
 */
@Composable
fun SettingsContent(
    store: ServerStore,
    settings: AppSettings,
    onChanged: () -> Unit,
) {
    var servers by remember { mutableStateOf(store.servers) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(ServerKind.API) }
    var baseUrl by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var apiKeyExtra by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var enterToSend by remember { mutableStateOf(settings.enterToSend) }
    var notifyOnFinish by remember { mutableStateOf(settings.notifyOnFinish) }

    fun resetForm() {
        editingId = null
        name = ""; baseUrl = ""; username = ""; model = ""; secret = ""; apiKeyExtra = ""
        kind = ServerKind.API
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Settings — Servers", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        for (server in servers) {
            val isActive = server.id == store.active?.id
            ContextMenuArea(items = {
                listOf(
                    ContextMenuItem("Set active") {
                        store.setActive(server.id)
                        servers = store.servers
                        onChanged()
                    },
                    ContextMenuItem("Edit…") {
                        editingId = server.id
                        name = server.name
                        kind = server.kind
                        baseUrl = server.baseUrl
                        username = server.username
                        model = server.model
                        secret = ""
                        apiKeyExtra = ""
                    },
                    ContextMenuItem("Remove") {
                        if (!isActive) {
                            store.remove(server.id)
                            servers = store.servers
                            onChanged()
                        }
                    },
                )
            }) {
                Text(
                    text = "${server.name} — ${server.kind} — ${server.baseUrl}" + if (isActive) " (en uso)" else "",
                    modifier = Modifier.fillMaxWidth()
                        .clickable {
                            editingId = server.id
                            name = server.name
                            kind = server.kind
                            baseUrl = server.baseUrl
                            username = server.username
                            model = server.model
                            secret = ""
                            apiKeyExtra = ""
                        }
                        .padding(vertical = 4.dp),
                )
            }
        }
        Divider(modifier = Modifier.padding(vertical = 10.dp))
        Text(
            if (editingId != null) "Edit server" else "Add server",
            style = MaterialTheme.typography.titleSmall,
        )
        Row {
            OutlinedButton(onClick = { kind = ServerKind.API }) {
                Text(if (kind == ServerKind.API) "● API (8642)" else "○ API (8642)")
            }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { kind = ServerKind.DASHBOARD }) {
                Text(if (kind == ServerKind.DASHBOARD) "● Dashboard (9119)" else "○ Dashboard (9119)")
            }
        }
        OutlinedTextField(name, { name = it }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            baseUrl, { baseUrl = it },
            label = { Text("Address (raíz, sin /v1)") },
            modifier = Modifier.fillMaxWidth(),
        )
        if (kind == ServerKind.DASHBOARD) {
            OutlinedTextField(username, { username = it }, label = { Text("Dashboard username") }, modifier = Modifier.fillMaxWidth())
        }
        OutlinedTextField(model, { model = it }, label = { Text("Model (vacío = el del servidor)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            secret, { secret = it },
            label = {
                Text(
                    (if (kind == ServerKind.API) "API key" else "Dashboard password") +
                        if (editingId != null) " (vacío = conservar la guardada)" else "",
                )
            },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        if (kind == ServerKind.DASHBOARD) {
            OutlinedTextField(
                apiKeyExtra, { apiKeyExtra = it },
                label = {
                    Text(
                        "API key (opcional, para chatear por /v1 en la misma dirección)" +
                            if (editingId != null) " (vacío = conservar)" else "",
                    )
                },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row {
            Button(onClick = {
                if (baseUrl.isBlank()) {
                    note = "La dirección es obligatoria."
                    return@Button
                }
                val editing = editingId
                if (editing != null) {
                    val updated = StoredServer(
                        id = editing,
                        name = name.ifBlank { baseUrl },
                        kind = kind,
                        baseUrl = baseUrl.trim(),
                        username = username.trim(),
                        model = model.trim(),
                    )
                    store.update(updated, secret.ifEmpty { null })
                    if (kind == ServerKind.DASHBOARD && apiKeyExtra.isNotEmpty()) {
                        store.putSecret(editing + ":api", apiKeyExtra)
                    }
                    note = "Servidor actualizado y aplicado en caliente."
                } else {
                    val server = StoredServer(
                        name = name.ifBlank { baseUrl },
                        kind = kind,
                        baseUrl = baseUrl.trim(),
                        username = username.trim(),
                        model = model.trim(),
                    )
                    store.add(server, secret)
                    if (kind == ServerKind.DASHBOARD && apiKeyExtra.isNotEmpty()) {
                        store.putSecret(server.id + ":api", apiKeyExtra)
                    }
                    note = "Servidor guardado (secreto en el llavero o cifrado, nunca en claro)."
                }
                servers = store.servers
                resetForm()
                onChanged()
            }) { Text(if (editingId != null) "Save changes" else "Add server") }
            if (editingId != null) {
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { resetForm() }) { Text("Cancel edit") }
            }
        }
        if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall)

        Divider(modifier = Modifier.padding(vertical = 12.dp))
        Text("General", style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = enterToSend,
                onCheckedChange = {
                    enterToSend = it
                    settings.enterToSend = it
                    settings.save()
                    onChanged()
                },
            )
            Text("Enter para enviar", style = MaterialTheme.typography.bodySmall)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = notifyOnFinish,
                onCheckedChange = {
                    notifyOnFinish = it
                    settings.notifyOnFinish = it
                    settings.save()
                    onChanged()
                },
            )
            Text("Notificación de escritorio cuando una respuesta termina sin foco", style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "Zoom de texto: menú View (Ctrl+0 / Ctrl+= / Ctrl+−), pasos de la app de Mac.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
