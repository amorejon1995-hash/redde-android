package com.onyx.app.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * El almacén de servidores: los metadatos van en claro a servers.json y los secretos
 * NUNCA (van al llavero o al fichero cifrado). La edición (1.0) conserva el secreto
 * cuando no se pasa uno nuevo.
 */
class ServerStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `alta edicion y secreto nunca en claro`() {
        val dir = folder.newFolder("cfg")
        val store = ServerStore(dir)
        val server = StoredServer(
            name = "Hermes Dashboard",
            kind = ServerKind.DASHBOARD,
            baseUrl = "https://example.invalid",
            username = "alfredo",
        )
        store.add(server, "secreto-de-prueba")

        val json = File(dir, "servers.json").readText()
        assertTrue(json.contains("Hermes Dashboard"))
        assertFalse("el secreto no puede aparecer en servers.json", json.contains("secreto-de-prueba"))
        assertEquals("secreto-de-prueba", store.secretFor(server.id))

        // Edición sin secreto nuevo: se conserva el guardado.
        store.update(server.copy(name = "Renombrado", model = "modelo-x"), secret = null)
        val reloaded = ServerStore(dir)
        assertEquals("Renombrado", reloaded.servers.single().name)
        assertEquals("modelo-x", reloaded.servers.single().model)
        assertEquals("secreto-de-prueba", reloaded.secretFor(server.id))

        // Edición con secreto nuevo: lo sustituye.
        store.update(server.copy(name = "Renombrado"), secret = "otro-secreto")
        assertEquals("otro-secreto", ServerStore(dir).secretFor(server.id))

        // Baja: desaparece de la lista y su secreto también.
        store.remove(server.id)
        assertTrue(ServerStore(dir).servers.isEmpty())
        assertEquals("", ServerStore(dir).secretFor(server.id))
    }
}
