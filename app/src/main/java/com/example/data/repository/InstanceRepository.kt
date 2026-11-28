package com.example.data.repository

import com.example.data.adapter.McsmCapability
import com.example.data.local.CachedInstanceEntity
import com.example.data.local.InstanceTagDao
import com.example.data.local.OfflineCacheDao
import com.example.data.model.InstanceDetail
import com.example.data.model.InstanceStatus
import com.example.data.model.InstanceSummary
import com.example.data.model.PanelProfile
import com.example.data.model.ProcessConfigMeta
import com.example.data.model.RemoteNode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

class InstanceRepository(
    private val executor: McsmApiExecutor,
    private val offlineCacheDao: OfflineCacheDao,
    private val instanceTagDao: InstanceTagDao
) {
    fun observeTags(panelId: String): Flow<Map<String, String>> =
        instanceTagDao.observeTags(panelId).map { list ->
            list.associate { "${it.daemonId}:${it.instanceUuid}" to it.tag }
        }

    suspend fun setInstanceTag(panelId: String, daemonId: String, instanceUuid: String, tag: String) {
        if (tag.isBlank()) {
            instanceTagDao.removeTag(panelId, daemonId, instanceUuid)
        } else {
            instanceTagDao.upsert(
                com.example.data.local.InstanceTagEntity(panelId, daemonId, instanceUuid, tag.trim())
            )
        }
    }

    suspend fun getCachedNodes(panelId: String): List<RemoteNode> =
        offlineCacheDao.getNodesOnce(panelId).map { it.toModel() }

    suspend fun getCachedInstances(panelId: String): Pair<List<InstanceSummary>, Long?> {
        val entities = offlineCacheDao.getInstancesOnce(panelId)
        val latestTs = entities.maxOfOrNull { it.updatedAt }
        return entities.map { it.toModel() } to latestTs
    }

    suspend fun fetchInstancesAcrossNodes(
        profile: PanelProfile,
        nodes: List<RemoteNode>,
        instanceNameFilter: String = ""
    ): McsmResult<List<InstanceSummary>> = coroutineScope {
        if (nodes.isEmpty()) return@coroutineScope McsmResult.Success(emptyList())

        val results = nodes.filter { it.available }.map { node ->
            async {
                val query = buildMap {
                    put("daemonId", node.uuid)
                    put("page", "1")
                    put("page_size", "100")
                    put("status", "")
                    put("instance_name", instanceNameFilter)
                }
                val res = executor.getJson(profile, McsmCapability.INSTANCE_LIST, query = query)
                node to res
            }
        }.awaitAll()

        val collected = mutableListOf<InstanceSummary>()
        var firstError: com.example.data.model.DiagnosticError? = null

        for ((node, res) in results) {
            when (res) {
                is McsmResult.Success -> {
                    val data = res.data.optJSONObject("data")
                    val arr = data?.optJSONArray("data") ?: res.data.optJSONArray("data") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val cfg = item.optJSONObject("config") ?: JSONObject()
                        val info = item.optJSONObject("info") ?: JSONObject()
                        val processInfo = item.optJSONObject("processInfo") ?: JSONObject()
                        val docker = cfg.optJSONObject("docker")
                        val portsArr = docker?.optJSONArray("ports")
                        val portsStr = if (portsArr != null && portsArr.length() > 0) {
                            (0 until portsArr.length()).map { portsArr.optString(it) }.joinToString(", ")
                        } else {
                            ""
                        }
                        collected += InstanceSummary(
                            instanceUuid = item.optString("instanceUuid"),
                            daemonId = node.uuid,
                            daemonName = node.remarks.ifBlank { "${node.ip}:${node.port}" },
                            nickname = cfg.optString("nickname").ifBlank { item.optString("instanceUuid").take(8) },
                            status = InstanceStatus.fromCode(item.optInt("status", -1)),
                            type = cfg.optString("type", "universal"),
                            startedCount = item.optInt("started", 0),
                            pid = processInfo.optLong("pid").takeIf { it > 0 },
                            lastDatetime = cfg.optString("lastDatetime").ifBlank { info.optString("lastDatetime") },
                            ports = portsStr
                        )
                    }
                }
                is McsmResult.Failure -> {
                    if (firstError == null) firstError = res.error
                }
            }
        }

        if (collected.isEmpty() && firstError != null) {
            return@coroutineScope McsmResult.Failure(firstError)
        }

        if (instanceNameFilter.isBlank()) {
            val now = System.currentTimeMillis()
            offlineCacheDao.clearInstances(profile.id)
            offlineCacheDao.upsertInstances(
                collected.map {
                    CachedInstanceEntity(
                        panelId = profile.id,
                        daemonId = it.daemonId,
                        instanceUuid = it.instanceUuid,
                        daemonName = it.daemonName,
                        nickname = it.nickname,
                        statusCode = it.status.code,
                        type = it.type,
                        ports = it.ports,
                        lastDatetime = it.lastDatetime,
                        updatedAt = now
                    )
                }
            )
        }
        McsmResult.Success(collected)
    }

    suspend fun performPowerAction(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        capability: McsmCapability
    ): McsmResult<Unit> {
        val query = mapOf("daemonId" to daemonId, "uuid" to instanceUuid)
        return when (val res = executor.getJson(profile, capability, query = query, retryCount = 0)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun fetchInstanceDetail(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String
    ): McsmResult<InstanceDetail> {
        val query = mapOf("daemonId" to daemonId, "uuid" to instanceUuid)
        return when (val res = executor.getJson(profile, McsmCapability.INSTANCE_DETAIL, query = query)) {
            is McsmResult.Success -> {
                val item = res.data.optJSONObject("data") ?: JSONObject()
                val cfg = item.optJSONObject("config") ?: JSONObject()
                val info = item.optJSONObject("info") ?: JSONObject()
                val processInfo = item.optJSONObject("processInfo") ?: JSONObject()
                val docker = cfg.optJSONObject("docker") ?: JSONObject()
                val envArr = docker.optJSONArray("env")
                val envMap = linkedMapOf<String, String>()
                if (envArr != null) {
                    for (i in 0 until envArr.length()) {
                        val line = envArr.optString(i)
                        val eq = line.indexOf('=')
                        if (eq > 0) envMap[line.substring(0, eq)] = line.substring(eq + 1)
                    }
                }
                val portsArr = docker.optJSONArray("ports")
                val ports = if (portsArr != null && portsArr.length() > 0) {
                    (0 until portsArr.length()).map { portsArr.optString(it) }.joinToString(", ")
                } else {
                    ""
                }

                val cfgFiles = fetchProcessConfigListInternal(profile, daemonId, instanceUuid, cfg.optString("type"))

                McsmResult.Success(
                    InstanceDetail(
                        instanceUuid = item.optString("instanceUuid").ifBlank { instanceUuid },
                        daemonId = daemonId,
                        nickname = cfg.optString("nickname"),
                        status = InstanceStatus.fromCode(item.optInt("status", -1)),
                        type = cfg.optString("type", "universal"),
                        startCommand = cfg.optString("startCommand"),
                        stopCommand = cfg.optString("stopCommand", "^C"),
                        cwd = cfg.optString("cwd"),
                        ie = cfg.optString("ie", "utf-8"),
                        oe = cfg.optString("oe", "utf-8"),
                        pid = processInfo.optLong("pid").takeIf { it > 0 },
                        startedAt = processInfo.optString("elapsed").ifBlank { cfg.optString("lastDatetime") },
                        endTime = cfg.optString("endTime"),
                        ports = ports,
                        envVars = envMap,
                        cpuPercent = info.optDouble("cpuUsage", -1.0).takeIf { it >= 0 }?.toFloat()
                            ?: processInfo.optDouble("cpu", -1.0).takeIf { it >= 0 }?.toFloat(),
                        memoryBytes = info.optLong("memoryUsage", -1L).takeIf { it >= 0 }
                            ?: processInfo.optLong("memory", -1L).takeIf { it >= 0 },
                        memoryLimitBytes = info.optLong("memoryLimit", -1L).takeIf { it > 0 }
                            ?: info.optLong("maxMemory", -1L).takeIf { it > 0 },
                        rxBytesPerSec = info.optLong("rxBytes", -1L).takeIf { it >= 0 },
                        txBytesPerSec = info.optLong("txBytes", -1L).takeIf { it >= 0 },
                        dockerImage = docker.optString("image"),
                        configFiles = cfgFiles
                    )
                )
            }
            is McsmResult.Failure -> res
        }
    }

    private suspend fun fetchProcessConfigListInternal(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        type: String
    ): List<ProcessConfigMeta> {
        val body = JSONObject().apply {
            put("files", JSONArray())
            put("type", type)
        }
        val res = executor.postJson(
            profile,
            McsmCapability.PROCESS_CONFIG_LIST,
            query = mapOf("daemonId" to daemonId, "uuid" to instanceUuid),
            body = body,
            retryCount = 0
        )
        if (res !is McsmResult.Success) return emptyList()
        val arr = res.data.optJSONArray("data") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(
                    ProcessConfigMeta(
                        fileName = obj.optString("fileName"),
                        type = obj.optString("type"),
                        info = obj.optString("info"),
                        path = obj.optString("path")
                    )
                )
            }
        }
    }

    suspend fun readProcessConfigFile(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        targetPath: String,
        type: String
    ): McsmResult<String> {
        val query = mapOf(
            "daemonId" to daemonId,
            "uuid" to instanceUuid,
            "target" to targetPath,
            "type" to type
        )
        return when (val res = executor.getJson(profile, McsmCapability.PROCESS_CONFIG_FILE, query = query)) {
            is McsmResult.Success -> {
                val raw = res.data.opt("data")?.toString().orEmpty()
                McsmResult.Success(raw)
            }
            is McsmResult.Failure -> res
        }
    }

    suspend fun writeProcessConfigFile(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        targetPath: String,
        type: String,
        configContent: String
    ): McsmResult<Unit> {
        val body = JSONObject().apply {
            put("target", targetPath)
            put("type", type)
            val parsed = runCatching { JSONObject(configContent) }.getOrNull()
            if (parsed != null) {
                put("config", parsed)
            } else {
                put("config", configContent)
            }
        }
        return when (val res = executor.putJson(
            profile,
            McsmCapability.PROCESS_CONFIG_FILE,
            query = mapOf("daemonId" to daemonId, "uuid" to instanceUuid),
            body = body
        )) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun createInstance(
        profile: PanelProfile,
        daemonId: String,
        nickname: String,
        type: String,
        startCommand: String,
        stopCommand: String,
        cwd: String
    ): McsmResult<String> {
        val body = JSONObject().apply {
            put("nickname", nickname.trim())
            put("type", type)
            put("startCommand", startCommand.trim())
            put("stopCommand", stopCommand.trim().ifBlank { "^C" })
            put("cwd", cwd.trim())
            put("ie", "utf-8")
            put("oe", "utf-8")
            put("processType", "general")
        }
        return when (val res = executor.postJson(
            profile,
            McsmCapability.INSTANCE_CREATE,
            query = mapOf("daemonId" to daemonId),
            body = body
        )) {
            is McsmResult.Success -> McsmResult.Success(res.data.optJSONObject("data")?.optString("instanceUuid").orEmpty())
            is McsmResult.Failure -> res
        }
    }

    suspend fun updateInstanceConfig(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        nickname: String,
        startCommand: String,
        stopCommand: String,
        cwd: String,
        envVars: Map<String, String>
    ): McsmResult<Unit> {
        val capability = if (profile.userRole.isAdmin) {
            McsmCapability.INSTANCE_UPDATE_ADMIN
        } else {
            McsmCapability.INSTANCE_UPDATE_USER
        }
        val envArr = JSONArray().apply {
            envVars.forEach { (k, v) -> put("$k=$v") }
        }
        val body = JSONObject().apply {
            put("nickname", nickname.trim())
            put("startCommand", startCommand.trim())
            put("stopCommand", stopCommand.trim())
            put("cwd", cwd.trim())
            put("docker", JSONObject().put("env", envArr))
        }
        return when (val res = executor.putJson(
            profile,
            capability,
            query = mapOf("daemonId" to daemonId, "uuid" to instanceUuid),
            body = body
        )) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun deleteInstances(
        profile: PanelProfile,
        daemonId: String,
        uuids: List<String>,
        deleteFiles: Boolean
    ): McsmResult<Unit> {
        val body = JSONObject().apply {
            put("uuids", JSONArray(uuids))
            put("deleteFile", deleteFiles)
        }
        return when (val res = executor.deleteJson(
            profile,
            McsmCapability.INSTANCE_DELETE,
            query = mapOf("daemonId" to daemonId),
            body = body
        )) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }
}
