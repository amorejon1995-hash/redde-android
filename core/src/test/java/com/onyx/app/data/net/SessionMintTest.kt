package com.onyx.app.data.net

import com.onyx.app.data.model.ServerConfig
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * La frappe d'une session neuve (`POST /api/sessions` sur la base API) — ce qui rend
 * la rotation d'une conversation neuve **inconditionnelle**.
 *
 * Sans frappe, le gateway dérive l'identifiant de session de l'empreinte du premier
 * message : deux conversations qui commencent par le même mot partageaient une
 * session (vérifié en banco le 2026-12-11). Ici : la demande part sur la base API
 * avec la clé, la réponse du gateway donne l'identifiant dans son enveloppe
 * (`{"object":"hermes.session","session":{…}}`, 201), et toute autre forme de réponse
 * rend `null` — l'appelant retombe alors sur le comportement historique.
 */
class SessionMintTest {

    @Test
    fun `la session frappee rend son identifiant`() = runBlocking {
        val mint = mint { request ->
            assertEquals("POST", request.method)
            assertEquals("/api/sessions", request.url.encodedPath)
            assertEquals("Bearer installation-key", request.header("Authorization"))
            request.respond(201, """{"object":"hermes.session","session":{"id":"api_1730000000_ab12cd34","source":"api_server"}}""")
        }
        assertEquals("api_1730000000_ab12cd34", mint.mint())
    }

    @Test
    fun `une reponse sans enveloppe du gateway rend null`() = runBlocking {
        // Un serveur générique qui répondrait un `id` nu à cette route ne doit pas
        // fabriquer un identifiant de session Hermes.
        val mint = mint { request -> request.respond(200, """{"id":"autre-chose"}""") }
        assertNull(mint.mint())
    }

    @Test
    fun `un refus du serveur rend null`() = runBlocking {
        val mint = mint { request -> request.respond(401, """{"error":"unauthorized"}""") }
        assertNull(mint.mint())
    }

    private fun mint(answer: (Request) -> Response): SessionMint {
        val http = OkHttpClient.Builder().addInterceptor { chain -> answer(chain.request()) }.build()
        val config = ServerConfig(
            id = "test",
            baseUrl = "https://hermes.test",
            apiKey = "installation-key",
        )
        return SessionMint(config, http)
    }

    private fun Request.respond(code: Int, body: String): Response = Response.Builder()
        .request(this)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("test")
        .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
        .build()
}
