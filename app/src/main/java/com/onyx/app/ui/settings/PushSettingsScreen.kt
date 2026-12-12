package com.onyx.app.ui.settings

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onyx.app.di.AppContainer
import com.onyx.app.notifications.ApprovalNotifier
import com.onyx.app.notifications.NotificationChannels
import com.onyx.app.notifications.TurnService
import com.onyx.app.notifications.WorkTracking
import com.onyx.app.push.PairingLink
import com.onyx.app.ui.setup.CodeScanner
import com.onyx.app.ui.design.OnyxFormSection
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.OnyxPageHeader
import com.onyx.app.ui.design.OnyxRow
import com.onyx.app.ui.design.OnyxRowDivider
import com.onyx.app.ui.design.OnyxToggleRow
import com.onyx.app.ui.design.OnyxValueRow
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/**
 * Réglages → Voice → Notifications.
 *
 * Adaptation Android de `PushSettingsView`, en deux moitiés qui coexistent :
 *
 *  - les alertes locales — [ApprovalNotifier] et [TurnService] publient sur ce téléphone,
 *    depuis la connexion de Réglages : la liste des appairages de la référence devient donc
 *    la liste des canaux d'Android ([NotificationChannels]), chacun avec son état système
 *    et le réglage du canal, et l'alerte de démonstration prouve la permission ;
 *  - les alertes app fermée — la section « Alerts When Redde Is Closed » est l'appairage de
 *    la référence, pour de vrai : un Hermes appairé (greffon `redde-push`) envoie ses notes
 *    scellées à travers le relais, FCM les livre, et les approbations et questions se
 *    répondent depuis la notification. L'appairage se fait contre le serveur actif
 *    (« Pair with your server ») ou par un code (« Pair with a code », collé ou scanné).
 */
@Composable
fun PushSettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalOnyxTheme.current
    val context = LocalContext.current
    val notifyInBackground by viewModel.notifyInBackground.collectAsStateWithLifecycle()
    val notificationSound by viewModel.notificationSound.collectAsStateWithLifecycle()
    val replyWatch by viewModel.replyWatch.collectAsStateWithLifecycle()
    val workTracking by viewModel.workTracking.collectAsStateWithLifecycle()
    var systemEnabled by remember { mutableStateOf(context.notificationsEnabled()) }
    var channels by remember { mutableStateOf(context.onyxChannels()) }

    // L'appairage push (redde-push) : les Hermes appairés, l'état du dernier geste, le choix
    // de présence, et le serveur contre lequel « Pair with your server » se fait.
    val push = AppContainer.push
    val pairings by push.pairings.collectAsStateWithLifecycle()
    val pushStatus by push.status.collectAsStateWithLifecycle()
    val onlyWhereYouAre by push.onlyWhereYouAre.collectAsStateWithLifecycle()
    val activeServer by AppContainer.servers.activeServer.collectAsStateWithLifecycle()
    var pairScannerOpen by remember { mutableStateOf(false) }
    var removeArmedFor by remember { mutableStateOf<String?>(null) }

    /** L'action à reprendre une fois la permission Android accordée (l'alerte de test). */
    var afterGrant by remember { mutableStateOf<(() -> Unit)?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Le retour des réglages d'Android change l'état système *et* les canaux.
                systemEnabled = context.notificationsEnabled()
                channels = context.onyxChannels()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        systemEnabled = context.notificationsEnabled()
        channels = context.onyxChannels()
        val pending = afterGrant
        afterGrant = null
        if (granted) {
            if (pending != null) pending() else viewModel.setNotifyInBackground(true)
        }
    }

    fun enableBackgroundNotifications() {
        when {
            systemEnabled -> viewModel.setNotifyInBackground(true)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED -> permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> context.openNotificationSettings()
        }
    }

    /**
     * Allume le surveillant de réponses (« Me prévenir quand une réponse arrive, app fermée »).
     *
     * Même portier que l'alerte d'arrière-plan : sans la permission d'Android, le travail
     * périodique lirait les sessions pour rien. On la demande donc ici, et le geste reprend une
     * fois qu'elle est accordée.
     */
    fun enableReplyWatch() {
        when {
            systemEnabled -> viewModel.setReplyWatch(true)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED -> {
                afterGrant = { viewModel.setReplyWatch(true) }
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            else -> {
                viewModel.setReplyWatch(true)
                context.openNotificationSettings()
            }
        }
    }

    /** Publie une alerte de démonstration, en demandant d'abord la permission si besoin. */
    fun sendTestNotification() {
        when {
            systemEnabled -> context.postTestNotification(notificationSound)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED -> {
                afterGrant = { context.postTestNotification(notificationSound) }
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            else -> context.openNotificationSettings()
        }
        // L'alerte vient de créer les canaux qui n'existaient pas encore.
        systemEnabled = context.notificationsEnabled()
        channels = context.onyxChannels()
    }

    // « Pair with a code » : le scanner générique de la configuration, caméra ou presse-papier —
    // il ne se ferme que sur un lien qui porte vraiment une clé d'appairage.
    if (pairScannerOpen) {
        CodeScanner(
            title = "Pair with a code",
            prompt = "Point the camera at the pairing code, or paste the pairing link.",
            wrong = "That isn't a pairing code.",
            denied = "Allow the camera in Settings to scan a pairing code, or paste the pairing link instead.",
            accept = { text ->
                if (PairingLink.parse(text) == null) {
                    false
                } else {
                    push.pairWithCode(text, activeServer)
                    true
                }
            },
            onCancel = { pairScannerOpen = false },
            pasteLabel = "Paste the link",
            modifier = modifier,
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(theme.formPageColor)
            // La zone du système est prise par la racine : la dernière rangée du corps ne peut
            // plus être enterrée sous la barre de navigation ni sous la zone du geste d'accueil.
            // L'encart est lu à l'exécution (24 dp en gestes, 48 dp à trois boutons) — jamais
            // une valeur en dur qui ne vaut que pour un écran.
            .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            OnyxPageHeader(title = "Notifications", onBack = onBack)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 40.dp),
        ) {
            // Le portier du système : c'est lui qui décide si Onyx publie quoi que ce soit.
            OnyxFormSection(
                header = "Android",
                footer = if (systemEnabled) {
                    "Android allows Redde to post notifications. System and channel settings take precedence over the choices below."
                } else {
                    "Android is blocking Redde notifications. Open its settings, allow notifications, then return here to enable background alerts."
                },
            ) {
                OnyxValueRow(
                    label = "Notification settings",
                    value = if (systemEnabled) "On" else "Off",
                    symbol = if (systemEnabled) Symbols.Bell else Symbols.BellSlash,
                    onClick = context::openNotificationSettings,
                )
            }

            // Le pendant Android de la liste des appairages de la référence : les canaux, leur état, et
            // le réglage du canal. Android ne laisse pas l'app retirer un canal : on vient le
            // régler dans ses propres réglages, comme la référence laisse retirer un appairage.
            OnyxFormSection(
                header = "Channels",
                footer = "Android keeps one channel for each kind of alert: when a reply is ready, when the agent waits " +
                    "for you (an approval, a question, a password) and when it couldn't reply. Tap a channel to change " +
                    "its sound or turn it off in Android's settings; Redde can't change those settings itself. " +
                    "Local alerts are posted on this phone, from the connection in Settings; a paired server's " +
                    "alerts arrive sealed, through its relay — the section below.",
            ) {
                if (channels.isEmpty()) {
                    OnyxRow {
                        BasicText(
                            "No channels yet.",
                            style = theme.body.copy(color = theme.secondaryText),
                        )
                    }
                } else {
                    channels.forEachIndexed { index, channel ->
                        if (index > 0) OnyxRowDivider()
                        OnyxValueRow(
                            label = channel.label,
                            value = channel.state.label(),
                            symbol = channel.symbol,
                            tint = if (channel.state == NotificationChannels.State.ON) theme.accent else theme.secondaryText,
                            onClick = { context.openChannelSettings(channel.id) },
                        )
                    }
                }
            }

            // L'appairage de la référence : un Hermes joint ce téléphone même app fermée.
            OnyxFormSection(
                header = "Alerts When Redde Is Closed",
                footer = "When Redde is closed, a paired Hermes can still reach this phone. Its notes travel " +
                    "sealed — encrypted between that server and this phone — through the relay, which can see " +
                    "that a note passed, never what it says, and Android delivers them. Approvals and questions " +
                    "can be answered from the notification itself. A pairing counts once its first notification " +
                    "has arrived and opened.",
            ) {
                // **The unpaired state, said plainly (1.3.119, #27).** An empty
                // list used to read as nothing at all — the person could not
                // tell "paired" from "never registered", and an agent's call
                // had nowhere to ring. Now the section says it, and pairing is
                // also attempted on its own when the app opens.
                if (pairings.isEmpty()) {
                    OnyxRow {
                        BasicText(
                            "Not paired — this Hermes can't call or message this phone while the app is closed. Redde tries to pair when it opens; you can also pair now below.",
                            style = theme.body.copy(color = theme.secondaryText),
                        )
                    }
                    OnyxRowDivider()
                }
                pairings.forEachIndexed { index, pairing ->
                    if (index > 0) OnyxRowDivider()
                    OnyxValueRow(
                        label = pairing.host.ifEmpty { "Redde" },
                        value = if (pairing.confirmed) {
                            pairing.relayHost
                        } else if (System.currentTimeMillis() / 1000 - pairing.pairedAt > 40) {
                            "Hermes may not be able to reach the relay"
                        } else {
                            "Waiting for its first notification"
                        },
                        symbol = Symbols.Bell,
                        tint = if (pairing.confirmed) theme.accent else theme.secondaryText,
                        onClick = { removeArmedFor = if (removeArmedFor == pairing.id) null else pairing.id },
                    )
                    if (removeArmedFor == pairing.id) {
                        OnyxRowDivider()
                        OnyxRow(
                            onClick = {
                                push.removePairing(pairing)
                                removeArmedFor = null
                            },
                        ) {
                            BasicText(
                                text = "Remove this pairing",
                                style = theme.body.copy(color = theme.accent),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                if (pairings.isNotEmpty()) OnyxRowDivider()
                OnyxRow(onClick = { push.pairWithServer(activeServer) }) {
                    OnyxIcon(Symbols.Bell, tint = theme.accent, size = 18.dp)
                    BasicText(
                        text = "Pair with your server",
                        style = theme.body.copy(color = theme.accent),
                        modifier = Modifier.weight(1f),
                    )
                }
                OnyxRowDivider()
                OnyxRow(onClick = { pairScannerOpen = true }) {
                    OnyxIcon(Symbols.Bell, tint = theme.accent, size = 18.dp)
                    BasicText(
                        text = "Pair with a code",
                        style = theme.body.copy(color = theme.accent),
                        modifier = Modifier.weight(1f),
                    )
                }
                OnyxRowDivider()
                OnyxToggleRow(
                    label = "Only where you are",
                    checked = onlyWhereYouAre,
                    onCheckedChange = { push.setOnlyWhereYouAre(it) },
                )
                val status = pushStatus
                if (!status.isNullOrEmpty()) {
                    OnyxRowDivider()
                    OnyxRow {
                        BasicText(
                            text = status,
                            style = theme.body.copy(color = theme.secondaryText),
                        )
                    }
                }
            }

            // « Suivi du travail » : ce qu'un bot annonce pendant et après son travail.
            OnyxFormSection(
                header = "Work tracking",
                footer = "Tells you when a bot finishes its work. While a bot works, Redde keeps a notification in the " +
                    "status bar — that is what keeps the work alive when Android puts the app to sleep. “At every step” " +
                    "turns it into a live update — the current step, the elapsed time and a Stop button. Nothing is " +
                    "posted once Android stops allowing Redde's notifications.",
            ) {
                WorkTracking.choices.forEachIndexed { index, choice ->
                    if (index > 0) OnyxRowDivider()
                    OnyxRow(onClick = { viewModel.setWorkTracking(choice) }) {
                        BasicText(
                            text = choice.label,
                            style = theme.body.copy(color = theme.primaryText),
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        if (choice == workTracking) {
                            OnyxIcon(Symbols.Checkmark, tint = theme.accent, size = 16.dp)
                        }
                    }
                }
            }

            // Les choix, et l'action qui met le tout à l'épreuve.
            OnyxFormSection(
                header = "Redde",
                footer = "Background alerts tell you when an agent needs an approval while you use another app. " +
                    "They work while Android lets Redde run; force-stopping Redde stops them.",
            ) {
                OnyxToggleRow(
                    label = "Notify me in the background",
                    checked = notifyInBackground,
                    onCheckedChange = { enabled ->
                        if (enabled) enableBackgroundNotifications() else viewModel.setNotifyInBackground(false)
                    },
                )
                OnyxRowDivider()
                OnyxToggleRow(
                    label = "Notify me when a reply arrives, app closed",
                    checked = replyWatch,
                    onCheckedChange = { enabled ->
                        if (enabled) enableReplyWatch() else viewModel.setReplyWatch(false)
                    },
                )
                OnyxRowDivider()
                OnyxToggleRow(
                    label = "Notification sound",
                    checked = notificationSound,
                    onCheckedChange = viewModel::setNotificationSound,
                )
                OnyxRowDivider()
                OnyxRow(onClick = ::sendTestNotification) {
                    OnyxIcon(Symbols.Bell, tint = theme.accent, size = 18.dp)
                    BasicText(
                        text = "Send a test notification",
                        style = theme.body.copy(color = theme.accent),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // **How Notifications Come** (R6 ; la référence 2.8, greffon 1.57) : le
            // niveau de chaque famille de notes, et les heures du résumé. Le choix
            // vit sur ce téléphone, clé par le serveur actif — c'est `PushNotifier`
            // qui le lit quand une note arrive, et le travail du résumé qui dit
            // ensemble ce qui a attendu.
            val noteLevelsStore = remember(context) { com.onyx.app.data.local.NoteLevelsStore(context) }
            val noteScope = activeServer?.id ?: ""
            var noteLevels by remember(noteScope) {
                mutableStateOf(
                    if (noteScope.isEmpty()) com.onyx.app.data.model.NoteLevels()
                    else noteLevelsStore.levels(noteScope),
                )
            }
            fun saveNoteLevels(next: com.onyx.app.data.model.NoteLevels) {
                noteLevels = next
                if (noteScope.isNotEmpty()) {
                    noteLevelsStore.saveLevels(noteScope, next)
                    com.onyx.app.notifications.NoteSummaryScheduler.schedule(
                        context,
                        next.nextSummary(java.time.Instant.now(), java.time.ZoneId.systemDefault()),
                    )
                }
            }
            OnyxFormSection(
                header = "How Notifications Come",
                footer = "What needs you always shows. The rest can wait for the summary: " +
                    "those notes are kept and told together at the summary times.",
            ) {
                com.onyx.app.data.model.NoteGroup.entries.forEachIndexed { index, group ->
                    if (index > 0) OnyxRowDivider()
                    OnyxValueRow(
                        label = group.label,
                        value = noteLevels.level(group).label,
                        symbol = Symbols.Bell,
                        onClick = {
                            val allowed = group.levels
                            val next = allowed[(allowed.indexOf(noteLevels.level(group)) + 1) % allowed.size]
                            saveNoteLevels(
                                noteLevels.copy(chosen = noteLevels.chosen + (group.wire to next)),
                            )
                        },
                    )
                }
                OnyxRowDivider()
                OnyxRow {
                    BasicText(
                        text = "Summary times",
                        style = theme.body.copy(color = theme.secondaryText),
                    )
                }
                noteLevels.times.forEach { minutes ->
                    OnyxRowDivider()
                    OnyxValueRow(
                        label = "%d:%02d".format(minutes / 60, minutes % 60),
                        value = "Remove",
                        symbol = Symbols.Clock,
                        onClick = {
                            saveNoteLevels(noteLevels.copy(summaries = noteLevels.times - minutes))
                        },
                    )
                }
                val candidates = listOf(8 * 60, 12 * 60, 18 * 60, 21 * 60)
                    .filter { it !in noteLevels.times }
                if (candidates.isNotEmpty() && noteLevels.times.size < com.onyx.app.data.model.NoteLevels.MOST_TIMES) {
                    OnyxRowDivider()
                    OnyxValueRow(
                        label = "Add a summary time",
                        value = "%d:%02d".format(candidates.first() / 60, candidates.first() % 60),
                        symbol = Symbols.Clock,
                        onClick = {
                            saveNoteLevels(
                                noteLevels.copy(summaries = (noteLevels.times + candidates.first()).sorted()),
                            )
                        },
                    )
                }
            }
        }
    }
}

/** Un canal Onyx tel qu'Android le rapporte : son libellé, son état et son symbole. */
private data class ChannelRow(
    val id: String,
    val label: String,
    val state: NotificationChannels.State,
    val symbol: Int,
)

/** Le libellé localisé de l'état d'un canal. */
private fun NotificationChannels.State.label(): String = when (this) {
    NotificationChannels.State.ON -> "On"
    NotificationChannels.State.OFF -> "Off"
    NotificationChannels.State.ABSENT -> "Not created yet"
}

/** Les canaux que Onyx peut régler ici, avec l'état réel que le système en rapporte. */
private fun Context.onyxChannels(): List<ChannelRow> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptyList()
    return NotificationChannels.all.map { channel ->
        ChannelRow(
            id = channel.id,
            label = channel.label,
            state = NotificationChannels.state(channelImportance(channel.id)),
            symbol = when (channel.id) {
                ApprovalNotifier.SILENT_CHANNEL_ID -> Symbols.BellSlash
                TurnService.CHANNEL_ID -> Symbols.Waveform
                else -> Symbols.Bell
            },
        )
    }
}

/** L'importance du canal, ou `null` quand il n'existe pas encore (Android le crée à la 1re alerte). */
private fun Context.channelImportance(id: String): Int? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
    val manager = getSystemService(NotificationManager::class.java) ?: return null
    return manager.getNotificationChannel(id)?.importance
}

/** Ouvre le réglage Android du canal, avec un repli sur les réglages de l'app. */
private fun Context.openChannelSettings(channelId: String) {
    val channel = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        .putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
    runCatching { startActivity(channel) }.recoverCatching { openNotificationSettings() }
}

/** Publie l'alerte de démonstration sur le canal sonore ou silencieux, comme les vraies. */
private fun Context.postTestNotification(sound: Boolean) =
    ApprovalNotifier.notifyTest(this, sound = sound)

/** État global réel d'Android, y compris avant Android 13 et après un refus dans ses réglages. */
private fun Context.notificationsEnabled(): Boolean =
    NotificationManagerCompat.from(this).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED)

/** Ouvre le panneau de notifications de Onyx, avec un repli sur la fiche de l'app. */
private fun Context.openNotificationSettings() {
    val notifications = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
    runCatching { startActivity(notifications) }.recoverCatching {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
    }
}
