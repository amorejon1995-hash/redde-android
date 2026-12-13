package com.onyx.app.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Tipo de entrada de servidor, los dos transportes del alcance R0 (viabilidad §E.3). */
enum class ServerKind { API, DASHBOARD }

/**
 * Un servidor guardado. Los SECRETOS (clave API, contraseña) no viven en esta clase ni en
 * el JSON de metadatos: van al llavero del sistema (Secret Service / KWallet) o, si no hay
 * llavero disponible, a un fichero cifrado AES-GCM. Nunca en texto plano.
 */
@Serializable
data class StoredServer(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val kind: ServerKind = ServerKind.API,
    /** Raíz del servidor API (sin `/v1`) o raíz del Dashboard, según [kind]. */
    val baseUrl: String = "",
    val username: String = "",
    val model: String = "",
)

@Serializable
private data class ServerFile(val servers: List<StoredServer> = emptyList(), val activeId: String? = null)

/**
 * Almacén de servidores de la app de escritorio.
 *
 * Directorio: `$XDG_CONFIG_HOME/redde-linux` o `~/.config/redde-linux`.
 * - `servers.json`: metadatos sin secretos.
 * - Secretos: primero se intenta el Secret Service freedesktop vía `secret-tool`
 *   (en Bazzite/KDE lo sirve KWallet); si la herramienta no está o falla, se cae al
 *   fichero cifrado `secrets.enc.json` (AES-256-GCM; la clave maestra vive en
 *   `master.key`, 32 bytes aleatorios con permisos 0600 — es el sustituto documentado
 *   de la fase F0 §C, «fallback cifrado, nunca texto plano»).
 */
class ServerStore(private val dir: File = defaultDir()) {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val serversFile = File(dir, "servers.json")
    private val secretsFile = File(dir, "secrets.enc.json")
    private val masterKeyFile = File(dir, "master.key")

    var servers: List<StoredServer> = emptyList()
        private set
    var activeId: String? = null
        private set

    val active: StoredServer? get() = servers.firstOrNull { it.id == activeId } ?: servers.firstOrNull()

    init {
        load()
    }

    private fun load() {
        runCatching {
            if (serversFile.isFile) {
                val parsed = json.decodeFromString(ServerFile.serializer(), serversFile.readText())
                servers = parsed.servers
                activeId = parsed.activeId
            }
        }
    }

    private fun persist() {
        dir.mkdirs()
        serversFile.writeText(json.encodeToString(ServerFile.serializer(), ServerFile(servers, activeId)))
    }

    fun add(server: StoredServer, secret: String) {
        servers = servers + server
        activeId = server.id
        if (secret.isNotEmpty()) putSecret(server.id, secret)
        persist()
    }

    /**
     * Edita un servidor existente (paridad Mac: los servidores se editan, no solo se dan
     * de alta/baja). [secret] null = conservar el secreto guardado; una cadena (aunque
     * sea la misma) lo sustituye. El secreto secundario (`<id>:api`) no se toca aquí.
     */
    fun update(server: StoredServer, secret: String?) {
        servers = servers.map { if (it.id == server.id) server else it }
        if (secret != null && secret.isNotEmpty()) putSecret(server.id, secret)
        persist()
    }

    fun remove(id: String) {
        servers = servers.filterNot { it.id == id }
        if (activeId == id) activeId = servers.firstOrNull()?.id
        deleteSecret(id)
        persist()
    }

    fun setActive(id: String) {
        if (servers.any { it.id == id }) {
            activeId = id
            persist()
        }
    }

    // --- Secretos ---------------------------------------------------------------

    fun secretFor(id: String): String =
        secretToolLookup(id) ?: encryptedSecrets()[id].orEmpty()

    /** Guarda un secreto bajo una clave arbitraria (p. ej. `<id>:api` para la clave API de una entrada Dashboard). */
    fun putSecret(id: String, secret: String) {
        if (secretToolStore(id, secret)) return
        val all = encryptedSecrets().toMutableMap()
        all[id] = secret
        writeEncryptedSecrets(all)
    }

    private fun deleteSecret(id: String) {
        runCatching {
            ProcessBuilder("secret-tool", "clear", "service", "redde-linux", "server", id)
                .redirectErrorStream(true).start().waitFor()
        }
        val all = encryptedSecrets().toMutableMap()
        if (all.remove(id) != null) writeEncryptedSecrets(all)
    }

    /**
     * ¿Existe `secret-tool`? Ojo: `secret-tool --help` sale con código 2 en esta
     * herramienta (verificado en PC_AMO), así que la sonda no puede ser su ayuda:
     * se lanza un lookup de una clave sonda y solo la ausencia del binario
     * (IOException al arrancar el proceso) cuenta como «no disponible».
     */
    private fun secretToolAvailable(): Boolean =
        try {
            ProcessBuilder("secret-tool", "lookup", "service", "redde-linux", "server", "__probe__")
                .redirectErrorStream(true).start().waitFor()
            true
        } catch (error: java.io.IOException) {
            false
        }

    private fun secretToolStore(id: String, secret: String): Boolean {
        if (!secretToolAvailable()) return false
        return runCatching {
            val process = ProcessBuilder(
                "secret-tool", "store", "--label", "Redde Linux — $id",
                "service", "redde-linux", "server", id,
            ).redirectErrorStream(true).start()
            process.outputStream.use { it.write(secret.toByteArray(Charsets.UTF_8)) }
            process.waitFor() == 0
        }.getOrDefault(false)
    }

    private fun secretToolLookup(id: String): String? {
        if (!secretToolAvailable()) return null
        return runCatching {
            val process = ProcessBuilder("secret-tool", "lookup", "service", "redde-linux", "server", id)
                .redirectErrorStream(true).start()
            val text = process.inputStream.readBytes().toString(Charsets.UTF_8)
            if (process.waitFor() == 0 && text.isNotEmpty()) text else null
        }.getOrNull()
    }

    // --- Fallback cifrado (AES-256-GCM) ------------------------------------------

    private fun masterKey(): SecretKeySpec {
        dir.mkdirs()
        val bytes = if (masterKeyFile.isFile) {
            Base64.getDecoder().decode(masterKeyFile.readText().trim())
        } else {
            ByteArray(32).also { SecureRandom().nextBytes(it) }.also { generated ->
                masterKeyFile.writeText(Base64.getEncoder().encodeToString(generated))
                runCatching {
                    masterKeyFile.setReadable(false, false)
                    masterKeyFile.setReadable(true, true)
                    masterKeyFile.setWritable(false, false)
                    masterKeyFile.setWritable(true, true)
                }
            }
        }
        return SecretKeySpec(bytes, "AES")
    }

    private val stringMap = MapSerializer(String.serializer(), String.serializer())

    private fun encryptedSecrets(): Map<String, String> {
        if (!secretsFile.isFile) return emptyMap()
        return runCatching {
            json.decodeFromString(stringMap, secretsFile.readText())
                .mapValues { (_, value) -> decrypt(value) }
        }.getOrDefault(emptyMap())
    }

    private fun writeEncryptedSecrets(all: Map<String, String>) {
        dir.mkdirs()
        val stored = all.mapValues { (_, value) -> encrypt(value) }
        secretsFile.writeText(json.encodeToString(stringMap, stored))
    }

    private fun encrypt(plain: String): String {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, masterKey(), GCMParameterSpec(128, iv))
        val sealed = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(iv + sealed)
    }

    private fun decrypt(encoded: String): String {
        val raw = Base64.getDecoder().decode(encoded)
        val iv = raw.copyOfRange(0, 12)
        val sealed = raw.copyOfRange(12, raw.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(sealed).toString(Charsets.UTF_8)
    }

    companion object {
        fun defaultDir(): File {
            val xdg = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            return File(xdg ?: (System.getProperty("user.home") + "/.config"), "redde-linux")
        }
    }
}
