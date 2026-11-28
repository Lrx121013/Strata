package com.example.data.cloud

import com.example.data.remote.SecretRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

data class CloudflareARecord(
    val id: String,
    val name: String,
    val contentIp: String,
    val proxied: Boolean
)

/**
 * Direct Cloudflare DNS API v4 & DNS-over-HTTPS (DoH) verification client.
 */
class CloudflareDnsClient(private val client: OkHttpClient = CloudProviderFactory.cleanHttpClient) {

    suspend fun findARecord(
        zoneId: String,
        recordName: String,
        apiToken: String
    ): Result<CloudflareARecord?> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiToken.isNotBlank()) { "Cloudflare API Token is required" }
            val url = "https://api.cloudflare.com/client/v4/zones/${zoneId.trim()}/dns_records".toHttpUrl()
                .newBuilder()
                .addQueryParameter("type", "A")
                .addQueryParameter("name", recordName.trim())
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${apiToken.trim()}")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = JSONObject(raw)
                if (!resp.isSuccessful || !json.optBoolean("success", false)) {
                    error(extractCfError(resp.code, json, raw))
                }
                val arr = json.optJSONArray("result")
                if (arr == null || arr.length() == 0) {
                    null
                } else {
                    val obj = arr.getJSONObject(0)
                    CloudflareARecord(
                        id = obj.optString("id"),
                        name = obj.optString("name"),
                        contentIp = obj.optString("content"),
                        proxied = obj.optBoolean("proxied", false)
                    )
                }
            }
        }
    }

    suspend fun upsertARecord(
        zoneId: String,
        recordName: String,
        newIp: String,
        apiToken: String,
        existingRecord: CloudflareARecord?
    ): Result<CloudflareARecord> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiToken.isNotBlank()) { "Cloudflare API Token is required" }
            val payload = JSONObject()
                .put("type", "A")
                .put("name", recordName.trim())
                .put("content", newIp.trim())
                .put("ttl", 60)
                .put("proxied", existingRecord?.proxied ?: false)
                .toString()
                .toRequestBody("application/json; charset=utf-8".toMediaType())

            val base = "https://api.cloudflare.com/client/v4/zones/${zoneId.trim()}/dns_records"
            val req = if (existingRecord != null) {
                Request.Builder()
                    .url("$base/${existingRecord.id}")
                    .header("Authorization", "Bearer ${apiToken.trim()}")
                    .put(payload)
                    .build()
            } else {
                Request.Builder()
                    .url(base)
                    .header("Authorization", "Bearer ${apiToken.trim()}")
                    .post(payload)
                    .build()
            }

            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = JSONObject(raw)
                if (!resp.isSuccessful || !json.optBoolean("success", false)) {
                    error(extractCfError(resp.code, json, raw))
                }
                val obj = json.getJSONObject("result")
                CloudflareARecord(
                    id = obj.optString("id"),
                    name = obj.optString("name"),
                    contentIp = obj.optString("content"),
                    proxied = obj.optBoolean("proxied", false)
                )
            }
        }
    }

    suspend fun deleteARecord(
        zoneId: String,
        recordId: String,
        apiToken: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiToken.isNotBlank()) { "Cloudflare API Token is required" }
            val url = "https://api.cloudflare.com/client/v4/zones/${zoneId.trim()}/dns_records/${recordId.trim()}"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${apiToken.trim()}")
                .delete()
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (!resp.isSuccessful || json?.optBoolean("success", false) == false) {
                    error(extractCfError(resp.code, json, raw))
                }
            }
        }
    }

    /**
     * Queries Cloudflare Public DoH (application/dns-json) for current A record resolution.
     */
    suspend fun queryDohA(recordName: String): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://cloudflare-dns.com/dns-query".toHttpUrl()
                .newBuilder()
                .addQueryParameter("name", recordName.trim())
                .addQueryParameter("type", "A")
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/dns-json")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("DoH HTTP ${resp.code}")
                val json = JSONObject(raw)
                val answers = json.optJSONArray("Answer") ?: return@runCatching null
                for (i in 0 until answers.length()) {
                    val ans = answers.optJSONObject(i) ?: continue
                    if (ans.optInt("type") == 1) {
                        val ip = ans.optString("data").trim()
                        if (ip.isNotBlank()) return@runCatching ip
                    }
                }
                null
            }
        }
    }

    private fun extractCfError(httpCode: Int, json: JSONObject?, raw: String): String {
        val errors = json?.optJSONArray("errors")
        val firstMsg = errors?.optJSONObject(0)?.optString("message").orEmpty()
        return SecretRedactor.redactMessage("Cloudflare HTTP $httpCode: ${firstMsg.ifBlank { raw.take(220) }}")
    }
}
