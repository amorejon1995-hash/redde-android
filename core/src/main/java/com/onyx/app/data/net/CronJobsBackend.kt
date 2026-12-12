package com.onyx.app.data.net

import com.onyx.app.data.model.ServerConfig
import com.onyx.app.data.model.serve.CronJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * **Scheduled jobs, on either connection** (`CronBackend` in the reference): the
 * Dashboard's `api/cron/jobs` where the entry signs in to the Dashboard (password or
 * the one-key relay, which serves those routes too), and the Hermes API server's
 * `api/jobs` where the entry holds only the API key — the two halves the reference
 * picks between. The Scheduled screen keeps its own client ([ServeCronApi]); this is
 * the backend the daily jobs and a briefing's job are worked through, as there.
 */
interface CronJobsBackend {
    suspend fun list(): List<CronJob>

    suspend fun create(name: String, schedule: String, prompt: String, deliver: String?, profile: String?, timezone: String? = null)

    /** A whole job said again: name, schedule, prompt and delivery (a daily job set again). */
    suspend fun update(id: String, name: String, schedule: String, prompt: String, deliver: String?, profile: String?, timezone: String? = null)

    /**
     * Only what changed (a briefing's Edit Job): the schedule, the prompt, or both.
     * [timezone] rides with a schedule change: the new expression is a wall time
     * in that zone (1.3.119 — a schedule written without its zone is read in UTC).
     */
    suspend fun editPartial(id: String, schedule: String?, prompt: String?, profile: String?, timezone: String? = null)

    suspend fun setPaused(id: String, paused: Boolean, profile: String?)

    suspend fun delete(id: String, profile: String?)

    suspend fun runNow(id: String, profile: String?)
}

/** The Dashboard half, over the app's Dashboard client. */
class ServeCronJobs(private val api: ServeCronApi) : CronJobsBackend {
    override suspend fun list(): List<CronJob> = api.jobs()

    override suspend fun create(name: String, schedule: String, prompt: String, deliver: String?, profile: String?, timezone: String?) =
        api.create(name, schedule, prompt, deliver, profile, timezone)

    override suspend fun update(id: String, name: String, schedule: String, prompt: String, deliver: String?, profile: String?, timezone: String?) =
        api.update(id, name, schedule, prompt, deliver, profile, timezone)

    override suspend fun editPartial(id: String, schedule: String?, prompt: String?, profile: String?, timezone: String?) =
        api.editPartial(id, schedule, prompt, profile, timezone)

    override suspend fun setPaused(id: String, paused: Boolean, profile: String?) {
        if (paused) api.pause(id, profile) else api.resume(id, profile)
    }

    override suspend fun delete(id: String, profile: String?) = api.delete(id, profile)

    override suspend fun runNow(id: String, profile: String?) = api.trigger(id, profile)
}

/**
 * **The API server half** (`api/jobs` on the Hermes API server): raw HTTP on the API
 * base with the entry's key, the way [SessionMint] reaches the same server — the
 * Dashboard client cannot speak for a key-only entry with no Dashboard address.
 * Shapes read off the server itself (Hermes `api_server.py`, verified live):
 * `GET /api/jobs?include_disabled=true` → `{"jobs": […]}`, `POST /api/jobs` with
 * `{name, schedule, prompt, deliver}`, `PATCH /api/jobs/{id}` with the changed
 * fields, `POST /api/jobs/{id}/pause|resume|run`, `DELETE /api/jobs/{id}`.
 */
class ApiCronApi(
    private val config: ServerConfig,
    private val httpClient: OkHttpClient = OnyxHttp.clientFor(config),
) : CronJobsBackend {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override suspend fun list(): List<CronJob> {
        val payload = request("GET", "api/jobs?include_disabled=true") ?: return emptyList()
        return parseCronJobs(payload)
    }

    override suspend fun create(name: String, schedule: String, prompt: String, deliver: String?, profile: String?, timezone: String?) {
        request(
            "POST", "api/jobs",
            buildJsonObject {
                put("name", name)
                put("schedule", schedule)
                put("prompt", prompt)
                put("deliver", deliver ?: "local")
                if (!timezone.isNullOrBlank()) put("timezone", timezone)
            },
        )
    }

    override suspend fun update(id: String, name: String, schedule: String, prompt: String, deliver: String?, profile: String?, timezone: String?) {
        request(
            "PATCH", "api/jobs/$id",
            buildJsonObject {
                put("name", name)
                put("schedule", schedule)
                put("prompt", prompt)
                put("deliver", deliver ?: "local")
                if (!timezone.isNullOrBlank()) put("timezone", timezone)
            },
        )
    }

    override suspend fun editPartial(id: String, schedule: String?, prompt: String?, profile: String?, timezone: String?) {
        if (schedule == null && prompt == null) return
        request(
            "PATCH", "api/jobs/$id",
            buildJsonObject {
                if (schedule != null) put("schedule", schedule)
                if (prompt != null) put("prompt", prompt)
                if (schedule != null && !timezone.isNullOrBlank()) put("timezone", timezone)
            },
        )
    }

    override suspend fun setPaused(id: String, paused: Boolean, profile: String?) {
        request("POST", "api/jobs/$id/${if (paused) "pause" else "resume"}", buildJsonObject {})
    }

    override suspend fun delete(id: String, profile: String?) {
        request("DELETE", "api/jobs/$id", null)
    }

    override suspend fun runNow(id: String, profile: String?) {
        request("POST", "api/jobs/$id/run", buildJsonObject {})
    }

    private suspend fun request(method: String, path: String, body: JsonObject? = null): JsonObject? =
        withContext(Dispatchers.IO) {
            val base = config.apiBaseUrl.trimEnd('/')
            if (base.isEmpty()) throw TransportError.BadUrl("empty API address")
            val key = config.effectiveApiKey.trim()
            val builder = Request.Builder()
                .url("$base/$path")
                .header("Accept", "application/json")
                .header("User-Agent", OnyxHttp.USER_AGENT)
                .apply { if (key.isNotEmpty()) header("Authorization", "Bearer $key") }
            when (method) {
                "GET" -> builder.get()
                "DELETE" -> builder.delete()
                else -> builder.method(method, (body?.toString() ?: "{}").toRequestBody(JSON_MEDIA_TYPE))
            }
            httpClient.newCall(builder.build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw TransportError.Http(response.code, text.take(200))
                }
                if (text.isBlank()) null
                else runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            }
        }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

/** The backend for a connection, the reference's pick: Dashboard where it is set up, else the API server's. */
object CronBackends {
    fun current(config: ServerConfig): CronJobsBackend =
        if (config.hasServeCredentials) ServeCronJobs(ServeCronApi(ServeClient(config)))
        else ApiCronApi(config)
}
