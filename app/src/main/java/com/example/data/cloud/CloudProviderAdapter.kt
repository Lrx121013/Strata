package com.example.data.cloud

import com.example.data.remote.SecretRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

interface CloudProviderAdapter {
    suspend fun describeInstance(
        region: String,
        instanceId: String,
        secrets: CloudSecrets
    ): Result<CloudInstanceSnapshot>

    suspend fun startInstance(
        region: String,
        instanceId: String,
        secrets: CloudSecrets
    ): Result<Unit>

    suspend fun stopInstance(
        region: String,
        instanceId: String,
        stopMode: StopMode,
        secrets: CloudSecrets
    ): Result<Unit>
}

object CloudProviderFactory {
    /**
     * Clean isolated OkHttpClient for direct cloud provider & Cloudflare calls.
     * Never shares cookies, headers, or credentials with MCSManager Panel clients.
     */
    val cleanHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    fun forProvider(provider: CloudProvider): CloudProviderAdapter = when (provider) {
        CloudProvider.ALIYUN -> AliyunEcsAdapter(cleanHttpClient)
        CloudProvider.TENCENT -> TencentCvmAdapter(cleanHttpClient)
        CloudProvider.AWS -> AwsEc2Adapter(cleanHttpClient)
    }
}

class AliyunEcsAdapter(private val client: OkHttpClient) : CloudProviderAdapter {

    private val apiVersion = "2014-05-26"

    private fun hostFor(region: String): String =
        if (region.isBlank()) "ecs.aliyuncs.com" else "ecs.${region.trim()}.aliyuncs.com"

    override suspend fun describeInstance(
        region: String,
        instanceId: String,
        secrets: CloudSecrets
    ): Result<CloudInstanceSnapshot> = executeAction(
        region = region,
        action = "DescribeInstances",
        query = mapOf(
            "RegionId" to region.trim(),
            "InstanceIds" to JSONArray(listOf(instanceId.trim())).toString()
        ),
        secrets = secrets
    ).mapCatching { root ->
        val instances = root.optJSONObject("Instances")?.optJSONArray("Instance")
        if (instances == null || instances.length() == 0) {
            error("Aliyun instance $instanceId not found in region $region")
        }
        val inst = instances.getJSONObject(0)
        val rawStatus = inst.optString("Status", "Unknown")
        val state = when (rawStatus.lowercase()) {
            "running" -> CloudInstanceState.RUNNING
            "stopped" -> CloudInstanceState.STOPPED
            "starting", "stopping", "pending" -> CloudInstanceState.BUSY
            else -> CloudInstanceState.UNKNOWN
        }
        val eip = inst.optJSONObject("EipAddress")?.optString("IpAddress").orEmpty()
        val pubArr = inst.optJSONObject("PublicIpAddress")?.optJSONArray("IpAddress")
        val pubIp = if (pubArr != null && pubArr.length() > 0) pubArr.optString(0) else ""
        val effectiveIp = eip.ifBlank { pubIp }.ifBlank { null }
        CloudInstanceSnapshot(
            instanceId = inst.optString("InstanceId").ifBlank { instanceId },
            state = state,
            rawState = rawStatus,
            publicIp = effectiveIp,
            hasEip = eip.isNotBlank()
        )
    }

    override suspend fun startInstance(
        region: String,
        instanceId: String,
        secrets: CloudSecrets
    ): Result<Unit> = executeAction(
        region = region,
        action = "StartInstance",
        query = mapOf("InstanceId" to instanceId.trim()),
        secrets = secrets
    ).map { Unit }

    override suspend fun stopInstance(
        region: String,
        instanceId: String,
        stopMode: StopMode,
        secrets: CloudSecrets
    ): Result<Unit> = executeAction(
        region = region,
        action = "StopInstance",
        query = mapOf(
            "InstanceId" to instanceId.trim(),
            "StoppedMode" to if (stopMode == StopMode.SAVE_COST) "StopCharging" else "KeepCharging"
        ),
        secrets = secrets
    ).map { Unit }

    private suspend fun executeAction(
        region: String,
        action: String,
        query: Map<String, String>,
        secrets: CloudSecrets
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            require(secrets.accessKeyId.isNotBlank() && secrets.accessKeySecret.isNotBlank()) {
                "AccessKey ID and AccessKey Secret are required"
            }
            val host = hostFor(region)
            val headers = CloudSigner.signAliyunAcs3(
                accessKeyId = secrets.accessKeyId.trim(),
                accessKeySecret = secrets.accessKeySecret.trim(),
                host = host,
                action = action,
                version = apiVersion,
                queryParams = query
            )
            val canonicalQuery = CloudSigner.canonicalQuery(query)
            val url = if (canonicalQuery.isEmpty()) "https://$host/" else "https://$host/?$canonicalQuery"
            val reqBuilder = Request.Builder().url(url.toHttpUrl()).get()
            headers.forEach { (k, v) ->
                if (!k.equals("Host", ignoreCase = true)) reqBuilder.header(k, v)
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (!resp.isSuccessful) {
                    val code = json?.optString("Code").orEmpty()
                    val msg = json?.optString("Message").orEmpty().ifBlank { raw.take(240) }
                    error(SecretRedactor.redactMessage("Aliyun HTTP ${resp.code} $code: $msg"))
                }
                json ?: JSONObject()
            }
        }
    }

    suspend fun queryAccountBalance(secrets: CloudSecrets): Result<Double> = withContext(Dispatchers.IO) {
        runCatching {
            val host = "bssopenapi.aliyuncs.com"
            val action = "QueryAccountBalance"
            val version = "2017-12-14"
            val query = emptyMap<String, String>()
            val headers = CloudSigner.signAliyunAcs3(
                accessKeyId = secrets.accessKeyId.trim(),
                accessKeySecret = secrets.accessKeySecret.trim(),
                host = host,
                action = action,
                version = version,
                queryParams = query
            )
            val reqBuilder = Request.Builder().url("https://$host/").get()
            headers.forEach { (k, v) ->
                if (!k.equals("Host", ignoreCase = true)) reqBuilder.header(k, v)
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = JSONObject(raw)
                val data = json.optJSONObject("Data")
                data?.optDouble("AvailableAmount", 0.0) ?: 0.0
            }
        }
    }

    suspend fun createSnapshot(region: String, diskId: String, snapshotName: String, secrets: CloudSecrets): Result<String> =
        executeAction(region, "CreateSnapshot", mapOf("DiskId" to diskId.trim(), "SnapshotName" to snapshotName.trim()), secrets)
            .map { json -> json.optString("SnapshotId", "") }

    suspend fun rollbackSnapshot(region: String, diskId: String, snapshotId: String, secrets: CloudSecrets): Result<Unit> =
        executeAction(region, "RollbackDisk", mapOf("DiskId" to diskId.trim(), "SnapshotId" to snapshotId.trim()), secrets)
            .map { Unit }

    suspend fun authorizeSecurityGroupPort(region: String, securityGroupId: String, port: Int, secrets: CloudSecrets): Result<Unit> =
        executeAction(
            region,
            "AuthorizeSecurityGroup",
            mapOf(
                "SecurityGroupId" to securityGroupId.trim(),
                "IpProtocol" to "tcp",
                "PortRange" to "$port/$port",
                "SourceCidrIp" to "0.0.0.0/0",
                "NicType" to "intranet"
            ),
            secrets
        ).map { Unit }
}

class TencentCvmAdapter(private val client: OkHttpClient) : CloudProviderAdapter {

    private val host = "cvm.tencentcloudapi.com"
    private val service = "cvm"
    private val apiVersion = "2017-03-12"

    override suspend fun describeInstance(
        region: String,
        instanceId: String,
        secrets: CloudSecrets
    ): Result<CloudInstanceSnapshot> {
        val payload = JSONObject().put("InstanceIds", JSONArray(listOf(instanceId.trim()))).toString()
        return executeAction(region, "DescribeInstances", payload, secrets).mapCatching { root ->
            val respObj = root.optJSONObject("Response") ?: JSONObject()
            val arr = respObj.optJSONArray("InstanceSet")
            if (arr == null || arr.length() == 0) {
                error("Tencent CVM instance $instanceId not found in region $region")
            }
            val inst = arr.getJSONObject(0)
            val rawStatus = inst.optString("InstanceState", "UNKNOWN")
            val state = when (rawStatus.uppercase()) {
                "RUNNING" -> CloudInstanceState.RUNNING
                "STOPPED" -> CloudInstanceState.STOPPED
                "PENDING", "STARTING", "STOPPING", "REBOOTING" -> CloudInstanceState.BUSY
                else -> CloudInstanceState.UNKNOWN
            }
            val pubArr = inst.optJSONArray("PublicIpAddresses")
            val pubIp = if (pubArr != null && pubArr.length() > 0) pubArr.optString(0).ifBlank { null } else null
            val ipMode = inst.optString("InternetAccessible")
            CloudInstanceSnapshot(
                instanceId = inst.optString("InstanceId").ifBlank { instanceId },
                state = state,
                rawState = rawStatus,
                publicIp = pubIp,
                hasEip = ipMode.contains("BANDWIDTH", ignoreCase = true) && pubIp != null
            )
        }
    }

    override suspend fun startInstance(
        region: String,
        instanceId: String,
        secrets: CloudSecrets
    ): Result<Unit> {
        val payload = JSONObject().put("InstanceIds", JSONArray(listOf(instanceId.trim()))).toString()
        return executeAction(region, "StartInstances", payload, secrets).map { Unit }
    }

    override suspend fun stopInstance(
        region: String,
        instanceId: String,
        stopMode: StopMode,
        secrets: CloudSecrets
    ): Result<Unit> {
        val payload = JSONObject()
            .put("InstanceIds", JSONArray(listOf(instanceId.trim())))
            .put("StoppedMode", if (stopMode == StopMode.SAVE_COST) "STOP_CHARGING" else "KEEP_CHARGING")
            .toString()
        return executeAction(region, "StopInstances", payload, secrets).map { Unit }
    }

    private suspend fun executeAction(
        region: String,
        action: String,
        payloadJson: String,
        secrets: CloudSecrets
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        runCatching {
            require(secrets.accessKeyId.isNotBlank() && secrets.accessKeySecret.isNotBlank()) {
                "SecretId and SecretKey are required"
            }
            val headers = CloudSigner.signTencentTc3(
                secretId = secrets.accessKeyId.trim(),
                secretKey = secrets.accessKeySecret.trim(),
                service = service,
                host = host,
                region = region.trim(),
                action = action,
                version = apiVersion,
                payloadJson = payloadJson
            )
            val body = payloadJson.toRequestBody("application/json; charset=utf-8".toMediaType())
            val reqBuilder = Request.Builder().url("https://$host/").post(body)
            headers.forEach { (k, v) ->
                if (!k.equals("Host", ignoreCase = true) && !k.equals("Content-Type", ignoreCase = true)) {
                    reqBuilder.header(k, v)
                }
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                    ?: error("Invalid Tencent Cloud response (${resp.code})")
                val err = json.optJSONObject("Response")?.optJSONObject("Error")
                if (!resp.isSuccessful || err != null) {
                    val code = err?.optString("Code").orEmpty()
                    val msg = err?.optString("Message").orEmpty().ifBlank { raw.take(240) }
                    error(SecretRedactor.redactMessage("Tencent HTTP ${resp.code} $code: $msg"))
                }
                json
            }
        }
    }
}

class AwsEc2Adapter(private val client: OkHttpClient) : CloudProviderAdapter {

    private val service = "ec2"
    private val apiVersion = "2016-11-15"

    private fun hostFor(region: String): String =
        "ec2.${region.trim().ifBlank { "us-east-1" }}.amazonaws.com"

    override suspend fun describeInstance(
        region: String,
        instanceId: String,
        secrets: CloudSecrets
    ): Result<CloudInstanceSnapshot> = executeQuery(
        region = region,
        params = mapOf(
            "Action" to "DescribeInstances",
            "InstanceId.1" to instanceId.trim(),
            "Version" to apiVersion
        ),
        secrets = secrets
    ).mapCatching { xml ->
        val rawState = Regex("<instanceState>.*?<name>([^<]+)</name>.*?</instanceState>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.getOrNull(1)?.trim()
            ?: error("AWS EC2 instance $instanceId not found in $region")
        val state = when (rawState.lowercase()) {
            "running" -> CloudInstanceState.RUNNING
            "stopped" -> CloudInstanceState.STOPPED
            "pending", "stopping", "shutting-down" -> CloudInstanceState.BUSY
            else -> CloudInstanceState.UNKNOWN
        }
        val publicIp = Regex("<ipAddress>([^<]+)</ipAddress>").find(xml)?.groupValues?.getOrNull(1)?.trim()
            ?: Regex("<publicIp>([^<]+)</publicIp>").find(xml)?.groupValues?.getOrNull(1)?.trim()
        val hasEip = xml.contains("<allocationId>", ignoreCase = true)
        CloudInstanceSnapshot(
            instanceId = instanceId.trim(),
            state = state,
            rawState = rawState,
            publicIp = publicIp,
            hasEip = hasEip
        )
    }

    override suspend fun startInstance(
        region: String,
        instanceId: String,
        secrets: CloudSecrets
    ): Result<Unit> = executeQuery(
        region = region,
        params = mapOf(
            "Action" to "StartInstances",
            "InstanceId.1" to instanceId.trim(),
            "Version" to apiVersion
        ),
        secrets = secrets
    ).map { Unit }

    override suspend fun stopInstance(
        region: String,
        instanceId: String,
        stopMode: StopMode,
        secrets: CloudSecrets
    ): Result<Unit> = executeQuery(
        region = region,
        params = mapOf(
            "Action" to "StopInstances",
            "InstanceId.1" to instanceId.trim(),
            "Version" to apiVersion
        ),
        secrets = secrets
    ).map { Unit }

    private suspend fun executeQuery(
        region: String,
        params: Map<String, String>,
        secrets: CloudSecrets
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(secrets.accessKeyId.isNotBlank() && secrets.accessKeySecret.isNotBlank()) {
                "AWS AccessKey ID and SecretAccessKey are required"
            }
            val normalizedRegion = region.trim().ifBlank { "us-east-1" }
            val host = hostFor(normalizedRegion)
            val formBody = CloudSigner.canonicalQuery(params)
            val headers = CloudSigner.signAwsSigV4(
                accessKeyId = secrets.accessKeyId.trim(),
                secretAccessKey = secrets.accessKeySecret.trim(),
                region = normalizedRegion,
                service = service,
                host = host,
                formBody = formBody
            )
            val reqBody = formBody.toRequestBody("application/x-www-form-urlencoded; charset=utf-8".toMediaType())
            val reqBuilder = Request.Builder().url("https://$host/").post(reqBody)
            headers.forEach { (k, v) ->
                if (!k.equals("Host", ignoreCase = true) && !k.equals("Content-Type", ignoreCase = true)) {
                    reqBuilder.header(k, v)
                }
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val code = Regex("<Code>([^<]+)</Code>").find(raw)?.groupValues?.getOrNull(1).orEmpty()
                    val msg = Regex("<Message>([^<]+)</Message>").find(raw)?.groupValues?.getOrNull(1)
                        ?: raw.take(240)
                    error(SecretRedactor.redactMessage("AWS HTTP ${resp.code} $code: $msg"))
                }
                raw
            }
        }
    }
}
