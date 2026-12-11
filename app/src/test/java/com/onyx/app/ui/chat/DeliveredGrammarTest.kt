package com.onyx.app.ui.chat

import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.net.TransportError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **La gramática de entrega de Hermes** (Redde 1.3.112, error #15).
 *
 * Hasta esta rebanada, `DeliveredFiles.of` solo veía rutas absolutas desnudas: la respuesta
 * real del bot de la tienda 66 («Ruta: `/home/debian/hermes/ofertas/presidente-66-oficial.txt`»)
 * pasaba porque la ruta iba entre backticks y era absoluta, pero las formas **nativas** de
 * entrega de Hermes — las que la referencia lee en `ServeMedia.candidates` — no producían
 * ningún archivo: ni `MEDIA:`, ni `[IMAGE: …]`, ni `::preview{…}`, ni rutas relativas.
 */
class DeliveredGrammarTest {

    private fun paths(text: String): List<String> =
        DeliveredFiles.of(listOf(text), limit = 20).map { it.path }

    @Test
    fun `MEDIA con ruta absoluta`() {
        assertEquals(
            listOf("/home/debian/hermes/ofertas/presidente-66-oficial.txt"),
            paths("Aquí está el archivo. MEDIA:/home/debian/hermes/ofertas/presidente-66-oficial.txt"),
        )
    }

    @Test
    fun `MEDIA entre comillas admite espacios`() {
        assertEquals(
            listOf("/tmp/mi foto final.png"),
            paths("MEDIA:\"/tmp/mi foto final.png\""),
        )
    }

    @Test
    fun `MEDIA sin comillas con espacios llega hasta la extension`() {
        assertEquals(
            listOf("/tmp/mi foto final.png"),
            paths("MEDIA:/tmp/mi foto final.png listo"),
        )
    }

    @Test
    fun `MEDIA relativo y MEDIA de nombre pelado`() {
        assertEquals(listOf("informes/semana.pdf"), paths("MEDIA:informes/semana.pdf"))
        assertEquals(listOf("reporte.md"), paths("MEDIA:reporte.md"))
    }

    @Test
    fun `MEDIA al final de la frase no se come el punto`() {
        assertEquals(listOf("/tmp/a.pdf"), paths("Abre MEDIA:/tmp/a.pdf."))
    }

    @Test
    fun `MEDIA con una direccion web no la parte como ruta del servidor`() {
        // La etiqueta MEDIA: de una web no es un archivo (la referencia la rechaza), y el
        // escaneo general solo conserva la dirección entera, jamás su cola `/a.png`.
        assertEquals(
            listOf("https://example.com/a.png"),
            paths("MEDIA:https://example.com/a.png"),
        )
    }

    @Test
    fun `IMAGE entre corchetes`() {
        assertEquals(listOf("/tmp/captura.png"), paths("[IMAGE: /tmp/captura.png]"))
    }

    @Test
    fun `preview con file entre comillas dobles y simples`() {
        assertEquals(listOf("/tmp/pagina.html"), paths("::preview{file=\"/tmp/pagina.html\"}"))
        assertEquals(listOf("borrador/nota.txt"), paths("::preview{file='borrador/nota.txt'}"))
    }

    @Test
    fun `imagen markdown de un archivo del servidor`() {
        assertEquals(listOf("/tmp/foto.jpg"), paths("![foto](file:///tmp/foto.jpg)"))
        assertEquals(listOf("/tmp/foto.jpg"), paths("![foto](/tmp/foto.jpg)"))
    }

    @Test
    fun `ruta desde el hogar`() {
        assertEquals(
            listOf("~/hermes/ofertas/nota.txt"),
            paths("Ruta: ~/hermes/ofertas/nota.txt"),
        )
    }

    @Test
    fun `ruta relativa entre backticks y en texto corrido`() {
        assertEquals(
            listOf("ofertas/presidente-66-oficial.txt"),
            paths("Guardado en `ofertas/presidente-66-oficial.txt`."),
        )
        assertEquals(
            listOf("informes/semana.pdf"),
            paths("Lo dejé en informes/semana.pdf para ti."),
        )
        assertEquals(listOf("./foto.png"), paths("Mira ./foto.png"))
    }

    @Test
    fun `un dominio no es una carpeta del servidor`() {
        assertEquals(emptyList<String>(), paths("Mira example.com/a.png cuando puedas"))
    }

    @Test
    fun `la misma ruta por dos gramaticas sale una vez y en orden del texto`() {
        assertEquals(
            listOf("/tmp/a.pdf"),
            paths("MEDIA:/tmp/a.pdf y también /tmp/a.pdf"),
        )
        assertEquals(
            listOf("informes/semana.pdf", "/tmp/a.pdf"),
            paths("Primero informes/semana.pdf y luego MEDIA:/tmp/a.pdf"),
        )
    }

    // — El aviso veraz del modo una-clave ————————————————————————————————————————

    @Test
    fun `sin contrasena del Dashboard la entrega pide su sesion`() {
        val clave = ServerConfig(id = "banco", baseUrl = "http://127.0.0.1:8642", apiKey = "la-clave")
        assertTrue(
            "con solo la llave no hay sesión de Dashboard que sirva archivos",
            DeliveredFiles.needsDashboardLogin(clave),
        )
        val contrasena = clave.copy(serveUsername = "alfredo", servePassword = "la-del-banco")
        assertFalse(
            "con usuario y contraseña del Dashboard la descarga sí puede salir",
            DeliveredFiles.needsDashboardLogin(contrasena),
        )
    }

    @Test
    fun `el 401 de archivos dice el aviso de la sesion y no un codigo`() {
        assertEquals(
            DeliveredFiles.dashboardLoginNotice(),
            DeliveredFiles.failureText(TransportError.Http(401, "invalid_or_expired_session")),
        )
        assertEquals(
            DeliveredFiles.dashboardLoginNotice(),
            DeliveredFiles.failureText(TransportError.SignInRequired),
        )
    }

    @Test
    fun `la directiva MEDIA del banner no se muestra como texto`() {
        val text = "Aquí está el banner de la tienda 66.\n" +
            "MEDIA:/home/debian/hermes/ofertas/presidente-66-banner.png\n" +
            "¿Quieres que lo cambie?"
        assertEquals(
            "Aquí está el banner de la tienda 66.\n\n¿Quieres que lo cambie?",
            DeliveredFiles.displayText(text),
        )
    }

    @Test
    fun `un mensaje que es solo la directiva queda vacio`() {
        assertEquals(
            "",
            DeliveredFiles.displayText("MEDIA:/home/debian/hermes/ofertas/presidente-66-banner.png"),
        )
    }

    @Test
    fun `la ruta en prosa se queda, es la frase del autor`() {
        val text = "El archivo está en /home/debian/hermes/ofertas/presidente-66-oficial.txt, ábrelo cuando puedas."
        assertEquals(text, DeliveredFiles.displayText(text))
    }

    @Test
    fun `IMAGE, preview y markdown tambien se cortan del texto`() {
        assertEquals("Mira:", DeliveredFiles.displayText("Mira: [IMAGE: /tmp/a.png]"))
        assertEquals("La página:", DeliveredFiles.displayText("La página: ::preview{file=\"p.html\"}"))
        assertEquals("Foto:", DeliveredFiles.displayText("Foto: ![la foto](/tmp/a.png)"))
    }

    @Test
    fun `la directiva entre backticks se corta entera`() {
        assertEquals("Va:", DeliveredFiles.displayText("Va: `MEDIA:/tmp/a.png`"))
    }

    @Test
    fun `MEDIA sin extension conocida no es directiva y se queda`() {
        val text = "MEDIA:hello a todos"
        assertEquals(text, DeliveredFiles.displayText(text))
    }

    @Test
    fun `relativo del servidor no es local del aparato`() {
        assertTrue(DeliveredFiles.isServerRelative("ofertas/presidente-66-oficial.txt"))
        assertFalse(DeliveredFiles.isServerRelative("/home/debian/hermes/ofertas/x.txt"))
        assertFalse(DeliveredFiles.isServerRelative("~/x.txt"))
        assertFalse("un nombre pelado sigue siendo del aparato", DeliveredFiles.isServerRelative("image.png"))
        assertFalse(DeliveredFiles.isLocalPath("ofertas/presidente-66-oficial.txt"))
        assertTrue(DeliveredFiles.isLocalPath("image.png"))
    }
}
