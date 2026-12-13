package com.onyx.app.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Los glifos de la app de escritorio, dibujados con Canvas: los equivalentes de los
 * símbolos SF de la original (sun.max, alarm, el tablero, sparkles, micrófono, onda de
 * voz…) sin depender de fuentes de iconos. Cada uno se pinta en un lienzo cuadrado.
 */

@Composable
fun SunIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = center
        val r = size.minDimension * 0.22f
        drawCircle(color, radius = r, center = c)
        val inner = r * 1.45f
        val outer = r * 2.05f
        for (i in 0 until 8) {
            val a = (PI / 4 * i).toFloat()
            drawLine(
                color,
                Offset(c.x + cos(a) * inner, c.y + sin(a) * inner),
                Offset(c.x + cos(a) * outer, c.y + sin(a) * outer),
                strokeWidth = size.minDimension * 0.075f,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
fun AlarmIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = Offset(center.x, center.y + size.minDimension * 0.06f)
        val r = size.minDimension * 0.30f
        val w = size.minDimension * 0.075f
        drawCircle(color, radius = r, center = c, style = Stroke(width = w))
        // Las campanas de la alarma.
        drawLine(color, Offset(c.x - r * 0.95f, c.y - r * 0.80f), Offset(c.x - r * 0.45f, c.y - r * 1.25f), strokeWidth = w, cap = StrokeCap.Round)
        drawLine(color, Offset(c.x + r * 0.95f, c.y - r * 0.80f), Offset(c.x + r * 0.45f, c.y - r * 1.25f), strokeWidth = w, cap = StrokeCap.Round)
        // Las manecillas: las doce y las cuatro.
        drawLine(color, Offset(c.x, c.y), Offset(c.x, c.y - r * 0.62f), strokeWidth = w, cap = StrokeCap.Round)
        drawLine(color, Offset(c.x, c.y), Offset(c.x + r * 0.48f, c.y + r * 0.36f), strokeWidth = w, cap = StrokeCap.Round)
    }
}

@Composable
fun BoardIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val cell = size.minDimension * 0.36f
        val gap = size.minDimension * 0.12f
        val x0 = (size.width - cell * 2 - gap) / 2
        val y0 = (size.height - cell * 2 - gap) / 2
        val corner = CornerRadius(cell * 0.28f, cell * 0.28f)
        for (row in 0..1) for (col in 0..1) {
            drawRoundRect(
                color,
                topLeft = Offset(x0 + col * (cell + gap), y0 + row * (cell + gap)),
                size = Size(cell, cell),
                cornerRadius = corner,
            )
        }
    }
}

@Composable
fun SparklesIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        fun star(cx: Float, cy: Float, r: Float) {
            val path = Path()
            val waist = r * 0.16f
            path.moveTo(cx, cy - r)
            path.quadraticTo(cx + waist, cy - waist, cx + r, cy)
            path.quadraticTo(cx + waist, cy + waist, cx, cy + r)
            path.quadraticTo(cx - waist, cy + waist, cx - r, cy)
            path.quadraticTo(cx - waist, cy - waist, cx, cy - r)
            path.close()
            drawPath(path, color)
        }
        star(size.width * 0.40f, size.height * 0.42f, size.minDimension * 0.34f)
        star(size.width * 0.74f, size.height * 0.70f, size.minDimension * 0.18f)
    }
}

@Composable
fun PlusIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.minDimension * 0.09f
        val arm = size.minDimension * 0.32f
        drawLine(color, Offset(center.x - arm, center.y), Offset(center.x + arm, center.y), strokeWidth = w, cap = StrokeCap.Round)
        drawLine(color, Offset(center.x, center.y - arm), Offset(center.x, center.y + arm), strokeWidth = w, cap = StrokeCap.Round)
    }
}

@Composable
fun MicIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.minDimension * 0.075f
        val bodyW = size.minDimension * 0.30f
        val bodyH = size.minDimension * 0.52f
        val left = center.x - bodyW / 2
        val top = center.y - bodyH / 2 - size.minDimension * 0.08f
        drawRoundRect(color, topLeft = Offset(left, top), size = Size(bodyW, bodyH), cornerRadius = CornerRadius(bodyW / 2, bodyW / 2))
        // El arco que lo recoge y el pie.
        val arcR = size.minDimension * 0.30f
        drawArc(
            color,
            startAngle = 20f, sweepAngle = 140f, useCenter = false,
            topLeft = Offset(center.x - arcR, center.y - arcR - size.minDimension * 0.02f),
            size = Size(arcR * 2, arcR * 2),
            style = Stroke(width = w, cap = StrokeCap.Round),
        )
        drawLine(
            color,
            Offset(center.x, center.y + arcR * 0.72f),
            Offset(center.x, center.y + arcR * 1.05f),
            strokeWidth = w, cap = StrokeCap.Round,
        )
    }
}

@Composable
fun WaveformIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val heights = listOf(0.30f, 0.55f, 0.95f, 0.70f, 0.42f)
        val barW = size.minDimension * 0.10f
        val gap = size.minDimension * 0.075f
        val total = barW * heights.size + gap * (heights.size - 1)
        var x = center.x - total / 2
        for (h in heights) {
            val bh = size.minDimension * h
            drawRoundRect(
                color,
                topLeft = Offset(x, center.y - bh / 2),
                size = Size(barW, bh),
                cornerRadius = CornerRadius(barW / 2, barW / 2),
            )
            x += barW + gap
        }
    }
}

@Composable
fun SearchIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val r = size.minDimension * 0.30f
        val c = Offset(center.x - size.minDimension * 0.06f, center.y - size.minDimension * 0.06f)
        val w = size.minDimension * 0.085f
        drawCircle(color, radius = r, center = c, style = Stroke(width = w))
        drawLine(
            color,
            Offset(c.x + r * 0.72f, c.y + r * 0.72f),
            Offset(c.x + r * 1.35f, c.y + r * 1.35f),
            strokeWidth = w, cap = StrokeCap.Round,
        )
    }
}

@Composable
fun CheckIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.minDimension * 0.11f
        val path = Path()
        path.moveTo(size.width * 0.22f, size.height * 0.54f)
        path.lineTo(size.width * 0.42f, size.height * 0.74f)
        path.lineTo(size.width * 0.80f, size.height * 0.28f)
        drawPath(path, color, style = Stroke(width = w, cap = StrokeCap.Round))
    }
}

@Composable
fun ChevronDownIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.minDimension * 0.11f
        val path = Path()
        path.moveTo(size.width * 0.26f, size.height * 0.36f)
        path.lineTo(size.width * 0.50f, size.height * 0.62f)
        path.lineTo(size.width * 0.74f, size.height * 0.36f)
        drawPath(path, color, style = Stroke(width = w, cap = StrokeCap.Round))
    }
}

@Composable
fun ChevronRightIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.minDimension * 0.11f
        val path = Path()
        path.moveTo(size.width * 0.38f, size.height * 0.24f)
        path.lineTo(size.width * 0.64f, size.height * 0.50f)
        path.lineTo(size.width * 0.38f, size.height * 0.76f)
        drawPath(path, color, style = Stroke(width = w, cap = StrokeCap.Round))
    }
}

@Composable
fun DotsIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val r = size.minDimension * 0.07f
        for (i in -1..1) {
            drawCircle(color, radius = r, center = Offset(center.x + i * size.minDimension * 0.26f, center.y))
        }
    }
}

/** El cuadrado con el lápiz de «nueva conversación» de la cabecera del chat. */
@Composable
fun ComposeIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.minDimension * 0.075f
        val inset = size.minDimension * 0.16f
        val corner = CornerRadius(size.minDimension * 0.14f, size.minDimension * 0.14f)
        // El cuadrado abierto por la esquina del lápiz.
        val path = Path()
        val l = inset; val t = inset; val r = size.width - inset; val b = size.height - inset
        path.moveTo(r * 0.62f, t)
        path.lineTo(r, t)
        path.lineTo(r, b)
        path.lineTo(l, b)
        path.lineTo(l, t)
        path.lineTo(r * 0.38f, t)
        drawPath(path, color, style = Stroke(width = w, cap = StrokeCap.Round))
        // El lápiz, en diagonal.
        drawLine(
            color,
            Offset(size.width * 0.44f, size.height * 0.56f),
            Offset(size.width * 0.78f, size.height * 0.22f),
            strokeWidth = w, cap = StrokeCap.Round,
        )
    }
}

@Composable
fun CopyIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.minDimension * 0.07f
        val corner = CornerRadius(size.minDimension * 0.10f, size.minDimension * 0.10f)
        drawRoundRect(
            color,
            topLeft = Offset(size.width * 0.34f, size.height * 0.30f),
            size = Size(size.width * 0.52f, size.height * 0.56f),
            cornerRadius = corner,
            style = Stroke(width = w),
        )
        val path = Path()
        path.moveTo(size.width * 0.66f, size.height * 0.30f)
        path.lineTo(size.width * 0.66f, size.height * 0.14f)
        path.lineTo(size.width * 0.14f, size.height * 0.14f)
        path.lineTo(size.width * 0.14f, size.height * 0.70f)
        path.lineTo(size.width * 0.34f, size.height * 0.70f)
        drawPath(path, color, style = Stroke(width = w, cap = StrokeCap.Round))
    }
}

@Composable
fun SendIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.minDimension * 0.11f
        drawLine(color, Offset(center.x, center.y + size.minDimension * 0.30f), Offset(center.x, center.y - size.minDimension * 0.30f), strokeWidth = w, cap = StrokeCap.Round)
        val path = Path()
        path.moveTo(center.x - size.minDimension * 0.20f, center.y - size.minDimension * 0.10f)
        path.lineTo(center.x, center.y - size.minDimension * 0.32f)
        path.lineTo(center.x + size.minDimension * 0.20f, center.y - size.minDimension * 0.10f)
        drawPath(path, color, style = Stroke(width = w, cap = StrokeCap.Round))
    }
}

@Composable
fun StopIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val s = size.minDimension * 0.36f
        drawRoundRect(
            color,
            topLeft = Offset(center.x - s / 2, center.y - s / 2),
            size = Size(s, s),
            cornerRadius = CornerRadius(s * 0.25f, s * 0.25f),
        )
    }
}

/** Un botón redondo de glifo: el círculo de acento de la voz y acciones parecidas. */
@Composable
fun GlyphCircle(
    background: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    androidx.compose.foundation.layout.Box(
        modifier = modifier.background(background, androidx.compose.foundation.shape.CircleShape),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) { content() }
}
