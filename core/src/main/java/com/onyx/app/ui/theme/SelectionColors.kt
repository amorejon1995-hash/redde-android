package com.onyx.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Los colores de selección de texto (error #46, 2026-12-17).
 *
 * El fondo de selección **no deriva del acento**: la burbuja propia ES del color de
 * acento, así que un resaltado `accent.copy(alpha = …)` se funde con ella y el texto
 * seleccionado se vuelve ilegible — el defecto reportado. Aquí el fondo se elige por
 * la **luminancia del relleno** sobre el que se pinta el texto: blanco con alfa alta
 * sobre rellenos oscuros, negro con alfa alta sobre rellenos claros. Con los valores
 * de abajo, el contraste (WCAG) entre el resaltado compuesto y el relleno es ≥ 2,44
 * en la burbuja propia de las siete paletas que la app trae, en claro y en oscuro —
 * lo fija `SelectionColorsTest`, que recorre esas paletas.
 *
 * El fondo **global** del tema sigue siendo el acento (regla de la casa, fijada
 * por `ComposerFieldWhiteBandTest`: la selección del tema sigue al acento y nunca
 * es blanca — el campo de escritura la reposa además localmente). Donde el acento
 * se vuelve ilegible es **dentro de la burbuja propia**, y ahí —como hace el campo
 * con la suya— la selección se reposa localmente: eso es [backgroundFor], que la
 * burbuja aplica sobre su propio relleno.
 */
object SelectionColors {

    /** Bajo esta luminancia relativa el relleno es «oscuro» y el resaltado es blanco. */
    const val LUMINANCE_THRESHOLD = 0.20f

    /** Alfa del resaltado blanco sobre rellenos oscuros. */
    const val LIGHT_OVERLAY_ALPHA = 0.60f

    /** Alfa del resaltado negro sobre rellenos claros. */
    const val DARK_OVERLAY_ALPHA = 0.46f

    /** Fondo de selección para un texto pintado sobre [fill] (el relleno de su burbuja). */
    fun backgroundFor(fill: Color): Color =
        if (relativeLuminance(fill) < LUMINANCE_THRESHOLD) {
            Color.White.copy(alpha = LIGHT_OVERLAY_ALPHA)
        } else {
            Color.Black.copy(alpha = DARK_OVERLAY_ALPHA)
        }

    /** El asa de selección acorde con [backgroundFor]: el mismo color, sólido. */
    fun handleFor(fill: Color): Color =
        if (relativeLuminance(fill) < LUMINANCE_THRESHOLD) Color.White else Color.Black

    /** Composición fuente-sobre de [overlay] sobre un [fill] opaco. */
    fun compositeOver(overlay: Color, fill: Color): Color {
        val a = overlay.alpha
        return Color(
            red = overlay.red * a + fill.red * (1f - a),
            green = overlay.green * a + fill.green * (1f - a),
            blue = overlay.blue * a + fill.blue * (1f - a),
            alpha = 1f,
        )
    }

    /** Luminancia relativa (WCAG 2.x) de un color sRGB. */
    fun relativeLuminance(color: Color): Float {
        fun channel(c: Float): Float =
            if (c <= 0.04045f) c / 12.92f
            else Math.pow(((c + 0.055) / 1.055).toDouble(), 2.4).toFloat()
        return 0.2126f * channel(color.red) +
            0.7152f * channel(color.green) +
            0.0722f * channel(color.blue)
    }

    /** Razón de contraste (WCAG) entre dos colores: 1 = idénticos, 21 = negro/blanco. */
    fun contrastRatio(a: Color, b: Color): Float {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }
}
