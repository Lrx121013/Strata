package com.example.data.repository

import com.example.data.adapter.McsmCapability
import com.example.data.adapter.McsmVersionAdapter
import com.example.data.model.DaemonVersion
import com.example.data.model.DiagnosticError
import com.example.data.model.PanelProfile
import com.example.data.remote.PanelSessionCoordinator
import com.example.data.remote.SecretRedactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import org.json.JSONObject
import retrofit2.Response
import java.io.IOException

sealed interface McsmResult<out T> {
    data class Success<T>(val data: T) : McsmResult<T>
    data class Failure(val error: DiagnosticError) : McsmResult<Nothing>
}

class McsmApiExecutor(
    private val coordinator: PanelSessionCoordinator
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun getJson(
        profile: PanelProfile,
        capability: McsmCapability,
        query: Map<String, String> = emptyMap(),
        daemonVersion: DaemonVersion = DaemonVersion.UNKNOWN,
        retryCount: Int = 2
    ): McsmResult<JSONObject> = executeWithRetry(profile, capability, daemonVersion, retryCount) { client, path ->
        client.apiService.get(path, query)
    }

    suspend fun postJson(
        profile: PanelProfile,
        capability: McsmCapability,
        query: Map<String, String> = emptyMap(),
        body: JSONObject? = null,
        daemonVersion: DaemonVersion = DaemonVersion.UNKNOWN,
        retryCount: Int = 1
    ): McsmResult<JSONObject> = executeWithRetry(profile, capability, daemonVersion, retryCount) { client, path ->
        val reqBody = body?.toString()?.toRequestBody(jsonMediaType)
        client.apiService.post(path, query, reqBody)
    }

    suspend fun putJson(
        profile: PanelProfile,
        capability: McsmCapability,
        query: Map<String, String> = emptyMap(),
        body: JSONObject? = null,
        daemonVersion: DaemonVersion = DaemonVersion.UNKNOWN,
        retryCount: Int = 1
    ): McsmResult<JSONObject> = executeWithRetry(profile, capability, daemonVersion, retryCount) { client, path ->
        val reqBody = body?.toString()?.toRequestBody(jsonMediaType)
        client.apiService.put(path, query, reqBody)
    }

    suspend fun deleteJson(
        profile: PanelProfile,
        capability: McsmCapability,
        query: Map<String, String> = emptyMap(),
        body: JSONObject? = null,
        daemonVersion: DaemonVersion = DaemonVersion.UNKNOWN,
        retryCount: Int = 1
    ): McsmResult<JSONObject> = executeWithRetry(profile, capability, daemonVersion, retryCount) { client, path ->
        if (body != null) {
            client.apiService.deleteWithBody(path, query, body.toString().toRequestBody(jsonMediaType))
        } else {
            client.apiService.delete(path, query)
        }
    }

    private suspend fun executeWithRetry(
        profile: PanelProfile,
        capability: McsmCapability,
        daemonVersion: DaemonVersion,
        maxRetries: Int,
        block: suspend (com.example.data.remote.IsolatedPanelClient, String) -> Response<ResponseBody>
    ): McsmResult<JSONObject> = withContext(Dispatchers.IO) {
        val spec = McsmVersionAdapter.resolveEndpoint(
            capability = capability,
            panelVersion = profile.detectedPanelVersion,
            daemonVersion = daemonVersion
        )
        if (!spec.supported) {
            return@withContext McsmResult.Failure(DiagnosticError.UnsupportedVersion(capability.name))
        }

        val client = coordinator.getOrCreateClient(profile)
        var attempt = 0
        var backoffMs = 450L

        while (attempt <= maxRetries) {
            try {
                val resp = block(client, spec.relativePath)
                if (resp.isSuccessful) {
                    val raw = resp.body()?.string().orEmpty()
                    val json = if (raw.isBlank()) JSONObject() else runCatching { JSONObject(raw) }.getOrElse {
                        JSONObject().put("data", raw)
                    }
                    val logicalStatus = json.optInt("status", 200)
                    if (logicalStatus in 200..299) {
                        return@withContext McsmResult.Success(json)
                    } else {
                        val msg = SecretRedactor.redactMessage(json.optString("data").ifBlank { json.optString("message") })
                        return@withContext McsmResult.Failure(
                            PanelSessionCoordinator.classifyHttpCode(logicalStatus, msg)
                        )
                    }
                } else {
                    val errBody = runCatching { resp.errorBody()?.string() }.getOrNull()
                    val err = PanelSessionCoordinator.classifyHttpCode(resp.code(), errBody)
                    // Retry transient 502/503/504 gateway glitches only
                    if (resp.code() in listOf(502, 503, 504) && attempt < maxRetries) {
                        attempt++
                        delay(backoffMs)
                        backoffMs *= 2
                        continue
                    }
                    return@withContext McsmResult.Failure(err)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val err = PanelSessionCoordinator.classifyThrowable(t)
                val transient = t is IOException &&
                    err !is DiagnosticError.TlsCertError &&
                    err !is DiagnosticError.PinMismatchError
                if (transient && attempt < maxRetries) {
                    attempt++
                    delay(backoffMs)
                    backoffMs *= 2
                    continue
                }
                return@withContext McsmResult.Failure(err)
            }
        }
        return@withContext McsmResult.Failure(DiagnosticError.Timeout("Request retries exhausted"))
    }
}
