package com.onyx.app.data.net

import com.onyx.app.data.model.ServerConfig
import com.onyx.app.localization.OnyxLocalization
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Le client du Dashboard Hermes (`hermes serve`).
 *
 * Miroir de `HermesServeClient` côté référence
 * (Echo/Services/Transport/HermesServeClient) : la même connexion (un cookie de session
 * obtenu par `auth/password-login`), les mêmes routes (`api/…`), et la même façon de lire des
 * formes JSON qui varient d'une version du serveur à l'autre.
 *
 * C'est lui qui ouvre les écrans que seul le Dashboard connaît : Gateway, Fichiers, Contexte,
 * Cron, Kanban.
 */
class ServeClient(
    private val config: ServerConfig,
    private val httpClient: OkHttpClient = clientFor(config),
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false }

    /** Le profil Hermes visé, quand il y en a un autre que celui par défaut. */
    val profile: String? get() = config.effectiveProfile

    /** Faux tant que le Dashboard n'a pas d'adresse et d'identifiants. */
    val isConfigured: Boolean get() = config.hasServeCredentials

    private val authState = DashboardAuthState.forConfig(config)

    /** L'adresse de base, ou une erreur claire plutôt qu'une URL vide. */
    private fun base(): HttpUrl =
        config.serveBase.toHttpUrlOrNull() ?: throw TransportError.BadUrl(OnyxLocalization["empty Dashboard address"])

    /** Password sessions recover on a real request's 401, never a gateway probe. */
    suspend fun login(force: Boolean = false) = withContext(Dispatchers.IO) {
        authenticatedGeneration(if (force) authState.generation else null)
        Unit
    }

    /** Execute a replayable Dashboard request with at most one generation-aware refresh. */
    internal suspend fun executeAuthenticated(
        request: Request,
        client: OkHttpClient = httpClient,
    ): okhttp3.Response = withContext(Dispatchers.IO) {
        val base = base()
        val sameOrigin = request.url.scheme == base.scheme && request.url.host == base.host &&
            request.url.port == base.port
        if (sameOrigin && !config.hasServeCredentials) throw TransportError.SignInRequired
        // En mode mot de passe, la reprise suppose une requête sans autorisation propre :
        // c'est le login qui rouvre la session. En mode clé, elle vaut aussi pour les
        // requêtes qui portent déjà la clé (le ticket WebSocket, par exemple) : ce qui se
        // répare là, c'est le cookie mort, pas la clé.
        val recover = sameOrigin && config.hasServeCredentials &&
            (config.servesWithKey || request.header("Authorization") == null)
        if (!recover) return@withContext client.newCall(request).execute()

        val generation = authenticatedGeneration()
        val response = client.newCall(request).execute()
        // Only repeat bodies that can be written again (multipart here is byte-array backed).
        if (response.code != 401 || request.body?.isOneShot() == true || request.body?.isDuplex() == true) {
            return@withContext response
        }
        response.close()
        currentCoroutineContext().ensureActive()
        authenticatedGeneration(generation)
        client.newCall(request).execute()
    }

    private fun authenticatedGeneration(rejectedGeneration: Long? = null): Long {
        val base = base()
        if (!config.hasServeCredentials) throw TransportError.SignInRequired
        if (config.servesWithKey) {
            // « Une clé » : l'identité est la clé, portée par chaque requête — aucun login à
            // refaire. Ce qui peut mourir, c'est le cookie de session que le Dashboard a
            // déposé dans le bocal : un redémarrage du serveur l'invalide, et le Dashboard
            // refuse alors la requête en 401 « session expirée » sans que la clé y change
            // rien. Sur un refus ([rejectedGeneration] non nul), la ré-authentification
            // consiste donc à **jeter ce cookie mort** : la tentative suivante repart avec
            // la clé seule et la session se rouvre d'elle-même. Sans cela, un redémarrage
            // du Dashboard laissait l'utilisateur dehors — « Your session has expired » —
            // jusqu'à une reconnexion manuelle dans les Réglages (panne du 2026-12-09,
            // erreur #4 du projet Redde).
            //
            // L'oubli est **borné à la partition de ce client** (1.3.109, erreur #13) :
            // l'oubli par origine vidait aussi la session qu'une autre partition — celle
            // de l'entrée en mode mot de passe — venait d'ouvrir sur le même serveur, et
            // ses requêtes partaient ensuite sans cookie. Un client ne jette que **son**
            // cookie mort ; l'état de la partition oubliée est invalidé du même geste,
            // pour que son propriétaire rouvre sa session avant de repartir.
            if (rejectedGeneration != null) ServeCookieJar.forget(base, authState.cookiePartition)
            return 0
        }
        return authState.authenticate(rejectedGeneration) {
            val body = buildJsonObject {
                put("provider", "basic")
                put("username", config.serveUsername)
                put("password", config.servePassword)
            }
            val request = Request.Builder()
                .url(base.newBuilder().addPathSegments(AUTH_PATH).build())
                .post(json.encodeToString(JsonElement.serializer(), body).toRequestBody(JSON))
                .header("Content-Type", "application/json")
                .header("User-Agent", OnyxHttp.USER_AGENT)
                .build()
            try {
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        authState.cooldown(response.header("Retry-After"))
                        val detail = runCatching { response.peekBody(2_000L).string() }.getOrDefault("")
                        throw TransportError.Http(response.code, detail)
                    }
                }
            } catch (error: IOException) {
                throw TransportError.from(error, afterHeaders = false)
            }
        }
    }

    /**
     * Un aller-retour JSON. `timeoutSeconds` sert aux routes lentes (test d'un serveur MCP,
     * déclenchement d'une tâche) que le délai ordinaire couperait.
     *
     * Un cookie mort est rattrapé **une fois** : sans cette reprise, un écran ouvert après
     * l'expiration de la session — ou après un redémarrage du dashboard — restait bloqué sur
     * « Non autorisé (401). Vérifiez la clé API. » alors que les identifiants étaient bons.
     */
    suspend fun request(
        path: String,
        method: String = "GET",
        query: Map<String, String> = emptyMap(),
        body: JsonElement? = null,
        timeoutSeconds: Long? = null,
    ): JsonElement = withContext(Dispatchers.IO) {
        var generation = authenticatedGeneration()
        repeat(2) { attempt ->
            try {
                return@withContext send(path, method, query, body, timeoutSeconds)
            } catch (error: TransportError.Http) {
                if (error.status != 401 || attempt > 0) throw error
                generation = authenticatedGeneration(generation)
            }
        }
        error(OnyxLocalization["Dashboard session rejected twice in a row"])
    }

    /**
     * Un ticket à usage unique pour ouvrir un socket du Dashboard (`POST api/auth/ws-ticket`).
     *
     * Les sockets du Dashboard refusent un cookie seul : `api/ws` comme le socket d'événements
     * d'un plugin demandent ce ticket (`?ticket=…`), exactement comme
     * `HermesServeClient.authenticate()` côté référence. La session est ouverte au passage.
     */
    suspend fun socketTicket(): String {
        val payload = request(path = "api/auth/ws-ticket", method = "POST", body = emptyBody()).asObject()
        return payload?.firstString("ticket")
            ?: throw TransportError.Malformed(OnyxLocalization["unreadable ticket"])
    }

    /**
     * Un aller-retour JSON sans corps (`DELETE`).
     *
     * Les routes de suppression du Dashboard refusent un corps vide `{}` là où elles attendent
     * une requête sans corps (Hermes n'a pas d'appel socket pour supprimer un profil : c'est une
     * route REST, `DELETE api/profiles/{name}`, et `HermesServeClient.deleteProfile` de la référence part
     * sans corps). Même reprise qu'ailleurs sur un cookie mort.
     */
    suspend fun delete(path: String, timeoutSeconds: Long? = null): JsonElement = withContext(Dispatchers.IO) {
        var generation = authenticatedGeneration()
        repeat(2) { attempt ->
            try {
                return@withContext send(path, "DELETE", emptyMap(), null, timeoutSeconds, sendBody = false)
            } catch (error: TransportError.Http) {
                if (error.status != 401 || attempt > 0) throw error
                generation = authenticatedGeneration(generation)
            }
        }
        error(OnyxLocalization["Dashboard session rejected twice in a row"])
    }

    /** L'envoi brut ; la session est supposée ouverte (voir [request]). */
    private fun send(
        path: String,
        method: String,
        query: Map<String, String>,
        body: JsonElement?,
        timeoutSeconds: Long?,
        sendBody: Boolean = true,
    ): JsonElement {
        val base = base()
        val builder = base.newBuilder().addPathSegments(path.trimStart('/'))
        query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        val url = builder.build()

        val requestBody: RequestBody? = if (!sendBody) null else when (method) {
            "GET", "HEAD" -> null
            else -> (body?.let { json.encodeToString(JsonElement.serializer(), it) } ?: "{}")
                .toRequestBody(JSON)
        }

        val request = Request.Builder()
            .url(url)
            .method(method, requestBody)
            .header("Accept", "application/json")
            .header("User-Agent", OnyxHttp.USER_AGENT)
            .apply { if (requestBody != null) header("Content-Type", "application/json") }
            .build()

        val client = if (timeoutSeconds != null) {
            httpClient.newBuilder()
                .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .callTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .build()
        } else {
            httpClient
        }

        return try {
            client.newCall(request).execute().use { response ->
                val text = runCatching { response.body?.string().orEmpty() }.getOrDefault("")
                if (!response.isSuccessful) {
                    throw TransportError.Http(response.code, text.take(300))
                }
                if (text.isBlank()) {
                    kotlinx.serialization.json.JsonNull
                } else {
                    runCatching { json.parseToJsonElement(text) }
                        .getOrElse { throw TransportError.Malformed(OnyxLocalization.format("unreadable response: %1\$s", text.take(200))) }
                }
            }
        } catch (error: IOException) {
            throw TransportError.from(error, afterHeaders = true)
        }
    }

    /** Le corps brut d'un téléchargement (une image, un fichier). */
    suspend fun bytes(path: String, query: Map<String, String> = emptyMap()): ByteArray = withContext(Dispatchers.IO) {
        val builder = base().newBuilder().addPathSegments(path.trimStart('/'))
        query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        val request = Request.Builder()
            .url(builder.build())
            .get()
            .header("User-Agent", OnyxHttp.USER_AGENT)
            .build()
        try {
            executeAuthenticated(request).use { response ->
                if (!response.isSuccessful) throw TransportError.Http(response.code, "")
                response.body?.bytes() ?: throw TransportError.Malformed(OnyxLocalization["empty body"])
            }
        } catch (error: IOException) {
            throw TransportError.from(error, afterHeaders = true)
        }
    }

    // MARK: - Textes du serveur

    /** Une chaîne plate (les routes qui ne rendent pas de JSON : un texte, un markdown). */
    suspend fun text(path: String, query: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        val builder = base().newBuilder().addPathSegments(path.trimStart('/'))
        query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        val request = Request.Builder()
            .url(builder.build())
            .get()
            .header("Accept", "text/plain, application/json, */*")
            .header("User-Agent", OnyxHttp.USER_AGENT)
            .build()
        try {
            executeAuthenticated(request).use { response ->
                if (!response.isSuccessful) throw TransportError.Http(response.code, "")
                response.body?.string().orEmpty()
            }
        } catch (error: IOException) {
            throw TransportError.from(error, afterHeaders = true)
        }
    }

    /** Envoie un texte brut (l'édition d'un fichier du serveur). */
    suspend fun putText(path: String, text: String, query: Map<String, String> = emptyMap()) {
        withContext(Dispatchers.IO) {
            val builder = base().newBuilder().addPathSegments(path.trimStart('/'))
            query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
            val request = Request.Builder()
                .url(builder.build())
                .post(text.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                .header("User-Agent", OnyxHttp.USER_AGENT)
                .build()
            try {
                executeAuthenticated(request).use { response ->
                    if (!response.isSuccessful) {
                        val detail = runCatching { response.peekBody(1_000L).string() }.getOrDefault("")
                        throw TransportError.Http(response.code, detail)
                    }
                }
            } catch (error: IOException) {
                throw TransportError.from(error, afterHeaders = true)
            }
        }
    }

    /** Un `PUT` JSON, pour les routes qui n'acceptent pas de texte. */
    suspend fun putJson(path: String, body: JsonObject) {
        request(path = path, method = "PUT", body = body)
    }

    /**
     * Un envoi multipart (le téléversement d'un fichier) : la route attend un formulaire avec la
     * destination, l'autorisation d'écraser, et le fichier lui-même.
     */
    suspend fun multipart(
        path: String,
        fields: Map<String, String>,
        fileName: String,
        bytes: ByteArray,
        contentType: String = "application/octet-stream",
    ): JsonElement = withContext(Dispatchers.IO) {
        val builder = okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM)
        fields.forEach { (key, value) -> builder.addFormDataPart(key, value) }
        builder.addFormDataPart(
            "file",
            fileName,
            bytes.toRequestBody(contentType.toMediaType()),
        )
        val request = Request.Builder()
            .url(base().newBuilder().addPathSegments(path.trimStart('/')).build())
            .post(builder.build())
            .header("User-Agent", OnyxHttp.USER_AGENT)
            .build()

        try {
            executeAuthenticated(request).use { response ->
                val text = runCatching { response.body?.string().orEmpty() }.getOrDefault("")
                if (!response.isSuccessful) throw TransportError.Http(response.code, text.take(300))
                if (text.isBlank()) return@use kotlinx.serialization.json.JsonNull
                runCatching { json.parseToJsonElement(text) }.getOrDefault(kotlinx.serialization.json.JsonNull)
            }
        } catch (error: IOException) {
            throw TransportError.from(error, afterHeaders = true)
        }
    }

    /** Un objet JSON vide, pratique pour les routes sans corps. */
    fun emptyBody(): JsonObject = buildJsonObject { }

    /** Un tableau JSON de chaînes. */
    fun stringArray(values: List<String>): JsonElement = buildJsonArray { values.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }

    companion object {
        /** La route qui ouvre une session. */
        const val AUTH_PATH = "auth/password-login"

        private val JSON = "application/json; charset=utf-8".toMediaType()

        /**
         * Un client pour le Dashboard : le bocal à cookies est partagé par tout le processus, et
         * les délais laissent le temps aux routes lentes (test MCP, `trigger` d'une tâche).
         */
        fun clientFor(config: ServerConfig): OkHttpClient {
            val builder = OkHttpClient.Builder()
                .followSslRedirects(false)
                .cookieJar(ServeCookieJar.partition(DashboardAuthState.forConfig(config).cookiePartition))
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .callTimeout(120, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
            // Where the server key may ride is ServeKeyInterceptor's whole job — measured
            // against the owner's real gateway (1.3.107), not the companion model.
            builder.addInterceptor(ServeKeyInterceptor(config.effectiveApiKey, config))
            builder.addNetworkInterceptor(ServeKeyInterceptor(config.effectiveApiKey, config))
            return builder.build()
        }
    }
}

// Marks only headers added by this policy, so explicit caller authorization stays intact.
private object GatewaySessionBearer

/**
 * Keeps the server key origin-scoped — and, since 1.3.107, scoped to the routes whose gate
 * actually accepts it, measured on the owner's real Hermes gateway (2026-12-10):
 *
 *  * **One-key mode** (`servesWithKey`): the key is the only identity; it rides as Bearer on
 *    every same-origin request that does not already carry an explicit Authorization.
 *  * **Password mode**: the Dashboard session rides in the **cookie**, and the webapp gate
 *    **ignores the cookie whenever a Bearer header is present** — while the install key alone
 *    does not verify at that gate (`POST /api/auth/ws-ticket` with the key as Bearer →
 *    `401 invalid_or_expired_session`). Putting the key on `/api/sessions*` therefore killed
 *    the very session the cookie had just opened: every read came back `session_rejected`
 *    in a loop (project error #5). In this mode the key rides **only** on `/onyx-browser/…`:
 *    the onyx-one relay accepts nothing but the key as Bearer, and without it the browser
 *    screen died with `401 ident=non` (project error #9).
 *
 * The pre-1.3.107 premise written here (session reads are served "behind the standalone
 * Dashboard's own gate", where the key opens and the webapp cookie is worthless) modelled
 * the Onyx companion, not this server: on the owner's gateway a single process mints and
 * validates the session cookies, and a cookie freshly minted there works — the Bearer was
 * the poison, not the cure.
 */
private class ServeKeyInterceptor(private val key: String, private val config: ServerConfig) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        // Credentials belong to the configured origin, not arbitrary attachment hosts.
        if (!OnyxHttp.isSameOrigin(request.url, config.serveBase)) {
            val builder = request.newBuilder()
            if (request.tag(GatewaySessionBearer::class.java) != null) builder.removeHeader("Authorization")
            with(OnyxHttp) { builder.withoutServerHeaders(config) }
            return chain.proceed(builder.build())
        }
        val path = request.url.encodedPath
        // The one route family whose gate takes the key even in password mode: the
        // onyx-browser relay. Everywhere else in password mode the cookie speaks alone.
        val relayPath = path == "/onyx-browser" || path.startsWith("/onyx-browser/")
        val attachKey = key.isNotBlank() &&
            (config.servesWithKey || (config.hasServePassword && relayPath))
        if (!attachKey && request.tag(GatewaySessionBearer::class.java) != null) {
            return chain.proceed(request.newBuilder().removeHeader("Authorization").build())
        }
        if (!attachKey || request.header("Authorization") != null) {
            return chain.proceed(request)
        }
        val builder = request.newBuilder().header("Authorization", "Bearer $key")
        if (!config.servesWithKey) {
            builder.tag(GatewaySessionBearer::class.java, GatewaySessionBearer)
        }
        return chain.proceed(builder.build())
    }
}
