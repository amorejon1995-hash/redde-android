package com.onyx.app.desktop

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onyx.app.data.model.serve.CronJob
import com.onyx.app.data.model.serve.FileEntry
import com.onyx.app.data.model.serve.GatewayStatus
import com.onyx.app.data.model.serve.KanbanStatus
import com.onyx.app.data.model.serve.McpServer
import com.onyx.app.data.model.serve.relativeLabel
import com.onyx.app.data.net.KanbanBoard
import com.onyx.app.data.net.SessionSummary
import kotlinx.coroutines.launch

/**
 * Superficies del Dashboard de la 1.0 (mapa §2 «El agente entero»): sesiones con
 * búsqueda y acciones, Kanban, trabajos programados, Tools/Skills, archivos del
 * servidor (la memoria y el contexto del agente viven en el home del perfil) y
 * servidor (estado del gateway, MCP y logs). Todas cargan con el patrón de R1 del
 * error #1: cargando con fin, error visible y botón Reintentar — nunca un giro eterno.
 */

@Composable
fun <T> SurfacePane(
    title: String,
    load: suspend () -> T,
    content: @Composable (T, () -> Unit) -> Unit,
) {
    var data by remember { mutableStateOf<T?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }

    LaunchedEffect(retry) {
        loading = true
        error = null
        runCatching { load() }
            .onSuccess { data = it }
            .onFailure { error = it.message ?: it.toString() }
        loading = false
    }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { retry++ }, enabled = !loading) { Text("Recargar") }
        }
        Spacer(Modifier.height(8.dp))
        when {
            loading && data == null -> Text("Cargando…")
            error != null && data == null -> Column {
                Text("No se pudo cargar: $error", color = Color(0xFFB00020))
                Spacer(Modifier.height(6.dp))
                Button(onClick = { retry++ }) { Text("Reintentar") }
            }
            data != null -> {
                if (error != null) {
                    Text("Última recarga falló: $error", color = Color(0xFFB00020),
                        style = MaterialTheme.typography.bodySmall)
                }
                content(data!!) { retry++ }
            }
        }
    }
}

@Composable
private fun ActionError(text: String?) {
    if (!text.isNullOrBlank()) {
        Text(text, color = Color(0xFFB00020), style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 4.dp))
    }
}

// --- Sesiones -----------------------------------------------------------------

@Composable
fun SessionsPage(gateway: DashboardGateway, onOpenSession: (SessionSummary) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<SessionSummary?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<SessionSummary?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }

    SurfacePane(title = "Sesiones del servidor", load = { gateway.sessions(200) }) { sessions, reload ->
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            label = { Text("Buscar en sesiones") },
            modifier = Modifier.fillMaxWidth(),
        )
        ActionError(actionError)
        val filtered = sessions.filter {
            query.isBlank() || it.displayTitle.contains(query, ignoreCase = true) ||
                (it.preview?.contains(query, ignoreCase = true) == true)
        }
        Text("${filtered.size} sesiones", style = MaterialTheme.typography.bodySmall)
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(filtered) { session ->
                ContextMenuArea(items = {
                    listOf(
                        ContextMenuItem("Renombrar…") {
                            renameTarget = session
                            renameText = session.displayTitle
                        },
                        ContextMenuItem("Archivar") {
                            scope.launch {
                                runCatching { gateway.archiveSession(session.id) }
                                    .onSuccess { reload() }
                                    .onFailure { actionError = "Archivar: ${it.message}" }
                            }
                        },
                        ContextMenuItem("Borrar…") { deleteTarget = session },
                    )
                }) {
                    Column(
                        modifier = Modifier.fillMaxWidth()
                            .clickable { onOpenSession(session) }
                            .padding(vertical = 6.dp),
                    ) {
                        Text(session.displayTitle, fontWeight = FontWeight.Medium)
                        Text(
                            buildString {
                                append(session.sourceLabel)
                                session.lastActiveMillis?.let { append(" · "); append(relativeLabel(it)) }
                                session.usageLine?.let { append(" · "); append(it) }
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        session.preview?.takeIf { it.isNotBlank() }?.let {
                            Text(it.take(120), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Divider()
            }
        }

        renameTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { renameTarget = null },
                title = { Text("Renombrar sesión") },
                text = {
                    OutlinedTextField(renameText, { renameText = it }, label = { Text("Título") })
                },
                confirmButton = {
                    Button(onClick = {
                        scope.launch {
                            runCatching { gateway.renameSession(target.id, renameText.trim()) }
                                .onSuccess { renameTarget = null; reload() }
                                .onFailure { actionError = "Renombrar: ${it.message}" }
                        }
                    }) { Text("Guardar") }
                },
                dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancelar") } },
            )
        }
        deleteTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                title = { Text("Borrar sesión") },
                text = { Text("«${target.displayTitle}» saldrá del registro para todos los clientes. No se puede deshacer.") },
                confirmButton = {
                    Button(onClick = {
                        scope.launch {
                            runCatching { gateway.deleteSession(target.id) }
                                .onSuccess { deleteTarget = null; reload() }
                                .onFailure { actionError = "Borrar: ${it.message}" }
                        }
                    }) { Text("Borrar") }
                },
                dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancelar") } },
            )
        }
    }
}

// --- Kanban -------------------------------------------------------------------

@Composable
fun KanbanPage(gateway: DashboardGateway) {
    val scope = rememberCoroutineScope()
    var newTitle by remember { mutableStateOf("") }
    var actionError by remember { mutableStateOf<String?>(null) }

    SurfacePane(title = "Board (Kanban)", load = { gateway.kanban() }) { board: KanbanBoard, reload ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newTitle, onValueChange = { newTitle = it },
                label = { Text("Nueva tarjeta") },
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                val title = newTitle.trim()
                if (title.isEmpty()) return@Button
                scope.launch {
                    runCatching { gateway.createCard(title) }
                        .onSuccess { newTitle = ""; reload() }
                        .onFailure { actionError = "Crear tarjeta: ${it.message}" }
                }
            }) { Text("Añadir") }
        }
        ActionError(actionError)
        val byStatus = board.cards.groupBy { KanbanStatus.fromId(it.status) }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            for (status in KanbanStatus.entries) {
                val cards = byStatus[status].orEmpty()
                if (cards.isEmpty() && status == KanbanStatus.ARCHIVED) continue
                item(key = "h-" + status.id) {
                    Text(
                        "${status.label} (${cards.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                    )
                }
                items(cards, key = { it.id }) { card ->
                    ContextMenuArea(items = {
                        val moves = KanbanStatus.entries.filter { it != status }.map { target ->
                            ContextMenuItem("Mover a ${target.label}") {
                                scope.launch {
                                    runCatching { gateway.moveCard(card, target.id) }
                                        .onSuccess { reload() }
                                        .onFailure { actionError = "Mover: ${it.message}" }
                                }
                            }
                        }
                        moves + ContextMenuItem("Borrar tarjeta") {
                            scope.launch {
                                runCatching { gateway.deleteCard(card.id) }
                                    .onSuccess { reload() }
                                    .onFailure { actionError = "Borrar: ${it.message}" }
                            }
                        }
                    }) {
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp, horizontal = 6.dp)) {
                            Text(card.title, fontWeight = FontWeight.Medium)
                            val sub = listOfNotNull(
                                card.assignee?.let { "@$it" },
                                if (card.commentCount > 0) "${card.commentCount} comentarios" else null,
                                if (card.failed) "falló" else null,
                            ).joinToString(" · ")
                            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall)
                            card.summary?.takeIf { it.isNotBlank() }?.let {
                                Text(it.take(140), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

// --- Trabajos programados -------------------------------------------------------

@Composable
fun CronPage(gateway: DashboardGateway) {
    val scope = rememberCoroutineScope()
    var actionError by remember { mutableStateOf<String?>(null) }
    var showNew by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var schedule by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }

    SurfacePane(title = "Trabajos programados", load = { gateway.cronJobs() }) { jobs: List<CronJob>, reload ->
        Row {
            Button(onClick = { showNew = true }) { Text("Nuevo trabajo") }
        }
        ActionError(actionError)
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(jobs, key = { it.id }) { job ->
                ContextMenuArea(items = {
                    listOf(
                        if (job.paused) ContextMenuItem("Reanudar") {
                            scope.launch {
                                runCatching { gateway.cronResume(job.id) }
                                    .onSuccess { reload() }
                                    .onFailure { actionError = "Reanudar: ${it.message}" }
                            }
                        } else ContextMenuItem("Pausar") {
                            scope.launch {
                                runCatching { gateway.cronPause(job.id) }
                                    .onSuccess { reload() }
                                    .onFailure { actionError = "Pausar: ${it.message}" }
                            }
                        },
                        ContextMenuItem("Ejecutar ahora") {
                            scope.launch {
                                runCatching { gateway.cronTrigger(job.id) }
                                    .onSuccess { reload() }
                                    .onFailure { actionError = "Ejecutar: ${it.message}" }
                            }
                        },
                        ContextMenuItem("Borrar") {
                            scope.launch {
                                runCatching { gateway.cronDelete(job.id) }
                                    .onSuccess { reload() }
                                    .onFailure { actionError = "Borrar: ${it.message}" }
                            }
                        },
                    )
                }) {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Text(
                            job.displayTitle + if (job.paused) "  (pausado)" else "",
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            listOfNotNull(
                                job.schedule.takeIf { it.isNotBlank() },
                                job.nextRun?.let { "siguiente: $it" },
                                job.lastRun?.let { "última: $it" },
                                job.botName?.let { "bot: $it" },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        job.lastError?.takeIf { it.isNotBlank() }?.let {
                            Text("Error: ${it.take(140)}", color = Color(0xFFB00020),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Divider()
            }
        }

        if (showNew) {
            AlertDialog(
                onDismissRequest = { showNew = false },
                title = { Text("Nuevo trabajo programado") },
                text = {
                    Column {
                        OutlinedTextField(title, { title = it }, label = { Text("Título") },
                            modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(schedule, { schedule = it },
                            label = { Text("Horario (cron, ej. 0 9 * * *)") },
                            modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(prompt, { prompt = it }, label = { Text("Prompt") },
                            modifier = Modifier.fillMaxWidth(), minLines = 3)
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        scope.launch {
                            runCatching { gateway.cronCreate(title.trim(), schedule.trim(), prompt.trim()) }
                                .onSuccess { showNew = false; title = ""; schedule = ""; prompt = ""; reload() }
                                .onFailure { actionError = "Crear trabajo: ${it.message}" }
                        }
                    }) { Text("Crear") }
                },
                dismissButton = { TextButton(onClick = { showNew = false }) { Text("Cancelar") } },
            )
        }
    }
}

// --- Tools y Skills -------------------------------------------------------------

@Composable
fun ToolsPage(gateway: DashboardGateway) {
    val scope = rememberCoroutineScope()
    var actionError by remember { mutableStateOf<String?>(null) }
    var skillDetail by remember { mutableStateOf<Pair<String, String>?>(null) }

    SurfacePane(
        title = "Tools y Skills",
        load = { gateway.toolsets() to gateway.skills() },
    ) { (toolsets, skills), reload ->
        ActionError(actionError)
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            item { Text("Toolsets", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
            items(toolsets, key = { "ts-" + it.name }) { toolset ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                ) {
                    Checkbox(
                        checked = toolset.enabled,
                        onCheckedChange = { checked ->
                            scope.launch {
                                runCatching { gateway.toolsetToggle(toolset.name, checked) }
                                    .onSuccess { reload() }
                                    .onFailure { actionError = "Toolset ${toolset.name}: ${it.message}" }
                            }
                        },
                    )
                    Column {
                        Text(toolset.title, fontWeight = FontWeight.Medium)
                        toolset.description?.takeIf { it.isNotBlank() }?.let {
                            Text(it.take(120), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            item {
                Text("Skills (${skills.size})", style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
            }
            items(skills, key = { "sk-" + it.name }) { skill ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                        .clickable {
                            scope.launch {
                                runCatching { gateway.skillContent(skill.name) }
                                    .onSuccess { skillDetail = skill.name to it }
                                    .onFailure { actionError = "Skill ${skill.name}: ${it.message}" }
                            }
                        },
                ) {
                    Checkbox(
                        checked = skill.enabled,
                        onCheckedChange = { checked ->
                            scope.launch {
                                runCatching { gateway.skillToggle(skill.name, checked) }
                                    .onSuccess { reload() }
                                    .onFailure { actionError = "Skill ${skill.name}: ${it.message}" }
                            }
                        },
                    )
                    Column {
                        Text(skill.name, fontWeight = FontWeight.Medium)
                        val sub = listOfNotNull(
                            skill.category,
                            skill.provenance,
                            skill.description.takeIf { it.isNotBlank() }?.take(90),
                        ).joinToString(" · ")
                        if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        skillDetail?.let { (name, content) ->
            AlertDialog(
                onDismissRequest = { skillDetail = null },
                title = { Text(name) },
                text = {
                    Box(modifier = Modifier.fillMaxWidth().height(420.dp)) {
                        LazyColumn {
                            item {
                                Text(content, fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { skillDetail = null }) { Text("Cerrar") } },
            )
        }
    }
}

// --- Archivos del servidor ------------------------------------------------------

@Composable
fun FilesPage(gateway: DashboardGateway) {
    val scope = rememberCoroutineScope()
    var path by remember { mutableStateOf<String?>(null) }
    var home by remember { mutableStateOf<String?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var editor by remember { mutableStateOf<Pair<String, String>?>(null) }
    var newFolder by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        home = runCatching { gateway.filesHome() }.getOrNull()
        if (path == null) path = home
    }

    SurfacePane(
        title = "Archivos del servidor",
        load = { gateway.filesList(path) },
    ) { entries: List<FileEntry>, reload ->
        // Recargar cuando cambia la carpeta: la clave del pane es el path vía LaunchedEffect
        // del propio SurfacePane no basta; este efecto fuerza la recarga al navegar.
        LaunchedEffect(path) { reload() }
        Text(
            "Carpeta: ${path ?: home ?: "~"}",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "El home del perfil guarda la memoria y los archivos de contexto del agente.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(modifier = Modifier.padding(vertical = 4.dp)) {
            OutlinedButton(onClick = {
                val current = path ?: home
                val parent = current?.trimEnd('/')?.substringBeforeLast('/', "")
                path = if (parent.isNullOrBlank()) "/" else parent
            }) { Text("↑ Subir") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { path = home }) { Text("Home del perfil") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { newFolder = "" }) { Text("Nueva carpeta") }
        }
        ActionError(actionError)
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(entries, key = { it.path }) { entry ->
                ContextMenuArea(items = {
                    listOf(
                        ContextMenuItem("Borrar") {
                            scope.launch {
                                runCatching { gateway.fileDelete(entry) }
                                    .onSuccess { reload() }
                                    .onFailure { actionError = "Borrar: ${it.message}" }
                            }
                        },
                    )
                }) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .clickable {
                                if (entry.isDirectory) {
                                    path = entry.path
                                } else if (entry.isText) {
                                    scope.launch {
                                        runCatching { gateway.fileRead(entry.path) }
                                            .onSuccess { editor = entry.path to it }
                                            .onFailure { actionError = "Abrir ${entry.name}: ${it.message}" }
                                    }
                                }
                            }
                            .padding(vertical = 5.dp),
                    ) {
                        Text(if (entry.isDirectory) "📁 " else "📄 ",
                            style = MaterialTheme.typography.bodyMedium)
                        Column {
                            Text(entry.name, fontWeight = FontWeight.Medium)
                            if (entry.displaySize.isNotBlank()) {
                                Text(entry.displaySize, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                Divider()
            }
        }

        editor?.let { (filePath, content) ->
            var draft by remember(filePath) { mutableStateOf(content) }
            AlertDialog(
                onDismissRequest = { editor = null },
                title = { Text(filePath.substringAfterLast('/')) },
                text = {
                    OutlinedTextField(
                        value = draft, onValueChange = { draft = it },
                        modifier = Modifier.fillMaxWidth().height(420.dp),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        scope.launch {
                            runCatching { gateway.fileWrite(filePath, draft) }
                                .onSuccess { editor = null; reload() }
                                .onFailure { actionError = "Guardar: ${it.message}" }
                        }
                    }) { Text("Guardar") }
                },
                dismissButton = { TextButton(onClick = { editor = null }) { Text("Cerrar") } },
            )
        }
        newFolder?.let {
            var folderName by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { newFolder = null },
                title = { Text("Nueva carpeta") },
                text = { OutlinedTextField(folderName, { folderName = it }, label = { Text("Nombre") }) },
                confirmButton = {
                    Button(onClick = {
                        val base = (path ?: home ?: "").trimEnd('/')
                        scope.launch {
                            runCatching { gateway.folderCreate("$base/${folderName.trim()}") }
                                .onSuccess { newFolder = null; reload() }
                                .onFailure { actionError = "Crear carpeta: ${it.message}" }
                        }
                    }) { Text("Crear") }
                },
                dismissButton = { TextButton(onClick = { newFolder = null }) { Text("Cancelar") } },
            )
        }
    }
}

// --- Servidor: estado, MCP y logs -------------------------------------------------

@Composable
fun ServerPage(gateway: DashboardGateway) {
    val scope = rememberCoroutineScope()
    var actionError by remember { mutableStateOf<String?>(null) }
    var probeResult by remember { mutableStateOf<String?>(null) }
    var confirmRestart by remember { mutableStateOf(false) }
    var logFilter by remember { mutableStateOf("") }

    SurfacePane(
        title = "Servidor y gateway",
        load = { Triple(gateway.gatewayStatus(), gateway.mcpServers(), gateway.logs(300)) },
    ) { (status, mcpServers, logs), reload ->
        ActionError(actionError)
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            item {
                Column {
                    Text(
                        "Hermes ${status.versionLine}",
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        listOfNotNull(
                            status.gatewayLabel,
                            status.upFor?.let { "activo: $it" },
                            status.host,
                            status.system,
                            status.memory?.let { "memoria: $it" },
                            status.disk?.let { "disco: $it" },
                            if (status.turnsRunning > 0) "${status.turnsRunning} turnos en curso" else null,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    for (trouble in status.troubles) {
                        Text("⚠ ${trouble.label}", color = Color(0xFFB00020),
                            style = MaterialTheme.typography.bodySmall)
                    }
                    for (connection in status.connections) {
                        Text(
                            "${if (connection.isConnected) "●" else "○"} ${connection.title}: ${connection.state}" +
                                (connection.error?.let { " — $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = { confirmRestart = true }) { Text("Reiniciar gateway") }
                }
            }
            item {
                Text("Servidores MCP (${mcpServers.size})",
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 12.dp))
            }
            items(mcpServers, key = { "mcp-" + it.name }) { mcp: McpServer ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                ) {
                    Checkbox(
                        checked = mcp.enabled,
                        onCheckedChange = { checked ->
                            scope.launch {
                                runCatching { gateway.mcpToggle(mcp.name, checked) }
                                    .onSuccess { reload() }
                                    .onFailure { actionError = "MCP ${mcp.name}: ${it.message}" }
                            }
                        },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(mcp.name, fontWeight = FontWeight.Medium)
                        Text(
                            listOfNotNull(
                                mcp.transport,
                                mcp.commandLine.takeIf { it.isNotBlank() },
                                mcp.plugin?.let { "plugin: $it" },
                            ).joinToString(" · ").take(130),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    OutlinedButton(onClick = {
                        scope.launch {
                            probeResult = "Probando ${mcp.name}…"
                            runCatching { gateway.mcpTest(mcp.name) }
                                .onSuccess { probe ->
                                    probeResult = "${mcp.name}: ${probe.summary}" +
                                        (probe.error?.let { " — $it" } ?: "") +
                                        if (probe.tools.isNotEmpty()) " (${probe.tools.size} herramientas)" else ""
                                }
                                .onFailure { probeResult = "${mcp.name}: ${it.message}" }
                        }
                    }) { Text("Test") }
                }
            }
            item {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    Text("Logs del gateway", style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold)
                    probeResult?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    OutlinedTextField(
                        value = logFilter, onValueChange = { logFilter = it },
                        label = { Text("Filtrar logs") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            val visibleLogs = logs.filter {
                logFilter.isBlank() || it.text.contains(logFilter, ignoreCase = true)
            }
            items(visibleLogs) { line ->
                Text(
                    line.text,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = when (line.level.name) {
                        "ERROR" -> Color(0xFFB00020)
                        "WARNING" -> Color(0xFF9A6A00)
                        else -> Color.Unspecified
                    },
                )
            }
        }

        if (confirmRestart) {
            AlertDialog(
                onDismissRequest = { confirmRestart = false },
                title = { Text("Reiniciar gateway") },
                text = { Text("El gateway de Hermes se reinicia; las sesiones en curso se interrumpen.") },
                confirmButton = {
                    Button(onClick = {
                        confirmRestart = false
                        scope.launch {
                            runCatching { gateway.restartGateway() }
                                .onSuccess { reload() }
                                .onFailure { actionError = "Reiniciar: ${it.message}" }
                        }
                    }) { Text("Reiniciar") }
                },
                dismissButton = { TextButton(onClick = { confirmRestart = false }) { Text("Cancelar") } },
            )
        }
    }
}
