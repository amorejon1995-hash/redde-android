package com.onyx.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.onyx.app.data.local.R6SettingsStore
import com.onyx.app.ui.design.OnyxFormSection
import com.onyx.app.ui.design.OnyxRow
import com.onyx.app.ui.design.OnyxRowDivider
import com.onyx.app.ui.design.OnyxValueRow
import com.onyx.app.ui.design.Symbols
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * **Chat background** (R6 ; `ChatBackground` de la référence) : une photo de
 * l'appareil seulement, copiée dans les fichiers de l'app, et la part d'elle
 * qui transparaît sous la couleur de page du thème — le curseur « Shows »
 * de la référence, ici en trois pas nommés pour rester une rangée de réglage.
 * Rien ne part sur un serveur : la photo ne quitte pas le téléphone.
 */
@Composable
fun ChatBackgroundSettings() {
    val theme = LocalOnyxTheme.current
    val context = LocalContext.current
    val store = remember(context) { R6SettingsStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var has by remember { mutableStateOf(store.hasBackground()) }
    var shows by remember { mutableStateOf(store.backgroundShows()) }
    val file = remember(context) { File(context.filesDir, "chat-background.jpg") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        file.outputStream().use { output -> input.copyTo(output) }
                    } != null
                }.getOrDefault(false)
            }
            if (copied) {
                store.setHasBackground(true)
                has = true
            }
        }
    }

    OnyxFormSection(
        header = "Chat background",
        footer = "A picture from this phone, behind the conversation. The theme's page colour " +
            "stays over it, so replies stay readable; it never leaves the device.",
    ) {
        OnyxValueRow(
            label = if (has) "Change the picture" else "Choose a picture",
            value = "",
            symbol = Symbols.PhotoOnRectangle,
            onClick = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
        )
        if (has) {
            OnyxRowDivider()
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                BasicText(
                    "How much shows through",
                    style = theme.body.copy(color = theme.primaryText),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                ) {
                    for ((label, value) in listOf("A little" to 0.2, "Some" to 0.35, "A lot" to 0.6)) {
                        val picked = kotlin.math.abs(shows - value) < 0.01
                        BasicText(
                            text = label,
                            style = theme.body.copy(
                                color = if (picked) theme.accent else theme.secondaryText,
                                fontWeight = if (picked) androidx.compose.ui.text.font.FontWeight.Bold
                                else androidx.compose.ui.text.font.FontWeight.Normal,
                            ),
                            modifier = Modifier
                                .onyxClickable {
                                    shows = value
                                    store.setBackgroundShows(value)
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            OnyxRowDivider()
            OnyxRow(
                onClick = {
                    runCatching { file.delete() }
                    store.setHasBackground(false)
                    has = false
                },
            ) {
                BasicText(
                    text = "Remove the picture",
                    style = theme.body.copy(color = theme.error),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
