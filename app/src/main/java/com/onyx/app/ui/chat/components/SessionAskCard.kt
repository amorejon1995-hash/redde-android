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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.onyx.app.data.model.Waiting
import com.onyx.app.ui.design.OnyxSpace
import com.onyx.app.ui.design.SelectableText
import com.onyx.app.ui.design.onyxClickable
import com.onyx.app.ui.localization.BasicText
import com.onyx.app.ui.theme.LocalOnyxTheme

/**
 * La aprobación que el servidor espera en **esta** conversación, pintada dentro de
 * ella (error #45): la misma tarjeta de contexto que las aprobaciones del hilo
 * ([ApprovalCard]) — misma puce «Waiting», el comando en monospace y los dos
 * botones — pero alimentada por la espera del servidor ([Waiting.Ask]), que es
 * donde vive una aprobación pedida fuera del hilo (otra superficie, otro cliente).
 * Se responde por el camino de las notificaciones ([com.onyx.app.push.PushAnswerer]),
 * que reanuda la sesión y comprueba que la espera sigue siendo ésa: si cambió, la
 * conversación vuelve a leer y pinta la petición vigente.
 */
@Composable
fun SessionAskCard(
    ask: Waiting.Ask,
    answering: Boolean,
    note: String?,
    onAnswer: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalOnyxTheme.current
    ContextCard(
        state = ContextCardState.WAITING,
        title = "Approval needed",
        modifier = modifier,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (ask.text.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(theme.tertiarySurfaceColor, RoundedCornerShape(OnyxSpace.ControlCorner))
                        .padding(8.dp),
                ) {
                    SelectableText(
                        text = ask.text,
                        localize = false,
                        style = theme.footnote.copy(color = theme.textColor, fontFamily = FontFamily.Monospace),
                    )
                }
            }

            ask.title?.takeIf { it.isNotBlank() }?.let { title ->
                BasicText(text = title, localize = false, style = theme.footnote.copy(color = theme.secondaryText))
            }

            if (answering) {
                BasicText(
                    text = "Answering…",
                    style = theme.footnote.copy(color = theme.secondaryText),
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AskChoiceButton(label = "Approve", tint = theme.accent) { onAnswer(true) }
                    AskChoiceButton(label = "Deny", tint = theme.error) { onAnswer(false) }
                }
            }

            note?.let {
                BasicText(text = it, localize = false, style = theme.footnote.copy(color = theme.error))
            }
        }
    }
}

/** Un botón bordado, como el de [ApprovalCard]: la cible hace 48 dp. */
@Composable
private fun AskChoiceButton(label: String, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    val theme = LocalOnyxTheme.current
    Box(
        modifier = Modifier
            .background(tint.copy(alpha = 0.14f), RoundedCornerShape(50))
            .onyxClickable(pressedScale = 0.96f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = OnyxSpace.Half),
    ) {
        BasicText(text = label, style = theme.footnote.copy(color = tint, fontWeight = FontWeight.Medium))
    }
}
