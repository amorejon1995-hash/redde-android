package com.onyx.app.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

/**
 * Las caras de los bots, como en la original: primero la foto que el servidor tenga del
 * perfil (`profiles` la anuncia y `botPicture` la sirve), después los gráficos de caras
 * del propio proyecto (los PNG de la carpeta `faces` del sitio de Redde, en la app) y,
 * si un perfil no tiene ni lo uno ni lo otro, una cara generada de su nombre — el mismo
 * repliegue que `BotFace(seed:)` de la referencia.
 */

private val faceFiles = listOf(
    "coder", "fixit", "home", "planner", "quill", "redde", "researcher", "scout", "writer",
)

private val faceCache = mutableMapOf<String, ImageBitmap?>()

/** El gráfico empaquetado que le toca a un perfil por su nombre, si lo hay. */
fun bundledFace(profileName: String): ImageBitmap? {
    val key = profileName.lowercase()
    val file = when {
        key == "default" || key == "main" || key.contains("redde") -> "redde"
        key.contains("coder") || key.contains("code") || key.contains("claude") -> "coder"
        key.contains("home") || key.contains("hogar") -> "home"
        key.contains("research") -> "researcher"
        key.contains("scout") || key.contains("explor") || key.contains("busca") -> "scout"
        key.contains("writ") || key.contains("quill") || key.contains("escri") -> "quill"
        key.contains("plan") -> "planner"
        key.contains("fix") || key.contains("repair") -> "fixit"
        else -> faceFiles[(key.hashCode() and Int.MAX_VALUE) % faceFiles.size]
    }
    return faceCache.getOrPut(file) {
        runCatching {
            val bytes = Thread.currentThread().contextClassLoader
                .getResourceAsStream("faces/$file.png")?.readBytes() ?: return@runCatching null
            ImageIO.read(ByteArrayInputStream(bytes))?.toComposeImageBitmap()
        }.getOrNull()
    }
}

/** El icono de la app (el del proyecto, de sus assets oficiales). */
fun appIcon(): ImageBitmap? = faceCache.getOrPut("__icon") {
    runCatching {
        val bytes = Thread.currentThread().contextClassLoader
            .getResourceAsStream("redde-icon.png")?.readBytes() ?: return@runCatching null
        ImageIO.read(ByteArrayInputStream(bytes))?.toComposeImageBitmap()
    }.getOrNull()
}

/** Una foto de perfil servida por el Dashboard, decodificada. */
fun decodePicture(bytes: ByteArray): ImageBitmap? = runCatching {
    ImageIO.read(ByteArrayInputStream(bytes))?.toComposeImageBitmap()
}.getOrNull()

/** Los colores de cara de la referencia: cada nombre siembra el suyo. */
private val faceColors = listOf(
    Color(0xFF4C8DFF), Color(0xFFF2C14E), Color(0xFF3ECF8E), Color(0xFFFF8A5C),
    Color(0xFFB18CFF), Color(0xFF4FD1C5), Color(0xFFFF6B9D), Color(0xFF7BD88F),
    Color(0xFF5CA8FF), Color(0xFFF2994A),
)

fun faceColor(profileName: String): Color =
    faceColors[(profileName.lowercase().hashCode() and Int.MAX_VALUE) % faceColors.size]

/**
 * La cara de un bot: su foto del servidor si [picture] la trae, el gráfico del proyecto
 * si le toca por nombre, o la cara generada (una pastilla con ojos, como `BotFace`).
 */
@Composable
fun BotFaceView(
    profileName: String,
    picture: ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    val bundled = remember(profileName) { if (picture == null) bundledFace(profileName) else null }
    val image = picture ?: bundled
    Box(modifier) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = profileName,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Fit,
            )
        } else {
            GeneratedFace(profileName, Modifier.matchParentSize())
        }
    }
}

/** La cara generada: cuerpo redondeado de su color, dos ojos y una sonrisa. */
@Composable
fun GeneratedFace(profileName: String, modifier: Modifier = Modifier) {
    val color = faceColor(profileName)
    Canvas(modifier) {
        val body = size.minDimension
        val inset = body * 0.06f
        drawRoundRect(
            color,
            topLeft = Offset(inset, inset * 1.6f),
            size = Size(body - inset * 2, body - inset * 2.4f),
            cornerRadius = CornerRadius(body * 0.30f, body * 0.30f),
        )
        val eyeY = body * 0.44f
        val eyeDX = body * 0.17f
        val pupilR = body * 0.055f
        for (dx in listOf(-eyeDX, eyeDX)) {
            drawCircle(Color.White, radius = body * 0.105f, center = Offset(center.x + dx, eyeY))
            drawCircle(Color(0xFF1A1A1E), radius = pupilR, center = Offset(center.x + dx, eyeY + body * 0.01f))
        }
        drawArc(
            Color(0xFF1A1A1E),
            startAngle = 25f, sweepAngle = 130f, useCenter = false,
            topLeft = Offset(center.x - body * 0.13f, body * 0.52f),
            size = Size(body * 0.26f, body * 0.20f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = body * 0.035f),
        )
    }
}
