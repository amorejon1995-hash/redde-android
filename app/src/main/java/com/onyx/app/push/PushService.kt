package com.onyx.app.push

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.repo.ServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.SecureRandom

/**
 * Push, whole: the pairings, the two ways of making one, the registration refresh, the
 * "watch" and "here" commands, and the opening of arriving notes.
 *
 * A pairing is made once and then only maintained: the relay registration is refreshed when
 * the phone's push token changes, and dropped when the relay has forgotten it. Notes are
 * opened here, never in the messaging service, so every arrival takes the same path.
 */
class PushService(
    private val context: Context,
    private val servers: ServerRepository,
    private val scope: CoroutineScope,
    private val tokenProvider: suspend () -> String? = ::fetchFcmToken,
    private val relay: RelayClient = RelayClient(),
    /** "Calls from Agents" is on (R7): an agent's `call` note rings. Read live, per note. */
    private val agentCallsEnabled: () -> Boolean = { false },
    /** The person's quiet hours hold now (R7): an agent's call lands as its missed call. */
    private val inQuietHours: () -> Boolean = { false },
) {
    private val vault = PushVault(context)

    /** The briefings this phone keeps, by connection: a `routine`/`brief` note is kept here as it arrives. */
    private val briefingStore = com.onyx.app.data.local.BriefingStore(context)

    /** The ideas this phone keeps, by connection (R5): an `ideas` note is kept here as it arrives. */
    private val ideaStore = com.onyx.app.data.local.IdeaStore(context)

    private val _pairings = MutableStateFlow(vault.pairings())
    val pairings: StateFlow<List<PushPairing>> = _pairings

    /** The last pairing action's outcome, in words, for the settings screen. */
    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status

    private val _onlyWhereYouAre = MutableStateFlow(vault.onlyWhereYouAre)
    val onlyWhereYouAre: StateFlow<Boolean> = _onlyWhereYouAre

    /** Sessions this process has already told a server to watch: once per launch, as the reference does. */
    private val watched = mutableSetOf<String>()

    fun setOnlyWhereYouAre(on: Boolean) {
        vault.onlyWhereYouAre = on
        _onlyWhereYouAre.value = on
        if (!on) scope.launch { announceHere(until = 0) }
    }

    fun pairingFor(serverId: String): PushPairing? = _pairings.value.firstOrNull { it.serverId == serverId }

    /** Whether any pairing covers this server — the reply watcher's reason to stand down. */
    fun covers(serverId: String): Boolean = _pairings.value.any { it.serverId == serverId }

    /** Servers this process has already tried to pair on its own (1.3.119, #27). */
    private val autoPairAttempted = mutableSetOf<String>()

    /**
     * **Pair on open, without being asked (1.3.119, error #27).**
     *
     * The registration used to exist only behind the "Pair with your server"
     * button, and in password mode even that path was refused by the gateway
     * — so a phone used daily since R5 never landed in the plugin's device
     * store, and no agent call could ever ring: there was no device to ring.
     * Now, opening the app with a working connection pairs this phone with
     * the active server when nothing covers it yet. Once per server per
     * launch: a refusal is said in [status] (the Push settings screen shows
     * it), never retried in a loop, and the manual button stays for a retry
     * on purpose. The settings screen also says plainly when a server is
     * **not paired**, so the state is never a guess again.
     */
    fun ensurePaired(server: ServerConfig) {
        val pairing = pairingFor(server.id)
        if (pairing == null) {
            if (!shouldAutoPair(server.hasServeCredentials, covered = false, attempted = server.id in autoPairAttempted)) return
            autoPairAttempted += server.id
            pairWithServer(server)
            return
        }
        // **Repair on open (1.3.120, #28).** A pairing made before the plugin's
        // copy of the registration carried this phone's push token is not
        // believed as it stands: the same opening re-files it, in place, the
        // first time a build that files the token sees it.
        if (!shouldRepairPairing(
                server.hasServeCredentials, pairing.tokenFiled, server.id in autoPairAttempted,
                rememberedMiss = vault.repairMissed(server.id),
            )
        ) return
        autoPairAttempted += server.id
        repairPairing(server, pairing)
    }

    // -- Pairing --------------------------------------------------------------------

    /**
     * "Pair with your server": asks the plugin on the active Dashboard connection for an
     * offer, registers this phone at the relay the offer names, and answers with the sealed
     * box. A refusal undoes the registration and keeps nothing.
     */
    fun pairWithServer(server: ServerConfig) {
        scope.launch {
            _status.value = "Pairing…"
            try {
                if (!server.hasServeCredentials) {
                    _status.value = "Push pairs over this server's Dashboard connection, which is not set up yet."
                    return@launch
                }
                val token = tokenProvider()
                if (token.isNullOrEmpty()) {
                    _status.value = "No push token yet — Android has not given this phone one. Try again in a moment."
                    return@launch
                }
                val commands = PluginCommands(server)
                // **Over whichever route can serve it (1.3.119, #27).** Pairing
                // used to speak only to the Dashboard's `command.dispatch`,
                // which the real gateway refuses in password mode (session
                // authority, empty session id) — the registration never landed
                // and the failure was a shrug. `dispatchAuto` crosses to the
                // plugin's own route on a proven refusal, exactly once.
                val offer = when (val reply = commands.dispatchAuto("offer")) {
                    is PluginReply.Output -> PluginOffer.parse(reply.output) ?: run {
                        _status.value = "The plugin's offer could not be read: ${reply.output}"
                        return@launch
                    }
                    PluginReply.Missing -> {
                        _status.value = "That Hermes does not have the redde-push plugin."
                        return@launch
                    }
                    is PluginReply.Refused -> {
                        _status.value = "The server refused the pairing (${reply.reason})."
                        return@launch
                    }
                    is PluginReply.Failed -> {
                        _status.value = reply.message
                        return@launch
                    }
                }
                val secret = newSecret()
                val deviceId = relay.register(offer.relay, token, secret, context.packageName)
                try {
                    val mine = PushCrypto.generatePrivateKey()
                    val myPublic = PushCrypto.publicKey(mine)
                    val offered = PushCrypto.b64uDecode(offer.publicKeyB64u)!!
                    val (noteKey, boxKey) = PushCrypto.deriveKeys(
                        PushCrypto.sharedSecret(mine, offered), offered, myPublic,
                    )
                    val box = sealBox(boxKey, deviceId, secret, token)
                    val answer = commands.dispatchAuto(
                        "accept ${offer.publicKeyB64u} ${PushCrypto.b64uEncode(myPublic)} ${PushCrypto.b64uEncode(box)}",
                    )
                    when (answer) {
                        is PluginReply.Output -> {
                            val host = PluginCommands.pairedHost(answer.output)
                            val refusal = PluginCommands.refusal(answer.output)
                            when {
                                host != null -> {
                                    save(
                                        PushPairing(
                                            id = deviceId,
                                            send = secret,
                                            noteKey = PushCrypto.b64Encode(noteKey),
                                            relay = offer.relay,
                                            host = host,
                                            serverId = server.id,
                                            accepted = true,
                                            confirmed = false,
                                            pairedAt = System.currentTimeMillis() / 1000,
                                            tokenFiled = true,
                                        ),
                                    )
                                    _status.value = "Paired with $host. Waiting for its first notification…"
                                }
                                refusal != null -> {
                                    relay.unregister(offer.relay, deviceId, secret)
                                    _status.value = refusal
                                }
                                else -> {
                                    relay.unregister(offer.relay, deviceId, secret)
                                    _status.value = "The plugin answered: ${answer.output}"
                                }
                            }
                        }
                        is PluginReply.Refused -> {
                            relay.unregister(offer.relay, deviceId, secret)
                            _status.value = "The server refused the pairing (${answer.reason})."
                        }
                        else -> {
                            relay.unregister(offer.relay, deviceId, secret)
                            _status.value = "The plugin did not answer the pairing."
                        }
                    }
                } catch (error: Exception) {
                    relay.unregister(offer.relay, deviceId, secret)
                    throw error
                }
            } catch (error: Exception) {
                _status.value = when (error) {
                    is RelayException -> error.words
                    else -> "Pairing did not go through — the server or the relay could not be reached."
                }
            }
        }
    }

    /**
     * **Repair the registration this phone already has (1.3.120, error #28).**
     *
     * The first real registration (the 1.3.119's pair-on-open) landed in the
     * plugin's device store **wrong**: the plugin only knew Apple kinds, so a
     * Galaxy was filed as an iPhone, and its copy of the registration carried
     * no push token at all — the address a note or a call is delivered to
     * lived only at the relay, and the test call that evening never rang.
     * This runs the same offer/accept as a fresh pairing but answers with the
     * pairing's OWN relay id and secret, so the plugin replaces its entry for
     * this device in place — corrected kind, the current push token filed —
     * instead of a second device piling up beside the wrong one. The note key
     * is re-derived and re-saved with it, as in a fresh pairing. Nothing is
     * unregistered anywhere: if the repair is refused or cannot be made, the
     * existing pairing stands exactly as it was, and [status] says so.
     */
    fun repairPairing(server: ServerConfig, pairing: PushPairing) {
        scope.launch {
            _status.value = "Repairing this phone's registration…"
            try {
                val token = tokenProvider()
                if (token.isNullOrEmpty()) {
                    _status.value = "No push token yet — Android has not given this phone one. Try again in a moment."
                    return@launch
                }
                val commands = PluginCommands(server)
                // Over whichever route can serve it, as with pairing itself:
                // a refusal proves nothing ran, so crossing routes is safe.
                val offer = when (val reply = commands.dispatchAuto("offer")) {
                    is PluginReply.Output -> PluginOffer.parse(reply.output) ?: run {
                        _status.value = "The plugin's offer could not be read: ${reply.output}"
                        return@launch
                    }
                    PluginReply.Missing -> {
                        // No plugin, no repair — and the absence is remembered,
                        // so the next opening does not pay for it again
                        // (1.3.122, #36's minor).
                        vault.rememberRepairMiss(server.id)
                        _status.value = "That Hermes does not have the redde-push plugin."
                        return@launch
                    }
                    is PluginReply.Refused -> {
                        _status.value = "The server refused the repair (${reply.reason})."
                        return@launch
                    }
                    is PluginReply.Failed -> {
                        _status.value = reply.message
                        return@launch
                    }
                }
                val mine = PushCrypto.generatePrivateKey()
                val myPublic = PushCrypto.publicKey(mine)
                val offered = PushCrypto.b64uDecode(offer.publicKeyB64u)!!
                val (noteKey, boxKey) = PushCrypto.deriveKeys(
                    PushCrypto.sharedSecret(mine, offered), offered, myPublic,
                )
                val box = sealBox(boxKey, pairing.id, pairing.send, token)
                when (val answer = commands.dispatchAuto(
                    "accept ${offer.publicKeyB64u} ${PushCrypto.b64uEncode(myPublic)} ${PushCrypto.b64uEncode(box)}",
                )) {
                    is PluginReply.Output -> {
                        val host = PluginCommands.pairedHost(answer.output)
                        val refusal = PluginCommands.refusal(answer.output)
                        when {
                            host != null -> {
                                save(
                                    pairing.copy(
                                        noteKey = PushCrypto.b64Encode(noteKey),
                                        host = host,
                                        accepted = true,
                                        pairedAt = System.currentTimeMillis() / 1000,
                                        tokenFiled = true,
                                    ),
                                )
                                _status.value = "Registration repaired with $host: this phone is on file as an Android, with its push address."
                            }
                            refusal != null -> _status.value = refusal
                            else -> _status.value = "The plugin answered: ${answer.output}"
                        }
                    }
                    is PluginReply.Refused -> {
                        _status.value = "The server refused the repair (${answer.reason})."
                    }
                    else -> {
                        _status.value = "The plugin did not answer the repair."
                    }
                }
            } catch (error: Exception) {
                _status.value = when (error) {
                    is RelayException -> error.words
                    else -> "The registration repair did not go through — the server could not be reached."
                }
            }
        }
    }

    /**
     * "Pair with a code": registers at the code's relay and leaves the sealed answer in the
     * rendezvous slot the code names. The pairing counts once its first note arrives.
     */
    fun pairWithCode(raw: String, activeServer: ServerConfig?) {
        scope.launch {
            _status.value = "Pairing…"
            try {
                val link = PairingLink.parse(raw)
                if (link == null) {
                    _status.value = "That code does not carry a pairing key."
                    return@launch
                }
                val token = tokenProvider()
                if (token.isNullOrEmpty()) {
                    _status.value = "No push token yet — Android has not given this phone one. Try again in a moment."
                    return@launch
                }
                val secret = newSecret()
                val deviceId = relay.register(link.relay, token, secret, context.packageName)
                try {
                    val mine = PushCrypto.generatePrivateKey()
                    val myPublic = PushCrypto.publicKey(mine)
                    val offered = PushCrypto.b64uDecode(link.publicKeyB64u)!!
                    val (noteKey, boxKey) = PushCrypto.deriveKeys(
                        PushCrypto.sharedSecret(mine, offered), offered, myPublic,
                    )
                    val box = sealBox(boxKey, deviceId, secret, token)
                    relay.putPairingAnswer(
                        relay = link.relay,
                        rendezvous = PushCrypto.rendezvousId(offered),
                        deviceId = deviceId,
                        secret = secret,
                        publicKeyB64u = PushCrypto.b64uEncode(myPublic),
                        boxB64u = PushCrypto.b64uEncode(box),
                    )
                    save(
                        PushPairing(
                            id = deviceId,
                            send = secret,
                            noteKey = PushCrypto.b64Encode(noteKey),
                            relay = link.relay,
                            host = "",
                            serverId = activeServer?.id ?: "",
                            accepted = false,
                            confirmed = false,
                            pairedAt = System.currentTimeMillis() / 1000,
                            tokenFiled = true,
                        ),
                    )
                    _status.value = "Answer left for the server. Waiting for its first notification…"
                } catch (error: Exception) {
                    relay.unregister(link.relay, deviceId, secret)
                    throw error
                }
            } catch (error: Exception) {
                _status.value = when (error) {
                    is RelayException -> error.words
                    else -> "Pairing did not go through — the server or the relay could not be reached."
                }
            }
        }
    }

    /** Removes a pairing on both ends: the relay forgets the device, the phone forgets the rest. */
    fun removePairing(pairing: PushPairing) {
        scope.launch {
            relay.unregister(pairing.relay, pairing.id, pairing.send)
            save(null, remove = pairing)
            _status.value = null
        }
    }

    private fun sealBox(boxKey: ByteArray, deviceId: String, secret: String, token: String?): ByteArray {
        val payload = pairingBoxJson(deviceId, secret, deviceName(), token)
        return PushCrypto.seal(
            boxKey,
            payload.toByteArray(Charsets.UTF_8),
            "redde-push pairing".toByteArray(Charsets.UTF_8),
        )
    }

    private fun deviceName(): String {
        val named = runCatching {
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        }.getOrNull()
        return named?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "Android phone"
    }

    private fun newSecret(): String {
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return PushCrypto.b64uEncode(bytes)
    }

    @Synchronized
    private fun save(pairing: PushPairing?, remove: PushPairing? = null) {
        val current = vault.pairings().toMutableList()
        if (remove != null) current.removeAll { it.id == remove.id }
        if (pairing != null) {
            current.removeAll { it.id == pairing.id }
            current += pairing
            // A registration whole again (its token filed) retires the remembered
            // repair miss for its server (1.3.122, #36's minor): the repair is not
            // owed, and the memory must not outlive its reason.
            if (pairing.tokenFiled) vault.forgetRepairMiss(pairing.serverId)
        }
        vault.save(current)
        _pairings.value = current
    }

    // -- Registration upkeep -----------------------------------------------------------

    /** At launch and whenever the push token changes: re-register, and drop what the relay forgot. */
    fun refreshRegistrations() {
        scope.launch {
            val token = tokenProvider() ?: return@launch
            refreshRegistrations(token)
        }
    }

    fun onNewToken(token: String) {
        scope.launch { refreshRegistrations(token) }
    }

    private suspend fun refreshRegistrations(token: String) {
        for (pairing in vault.pairings()) {
            val alive = try {
                relay.refresh(pairing.relay, pairing.id, pairing.send, token, context.packageName)
            } catch (error: Exception) {
                true // A relay that cannot be reached has not forgotten anything we know of.
            }
            if (!alive) save(null, remove = pairing)
        }
    }

    // -- Watch and presence ---------------------------------------------------------------

    /**
     * A Dashboard turn is live in [conversationId]: tell that server to watch its session, so
     * its waiting moments reach this phone as notes. Once per session per launch.
     */
    fun followConversation(conversationId: String) {
        val server = servers.activeServer.value
        if (!server.hasServeCredentials) return
        val mine = _pairings.value.filter { it.serverId == server.id }
        if (mine.isEmpty()) return
        scope.launch {
            val conversation = runCatching {
                com.onyx.app.di.AppContainer.conversations.find(conversationId)
            }.getOrNull() ?: return@launch
            val stored = conversation.serverSessionId?.trim().orEmpty()
            if (stored.isEmpty()) return@launch
            val mark = "${server.id}|$stored"
            if (!watched.add(mark)) return@launch
            PluginCommands(server).dispatchAuto("watch $stored ${mine.joinToString(",") { it.id }}")
        }
    }

    /** The presence heartbeat: while the app is in front, say so about every minute. */
    fun startHereLoop() {
        scope.launch {
            var announced = false
            while (isActive) {
                val foreground = runCatching {
                    com.onyx.app.di.AppContainer.work.appInForeground
                }.getOrDefault(false)
                if (foreground && _onlyWhereYouAre.value && _pairings.value.isNotEmpty()) {
                    announceHere(until = System.currentTimeMillis() / 1000 + 180)
                    announced = true
                } else if (announced) {
                    announceHere(until = 0)
                    announced = false
                }
                delay(60_000)
            }
        }
    }

    private suspend fun announceHere(until: Long) {
        val byServer = _pairings.value.groupBy { it.serverId }
        for ((serverId, mine) in byServer) {
            val server = servers.servers.value.firstOrNull { it.id == serverId }
                ?: servers.activeServer.value.takeIf { it.id == serverId }
                ?: continue
            if (!server.hasServeCredentials) continue
            PluginCommands(server).dispatchAuto("here ${mine.joinToString(",") { it.id }} $until")
        }
    }

    // -- Arriving pushes ---------------------------------------------------------------------

    /**
     * One FCM data message, handled whole: open the note under the pairing its key id names,
     * confirm the pairing with it, and post (or withdraw) the notification.
     */
    fun handlePush(data: Map<String, String>) {
        scope.launch {
            when (data["kind"]) {
                "note", "clear", "call" -> {
                    val opened = openNote(data["e"]) ?: run {
                        // A note that will not open still says something arrived — unless it was
                        // a withdrawal, which names notes this phone cannot read anyway.
                        if (data["kind"] == "note") PushNotifier.postGeneric(context)
                        return@launch
                    }
                    val (pairing, note) = opened
                    confirmWith(pairing, note)
                    when {
                        note.kind == "clear" -> {
                            PushNotifier.clearNotes(context, vault, note)
                            // Cleared on another of the person's devices: its briefing
                            // here is read too (the parity NoteClears keeps).
                            briefingStore.markReadNotes(pairing.serverId, note.clearedIds.toSet())
                            // And its ideas dealt with there are gone from the deck
                            // here (the same clear, by the cards' own clear ids).
                            ideaStore.removeCleared(pairing.serverId, note.clearedIds.toSet())
                        }
                        note.kind == "call" -> AgentCallIntake.onNote(
                            context = context,
                            server = servers.servers.value.firstOrNull { it.id == pairing.serverId }
                                ?: servers.activeServer.value.takeIf { it.id == pairing.serverId },
                            pairing = pairing,
                            note = note,
                            scope = scope,
                            callsOn = agentCallsEnabled(),
                            quiet = inQuietHours(),
                            // The name shown is the one the plugin sealed (`d`): the
                            // agent's name on that Hermes. The phone's own name for a
                            // profile would win if the roster were held here; it is not.
                            localName = { null },
                        )
                        else -> {
                            // An agent's ideas are kept first (the deck is their
                            // surface), then posted quietly, as the reference posts
                            // them: a passive note, never a banner.
                            val ideas = IdeasIntake.ideasFrom(note)
                            if (ideas != null) {
                                if (ideaStore.take(pairing.serverId, ideas)) {
                                    PushNotifier.post(context, pairing, note, quiet = true)
                                }
                                return@launch
                            }
                            // A briefing is kept first (its job's choice may silence it),
                            // then posted as its choice says: quietly to the drawer, or
                            // not at all for a job the person said not to show.
                            val briefing = BriefingIntake.briefingFrom(note)
                            if (briefing == null) {
                                PushNotifier.post(context, pairing, note)
                            } else {
                                val kept = briefingStore.take(pairing.serverId, briefing, note.drawer)
                                if (kept) {
                                    val quiet = briefingStore.choiceFor(pairing.serverId, briefing.jobKey) ==
                                        com.onyx.app.data.model.JobNoticeChoice.DRAWER_ONLY
                                    PushNotifier.post(context, pairing, note, quiet = quiet)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Opens a sealed payload to its pairing and note; null when no pairing's key opens it. */
    private fun openNote(payload: String?): Pair<PushPairing, PushNote>? {
        val sealed = payload?.let { PushCrypto.b64Decode(it) } ?: return null
        if (sealed.size <= 4) return null
        val pairing = vault.pairingForKeyId(sealed.copyOfRange(0, 4)) ?: return null
        val key = pairing.keyBytes() ?: return null
        val plain = PushCrypto.open(key, sealed.copyOfRange(4, sealed.size), pairing.id.toByteArray(Charsets.UTF_8))
            ?: return null
        val note = PushNote.parse(String(plain, Charsets.UTF_8)) ?: return null
        return pairing to note
    }

    /** The first opened note confirms a pairing, and names its host when it carries one. */
    private fun confirmWith(pairing: PushPairing, note: PushNote) {
        if (pairing.confirmed && (note.host.isEmpty() || note.host == pairing.host)) return
        save(
            pairing.copy(
                accepted = true,
                confirmed = true,
                host = note.host.ifEmpty { pairing.host },
            ),
        )
    }
}

/**
 * What the sealed pairing box says (1.3.120, #28): the phone's id at the relay, the secret
 * that proves the registration, its name, its REAL platform — and, since this build, its
 * push token, so the plugin's own copy of the registration carries the address a note or
 * a call is delivered to. Before this build the box said nothing of the token, and the
 * plugin — which only knew Apple kinds — filed this Android phone as an iPhone with no
 * address on file at all. The token rides inside the sealed box: only the plugin opens it.
 */
internal fun pairingBoxJson(id: String, send: String, name: String, token: String?): String =
    buildJsonObject {
        put("id", id)
        put("send", send)
        put("name", name)
        put("kind", "android")
        if (!token.isNullOrEmpty()) put("token", token)
    }.toString()

/**
 * Whether opening the app should pair this phone with a server on its own
 * (1.3.119, #27): the connection can pair (Dashboard credentials), nothing
 * covers the server yet, and this launch has not already tried.
 */
internal fun shouldAutoPair(hasCredentials: Boolean, covered: Boolean, attempted: Boolean): Boolean =
    hasCredentials && !covered && !attempted

/**
 * Whether opening the app should repair the pairing that already covers a
 * server (1.3.120, #28): the connection can pair, the pairing predates the
 * token-filing registration, and this launch has not already tried.
 *
 * **A remembered miss also closes the gate (1.3.122, #36's minor).** When a
 * past launch's repair found no plugin on the server, the attempt is on
 * record ([PushVault.repairMissed]) and later openings do not run the same
 * doomed repair again; the in-launch `attempted` alone let every cold start
 * pay for the same absence. A manual pairing stays possible throughout —
 * this gate only governs the automatic repair.
 */
internal fun shouldRepairPairing(
    hasCredentials: Boolean,
    tokenFiled: Boolean,
    attempted: Boolean,
    rememberedMiss: Boolean = false,
): Boolean =
    hasCredentials && !tokenFiled && !attempted && !rememberedMiss

/** The phone's current FCM token, or null when Firebase cannot give one (no Play services…). */
suspend fun fetchFcmToken(): String? = try {
    com.google.android.gms.tasks.Tasks.await(
        com.google.firebase.messaging.FirebaseMessaging.getInstance().token,
        15,
        java.util.concurrent.TimeUnit.SECONDS,
    )
} catch (error: Exception) {
    null
}
