package com.onyx.app.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** El parser de Markdown de la 1.0 es puro: se prueba sin UI ni escritorio. */
class MarkdownParseTest {

    @Test
    fun `encabezados listas y codigo se separan en bloques`() {
        val blocks = parseMarkdown(
            """
            # Título

            Un párrafo con **negrita**.

            - uno
            - dos

            ```kotlin
            val x = 1
            ```
            """.trimIndent(),
        )
        assertTrue(blocks.any { it is MdBlock.Heading && it.level == 1 })
        assertTrue(blocks.any { it is MdBlock.Paragraph && it.text.contains("párrafo") })
        assertEquals(2, blocks.count { it is MdBlock.Bullet })
        val code = blocks.filterIsInstance<MdBlock.Code>().single()
        assertEquals("kotlin", code.language)
        assertEquals("val x = 1", code.text)
    }

    @Test
    fun `tabla sin fila separadora y tareas`() {
        val blocks = parseMarkdown(
            """
            | A | B |
            |---|---|
            | 1 | 2 |

            - [ ] pendiente
            - [x] hecha
            """.trimIndent(),
        )
        val table = blocks.filterIsInstance<MdBlock.Table>().single()
        assertEquals(listOf(listOf("A", "B"), listOf("1", "2")), table.rows)
        val bullets = blocks.filterIsInstance<MdBlock.Bullet>()
        assertEquals(2, bullets.size)
        assertTrue(bullets[0].marker.contains("☐"))
        assertTrue(bullets[1].marker.contains("☑"))
    }

    @Test
    fun `codigo sin cerrar al final no se pierde`() {
        val blocks = parseMarkdown("antes\n\n```\nsin cierre")
        assertTrue(blocks.any { it is MdBlock.Code && it.text == "sin cierre" })
    }
}
