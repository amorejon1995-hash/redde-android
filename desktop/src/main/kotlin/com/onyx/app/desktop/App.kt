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
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.io.File
import java.util.Properties
import java.util.UUID

/** Ganchos que el MenuBar de la ventana invoca sobre el estado de la app. */
object AppCommands {
    var newConversation: () -> Unit = {}
    var stop: () -> Unit = {}
    var openSettings: () -> Unit = {}
}

/** Ajustes locales mínimos de R0 (hoy: solo si Enter envía). */
class AppSettings(private val dir: File = ServerStore.defaultDir()) {
    private val file = File(dir, "settings.properties")
    var enterToSend: Boolean = true
        set(value) {
            field = value
            runCatching {
                dir.mkdirs()
                val props = Properties()
                props.setProperty("enterToSend", value.toString())
                file.outputStream().use { props.store(it, "redde-linux") }
            }
        }

    init {
        runCatching {
            if (file.isFile) {
                val props = Properties()
                file.inputStream().use { props.load(it) }
                enterToSend = props.getProperty("enterToSend", "true").toBoolean()
            }
        }
    }
}

private class ThreadState(val conversation: UiConversation) {
    val messages = mutableStateListOf<UiMessage>()
}

@Composable
fun AppRoot(onOpenSettings: () -> Unit) {
    val store = remember { ServerStore() }
    val settings = remember { AppSettings() }
    val scope = rememberCoroutineScope()

    var servers by remember { mutableStateOf(store.servers) }
    var active by remember { mutableStateOf(store.active) }
    var status by remember { mutableStateOf("") }
    var conversations by remember { mutableStateOf<List<UiConversation>>(emptyList()) }
    val threads = remember { mutableMapOf<String, ThreadState>() }
    var openThreadId by remember { mutableStateOf<String?>(null) }
    var input by remember { mutableStateOf("") }
    var streaming by remember { mutableStateOf(false) }
    var streamJob by remember { mutableStateOf<Job?>(null) }
    var enterToSend by remember { mutableStateOf(settings.enterToSend) }

    val openThread: ThreadState? = openThreadId?.let { threads[it] }

    fun chatClientFor(server: StoredServer): ApiChatClient? {
        val key = when (server.kind) {
            ServerKind.API -> store.secretFor(server.id)
            ServerKind.DASHBOARD -> store.secretFor(server.id + ":api")
        }
        if (key.isEmpty()) return null
        return ApiChatClient(server, key)
    }

    fun refreshConversations() {
        val server = active ?: run {
            conversations = emptyList()
            return
        }
        if (server.kind == ServerKind.DASHBOARD) {
            scope.launch {
                status = "Cargando conversaciones…"
                val client = DashboardClient(server, store.secretFor(server.id))
                val list = runCatching { client.conversations() }.getOrElse {
                    status = "No se pudo leer la lista: ${it.message}"
                    emptyList()
                }
                conversations = list
                if (list.isNotEmpty()) status = ""
            }
        } else {
            conversations = threads.values.map { it.conversation }.toList()
        }
    }

    fun newConversation() {
        val server = active ?: run {
            status = "Añade primero un servidor (Settings, Ctrl+,)."
            return
        }
        val id = "local-" + UUID.randomUUID().toString().take(8)
        val thread = ThreadState(UiConversation(id = id, title = "New conversation"))
        threads[id] = thread
        openThreadId = id
        if (server.kind == ServerKind.API) refreshConversations()
        status = ""
    }

    fun stopStreaming() {
        streamJob?.cancel()
        streamJob = null
        streaming = false
    }

    fun send() {
        val server = active ?: run { status = "Sin servidor activo."; return }
        val thread = openThread ?: run { status = "Abre o crea una conversación."; return }
        val text = input.trim()
        if (text.isEmpty() || streaming) return
        val client = chatClientFor(server) ?: run {
            status = if (server.kind == ServerKind.DASHBOARD)
                "Esta entrada Dashboard no tiene clave API guardada: en R0 el chat va por el transporte API (añádela en Settings)."
            else "Este servidor no tiene clave API guardada."
            return
        }
        input = ""
        thread.messages += UiMessage("user", text)
        val assistant = UiMessage("assistant", "")
        thread.messages += assistant
        val index = thread.messages.lastIndex
        streaming = true
        streamJob = scope.launch {
            val built = StringBuilder()
            try {
                client.streamReply(thread.messages.dropLast(1)).collect { delta ->
                    built.append(delta)
                    thread.messages[index] = UiMessage("assistant", built.toString())
                }
                if (built.isBlank()) status = "El servidor no devolvió texto."
            } catch (error: Exception) {
                if (built.isBlank()) thread.messages[index] =
                    UiMessage("assistant", "(sin respuesta: ${error.message ?: "error"})")
                status = "Error: ${error.message}"
            } finally {
                streaming = false
                streamJob = null
            }
        }
    }

    LaunchedEffect(active?.id) { refreshConversations() }
    LaunchedEffect(Unit) {
        AppCommands.newConversation = { newConversation() }
        AppCommands.stop = { stopStreaming() }
        AppCommands.openSettings = onOpenSettings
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
                                // Paridad Mac (§1 del mapa): Remove en el menú de la fila,
                                // para cualquier servidor menos el que está en uso.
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
                    Spacer(Modifier.height(12.dp))
                    Text("Conversations", style = MaterialTheme.typography.titleSmall)
                    Button(onClick = { newConversation() }, modifier = Modifier.padding(vertical = 6.dp)) {
                        Text("New Conversation")
                    }
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(conversations) { conversation ->
                            val isOpen = conversation.id == openThreadId
                            Column(
                                modifier = Modifier.fillMaxWidth()
                                    .background(if (isOpen) Color(0x22000000) else Color.Transparent)
                                    .clickable {
                                        val serverNow = active
                                        if (serverNow?.kind == ServerKind.DASHBOARD &&
                                            !conversation.id.startsWith("local-")
                                        ) {
                                            scope.launch {
                                                status = "Abriendo…"
                                                val client = DashboardClient(serverNow, store.secretFor(serverNow.id))
                                                val history = runCatching { client.messages(conversation.id) }
                                                    .getOrDefault(emptyList())
                                                val thread = threads.getOrPut(conversation.id) { ThreadState(conversation) }
                                                thread.messages.clear()
                                                thread.messages.addAll(history)
                                                openThreadId = conversation.id
                                                status = ""
                                            }
                                        } else {
                                            if (!threads.containsKey(conversation.id)) {
                                                threads[conversation.id] = ThreadState(conversation)
                                            }
                                            openThreadId = conversation.id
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

                Divider(modifier = Modifier.width(1.dp).fillMaxHeight())

                // --- Chat -------------------------------------------------------------
                Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                    Text(
                        text = openThread?.conversation?.title ?: "Redde",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = active?.let { "${it.name} · ${it.baseUrl}" } ?: "Sin servidor",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    val thread = openThread
                    if (thread == null) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("Crea una conversación (Ctrl+N) o abre una de la lista.")
                        }
                    } else {
                        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            items(thread.messages) { message ->
                                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Text(
                                        text = if (message.role.equals("user", true)) "You" else "Hermes",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    if (message.role.equals("user", true)) {
                                        Text(message.text, style = MaterialTheme.typography.bodyMedium)
                                    } else {
                                        MarkdownText(message.text)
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
                            onValueChange = { input = it },
                            modifier = Modifier.weight(1f).onPreviewKeyEvent { event ->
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
                            },
                        )
                        Text("Enter para enviar", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/** Ventana de ajustes de R0: alta y gestión de servidores (640×760 como la de Mac). */
@Composable
fun SettingsContent(onChanged: () -> Unit) {
    val store = remember { ServerStore() }
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(ServerKind.API) }
    var baseUrl by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var apiKeyExtra by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var servers by remember { mutableStateOf(store.servers) }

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
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                )
            }
        }
        Divider(modifier = Modifier.padding(vertical = 10.dp))
        Text("Add server", style = MaterialTheme.typography.titleSmall)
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
            label = { Text(if (kind == ServerKind.API) "API key" else "Dashboard password") },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        if (kind == ServerKind.DASHBOARD) {
            OutlinedTextField(
                apiKeyExtra, { apiKeyExtra = it },
                label = { Text("API key (opcional, para chatear por /v1 en la misma dirección)") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(10.dp))
        Button(onClick = {
            if (baseUrl.isBlank()) {
                note = "La dirección es obligatoria."
                return@Button
            }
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
            servers = store.servers
            note = "Servidor guardado (secreto en el llavero o cifrado, nunca en claro)."
            name = ""; baseUrl = ""; username = ""; model = ""; secret = ""; apiKeyExtra = ""
            onChanged()
        }) { Text("Add server") }
        if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall)
    }
}
