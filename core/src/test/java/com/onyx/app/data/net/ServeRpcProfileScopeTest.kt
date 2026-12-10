package com.onyx.app.data.net

import com.onyx.app.data.model.ServerConfig
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test

/**
 * **Le routage par profil des verbes du tour** (Redde 1.3.107, erreur #10).
 *
 * Le gateway tient les abonnements de session **par connexion** et route chaque appel
 * selon `params.profile` vers la connexion sœur du profil — celle où `session.resume` a
 * posé l'abonnement. Avant la 1.3.107, `prompt.submit` ne portait **pas** le profil : il
 * tombait sur la connexion principale (`profile=default`), sans abonnement, et le gateway
 * refusait l'envoi : `permission_denied … detail=resume required` (journal du gateway,
 * 2026-12-10 03:27:01 UTC, conversation Helper A).
 *
 * Le verrou : les verbes du tour portent le profil ; les verbes que le contrat du gateway
 * (`_PROFILE_IMPLICIT`) ne route pas restent sans profil — un `profile` non admis y
 * vaudrait un `invalid_params`.
 */
class ServeRpcProfileScopeTest {

    private val rpc = ServeRpc(
        ServerConfig(
            id = "test-profile-scope",
            baseUrl = "http://10.0.2.2:8890",
            serveBaseUrl = "http://10.0.2.2:8890",
            apiKey = "cle",
            hermesProfile = "helper-a",
        ),
    )

    private fun profileOf(method: String): String? {
        val params = buildJsonObject { put("session_id", "s1") }
        return rpc.withProfile(method, params)["profile"]?.jsonPrimitive?.content
    }

    @Test fun turnVerbsCarryTheProfile() {
        for (method in listOf(
            "prompt.submit", "session.interrupt", "session.info",
            "approval.respond", "clarify.respond", "image.attach_bytes",
        )) {
            assertEquals("$method doit porter le profil", "helper-a", profileOf(method))
        }
    }

    @Test fun alreadyScopedVerbsStillCarryIt() {
        for (method in listOf("session.create", "session.resume", "session.list", "chat.send")) {
            assertEquals("$method doit porter le profil", "helper-a", profileOf(method))
        }
    }

    @Test fun unroutedVerbsStayWithoutProfile() {
        for (method in listOf(
            "session.steer", "session.usage", "session.context_breakdown",
            "session.active_list", "session.undo", "session.delete", "clarify.lock",
        )) {
            assertNull("$method ne doit pas porter le profil", profileOf(method))
        }
    }

    @Test fun otherParamsArePreserved() {
        val params = buildJsonObject {
            put("session_id", "s1")
            put("text", "hola")
        }
        val routed = rpc.withProfile("prompt.submit", params)
        assertEquals("s1", routed["session_id"]?.jsonPrimitive?.content)
        assertEquals("hola", routed["text"]?.jsonPrimitive?.content)
        assertEquals("helper-a", routed["profile"]?.jsonPrimitive?.content)
    }
}
