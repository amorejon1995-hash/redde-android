package com.onyx.app.ui.settings

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.printToString
import com.onyx.app.data.model.ServerConfig
import com.onyx.app.ui.theme.OnyxAppTheme
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Reproducción del error #49 (mantenimiento del Gateway «como pintado»):
 * un Dashboard falso (MockWebServer) responde a las rutas que la pantalla lee,
 * y el test toca «Restart Gateway…» esperando el diálogo de confirmación.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GatewayMaintenanceReproTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var server: MockWebServer
    private val restartPosts = CopyOnWriteArrayList<String>()
    private val seenPaths = CopyOnWriteArrayList<String>()

    private fun json(body: String): MockResponse =
        MockResponse().setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody(body)

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path ?: ""
                seenPaths += path
                return when {
                    path.contains("auth/password-login") -> json("""{"ok":true}""")
                        .setHeader("Set-Cookie", "session=bench; Path=/")
                    path.contains("api/system/stats") -> json("""{"host":"bench"}""")
                    path.contains("api/status") -> json("""{"version":"1.0.0","gateway_running":true}""")
                    path.contains("api/mcp/servers") -> json("""{"servers":[]}""")
                    path.contains("api/hermes/update/check") ->
                        json("""{"available":true,"current":"1.0.0","latest":"1.0.1","summary":""}""")
                    path.contains("api/gateway/restart") -> {
                        restartPosts += path
                        json("""{"ok":true}""")
                    }
                    path.contains("api/actions/") -> json("""{"lines":[]}""")
                    else -> MockResponse().setResponseCode(404).setBody("{}")
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun tocarRestartMuestraElDialogoDeConfirmacion() {
        val config = ServerConfig(
            id = "bench",
            serveBaseUrl = server.url("/").toString(),
            serveUsername = "alfredo",
            servePassword = "bench",
        )
        lateinit var vm: GatewayViewModel
        compose.runOnUiThread { vm = GatewayViewModel(config) }
        compose.setContent {
            OnyxAppTheme {
                GatewayScreen(viewModel = vm, onBack = {}, onOpenLogs = {})
            }
        }
        // Robolectric pausa el looper principal: hay que bombearlo a mano para que
        // las continuaciones de viewModelScope (que vuelven de la red) avancen.
        val limite = System.currentTimeMillis() + 20_000
        while (vm.state.value.status == null && System.currentTimeMillis() < limite) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        val cargado = vm.state.value.status != null
        if (!cargado) {
            val st = vm.state.value
            throw AssertionError(
                "DIAG estado: loading=${st.loading} problem=${st.problem} " +
                    "status=${st.status} peticiones=${server.requestCount} rutas=$seenPaths",
            )
        }
        compose.waitForIdle()

        // La sección de mantenimiento cargó (la versión viene de checkUpdate).
        compose.onNodeWithText("Restart Gateway…").performScrollTo().assertIsDisplayed()

        // El toque debe abrir la confirmación de la casa.
        compose.onNodeWithText("Restart Gateway…").performClick()
        val limite2 = System.currentTimeMillis() + 10_000
        var dialogo = false
        while (System.currentTimeMillis() < limite2) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            dialogo = compose.onAllNodesWithText("Restart the gateway?")
                .fetchSemanticsNodes().isNotEmpty()
            if (dialogo) break
            Thread.sleep(50)
        }
        if (!dialogo) {
            val dialogs = compose.onAllNodes(isDialog()).fetchSemanticsNodes().size
            val tree = compose.onRoot(useUnmergedTree = true).printToString()
            throw AssertionError(
                "DIAG sin diálogo tras tocar Restart. dialogs=$dialogs working=${vm.state.value.working} " +
                    "outcome=${vm.state.value.outcome} peticiones=${server.requestCount} rutas=$seenPaths\n$tree",
            )
        }
        compose.onNodeWithText("Restart the gateway?").assertIsDisplayed()

        // Y confirmar debe disparar el POST al Dashboard.
        compose.onNodeWithText("Restart", substring = false).performClick()
        val limite3 = System.currentTimeMillis() + 10_000
        while (restartPosts.isEmpty() && System.currentTimeMillis() < limite3) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        assertTrue("el POST api/gateway/restart llegó al Dashboard", restartPosts.isNotEmpty())
    }

    @Test
    fun checkForUpdatesSinNovedadMantieneBotonYMuestraEstadoAlDia() {
        val checkRequests = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.endsWith("/auth/password-login") || path.endsWith("auth/password-login") ->
                        MockResponse().setResponseCode(200)
                            .addHeader("Set-Cookie", "hermes_session=test-cookie; Path=/")
                            .setBody("""{"ok":true}""")
                    path.contains("api/gateway/status") ->
                        MockResponse().setResponseCode(200)
                            .setBody("""{"running":true,"version":"1.2.3","pid":4242}""")
                    path.contains("api/mcp/servers") ->
                        MockResponse().setResponseCode(200).setBody("""{"servers":[]}""")
                    path.contains("api/hermes/update/check") -> {
                        checkRequests.add(path)
                        MockResponse().setResponseCode(200)
                            .setBody("""{"available":false,"current":"1.2.3","latest":"","summary":""}""")
                    }
                    else -> MockResponse().setResponseCode(200).setBody("{}")
                }
            }
        }

        val config = ServerConfig(
            id = "bench",
            serveBaseUrl = server.url("/").toString(),
            serveUsername = "alfredo",
            servePassword = "bench",
        )
        lateinit var vm: GatewayViewModel
        compose.runOnUiThread { vm = GatewayViewModel(config) }

        compose.setContent {
            OnyxAppTheme {
                GatewayScreen(viewModel = vm, onBack = {}, onOpenLogs = {})
            }
        }

        val limite = System.currentTimeMillis() + 10_000
        while (vm.state.value.loading && System.currentTimeMillis() < limite) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            Thread.sleep(50)
        }

        // No debe mostrar "Update Hermes…" cuando available=false y latest="".
        assertTrue(compose.onAllNodesWithText("Update Hermes…").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("Check for Updates").performScrollTo().assertIsDisplayed()

        val prevCount = checkRequests.size
        compose.onNodeWithText("Check for Updates").performClick()

        val limite2 = System.currentTimeMillis() + 10_000
        while ((checkRequests.size == prevCount || vm.state.value.checkingUpdates) &&
            System.currentTimeMillis() < limite2
        ) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            Thread.sleep(50)
        }

        assertTrue("Check for Updates disparó nueva consulta", checkRequests.size > prevCount)
        compose.onNodeWithText("Check for Updates").assertIsDisplayed()
        compose.onNodeWithText("Hermes 1.2.3 is up to date.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun updateHermesDisponibleMuestraConfirmacionYDisparaPost() {
        val updatePosts = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.endsWith("/auth/password-login") || path.endsWith("auth/password-login") ->
                        MockResponse().setResponseCode(200)
                            .addHeader("Set-Cookie", "hermes_session=test-cookie; Path=/")
                            .setBody("""{"ok":true}""")
                    path.contains("api/gateway/status") ->
                        MockResponse().setResponseCode(200)
                            .setBody("""{"running":true,"version":"1.2.3","pid":4242}""")
                    path.contains("api/mcp/servers") ->
                        MockResponse().setResponseCode(200).setBody("""{"servers":[]}""")
                    path.contains("api/hermes/update/check") ->
                        MockResponse().setResponseCode(200)
                            .setBody("""{"available":true,"current":"1.2.3","latest":"1.2.4","summary":"v1.2.4"}""")
                    path.contains("api/hermes/update") && request.method == "POST" -> {
                        updatePosts.add(path)
                        MockResponse().setResponseCode(200)
                            .setBody("""{"action_id":"upd-1","ok":true}""")
                    }
                    path.contains("api/actions/upd-1") ->
                        MockResponse().setResponseCode(200)
                            .setBody("""{"status":"done","lines":["Updated to 1.2.4"]}""")
                    else -> MockResponse().setResponseCode(200).setBody("{}")
                }
            }
        }

        val config = ServerConfig(
            id = "bench",
            serveBaseUrl = server.url("/").toString(),
            serveUsername = "alfredo",
            servePassword = "bench",
        )
        lateinit var vm: GatewayViewModel
        compose.runOnUiThread { vm = GatewayViewModel(config) }

        compose.setContent {
            OnyxAppTheme {
                GatewayScreen(viewModel = vm, onBack = {}, onOpenLogs = {})
            }
        }

        val limite = System.currentTimeMillis() + 10_000
        while (vm.state.value.loading && System.currentTimeMillis() < limite) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            Thread.sleep(50)
        }

        compose.onNodeWithText("Update Hermes…").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Update Hermes…").performClick()

        val limite2 = System.currentTimeMillis() + 10_000
        while (compose.onAllNodesWithText("Update Hermes?").fetchSemanticsNodes().isEmpty() &&
            System.currentTimeMillis() < limite2
        ) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            Thread.sleep(50)
        }
        compose.onNodeWithText("Update Hermes?").assertIsDisplayed()
        compose.onNodeWithText("Update Hermes", substring = false).performClick()

        val limite3 = System.currentTimeMillis() + 10_000
        while (updatePosts.isEmpty() && System.currentTimeMillis() < limite3) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        assertTrue("el POST api/hermes/update llegó al Dashboard", updatePosts.isNotEmpty())
    }

    @Test
    fun sondaPorCapas() {
        val config = ServerConfig(
            id = "bench",
            serveBaseUrl = server.url("/").toString(),
            serveUsername = "alfredo",
            servePassword = "bench",
        )
        val api = com.onyx.app.data.net.ServeGatewayApi(com.onyx.app.data.net.ServeClient(config))
        kotlinx.coroutines.runBlocking {
            println("SONDA status...")
            val st = api.status()
            println("SONDA status OK: gatewayOk=${st.gatewayOk} version=${st.version}")
            println("SONDA mcpServers...")
            val servers = api.mcpServers()
            println("SONDA mcpServers OK: ${servers.size}")
            println("SONDA checkUpdate...")
            val upd = api.checkUpdate()
            println("SONDA checkUpdate OK: $upd")
        }
        println("SONDA rutas vistas: $seenPaths")
    }
}
