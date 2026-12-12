package com.onyx.app.data.local

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * **Quién puede llamar a este teléfono, por conexión** (Redde 1.3.118, R7): los perfiles
 * que la persona deja llamar en cada servidor (`Settings.callersHere` de la referencia),
 * y lo último que se le dijo a su plugin — el comando `calls` solo viaja cuando lo que
 * habría que decir cambia, como hace la referencia (`AgentCalls.publish`).
 *
 * El ámbito es el id de la conexión, el mismo que lleva su emparejamiento: los agentes de
 * un Hermes no son los de otro. El interruptor maestro («Let Agents Call Me») es global y
 * vive en `SettingsRepository`; con él apagado, lo publicado es «none» haya lo que haya
 * aquí guardado.
 */
class AgentCallersStore(private val text: TextStore) {

    constructor(context: Context) : this(PreferencesTextStore(context, PREFERENCES))

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Los perfiles que pueden llamar en esta conexión; vacío = nadie (aún). */
    fun callers(scope: String): List<String> =
        read(scope)?.get("callers")?.jsonPrimitive?.contentOrNull
            ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?: emptyList()

    fun setCallers(scope: String, callers: List<String>) {
        val clean = callers.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        write(scope, read(scope), "callers", clean.joinToString(","))
    }

    /** El comando `calls …` que este teléfono le dijo por última vez a esta conexión. */
    fun published(scope: String): String? =
        read(scope)?.get("published")?.jsonPrimitive?.contentOrNull?.ifEmpty { null }

    fun setPublished(scope: String, command: String) {
        write(scope, read(scope), "published", command)
    }

    private fun read(scope: String): JsonObject? {
        val raw = text.get("agent-callers:$scope") ?: return null
        return runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
    }

    private fun write(scope: String, base: JsonObject?, key: String, value: String) {
        val merged = buildJsonObject {
            base?.forEach { (k, v) -> put(k, v) }
            put(key, value)
        }
        text.put("agent-callers:$scope", merged.toString())
    }

    companion object {
        const val PREFERENCES = "onyx_agent_callers"
    }
}
