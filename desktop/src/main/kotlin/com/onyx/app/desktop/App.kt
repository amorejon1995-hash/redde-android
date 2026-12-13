package com.onyx.app.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyx.app.data.model.CardNote
import com.onyx.app.data.model.ReplyCard
import com.onyx.app.data.model.serve.BotProfile
import com.onyx.app.data.net.ActivityKind
import com.onyx.app.data.net.SessionSummary
import com.onyx.app.data.net.TransportError
import com.onyx.app.data.net.TurnEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.Properties
import java.util.UUID
import javax.swing.JFileChooser

/** Versión visible de la app (la compilación de diseño idéntico). */
const val APP_VERSION = "1.1.0"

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

/**
 * Las respuestas a tarjetas ya dadas en esta máquina (la clave de la tarjeta → lo
 * dicho al agente), como `CardAnswers` en Android: una tarjeta contestada se vuelve
 * a pintar contestada aunque la app se reabra.
 */
class CardAnswerStore(private val dir: File = ServerStore.defaultDir()) {
    private val file = File(dir, "card-answers.properties")
    val said = mutableMapOf<String, String>()

    init {
        runCatching {
            if (file.isFile) {
                val props = Properties()
                file.inputStream().use { props.load(it) }
                for (key in props.stringPropertyNames()) {
                    props.getProperty(key)?.let { said[key] = it }
                }
            }
        }
    }

    fun record(key: String, saidText: String) {
        said[key] = saidText
        runCatching {
            dir.mkdirs()
            val props = Properties()
            for ((k, v) in said) props.setProperty(k, v)
            file.outputStream().use { props.store(it, "redde-linux card answers") }
        }
    }
}

/** Páginas de la ventana principal (las superficies del Dashboard de la 1.0). */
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

    /** El perfil dueño del hilo (un chat de bot), cuando lo hay. */
    var profile: String? = null

    /** El nombre del agente que responde en este hilo (la etiqueta sobre la respuesta). */
    var agentLabel: String = "Hermes"
}

private fun friendlyError(error: Throwable): String = when {
    error is TransportError.Http && error.status == 401 ->
        "Credenciales rechazadas por el Dashboard (401). Revisa usuario y contraseña en Settings (Ctrl+,)."
    error is TransportError.Http ->
        "El servidor respondió HTTP ${error.status}."
    else -> error.message ?: error.toString()
}

// MARK: - El cajón: saludo, grupos de fechas, horas de fila (espejo de NewDrawer/DateGroup)

/** El saludo del cajón según la hora, palabra por palabra el de `NewDrawer.drawerHello`. */
fun drawerGreeting(now: LocalDateTime2 = LocalDateTime2.now()): String = when (now.hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    in 17..21 -> "Good evening"
    else -> "Hello, night owl"
}

/** Una fecha/hora local mínima para las funciones puras del cajón (probable sin UI). */
data class LocalDateTime2(val year: Int, val month: Int, val day: Int, val hour: Int, val minute: Int) {
    companion object {
        fun now(): LocalDateTime2 {
            val now = java.time.LocalDateTime.now()
            return LocalDateTime2(now.year, now.monthValue, now.dayOfMonth, now.hour, now.minute)
        }
    }
}

/** La línea bajo el saludo: «Tuesday, Nov 24» (el formato del cajón original). */
fun drawerDateLine(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.US))

/** Los grupos de la lista: Today / Yesterday / This week / el mes / Earlier (`DateGroup`). */
object ConversationGroups {
    fun titleFor(millis: Long?, nowMillis: Long): String {
        if (millis == null) return "Earlier"
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        return when {
            date == now -> "Today"
            date == now.minusDays(1) -> "Yesterday"
            date.isAfter(now.minusDays(7)) -> "This week"
            date.year == now.year -> date.format(DateTimeFormatter.ofPattern("MMMM", Locale.US))
            else -> date.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US))
        }
    }

    /** La hora de una fila: la hora hoy, el día de la semana esta semana, la fecha antes. */
    fun rowTime(millis: Long, nowMillis: Long): String {
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val zoned = Instant.ofEpochMilli(millis).atZone(zone)
        return when {
            date == now -> zoned.format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
            date.isAfter(now.minusDays(6)) -> zoned.format(DateTimeFormatter.ofPattern("EEE", Locale.US))
            else -> zoned.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
        }
    }

    fun <T> group(items: List<T>, nowMillis: Long, dateOf: (T) -> Long?): List<Pair<String, List<T>>> {
        val order = mutableListOf<String>()
        val buckets = mutableMapOf<String, MutableList<T>>()
        for (item in items) {
            val title = titleFor(dateOf(item), nowMillis)
            if (buckets[title] == null) order += title
            buckets.getOrPut(title) { mutableListOf() } += item
        }
        return order.map { it to buckets[it].orEmpty() }
    }
}

/** «2.4s» — la duración bajo una respuesta, en el formato compacto de la referencia. */
fun formatSeconds(seconds: Double): String {
    if (seconds < 60) {
        val text = String.format(Locale.US, "%.1f", seconds)
        return (if (text.endsWith(".0")) text.dropLast(2) else text) + "s"
    }
    val whole = seconds.toInt()
    return "${whole / 60}m ${whole % 60}s"
}

// MARK: - La raíz de la app

private class LiveTool(
    val name: String,
    val startedAt: Long,
    var endedAt: Long? = null,
    var failed: Boolean = false,
) {
    fun toUi(): UiTool = UiTool(
        name = name,
        seconds = endedAt?.let { (it - startedAt).toDouble() / 1000.0 },
        failed = failed,
    )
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
    val cardAnswers = remember { CardAnswerStore() }

    var servers by remember { mutableStateOf(store.servers) }
    var active by remember { mutableStateOf(store.active) }
    var page by remember { mutableStateOf(Page.Chat) }
    var status by remember { mutableStateOf("") }

    // El registro del Dashboard: filas con fijada/no leída/perfil, la actividad en
    // vivo (quién trabaja, quién te espera) y los perfiles del servidor (el TEAM).
    var rows by remember { mutableStateOf<List<SessionRow>>(emptyList()) }
    var activity by remember { mutableStateOf(com.onyx.app.data.net.ActivityKinds()) }
    var profiles by remember { mutableStateOf<List<BotProfile>>(emptyList()) }
    var pictures by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    var listLoading by remember { mutableStateOf(false) }
    var listError by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var showRuns by remember { mutableStateOf(false) }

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
    val isDashboard = active?.kind == ServerKind.DASHBOARD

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

    fun agentLabelFor(profile: String?): String {
        if (profile != null) {
            profiles.firstOrNull { it.name == profile }?.let { return it.label() }
        }
        profiles.firstOrNull { it.isDefault }?.let { return it.label() }
        return active?.name?.ifBlank { "Hermes" } ?: "Hermes"
    }

    fun loadPictures(list: List<BotProfile>, gateway: DashboardGateway) {
        for (profile in list) {
            if (!profile.hasPicture || pictures.containsKey(profile.name)) continue
            scope.launch {
                runCatching { gateway.botPicture(profile.name) }
                    .getOrNull()
                    ?.let { decodePicture(it) }
                    ?.let { pictures = pictures + (profile.name to it) }
            }
        }
    }

    fun refreshSidebar(quiet: Boolean = false) {
        val server = active ?: run {
            rows = emptyList()
            listError = null
            return
        }
        if (server.kind != ServerKind.DASHBOARD) {
            rows = emptyList()
            listError = null
            return
        }
        val gateway = gatewayFor(server) ?: return
        if (!quiet) {
            listLoading = true
            listError = null
        }
        scope.launch {
            runCatching {
                val newRows = gateway.sessionRows(100)
                val newActivity = runCatching { gateway.activityKinds() }.getOrNull()
                val newProfiles = runCatching { gateway.profiles() }.getOrNull()
                Triple(newRows, newActivity, newProfiles)
            }.onSuccess { (newRows, newActivity, newProfiles) ->
                rows = newRows
                if (newActivity != null) activity = newActivity
                if (newProfiles != null) {
                    profiles = newProfiles
                    loadPictures(newProfiles, gateway)
                }
            }.onFailure { if (!quiet) listError = friendlyError(it) }
            if (!quiet) listLoading = false
        }
    }

    fun newConversation() {
        val server = active ?: run {
            status = "Añade primero un servidor (Settings, Ctrl+,)."
            return
        }
        val id = "local-" + UUID.randomUUID().toString().take(8)
        val thread = ThreadState(UiConversation(id = id, title = "New conversation"))
        thread.agentLabel = agentLabelFor(null)
        threads[id] = thread
        openThreadId = id
        page = Page.Chat
        status = ""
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
        thread.agentLabel = agentLabelFor(null)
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

    /** Las tarjetas que una llamada del turno trae en sus argumentos, si las trae. */
    fun cardsFromCall(name: String, argsJson: String?): List<ReplyCard> {
        if (argsJson.isNullOrBlank()) return emptyList()
        val element = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(argsJson)
        }.getOrNull() ?: return emptyList()
        return runCatching {
            com.onyx.app.data.model.ReplyCards.cards(name, element)
        }.getOrNull().orEmpty()
    }

    /**
     * Un turno completo sobre [thread]: el mensaje del usuario ya está en el hilo y el
     * hueco de la respuesta también; aquí se recoge el flujo (texto, herramientas con
     * su línea, tarjetas) y al cerrar se asienta como en la original.
     */
    fun runTurn(thread: ThreadState, flow: Flow<TurnEvent>, gateway: DashboardGateway?) {
        val index = thread.messages.lastIndex
        val startedAt = System.currentTimeMillis()
        val liveTools = mutableListOf<LiveTool>()
        var currentCards: List<ReplyCard> = emptyList()
        var built = StringBuilder()

        fun push(durationSec: Double? = null) {
            thread.messages[index] = UiMessage(
                role = "assistant",
                text = built.toString(),
                cards = currentCards,
                tools = liveTools.map { it.toUi() },
                durationSec = durationSec,
            )
        }

        streaming = true
        streamJob = scope.launch {
            try {
                flow.collect { event ->
                    when (event) {
                        is TurnEvent.TextDelta -> {
                            built.append(event.text)
                            push()
                        }
                        is TurnEvent.TextFinal -> {
                            if (event.text.isNotBlank()) {
                                built = StringBuilder(event.text)
                                push()
                            }
                        }
                        is TurnEvent.ToolStarted -> {
                            liveTools += LiveTool(event.name, System.currentTimeMillis())
                            val cards = cardsFromCall(event.name, event.args)
                            if (cards.isNotEmpty()) currentCards = cards
                            push()
                        }
                        is TurnEvent.ToolFinished -> {
                            val tool = liveTools.lastOrNull {
                                it.endedAt == null && it.name == event.name
                            } ?: liveTools.lastOrNull { it.endedAt == null }
                            tool?.let {
                                it.endedAt = System.currentTimeMillis()
                                it.failed = event.failed
                            }
                            push()
                        }
                        is TurnEvent.SessionId -> {
                            if (thread.serverSessionId == null) thread.serverSessionId = event.id
                        }
                        is TurnEvent.Status -> if (event.isError) status = event.text
                        else -> Unit
                    }
                }
            } catch (error: Exception) {
                if (built.isBlank() && currentCards.isEmpty()) {
                    built = StringBuilder("(sin respuesta: ${friendlyError(error)})")
                }
                status = "Error: ${friendlyError(error)}"
            } finally {
                val duration = (System.currentTimeMillis() - startedAt).toDouble() / 1000.0
                // El asentado de la respuesta: la transcripción releída trae las
                // tarjetas que el flujo no trajo (el «settle» de Android).
                if (gateway != null && thread.serverSessionId != null && currentCards.isEmpty()) {
                    runCatching { gateway.settleCards(thread.serverSessionId!!) }
                        .getOrNull()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { currentCards = it }
                }
                if (built.isBlank() && currentCards.isEmpty()) {
                    built = StringBuilder("(sin respuesta del servidor)")
                }
                push(durationSec = duration)
                streaming = false
                streamJob = null
                if (gateway != null) refreshSidebar(quiet = true)
                notifyFinished()
            }
        }
    }

    /** Enviar un mensaje del usuario (lo mostrado y, si difiere, lo que va al servidor). */
    fun sendText(thread: ThreadState, shown: String, wire: String? = null) {
        val server = active ?: run { status = "Sin servidor activo."; return }
        if (streaming) return
        val useServeChat = server.kind == ServerKind.DASHBOARD && !thread.incognito
        val gateway = if (useServeChat) gatewayFor(server) else null
        val apiClient = if (!useServeChat) {
            apiClientFor(server, if (thread.incognito) "incognito-" + thread.conversation.id else "redde-linux-1.1")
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
        thread.messages += UiMessage("user", shown, wire = wire)
        thread.messages += UiMessage("assistant", "")
        val history = thread.messages.dropLast(1)
        val flow = if (gateway != null) {
            gateway.streamServeReply(history, thread.serverSessionId, thread.modelOverride)
        } else {
            apiClient!!.streamEvents(history, thread.modelOverride)
        }
        runTurn(thread, flow, gateway)
    }

    fun send() {
        val thread = openThread ?: run { status = "Abre o crea una conversación."; return }
        val text = input.trim()
        if (text.isEmpty() || streaming) return
        drafts.remove(thread.conversation.id)
        input = ""
        sendText(thread, text)
    }

    /** «Do These»: la respuesta a un plan, con las palabras exactas de la referencia. */
    fun answerPlan(card: ReplyCard.Plan, picked: Set<Int>) {
        val thread = openThread ?: return
        if (streaming) return
        val (shown, said) = PlanWords.planSend(card, picked)
        cardAnswers.record(card.answerKey, said)
        sendText(thread, shown, shown + CardNote.note(card.answerKey, said))
    }

    fun openServerSession(id: String, profile: String? = null, summary: SessionSummary? = null) {
        val server = active ?: return
        val gateway = gatewayFor(server) ?: return
        page = Page.Chat
        scope.launch {
            status = "Abriendo…"
            runCatching { gateway.sessionHistory(id, profile) }
                .onSuccess { history ->
                    val rowTitle = rows.firstOrNull { it.summary.id == id }?.summary?.displayTitle
                    val thread = threads.getOrPut(id) {
                        ThreadState(UiConversation(id, summary?.displayTitle ?: rowTitle ?: "Conversación"))
                    }
                    thread.messages.clear()
                    thread.messages.addAll(history.messages)
                    thread.serverSessionId = id
                    thread.summary = summary
                    thread.profile = profile
                    thread.agentLabel = agentLabelFor(profile ?: thread.profile)
                    for ((key, said) in history.answers) {
                        if (!cardAnswers.said.containsKey(key)) cardAnswers.record(key, said)
                    }
                    openThreadId = id
                    status = ""
                    if (rows.firstOrNull { it.summary.id == id }?.unread == true) {
                        scope.launch {
                            runCatching { gateway.markRead(id) }
                            rows = rows.map {
                                if (it.summary.id == id) it.copy(unread = false) else it
                            }
                        }
                    }
                }
                .onFailure { status = "Abrir la conversación: ${friendlyError(it)}" }
        }
    }

    fun openLocalThread(conversation: UiConversation) {
        if (!threads.containsKey(conversation.id)) {
            val thread = ThreadState(conversation)
            thread.agentLabel = agentLabelFor(null)
            threads[conversation.id] = thread
        }
        openThreadId = conversation.id
        page = Page.Chat
    }

    fun openBotChat(bot: BotProfile) {
        val chatId = bot.chatId
        if (chatId == null) {
            status = "«${bot.label()}» aún no tiene chat en el servidor."
            return
        }
        openServerSession(chatId, profile = bot.name)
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
    // cambio de activo) en Settings llega por [serversVersion] y se aplica EN CALIENTE.
    LaunchedEffect(serversVersion) {
        servers = store.servers
        active = store.active
        enterToSend = settings.enterToSend
        notifyOnFinish = settings.notifyOnFinish
        refreshSidebar()
    }
    LaunchedEffect(active?.id) { refreshSidebar() }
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
    // La actividad se mira mientras la ventana vive, como el cajón original (20 s).
    LaunchedEffect(active?.id, isDashboard) {
        if (isDashboard) {
            while (true) {
                delay(20_000)
                refreshSidebar(quiet = true)
            }
        }
    }
    val openMessages = openThread?.messages
    LaunchedEffect(openThreadId, openMessages?.size, openMessages?.lastOrNull()?.text?.length) {
        val count = openMessages?.size ?: 0
        if (count > 0) runCatching { listState.scrollToItem(count - 1) }
    }

    // Los contadores del cajón, con las fuentes de la referencia: WAITING = las
    // sesiones y los bots en NEEDS_YOU de `session.active_list`; WORKING = los bots
    // trabajando (su chat en WORKING o un worker oído hace menos de 150 s; sin
    // perfiles, las sesiones en WORKING); UNREAD = las filas que el servidor marca
    // no leídas (las de los bots cuentan por su bot, no dos veces).
    val botChatIds = profiles.mapNotNull { it.chatId }.toSet()
    val waitingCount = rows.count {
        activity.sessions[it.summary.id] == ActivityKind.NEEDS_YOU && it.summary.id !in botChatIds
    } + profiles.count { bot ->
        bot.chatId?.let { activity.sessions[it] } == ActivityKind.NEEDS_YOU
    }
    val workingCount = if (profiles.isNotEmpty()) {
        profiles.count { bot ->
            bot.chatId?.let { activity.sessions[it] } == ActivityKind.WORKING ||
                (bot.workerActiveMillis?.let {
                    System.currentTimeMillis() - it < 150_000
                } == true)
        }
    } else {
        activity.sessions.values.count { it == ActivityKind.WORKING }
    }
    val unreadCount = rows.count { it.unread && it.summary.id !in botChatIds } +
        profiles.count { bot ->
            bot.chatId?.let { cid -> rows.firstOrNull { it.summary.id == cid }?.unread } == true
        }

    val nowMillis = System.currentTimeMillis()
    val trimmedQuery = query.trim()
    val visibleRows = if (trimmedQuery.isEmpty()) rows else rows.filter { row ->
        row.summary.displayTitle.contains(trimmedQuery, ignoreCase = true) ||
            (row.summary.preview?.contains(trimmedQuery, ignoreCase = true) == true)
    }
    val pinnedRows = visibleRows.filter { it.pinned }
    val runRows = visibleRows.filter {
        !it.pinned && (it.summary.source == "cron")
    }
    val regularRows = visibleRows.filter { !it.pinned && it.summary.source != "cron" }
    val groupedRows = ConversationGroups.group(regularRows, nowMillis) {
        it.summary.lastActiveMillis
    }
    val localConversations = threads.values.map { it.conversation }.toList()

    ReddeTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = RP.Page) {
            Row(modifier = Modifier.fillMaxSize()) {
                // --- El cajón (sidebar), como el de la foto oficial -------------------
                Column(
                    modifier = Modifier.width(300.dp).fillMaxHeight()
                        .background(RP.Surface)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    // Buscador de conversaciones.
                    Row(
                        modifier = Modifier.fillMaxWidth().height(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(RP.Surface3)
                            .padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SearchIcon(RP.Text4, Modifier.size(15.dp))
                        Spacer(Modifier.width(7.dp))
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = RP.Text, fontSize = 13.5.sp),
                            cursorBrush = SolidColor(RP.Accent),
                            decorationBox = { inner ->
                                Box {
                                    if (query.isEmpty()) {
                                        Text("Search conversations", color = RP.Text5, fontSize = 13.5.sp)
                                    }
                                    inner()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (query.isNotEmpty()) {
                            Text(
                                "✕",
                                color = RP.Text4,
                                fontSize = 12.sp,
                                modifier = Modifier.clickable { query = "" }.padding(2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))

                    if (trimmedQuery.isEmpty()) {
                        // Saludo y fecha.
                        Text(
                            drawerGreeting(),
                            style = MaterialTheme.typography.headlineMedium,
                            color = RP.Text,
                        )
                        Text(
                            drawerDateLine(nowMillis),
                            color = RP.Text4,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        // El menú de perfil/servidor, bajo el saludo.
                        ContextMenuArea(items = {
                            val items = mutableListOf<ContextMenuItem>()
                            for (server in servers) {
                                val isActive = server.id == active?.id
                                items += ContextMenuItem(
                                    (if (isActive) "● " else "○ ") + "Servidor: " + server.name.ifBlank { server.baseUrl },
                                ) {
                                    store.setActive(server.id)
                                    active = store.active
                                }
                            }
                            items += ContextMenuItem("Settings…") { onOpenSettings() }
                            items
                        }) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { }
                                    .padding(horizontal = 4.dp, vertical = 3.dp),
                            ) {
                                Text("◎", color = RP.Text2, fontSize = 13.sp)
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    agentLabelFor(openThread?.profile),
                                    color = RP.Text2,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                ChevronDownIcon(RP.Text4, Modifier.size(13.dp).padding(start = 2.dp))
                            }
                        }

                        if (isDashboard) {
                            // Los tres contadores.
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth()) {
                                StatCard(waitingCount, "WAITING", RP.Warm, Modifier.weight(1f))
                                Spacer(Modifier.width(8.dp))
                                StatCard(workingCount, "WORKING", RP.Accent, Modifier.weight(1f))
                                Spacer(Modifier.width(8.dp))
                                StatCard(unreadCount, "UNREAD", RP.Text, Modifier.weight(1f))
                            }
                            // Los cuatro lugares redondos.
                            Spacer(Modifier.height(14.dp))
                            Row(modifier = Modifier.fillMaxWidth()) {
                                PlaceButton("Today", RP.Places[0], Modifier.weight(1f)) { page = Page.Chat }
                                PlaceButton("Planned", RP.Places[1], Modifier.weight(1f)) { page = Page.Scheduled }
                                PlaceButton("Board", RP.Places[2], Modifier.weight(1f)) { page = Page.Board }
                                PlaceButton("Made", RP.Places[3], Modifier.weight(1f)) { page = Page.Files }
                            }
                            // El equipo.
                            if (profiles.isNotEmpty()) {
                                Spacer(Modifier.height(14.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "TEAM",
                                        color = RP.Text4,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 1.2.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        "All ${profiles.size}",
                                        color = RP.AccentText,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clickable { page = Page.Sessions }
                                            .padding(2.dp),
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                ) {
                                    for (bot in profiles.filter { !it.isHidden }) {
                                        TeamMember(
                                            bot = bot,
                                            picture = pictures[bot.name],
                                            kind = bot.chatId?.let { activity.sessions[it] },
                                            unread = bot.chatId?.let { cid ->
                                                rows.firstOrNull { it.summary.id == cid }?.unread
                                            } == true,
                                            isOpen = openThread?.profile == bot.name,
                                            onClick = { openBotChat(bot) },
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }

                    // La lista de conversaciones.
                    when {
                        listLoading && rows.isEmpty() && isDashboard ->
                            Text("Cargando conversaciones…", color = RP.Text4, fontSize = 12.5.sp)
                        listError != null && isDashboard -> Column {
                            Text(listError!!, color = RP.Danger, fontSize = 12.5.sp)
                            Spacer(Modifier.height(4.dp))
                            OutlinedButton(onClick = { refreshSidebar() }) { Text("Reintentar") }
                        }
                    }
                    LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (isDashboard) {
                            if (pinnedRows.isNotEmpty()) {
                                item { GroupHeader("PINNED") }
                                items(pinnedRows, key = { "p" + it.summary.id }) { row ->
                                    ConversationRow(
                                        row = row,
                                        kind = activity.sessions[row.summary.id],
                                        isOpen = row.summary.id == openThreadId,
                                        nowMillis = nowMillis,
                                        onClick = {
                                            openServerSession(row.summary.id, row.profile, row.summary)
                                        },
                                        onRename = {
                                            renameTarget = UiConversation(
                                                row.summary.id, row.summary.displayTitle,
                                                row.summary.preview.orEmpty(),
                                            )
                                            renameText = row.summary.displayTitle
                                        },
                                        onTogglePin = {
                                            val gateway = active?.let { gatewayFor(it) }
                                            scope.launch {
                                                runCatching { gateway?.pinSession(row.summary.id, !row.pinned) }
                                                    .onSuccess { refreshSidebar(quiet = true) }
                                                    .onFailure { status = "Fijar: ${friendlyError(it)}" }
                                            }
                                        },
                                        onArchive = {
                                            val gateway = active?.let { gatewayFor(it) }
                                            scope.launch {
                                                runCatching { gateway?.archiveSession(row.summary.id) }
                                                    .onSuccess { refreshSidebar(quiet = true) }
                                                    .onFailure { status = "Archivar: ${friendlyError(it)}" }
                                            }
                                        },
                                        onDelete = {
                                            deleteTarget = UiConversation(
                                                row.summary.id, row.summary.displayTitle,
                                                row.summary.preview.orEmpty(),
                                            )
                                        },
                                    )
                                }
                            }
                            for ((groupTitle, groupRows) in groupedRows) {
                                item { GroupHeader(groupTitle.uppercase()) }
                                items(groupRows, key = { it.summary.id }) { row ->
                                    ConversationRow(
                                        row = row,
                                        kind = activity.sessions[row.summary.id],
                                        isOpen = row.summary.id == openThreadId,
                                        nowMillis = nowMillis,
                                        onClick = {
                                            openServerSession(row.summary.id, row.profile, row.summary)
                                        },
                                        onRename = {
                                            renameTarget = UiConversation(
                                                row.summary.id, row.summary.displayTitle,
                                                row.summary.preview.orEmpty(),
                                            )
                                            renameText = row.summary.displayTitle
                                        },
                                        onTogglePin = {
                                            val gateway = active?.let { gatewayFor(it) }
                                            scope.launch {
                                                runCatching { gateway?.pinSession(row.summary.id, true) }
                                                    .onSuccess { refreshSidebar(quiet = true) }
                                                    .onFailure { status = "Fijar: ${friendlyError(it)}" }
                                            }
                                        },
                                        onArchive = {
                                            val gateway = active?.let { gatewayFor(it) }
                                            scope.launch {
                                                runCatching { gateway?.archiveSession(row.summary.id) }
                                                    .onSuccess { refreshSidebar(quiet = true) }
                                                    .onFailure { status = "Archivar: ${friendlyError(it)}" }
                                            }
                                        },
                                        onDelete = {
                                            deleteTarget = UiConversation(
                                                row.summary.id, row.summary.displayTitle,
                                                row.summary.preview.orEmpty(),
                                            )
                                        },
                                    )
                                }
                            }
                            if (runRows.isNotEmpty()) {
                                item {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                            .clickable { showRuns = !showRuns }
                                            .padding(top = 12.dp, bottom = 4.dp),
                                    ) {
                                        GroupHeader("SCHEDULED RUNS (${runRows.size})")
                                        Spacer(Modifier.width(4.dp))
                                        if (showRuns) {
                                            ChevronDownIcon(RP.Text4, Modifier.size(12.dp))
                                        } else {
                                            ChevronRightIcon(RP.Text4, Modifier.size(12.dp))
                                        }
                                    }
                                }
                                if (showRuns) {
                                    items(runRows, key = { "r" + it.summary.id }) { row ->
                                        ConversationRow(
                                            row = row,
                                            kind = activity.sessions[row.summary.id],
                                            isOpen = row.summary.id == openThreadId,
                                            nowMillis = nowMillis,
                                            onClick = {
                                                openServerSession(row.summary.id, row.profile, row.summary)
                                            },
                                            onRename = {
                                                renameTarget = UiConversation(
                                                    row.summary.id, row.summary.displayTitle,
                                                    row.summary.preview.orEmpty(),
                                                )
                                                renameText = row.summary.displayTitle
                                            },
                                            onTogglePin = {
                                                val gateway = active?.let { gatewayFor(it) }
                                                scope.launch {
                                                    runCatching { gateway?.pinSession(row.summary.id, !row.pinned) }
                                                        .onSuccess { refreshSidebar(quiet = true) }
                                                        .onFailure { status = "Fijar: ${friendlyError(it)}" }
                                                }
                                            },
                                            onArchive = {
                                                val gateway = active?.let { gatewayFor(it) }
                                                scope.launch {
                                                    runCatching { gateway?.archiveSession(row.summary.id) }
                                                        .onSuccess { refreshSidebar(quiet = true) }
                                                        .onFailure { status = "Archivar: ${friendlyError(it)}" }
                                                }
                                            },
                                            onDelete = {
                                                deleteTarget = UiConversation(
                                                    row.summary.id, row.summary.displayTitle,
                                                    row.summary.preview.orEmpty(),
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                        } else {
                            items(localConversations, key = { it.id }) { conversation ->
                                LocalConversationRow(
                                    conversation = conversation,
                                    isOpen = conversation.id == openThreadId,
                                    onClick = { openLocalThread(conversation) },
                                    onRename = {
                                        renameTarget = conversation
                                        renameText = conversation.title
                                    },
                                )
                            }
                        }
                    }

                    // El pie del cajón: las demás superficies de la 1.0 y los ajustes.
                    if (isDashboard) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        ) {
                            FooterLink("Sesiones", page == Page.Sessions) { page = Page.Sessions }
                            FooterLink("Tools y Skills", page == Page.Tools) { page = Page.Tools }
                            FooterLink("Servidor", page == Page.Server) { page = Page.Server }
                            Spacer(Modifier.weight(1f))
                            Text("v$APP_VERSION", color = RP.Text5, fontSize = 11.sp)
                        }
                    }
                }

                Divider(
                    modifier = Modifier.width(1.dp).fillMaxHeight(),
                    color = RP.Line,
                )

                // --- El panel principal ---------------------------------------------
                val activeServer = active
                if (activeServer?.kind == ServerKind.DASHBOARD && page != Page.Chat) {
                    val gateway = remember(activeServer.id, serversVersion) { gatewayFor(activeServer) }
                    if (gateway == null) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Sin cliente del Dashboard para este servidor.", color = RP.Text4)
                        }
                    } else {
                        when (page) {
                            Page.Sessions -> SessionsPage(gateway) { summary ->
                                openServerSession(summary.id, null, summary)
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
                    ChatPane(
                        thread = openThread,
                        serverName = active?.name ?: "",
                        modelLabel = openThread?.modelOverride
                            ?: active?.model?.ifBlank { "default model" }
                            ?: "default model",
                        agentLabel = openThread?.agentLabel ?: agentLabelFor(null),
                        findOpen = findOpen,
                        findQuery = findQuery,
                        onFindQueryChange = { findQuery = it },
                        onFindClose = { findOpen = false; findQuery = "" },
                        listState = listState,
                        status = status,
                        input = input,
                        onInputChange = { value ->
                            input = value
                            openThreadId?.let { drafts[it] = value }
                        },
                        streaming = streaming,
                        enterToSend = enterToSend,
                        composerFocus = composerFocus,
                        onSend = { send() },
                        onStop = { stopStreaming() },
                        onNewConversation = { newConversation() },
                        onOpenDetails = { showDetailsDialog = true },
                        onOpenFind = { findOpen = true },
                        onExport = { exportMarkdown() },
                        onCopyMessage = { clipboard.setText(AnnotatedString(it)) },
                        onDoThese = { card, picked -> answerPlan(card, picked) },
                        answeredFor = { card ->
                            cardAnswers.said[card.answerKey]?.let { PlanWords.planPicked(it) }
                        },
                        onVoiceNotice = {
                            status = "La voz llega en otra compilación: en Linux aún no hay motor de dictado local."
                        },
                    )
                }
            }
        }

        // --- Diálogos (los de la 1.0, con el tema nuevo) ---------------------------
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
                                    .onSuccess { renameTarget = null; refreshSidebar(quiet = true) }
                                    .onFailure { status = "Renombrar: ${friendlyError(it)}" }
                            }
                        } else {
                            threads[target.id]?.let { old ->
                                val renamed = ThreadState(target.copy(title = newTitle))
                                renamed.messages.addAll(old.messages)
                                renamed.serverSessionId = old.serverSessionId
                                renamed.agentLabel = old.agentLabel
                                threads[target.id] = renamed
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
                                    refreshSidebar(quiet = true)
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

// MARK: - Piezas del cajón

@Composable
private fun StatCard(count: Int, label: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(16.dp)).background(RP.Surface3)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        Text(
            count.toString(),
            color = if (count > 0) color else RP.Text4,
            fontSize = 26.sp,
            fontWeight = FontWeight.Black,
        )
        Text(
            label,
            color = RP.Text4,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
        )
    }
}

@Composable
private fun PlaceButton(label: String, tone: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(58.dp).clip(CircleShape).background(tone),
            contentAlignment = Alignment.Center,
        ) {
            when (label) {
                "Today" -> SunIcon(RP.Page, Modifier.size(24.dp))
                "Planned" -> AlarmIcon(RP.Page, Modifier.size(24.dp))
                "Board" -> BoardIcon(RP.Page, Modifier.size(24.dp))
                else -> SparklesIcon(RP.Page, Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(label, color = RP.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TeamMember(
    bot: BotProfile,
    picture: ImageBitmap?,
    kind: ActivityKind?,
    unread: Boolean,
    isOpen: Boolean,
    onClick: () -> Unit,
) {
    val stateColor = when {
        kind == ActivityKind.NEEDS_YOU -> RP.Warm
        kind == ActivityKind.WORKING -> RP.AccentText
        unread -> RP.Text
        else -> RP.Text4
    }
    Column(
        modifier = Modifier.width(72.dp).clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = Modifier.size(58.dp)) {
            BotFaceView(
                profileName = bot.name,
                picture = picture,
                modifier = Modifier.size(58.dp).clip(CircleShape),
            )
            val ring = when {
                kind == ActivityKind.NEEDS_YOU -> RP.Warm
                unread -> RP.Accent.copy(alpha = 0.5f)
                isOpen -> RP.LineStrong
                else -> null
            }
            if (ring != null) {
                Box(
                    modifier = Modifier.size(58.dp)
                        .border(
                            if (kind == ActivityKind.NEEDS_YOU) 2.5.dp else 1.5.dp,
                            ring,
                            CircleShape,
                        ),
                )
            }
            if (kind == ActivityKind.WORKING) {
                Canvas(modifier = Modifier.size(58.dp)) {
                    drawArc(
                        color = RP.Accent,
                        startAngle = -90f,
                        sweepAngle = 360f * 0.7f,
                        useCenter = false,
                        style = Stroke(width = 2.5.dp.toPx()),
                    )
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            bot.label(),
            color = RP.Text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            when {
                kind == ActivityKind.NEEDS_YOU -> "Needs you"
                kind == ActivityKind.WORKING -> "Working"
                unread -> "Unread"
                else -> "Idle"
            },
            color = stateColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun GroupHeader(text: String) {
    Text(
        text,
        color = RP.Text5,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun FooterLink(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        color = if (selected) RP.Text else RP.Text4,
        fontSize = 12.5.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 3.dp),
    )
}

@Composable
private fun ConversationRow(
    row: SessionRow,
    kind: ActivityKind?,
    isOpen: Boolean,
    nowMillis: Long,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onTogglePin: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    val summary = row.summary
    val background = if (isOpen) RP.Surface3 else Color.Transparent
    ContextMenuArea(items = {
        listOf(
            ContextMenuItem("Renombrar…") { onRename() },
            ContextMenuItem(if (row.pinned) "Desfijar" else "Fijar") { onTogglePin() },
            ContextMenuItem("Archivar") { onArchive() },
            ContextMenuItem("Borrar…") { onDelete() },
        )
    }) {
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(background)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (row.unread) {
                    Box(
                        modifier = Modifier.size(7.dp).clip(CircleShape).background(RP.Accent),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    summary.displayTitle,
                    color = RP.Text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                if (kind == ActivityKind.WORKING) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        color = RP.AccentText,
                        strokeWidth = 1.8.dp,
                    )
                } else {
                    Text(
                        summary.lastActiveMillis?.let {
                            ConversationGroups.rowTime(it, nowMillis)
                        } ?: "",
                        color = RP.Text5,
                        fontSize = 11.5.sp,
                    )
                }
            }
            val preview = summary.preview?.takeIf { it.isNotBlank() }
            if (kind == ActivityKind.NEEDS_YOU || preview != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    if (kind == ActivityKind.NEEDS_YOU) {
                        Text(
                            "Needs you",
                            color = RP.Warm,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                .background(RP.Warm.copy(alpha = 0.15f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    if (preview != null) {
                        Text(
                            preview,
                            color = RP.Text4,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalConversationRow(
    conversation: UiConversation,
    isOpen: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
) {
    ContextMenuArea(items = {
        listOf(ContextMenuItem("Renombrar…") { onRename() })
    }) {
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(if (isOpen) RP.Surface3 else Color.Transparent)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            Text(
                conversation.title,
                color = RP.Text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (conversation.preview.isNotBlank()) {
                Text(
                    conversation.preview,
                    color = RP.Text4,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// MARK: - El chat

@Composable
private fun ChatPane(
    thread: ThreadState?,
    serverName: String,
    modelLabel: String,
    agentLabel: String,
    findOpen: Boolean,
    findQuery: String,
    onFindQueryChange: (String) -> Unit,
    onFindClose: () -> Unit,
    listState: LazyListState,
    status: String,
    input: String,
    onInputChange: (String) -> Unit,
    streaming: Boolean,
    enterToSend: Boolean,
    composerFocus: FocusRequester,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onNewConversation: () -> Unit,
    onOpenDetails: () -> Unit,
    onOpenFind: () -> Unit,
    onExport: () -> Unit,
    onCopyMessage: (String) -> Unit,
    onDoThese: (ReplyCard.Plan, Set<Int>) -> Unit,
    answeredFor: (ReplyCard) -> Set<String>?,
    onVoiceNotice: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().background(RP.Page)) {
        // Cabecera centrada: título y «perfil · modelo ⌄», con la pastilla de acciones.
        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    thread?.conversation?.title ?: "Redde",
                    color = RP.Text,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                ContextMenuArea(items = {
                    listOf(
                        ContextMenuItem("Choose Model…") { AppCommands.chooseModel() },
                        ContextMenuItem("Session Details…") { AppCommands.sessionDetails() },
                        ContextMenuItem("Find in Conversation") { AppCommands.findInConversation() },
                        ContextMenuItem("Export as Markdown…") { AppCommands.exportMarkdown() },
                    )
                }) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .clickable { AppCommands.chooseModel() }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        Text(
                            "$agentLabel · $modelLabel",
                            color = RP.Text4,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        ChevronDownIcon(RP.Text4, Modifier.size(13.dp).padding(start = 2.dp))
                    }
                }
            }
            Row(
                modifier = Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(RP.Capsule)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    ContextMenuArea(items = {
                        listOf(
                            ContextMenuItem("Choose Model…") { AppCommands.chooseModel() },
                            ContextMenuItem("Session Details…") { AppCommands.sessionDetails() },
                            ContextMenuItem("Find in Conversation") { AppCommands.findInConversation() },
                            ContextMenuItem("Export as Markdown…") { AppCommands.exportMarkdown() },
                        )
                    }) {
                        DotsIcon(RP.Text, Modifier.size(18.dp).clickable { })
                    }
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier.size(30.dp).clip(CircleShape).background(RP.Capsule)
                        .clickable { onNewConversation() },
                    contentAlignment = Alignment.Center,
                ) {
                    ComposeIcon(RP.Text, Modifier.size(16.dp))
                }
            }
        }

        if (findOpen) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                OutlinedTextField(
                    value = findQuery,
                    onValueChange = onFindQueryChange,
                    label = { Text("Buscar en la conversación") },
                    singleLine = true,
                    modifier = Modifier.width(320.dp),
                )
                Spacer(Modifier.width(8.dp))
                if (thread != null && findQuery.isNotBlank()) {
                    val hits = thread.messages.count {
                        it.text.contains(findQuery, ignoreCase = true)
                    }
                    Text("$hits coincidencia(s)", color = RP.Text4, fontSize = 12.5.sp)
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onFindClose) { Text("Cerrar") }
            }
        }

        if (status.isNotEmpty()) {
            Text(
                status,
                color = RP.AccentText,
                fontSize = 12.5.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }

        if (thread == null) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "Elige una conversación o crea una nueva",
                        color = RP.Text4,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    if (serverName.isNotBlank()) {
                        Text("Servidor: $serverName", color = RP.Text5, fontSize = 12.5.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onNewConversation,
                        colors = ButtonDefaults.buttonColors(containerColor = RP.Accent),
                    ) { Text("New conversation", color = Color.White) }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .padding(horizontal = 22.dp),
            ) {
                itemsIndexed(thread.messages, key = { index, _ -> index }) { _, message ->
                    MessageBlock(
                        message = message,
                        agentLabel = agentLabel,
                        busy = streaming,
                        onCopy = { onCopyMessage(message.text) },
                        onDoThese = onDoThese,
                        answeredFor = answeredFor,
                    )
                }
            }
        }

        ComposerBar(
            input = input,
            onInputChange = onInputChange,
            streaming = streaming,
            enterToSend = enterToSend,
            agentLabel = agentLabel,
            composerFocus = composerFocus,
            onSend = onSend,
            onStop = onStop,
            onVoiceNotice = onVoiceNotice,
        )
    }
}

@Composable
private fun MessageBlock(
    message: UiMessage,
    agentLabel: String,
    busy: Boolean,
    onCopy: () -> Unit,
    onDoThese: (ReplyCard.Plan, Set<Int>) -> Unit,
    answeredFor: (ReplyCard) -> Set<String>?,
) {
    if (message.role.equals("user", ignoreCase = true)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            Text(
                message.text,
                color = Color.White,
                fontSize = 15.sp,
                modifier = Modifier.widthIn(max = 560.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(RP.Accent)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        return
    }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(agentLabel, color = RP.Text, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(3.dp))
        if (message.tools.isNotEmpty()) {
            var expanded by remember(message) { mutableStateOf(false) }
            val totalSec = message.tools.mapNotNull { it.seconds }.sum()
            val running = message.tools.any { it.seconds == null }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 2.dp, vertical = 2.dp),
            ) {
                Text("›", color = RP.Text4, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(5.dp))
                Text(
                    if (running) {
                        "Using ${message.tools.size} tool${if (message.tools.size == 1) "" else "s"}…"
                    } else {
                        "Used ${message.tools.size} tool${if (message.tools.size == 1) "" else "s"} · ${formatSeconds(totalSec)}"
                    },
                    color = RP.Text4,
                    fontSize = 13.sp,
                )
            }
            if (expanded) {
                Column(modifier = Modifier.padding(start = 14.dp, top = 2.dp)) {
                    for (tool in message.tools) {
                        Text(
                            "• ${tool.name}" + (tool.seconds?.let { " — ${formatSeconds(it)}" } ?: " — en curso") +
                                if (tool.failed) " (falló)" else "",
                            color = RP.Text5,
                            fontSize = 12.5.sp,
                        )
                    }
                }
            }
        }
        if (message.text.isNotBlank()) {
            SelectionContainer {
                MarkdownText(message.text, Modifier.fillMaxWidth())
            }
        }
        if (message.cards.isNotEmpty()) {
            ReplyCardsView(
                cards = message.cards,
                answeredFor = answeredFor,
                busy = busy,
                onDoThese = onDoThese,
            )
        }
        if (message.durationSec != null || message.text.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                        .clickable { onCopy() }
                        .padding(4.dp),
                ) {
                    CopyIcon(RP.Text4, Modifier.size(15.dp))
                }
                if (message.durationSec != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        formatSeconds(message.durationSec),
                        color = RP.Text5,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun ComposerBar(
    input: String,
    onInputChange: (String) -> Unit,
    streaming: Boolean,
    enterToSend: Boolean,
    agentLabel: String,
    composerFocus: FocusRequester,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onVoiceNotice: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Row(
            modifier = Modifier.weight(1f)
                .clip(RoundedCornerShape(26.dp))
                .background(RP.SurfaceHigh)
                .padding(start = 6.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(30.dp).clip(CircleShape)
                    .clickable { onVoiceNotice() },
                contentAlignment = Alignment.Center,
            ) {
                PlusIcon(RP.Text2, Modifier.size(18.dp))
            }
            BasicTextField(
                value = input,
                onValueChange = onInputChange,
                textStyle = TextStyle(color = RP.Text, fontSize = 15.sp),
                cursorBrush = SolidColor(RP.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                modifier = Modifier.weight(1f)
                    .focusRequester(composerFocus)
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyUp && event.key == Key.Enter) {
                            if (enterToSend && !event.isShiftPressed) {
                                onSend()
                                true
                            } else {
                                false
                            }
                        } else {
                            false
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 7.dp),
                decorationBox = { inner ->
                    Box {
                        if (input.isEmpty()) {
                            Text(
                                "Ask $agentLabel",
                                color = RP.Text5,
                                fontSize = 15.sp,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
                            )
                        }
                        inner()
                    }
                },
            )
            Box(
                modifier = Modifier.size(30.dp).clip(CircleShape)
                    .clickable { onVoiceNotice() },
                contentAlignment = Alignment.Center,
            ) {
                MicIcon(RP.Text2, Modifier.size(17.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        val hasText = input.isNotBlank()
        Box(
            modifier = Modifier.size(38.dp).clip(CircleShape)
                .background(RP.Accent)
                .clickable {
                    when {
                        streaming -> onStop()
                        hasText -> onSend()
                        else -> onVoiceNotice()
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            when {
                streaming -> StopIcon(Color.White, Modifier.size(15.dp))
                hasText -> SendIcon(Color.White, Modifier.size(17.dp))
                else -> WaveformIcon(Color.White, Modifier.size(20.dp))
            }
        }
    }
}

// MARK: - Ajustes (la gestión completa de servidores de la 1.0, con el tema nuevo)

@Composable
fun SettingsContent(store: ServerStore, settings: AppSettings, onChanged: () -> Unit) {
    var servers by remember { mutableStateOf(store.servers) }
    var status by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(ServerKind.DASHBOARD) }
    var model by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var zoomIndex by remember { mutableStateOf(settings.zoomIndex) }
    var enterToSend by remember { mutableStateOf(settings.enterToSend) }
    var notifyOnFinish by remember { mutableStateOf(settings.notifyOnFinish) }
    val scope = rememberCoroutineScope()

    fun resetForm() {
        editingId = null
        name = ""
        baseUrl = ""
        kind = ServerKind.DASHBOARD
        model = ""
        username = ""
        password = ""
        apiKey = ""
    }

    ReddeTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = RP.Page) {
            Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Settings", style = MaterialTheme.typography.headlineSmall, color = RP.Text)
                    Spacer(Modifier.width(16.dp))
                    Text(status, color = RP.AccentText, fontSize = 13.sp)
                }
                Spacer(Modifier.height(14.dp))
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(modifier = Modifier.width(380.dp)) {
                        Text("Servidores", color = RP.Text, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        LazyColumn(modifier = Modifier.weight(1f)) {
                            items(servers, key = { it.id }) { server ->
                                val isActive = store.active?.id == server.id
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isActive) RP.Surface3 else RP.Surface)
                                        .clickable {
                                            editingId = server.id
                                            name = server.name
                                            baseUrl = server.baseUrl
                                            kind = server.kind
                                            model = server.model
                                            username = server.username
                                            password = store.secretFor(server.id)
                                            apiKey = if (server.kind == ServerKind.DASHBOARD) {
                                                store.secretFor(server.id + ":api")
                                            } else {
                                                store.secretFor(server.id)
                                            }
                                        }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            server.name.ifBlank { server.baseUrl },
                                            color = RP.Text,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            (if (server.kind == ServerKind.DASHBOARD) "Dashboard · " else "API · ") +
                                                server.baseUrl,
                                            color = RP.Text4,
                                            fontSize = 12.sp,
                                        )
                                    }
                                    if (!isActive) {
                                        TextButton(onClick = {
                                            store.setActive(server.id)
                                            servers = store.servers
                                            onChanged()
                                            status = "Servidor activo: ${server.name.ifBlank { server.baseUrl }}"
                                        }) { Text("Activar") }
                                    } else {
                                        Text("● activo", color = RP.Success, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = { resetForm() },
                            colors = ButtonDefaults.buttonColors(containerColor = RP.Accent),
                        ) { Text("Nuevo servidor", color = Color.White) }
                    }
                    Spacer(Modifier.width(18.dp))
                    Divider(modifier = Modifier.width(1.dp).fillMaxHeight(), color = RP.Line)
                    Spacer(Modifier.width(18.dp))
                    Column(
                        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            if (editingId == null) "Añadir servidor" else "Editar servidor",
                            color = RP.Text,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(name, { name = it }, label = { Text("Nombre") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(baseUrl, { baseUrl = it }, label = { Text("URL base (https://…)") }, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Tipo:", color = RP.Text2)
                            Spacer(Modifier.width(8.dp))
                            TextButton(onClick = { kind = ServerKind.DASHBOARD }) {
                                Text(if (kind == ServerKind.DASHBOARD) "● Dashboard" else "○ Dashboard")
                            }
                            TextButton(onClick = { kind = ServerKind.API }) {
                                Text(if (kind == ServerKind.API) "● API" else "○ API")
                            }
                        }
                        OutlinedTextField(model, { model = it }, label = { Text("Modelo por defecto (opcional)") }, modifier = Modifier.fillMaxWidth())
                        if (kind == ServerKind.DASHBOARD) {
                            OutlinedTextField(username, { username = it }, label = { Text("Usuario del Dashboard") }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(
                                password, { password = it },
                                label = { Text("Contraseña (KWallet)") },
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                apiKey, { apiKey = it },
                                label = { Text("Clave API (transporte API/incógnito, opcional)") },
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            OutlinedTextField(
                                apiKey, { apiKey = it },
                                label = { Text("Clave API (KWallet)") },
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row {
                            Button(
                                onClick = {
                                    val server = StoredServer(
                                        id = editingId ?: UUID.randomUUID().toString(),
                                        name = name.trim(),
                                        baseUrl = baseUrl.trim().trimEnd('/'),
                                        kind = kind,
                                        model = model.trim(),
                                        username = username.trim(),
                                    )
                                    if (server.baseUrl.isEmpty()) {
                                        status = "La URL base no puede estar vacía."
                                        return@Button
                                    }
                                    if (editingId == null) {
                                        store.add(server, if (kind == ServerKind.DASHBOARD) password else apiKey)
                                    } else {
                                        store.update(server, if (kind == ServerKind.DASHBOARD) password else apiKey)
                                    }
                                    if (kind == ServerKind.DASHBOARD) store.putSecret(server.id + ":api", apiKey)
                                    servers = store.servers
                                    editingId = server.id
                                    onChanged()
                                    status = "Guardado: ${server.name.ifBlank { server.baseUrl }}"
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = RP.Accent),
                            ) { Text("Guardar", color = Color.White) }
                            Spacer(Modifier.width(8.dp))
                            var testResult by remember { mutableStateOf<String?>(null) }
                            OutlinedButton(onClick = {
                                testResult = "Probando…"
                                scope.launch {
                                    testResult = withContext(Dispatchers.IO) {
                                        runCatching {
                                            val probe = StoredServer(
                                                id = editingId ?: "probe",
                                                name = name.trim(),
                                                baseUrl = baseUrl.trim().trimEnd('/'),
                                                kind = kind,
                                                model = model.trim(),
                                                username = username.trim(),
                                            )
                                            if (kind == ServerKind.DASHBOARD) {
                                                val gateway = DashboardGateway(probe, password, apiKey)
                                                val count = gateway.sessionRows(1).size
                                                "OK — el Dashboard responde (sesiones visibles: $count)."
                                            } else {
                                                val client = ApiChatClient(probe, apiKey, "probe")
                                                val models = client.models()
                                                "OK — la API responde (modelos: ${models.size})."
                                            }
                                        }.getOrElse { "Fallo: ${friendlyError(it)}" }
                                    }
                                }
                            }) { Text("Probar conexión") }
                            if (testResult != null) {
                                Spacer(Modifier.width(8.dp))
                                Text(testResult!!, color = RP.Text2, fontSize = 12.5.sp)
                            }
                            if (editingId != null) {
                                Spacer(Modifier.width(8.dp))
                                OutlinedButton(onClick = {
                                    store.remove(editingId!!)
                                    servers = store.servers
                                    resetForm()
                                    onChanged()
                                    status = "Servidor eliminado."
                                }) { Text("Eliminar", color = RP.Danger) }
                            }
                        }
                        Spacer(Modifier.height(22.dp))
                        Text("Apariencia y comportamiento", color = RP.Text, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Tamaño del texto: ${(TEXT_ZOOM_STEPS[zoomIndex] * 100).toInt()}%",
                                color = RP.Text2,
                            )
                            Spacer(Modifier.width(10.dp))
                            OutlinedButton(onClick = {
                                AppCommands.zoomOut()
                                zoomIndex = settings.zoomIndex
                            }) { Text("A−") }
                            Spacer(Modifier.width(6.dp))
                            OutlinedButton(onClick = {
                                AppCommands.zoomIn()
                                zoomIndex = settings.zoomIndex
                            }) { Text("A+") }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(enterToSend, {
                                enterToSend = it
                                settings.enterToSend = it
                                settings.save()
                                onChanged()
                            })
                            Text("Enter para enviar (Mayús+Enter, salto de línea)", color = RP.Text2)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(notifyOnFinish, {
                                notifyOnFinish = it
                                settings.notifyOnFinish = it
                                settings.save()
                                onChanged()
                            })
                            Text("Avisar con una notificación al terminar la respuesta", color = RP.Text2)
                        }
                    }
                }
            }
        }
    }
}
