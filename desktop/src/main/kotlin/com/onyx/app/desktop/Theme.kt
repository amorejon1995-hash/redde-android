package com.onyx.app.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * La paleta de la app original en su tema por defecto, apariencia oscura — los mismos
 * valores que el puerto Android guarda en `ReferencePalette` (a su vez leídos de la
 * referencia Swift: `Palette.Bg/Surface/…` y `AccentPalette.Blue`). La 1.1 pinta TODO
 * con estos tokens: nada de grises claros heredados de Material.
 */
object RP {
    /** `Palette.Bg` / `window_background_dark`: la página, un grafito, no negro puro. */
    val Page = Color(0xFF0A0A0C)

    /** `Palette.Surface`: la tarjeta, un peldaño sobre la página. */
    val Surface = Color(0xFF16161A)

    /** `Palette.Surface2`: el hueco, la fila dentro de una tarjeta. */
    val Surface2 = Color(0xFF1C1C22)

    /** `Palette.Surface3`. */
    val Surface3 = Color(0xFF232329)

    /** `Palette.Well`: la cubeta (campo, pista). */
    val Well = Color(0xFF121215)

    /** `Palette.Sheet`: el fondo de una hoja/diálogo. */
    val Sheet = Color(0xFF18181D)

    /** Superficies que flotan (composer, barras): un peldaño medido sobre la página. */
    val SurfaceHigh = Color(0xFF26262B)

    /** La pastilla activa en oscuro. */
    val Capsule = Color(0xFF33333A)

    /** `Palette.Text` y sus peldaños. */
    val Text = Color(0xFFF4F4F6)
    val Text2 = Color(0xFFD4D4D8)
    val Text4 = Color(0xFF8A8A94)
    val Text5 = Color(0xFF6B6B75)

    /** `AccentPalette.Blue.accent`: el azul único de la app (burbujas, botones, checks). */
    val Accent = Color(0xFF2F6BF5)

    /** `AccentPalette.Blue.dark.text`: el azul como tinta sobre fondo oscuro. */
    val AccentText = Color(0xFF7AA5FF)

    /** `Palette.Line` / `LineStrong`: blancos translúcidos, nunca bordes opacos. */
    val Line = Color.White.copy(alpha = 0.07f)
    val LineStrong = Color.White.copy(alpha = 0.12f)

    /** Las señales (variantes oscuras de `Palette`). */
    val Danger = Color(0xFFF85149)
    val Success = Color(0xFF3FB950)
    val Warning = Color(0xFFF5A524)

    /**
     * El tono cálido del cajón (`DrawerTone.warm`): un ocre apagado mezclado hacia el
     * acento y luego hacia la tinta — el color de lo que te necesita (WAITING, NEEDS YOU).
     */
    val Warm: Color = run {
        val base = Color(0.86f, 0.52f, 0.26f)
        val mixed = lerp(lerp(base, Accent, 0.12f), Surface, 0.18f)
        lerp(mixed, Text, 0.30f)
    }

    /**
     * Los cuatro rellenos de los lugares del cajón (`DrawerTone.places`): Today, Planned,
     * Board, Made — los mismos matices apagados de la referencia, mezclados hacia el
     * acento (0.30), la superficie (0.18) y la tinta (0.14), como hace `DrawerTone`.
     */
    val Places: List<Color> = listOf(
        Color(0.86f, 0.60f, 0.32f),
        Color(0.38f, 0.52f, 0.80f),
        Color(0.34f, 0.62f, 0.50f),
        Color(0.60f, 0.47f, 0.76f),
    ).map { base ->
        val mixed = lerp(lerp(base, Accent, 0.30f), Surface, 0.18f)
        lerp(mixed, Text, 0.14f)
    }
}

private val ReddeColorScheme = darkColorScheme(
    primary = RP.Accent,
    onPrimary = Color.White,
    primaryContainer = RP.Surface3,
    onPrimaryContainer = RP.Text,
    secondary = RP.Capsule,
    onSecondary = RP.Text,
    secondaryContainer = RP.Surface2,
    onSecondaryContainer = RP.Text2,
    tertiary = RP.Warm,
    onTertiary = RP.Page,
    background = RP.Page,
    onBackground = RP.Text,
    surface = RP.Surface,
    onSurface = RP.Text,
    surfaceVariant = RP.Surface2,
    onSurfaceVariant = RP.Text4,
    surfaceContainer = RP.Surface,
    surfaceContainerHigh = RP.SurfaceHigh,
    surfaceContainerHighest = RP.Surface3,
    surfaceContainerLow = RP.Well,
    surfaceContainerLowest = RP.Page,
    outline = RP.LineStrong,
    outlineVariant = RP.Line,
    error = RP.Danger,
    onError = Color.White,
    scrim = Color.Black,
)

/** La tipografía: la del sistema (como la app usa la del sistema en Mac), con los pesos. */
private val ReddeTypography = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.Black, fontSize = 28.sp, lineHeight = 34.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 19.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.5.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 12.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 10.5.sp),
)

/** El tema oscuro de la original, aplicado a la ventana principal y a la de ajustes. */
@Composable
fun ReddeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ReddeColorScheme,
        typography = ReddeTypography,
        content = content,
    )
}
