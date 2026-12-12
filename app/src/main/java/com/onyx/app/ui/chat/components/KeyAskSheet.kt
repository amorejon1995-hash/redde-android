package com.onyx.app.ui.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.onyx.app.data.local.CardAnswers
import com.onyx.app.data.model.ReplyCard
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.localization.OnyxLocalization
import com.onyx.app.push.PluginCommands
import com.onyx.app.push.PluginReply
import com.onyx.app.push.PushCrypto
import com.onyx.app.ui.design.OnyxIcon
import com.onyx.app.ui.design.OnyxTextField
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import com.onyx.app.ui.design.OnyxSpace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * La feuille d'une demande de clé — le port de la feuille de `KeyRequests.swift`.
 *
 * L'agent demande une valeur (une clé d'API, un mot de passe) ; la feuille la **scelle** sur le
 * téléphone pour la clé publique éphémère de la demande (X25519 + HKDF-SHA256 + AES-GCM, l'accord
 * exact du greffon) et l'envoie par le canal de commandes du greffon `redde-push`. La valeur ne
 * voyage jamais en clair, et le refus part par le même canal.
 */
@Composable
fun KeyAskSheet(
    card: ReplyCard.KeyAsk,
    server: ServerConfig?,
    onDismiss: () -> Unit,
) {
    val theme = LocalOnyxTheme.current
    val scope = rememberCoroutineScope()
    var entry by remember(card.id) { mutableStateOf<KeyEntry?>(null) }
    var loading by remember(card.id) { mutableStateOf(true) }
    var working by remember(card.id) { mutableStateOf(false) }
    var value by remember(card.id) { mutableStateOf("") }
    var problem by remember(card.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(card.id) {
        loading = true
        problem = null
        if (server == null) {
            problem = OnyxLocalization.translate("Connect to your dashboard first.")
            loading = false
            return@LaunchedEffect
        }
        val found = withContext(Dispatchers.IO) { fetchEntry(server, card.id) }
        when (found) {
            is Fetch.Done -> entry = found.entry
            is Fetch.Failed -> problem = found.message
            Fetch.Gone -> problem = OnyxLocalization.translate("That request was already answered, or it expired.")
        }
        loading = false
    }

    fun replyOutcome(text: String): Pair<String?, String?> {
        // La réponse du greffon : `redde-push keys set|declined|gone`, sinon un refus motivé.
        val line = text.lineSequence().firstOrNull()?.trim().orEmpty()
        if (line.startsWith("redde-push keys")) {
            return when (line.split(Regex("\\s+")).getOrNull(2)) {
                "set" -> "set" to null
                "declined" -> "declined" to null
                "gone" -> null to OnyxLocalization.translate("That request was already answered, or it expired.")
                else -> null to OnyxLocalization.format("The plugin refused: %1\$s", line)
            }
        }
        return null to OnyxLocalization.format("The plugin refused: %1\$s", line)
    }

    fun finish(outcome: String) {
        CardAnswers.markKey(card.id, outcome)
        onDismiss()
    }

    fun save() {
        val current = entry ?: return
        val trimmed = value.trim()
        when {
            trimmed.isEmpty() -> {
                problem = OnyxLocalization.translate("Type the value first.")
                return
            }
            trimmed.contains('\n') || trimmed.contains('\r') -> {
                problem = OnyxLocalization.translate("The value has to fit on one line.")
                return
            }
            server == null -> {
                problem = OnyxLocalization.translate("Connect to your dashboard first.")
                return
            }
        }
        working = true
        scope.launch {
            val reply = withContext(Dispatchers.IO) {
                runCatching {
                    val mine = PushCrypto.generatePrivateKey()
                    val myPublic = PushCrypto.publicKey(mine)
                    val theirs = PushCrypto.b64uDecode(current.publicKey)
                        ?: throw IllegalStateException("the request's key could not be read")
                    val shared = PushCrypto.sharedSecret(mine, theirs)
                    val key = PushCrypto.hkdfSha256(
                        shared,
                        myPublic + theirs,
                        "redde-push key v1".toByteArray(Charsets.UTF_8),
                        32,
                    )
                    val box = PushCrypto.seal(
                        key,
                        trimmed.toByteArray(Charsets.UTF_8),
                        "${card.id}\n${card.name}\n${card.profile}".toByteArray(Charsets.UTF_8),
                    )
                    PluginCommands(server).dispatch(
                        "keys set ${card.id} ${PushCrypto.b64uEncode(myPublic)} ${PushCrypto.b64uEncode(box)}",
                    )
                }
            }
            working = false
            val output = reply.getOrNull()
            when (output) {
                is PluginReply.Output -> {
                    val (outcome, error) = replyOutcome(output.output)
                    if (outcome != null) finish(outcome) else problem = error
                }
                is PluginReply.Failed -> problem = OnyxLocalization.format(
                    "The Redde Push plugin isn't answering: %1\$s", output.message,
                )
                else -> problem = OnyxLocalization.translate("The Redde Push plugin isn't answering.")
            }
        }
    }

    fun decline() {
        if (server == null) {
            problem = OnyxLocalization.translate("Connect to your dashboard first.")
            return
        }
        working = true
        scope.launch {
            val reply = withContext(Dispatchers.IO) {
                runCatching { PluginCommands(server).dispatch("keys decline ${card.id}") }
            }
            working = false
            when (val output = reply.getOrNull()) {
                is PluginReply.Output -> {
                    val (outcome, error) = replyOutcome(output.output)
                    if (outcome != null) finish(outcome) else problem = error
                }
                is PluginReply.Failed -> problem = OnyxLocalization.format(
                    "The Redde Push plugin isn't answering: %1\$s", output.message,
                )
                else -> problem = OnyxLocalization.translate("The Redde Push plugin isn't answering.")
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(OnyxSpace.CardCorner))
                .background(theme.surfaceColor)
                .padding(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OnyxIcon(Symbols.Key, tint = theme.accent, size = 18.dp)
                    BasicText(
                        text = card.name,
                        localize = false,
                        style = theme.headline.copy(color = theme.textColor),
                    )
                }
                if (card.why.isNotEmpty()) {
                    BasicText(text = card.why, localize = false, style = theme.body.copy(color = theme.secondaryText))
                }
                BasicText(
                    text = OnyxLocalization.format("Profile %1\$s", card.profile),
                    localize = false,
                    style = theme.footnote.copy(color = theme.tertiaryText),
                )
                if (entry?.replace == true) {
                    BasicText(
                        text = "Replaces the current value.",
                        style = theme.footnote.copy(color = theme.warning),
                    )
                }
                OnyxTextField(
                    value = value,
                    onValueChange = { value = it },
                    placeholder = "Value",
                    secret = true,
                )
                BasicText(
                    text = "Sealed on this phone for the asking session. Only it can open it — not the server, not the relay.",
                    style = theme.caption.copy(color = theme.tertiaryText),
                )
                problem?.let {
                    BasicText(text = it, localize = false, style = theme.footnote.copy(color = theme.error))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GreyCardButton(title = "Don't Add", enabled = !working && !loading) { decline() }
                    GreyCardButton(title = "Cancel", enabled = !working) { onDismiss() }
                    FilledCardButton(
                        title = "Add Key",
                        enabled = !working && !loading && entry != null,
                    ) { save() }
                }
            }
        }
    }
}

/** Une demande ouverte, telle que `keys list` la décrit. */
private class KeyEntry(val publicKey: String, val replace: Boolean)

private sealed interface Fetch {
    class Done(val entry: KeyEntry) : Fetch
    class Failed(val message: String) : Fetch
    data object Gone : Fetch
}

/** Lit les demandes ouvertes et rend celle-ci, ou la raison pour laquelle elle n'y est plus. */
private suspend fun fetchEntry(server: ServerConfig, id: String): Fetch =
    when (val reply = PluginCommands(server).dispatch("keys list")) {
        is PluginReply.Output -> {
            val rows = runCatching { JSONArray(reply.output) }.getOrNull()
                ?: return Fetch.Failed(OnyxLocalization.translate("The Redde Push plugin isn't answering."))
            var found: KeyEntry? = null
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                if (row.optString("i") == id) {
                    found = KeyEntry(
                        publicKey = row.optString("k"),
                        replace = row.optBoolean("r", false),
                    )
                }
            }
            found?.let { Fetch.Done(it) } ?: Fetch.Gone
        }
        is PluginReply.Failed -> Fetch.Failed(
            OnyxLocalization.format("The Redde Push plugin isn't answering: %1\$s", reply.message),
        )
        is PluginReply.Refused -> Fetch.Failed(
            OnyxLocalization.format("The server refused: %1\$s", reply.reason),
        )
        PluginReply.Missing -> Fetch.Failed(OnyxLocalization.translate("The Redde Push plugin isn't answering."))
    }
