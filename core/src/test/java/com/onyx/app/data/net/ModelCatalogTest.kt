package com.onyx.app.data.net

import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.Transport
import com.onyx.app.ui.design.ProfileState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le lecteur de `GET /v1/models`.
 *
 * Le serveur ne rend pas les mêmes champs d'une version à l'autre : ce test vérifie que le lecteur
 * **garde ce qui est présent** et **n'invente rien** — un endpoint nu ne donne que l'identifiant, et
 * le modèle n'a alors **aucun prix**.
 */
class ModelCatalogTest {

    @Test
    fun `un endpoint nu ne donne que l identifiant, sans prix`() {
        val body = """{"data":[{"id":"gpt-5"},{"id":"anthropic/claude-4"}]}"""
        val models = ModelCatalog.parse(body)
        assertEquals(listOf("gpt-5", "anthropic/claude-4"), models.map { it.id })
        assertEquals("local", models[0].provider)
        assertNull("aucun prix ne doit être inventé", models[0].subtitle().let { if (it == "local") null else it })
        assertNull(models[0].priceLine())
        assertEquals(0, models[0].contextLength ?: 0)
    }

    @Test
    fun `un endpoint riche garde le fournisseur, le contexte et le tarif`() {
        val body = """
            {"data":[
              {"id":"openai/gpt-5","owned_by":"openai","context_length":400000,
               "pricing":{"prompt":"0.000003","completion":"0.000015"}}
            ]}
        """.trimIndent()
        val model = ModelCatalog.parse(body).single()
        assertEquals("openai", model.provider)
        assertEquals(400_000, model.contextLength)
        assertEquals(3.0, model.promptPricePerMTok!!, 1e-9)
        assertEquals(15.0, model.completionPricePerMTok!!, 1e-9)
        assertEquals("openai · \$3 in · \$15 out", model.subtitle())
    }

    @Test
    fun `un tableau nu est accepte aussi`() {
        val models = ModelCatalog.parse("""[{"id":"a"},{"id":"b"}]""")
        assertEquals(listOf("a", "b"), models.map { it.id })
    }

    @Test
    fun `un corps illisible rend une liste vide, jamais une exception`() {
        assertTrue(ModelCatalog.parse("").isEmpty())
        assertTrue(ModelCatalog.parse("not json").isEmpty())
        assertTrue(ModelCatalog.parse("""{"data":[]}""").isEmpty())
        // Une entrée sans identifiant ne se devine pas : elle est ignorée.
        assertTrue(ModelCatalog.parse("""{"data":[{"owned_by":"x"}]}""").isEmpty())
    }

    @Test
    fun `une fenetre de contexte alternative est lue`() {
        val model = ModelCatalog.parse("""{"data":[{"id":"m","context_window":128000}]}""").single()
        assertEquals(128_000, model.contextLength)
    }

    @Test
    fun `ficha 47 perfil activo llega de inmediato sin esperar a perfil lento`() = runBlocking {
        val config = ServerConfig(
            id = "srv",
            baseUrl = "https://example.invalid",
            serveBaseUrl = "https://example.invalid",
            serveUsername = "u",
            servePassword = "p",
            transport = Transport.HERMES_SESSIONS,
            hermesProfile = "kilo",
        )
        val slowGate = CompletableDeferred<Unit>()
        val firstReady = CompletableDeferred<List<ProfileCatalog>>()
        val profiles = listOf(
            ProfileRow(name = "default", model = "local-1", provider = "lmstudio"),
            ProfileRow(name = "kilo", model = "deepseek-v4", provider = "kilocode"),
        )
        val result = ModelCatalog.fetchAllProgressiveInternal(
            config = config,
            fetchProfileList = { profiles },
            fetchProfileOptions = { name, _ ->
                if (name == "default") {
                    slowGate.await()
                    listOf(ProviderModels(slug = "lmstudio", name = "LM Studio", models = listOf("local-1", "local-2")))
                } else {
                    listOf(ProviderModels(slug = "kilocode", name = "Kilo Code", models = listOf("deepseek-v4", "qwen-4")))
                }
            },
            onPartial = { snapshot ->
                val kilo = snapshot.firstOrNull { it.profile == "kilo" }
                if (kilo != null && kilo.state == ProfileState.READY && !firstReady.isCompleted) {
                    firstReady.complete(snapshot)
                    slowGate.complete(Unit)
                }
            },
        )
        val early = firstReady.await()
        assertEquals(ProfileState.READY, early.first { it.profile == "kilo" }.state)
        assertTrue(early.first { it.profile == "kilo" }.models.any { it.id == "qwen-4" })
        assertEquals(ProfileState.READY, result.first { it.profile == "default" }.state)
    }

    @Test
    fun `ficha 47 cache con TTL evita re-fetch dentro de ventana y expira despues`() = runBlocking {
        ModelCatalog.clearCache()
        val server = MockWebServer()
        var profileCalls = 0
        var optionCalls = 0
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains("login") -> MockResponse()
                        .addHeader("Set-Cookie", "hermes_session=ok; Path=/")
                        .setBody("""{"ok":true}""")
                    path.contains(ModelCatalog.PROFILES_ROUTE) -> {
                        profileCalls++
                        MockResponse().setBody("""{"profiles":[{"name":"default","model":"m1","provider":"p1"}]}""")
                    }
                    path.contains(ModelCatalog.MODEL_OPTIONS_ROUTE) -> {
                        optionCalls++
                        val model2 = if (optionCalls == 1) "m2" else "m3"
                        MockResponse().setBody("""{"providers":[{"slug":"p1","name":"P1","models":["m1","$model2"]}]}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val base = server.url("/").toString().trimEnd('/')
            val config = ServerConfig(
                id = "srv-cache",
                baseUrl = base,
                serveBaseUrl = base,
                serveUsername = "u",
                servePassword = "p",
                transport = Transport.HERMES_SESSIONS,
            )
            val t0 = 1_000_000L
            ModelCatalog.fetchProfiles(config, nowMs = t0)
            val first = ModelCatalog.fetchModelOptions(config, "default", nowMs = t0)
            assertEquals(listOf("m1", "m2"), first.single().models)
            assertEquals(1, profileCalls)
            assertEquals(1, optionCalls)

            // Dentro del TTL: no hace nuevas peticiones HTTP y cachedCatalog devuelve datos.
            val cached = ModelCatalog.cachedCatalog(config, nowMs = t0 + 60_000L)
            assertTrue(cached.single().models.any { it.id == "m2" })
            val second = ModelCatalog.fetchModelOptions(config, "default", nowMs = t0 + 60_000L)
            assertEquals(listOf("m1", "m2"), second.single().models)
            assertEquals(1, profileCalls)
            assertEquals(1, optionCalls)

            // Fuera del TTL: vuelve a consultar al servidor.
            ModelCatalog.fetchProfiles(config, nowMs = t0 + ModelCatalog.CACHE_TTL_MS + 1L)
            val third = ModelCatalog.fetchModelOptions(config, "default", nowMs = t0 + ModelCatalog.CACHE_TTL_MS + 1L)
            assertEquals(listOf("m1", "m3"), third.single().models)
            assertEquals(2, profileCalls)
            assertEquals(2, optionCalls)
        } finally {
            ModelCatalog.clearCache()
            server.shutdown()
        }
    }
}
