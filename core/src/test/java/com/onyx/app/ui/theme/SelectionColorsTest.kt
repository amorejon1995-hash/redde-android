package com.onyx.app.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * El test plantado del error #46: el fondo de selección tiene que contrastar con el
 * relleno de la burbuja propia en **todas** las paletas que la app trae, en claro y
 * en oscuro — y también con la burbuja ajena (la superficie) y con las superficies
 * planas. Los rellenos de abajo son los valores de `OnyxTheme.kt` (la burbuja propia
 * es `userBubble ?: accent` de cada paleta) y de `ReferencePalette` (STANDARD); si
 * una paleta cambia su acento o su burbuja, esta tabla se actualiza con ella.
 */
class SelectionColorsTest {

    /** Burbuja propia por paleta: nombre → relleno (r, g, b) en sRGB 0..1. */
    private val ownBubbleFills: List<Pair<String, Color>> = listOf(
        "STANDARD" to Color(0xFF2F6BF5),
        "PAPER claro" to rgb(0.106f, 0.114f, 0.227f),
        "PAPER oscuro" to rgb(0.847f, 0.784f, 0.651f),
        "SLATE claro" to rgb(0.239f, 0.353f, 0.502f),
        "SLATE oscuro" to rgb(0.541f, 0.651f, 0.788f),
        "TERMINAL claro" to rgb(0.106f, 0.541f, 0.243f),
        "TERMINAL oscuro" to rgb(0.180f, 0.830f, 0.440f),
        "AMBER claro" to rgb(0.720f, 0.450f, 0.000f),
        "AMBER oscuro" to rgb(0.780f, 0.530f, 0.000f),
        "GITHUB claro" to rgb(0.604f, 0.494f, 0.000f),
        "GITHUB oscuro" to rgb(1.000f, 0.843f, 0.000f),
        "CLAUDE (userBubble)" to rgb(0.796f, 0.941f, 1.000f),
    )

    /** Superficies (burbuja ajena y superficies planas) por modo. */
    private val lightSurfaces = listOf(
        "página clara" to Color(0xFFF7F7F9),
        "superficie clara" to Color(0xFFFFFFFF),
        "superficie PAPER claro" to rgb(0.910f, 0.894f, 0.855f),
    )
    private val darkSurfaces = listOf(
        "superficie GITHUB oscuro" to rgb(0.145f, 0.145f, 0.157f),
        "superficie SLATE oscuro" to rgb(0.122f, 0.153f, 0.200f),
        "superficie AMBER oscuro" to rgb(0.090f, 0.055f, 0.010f),
    )

    @Test
    fun `el resaltado contrasta con la burbuja propia en todas las paletas`() {
        for ((name, fill) in ownBubbleFills) {
            val shown = SelectionColors.compositeOver(SelectionColors.backgroundFor(fill), fill)
            val ratio = SelectionColors.contrastRatio(shown, fill)
            assertTrue(
                "burbuja propia $name: contraste $ratio < 2.3 (resaltado fundido)",
                ratio >= 2.3f,
            )
        }
    }

    @Test
    fun `el resaltado contrasta con la burbuja ajena (superficies) en ambos modos`() {
        for ((name, fill) in lightSurfaces + darkSurfaces) {
            val shown = SelectionColors.compositeOver(SelectionColors.backgroundFor(fill), fill)
            val ratio = SelectionColors.contrastRatio(shown, fill)
            assertTrue("superficie $name: contraste $ratio < 2.3", ratio >= 2.3f)
        }
    }

    @Test
    fun `el fondo global contrasta con las superficies planas de su modo`() {
        for ((name, fill) in lightSurfaces) {
            val shown = SelectionColors.compositeOver(SelectionColors.globalFor(dark = false), fill)
            assertTrue(
                "global claro sobre $name: contraste ${SelectionColors.contrastRatio(shown, fill)} < 1.9",
                SelectionColors.contrastRatio(shown, fill) >= 1.9f,
            )
        }
        for ((name, fill) in darkSurfaces) {
            val shown = SelectionColors.compositeOver(SelectionColors.globalFor(dark = true), fill)
            assertTrue(
                "global oscuro sobre $name: contraste ${SelectionColors.contrastRatio(shown, fill)} < 1.9",
                SelectionColors.contrastRatio(shown, fill) >= 1.9f,
            )
        }
    }

    @Test
    fun `el fondo de seleccion nunca deriva del acento (es neutro)`() {
        for ((_, fill) in ownBubbleFills) {
            val bg = SelectionColors.backgroundFor(fill)
            assertEquals("el resaltado debe ser neutro (blanco o negro), no una teinte", bg.red, bg.green, 0.0001f)
            assertEquals(bg.green, bg.blue, 0.0001f)
        }
    }

    private fun rgb(r: Float, g: Float, b: Float) = Color(r, g, b, 1f)
}
