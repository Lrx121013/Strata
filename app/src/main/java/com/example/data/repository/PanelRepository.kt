package com.example.data.repository

import com.example.data.adapter.McsmCapability
import com.example.data.adapter.McsmVersionAdapter
import com.example.data.local.AppPreferencesStore
import com.example.data.local.BackupCryptoManager
import com.example.data.local.CachedNodeEntity
import com.example.data.local.OfflineCacheDao
import com.example.data.local.PanelDao
import com.example.data.local.PanelMetadataEntity
import com.example.data.local.SecurePanelStore
import com.example.data.model.AuthType
import com.example.data.model.ConnectionTestResult
import com.example.data.model.DiagnosticError
import com.example.data.model.DockerContainerItem
import com.example.data.model.DockerImageItem
import com.example.data.model.DockerNetworkItem
import com.example.data.model.MarketTemplateItem
import com.example.data.model.OverviewSnapshot
import com.example.data.model.PanelBackupBundle
import com.example.data.model.PanelBackupItem
import com.example.data.model.PanelProfile
import com.example.data.model.PanelSecrets
import com.example.data.model.PanelUserItem
import com.example.data.model.PanelVersion
import com.example.data.model.RemoteNode
import com.example.data.model.TlsTrustMode
import com.example.data.model.UserRole
import com.example.data.model.AssignedInstanceRef
import com.example.data.remote.PanelSessionCoordinator
import com.example.data.remote.SecretRedactor
import com.example.data.remote.SessionTrustRegistry
import com.example.data.remote.TlsFactoryProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class PanelRepository(
    private val panelDao: PanelDao,
    private val offlineCacheDao: OfflineCacheDao,
    private val secureStore: SecurePanelStore,
    private val prefsStore: AppPreferencesStore,
    private val coordinator: PanelSessionCoordinator,
    private val executor: McsmApiExecutor
) {
    val panelsFlow: Flow<List<PanelProfile>> = panelDao.observeAll().map { list ->
        list.map { it.toModel() }
    }

    val corruptedPanelsFlow = secureStore.corruptedPanels

    suspend fun getPanelsOnce(): List<PanelProfile> = panelDao.getAllOnce().map { it.toModel() }

    suspend fun getPanelById(id: String): PanelProfile? = panelDao.getById(id)?.toModel()

    fun getPanelSecrets(panelId: String): PanelSecrets = secureStore.getSecrets(panelId)

    suspend fun switchActivePanel(panelId: String?) {
        coordinator.switchActivePanel(panelId)
        prefsStore.setActivePanelId(panelId)
    }

    suspend fun testConnection(
        draftProfile: PanelProfile,
        draftSecrets: PanelSecrets
    ): ConnectionTestResult = withContext(Dispatchers.IO) {
        val normalizedUrl = SecretRedactor.normalizeBaseUrl(draftProfile.baseUrl)
            ?: return@withContext ConnectionTestResult(
                success = false,
                error = DiagnosticError.DnsFailure("Invalid URL format")
            )
        val profile = draftProfile.copy(baseUrl = normalizedUrl)

        // Temporarily populate secrets for the draft test client ID
        secureStore.saveSecrets(profile.id, draftSecrets)

        val started = System.currentTimeMillis()
        try {
            if (profile.authType == AuthType.USERNAME_PASSWORD) {
                val loginBody = JSONObject().apply {
                    put("username", draftSecrets.username)
                    put("password", draftSecrets.password)
                }
                when (val loginRes = executor.postJson(profile, McsmCapability.AUTH_LOGIN, body = loginBody, retryCount = 0)) {
                    is McsmResult.Failure -> {
                        val pin = inspectCertIfTlsError(loginRes.error, normalizedUrl)
                        return@withContext ConnectionTestResult(
                            success = false,
                            error = attachPeerPin(loginRes.error, pin),
                            serverCertSha256 = pin
                        )
                    }
                    is McsmResult.Success -> Unit
                }
            }

            // Probe overview (if admin) and auth search to get version + role
            var panelVersion = PanelVersion.UNKNOWN
            var versionLabel = ""
            var userRole = UserRole.USER
            var username = draftSecrets.username
            var userUuid = ""

            val overviewRes = executor.getJson(profile, McsmCapability.PANEL_PROBE, retryCount = 0)
            when (overviewRes) {
                is McsmResult.Success -> {
                    val data = overviewRes.data.optJSONObject("data") ?: overviewRes.data
                    versionLabel = data.optString("version")
                    panelVersion = McsmVersionAdapter.detectPanelVersion(versionLabel)
                    userRole = UserRole.ADMIN
                }
                is McsmResult.Failure -> {
                    if (overviewRes.error is DiagnosticError.TlsCertError ||
                        overviewRes.error is DiagnosticError.PinMismatchError ||
                        overviewRes.error is DiagnosticError.DnsFailure ||
                        overviewRes.error is DiagnosticError.Timeout ||
                        overviewRes.error is DiagnosticError.Unauthorized401 ||
                        overviewRes.error is DiagnosticError.ProxyError
                    ) {
                        val pin = inspectCertIfTlsError(overviewRes.error, normalizedUrl)
                        return@withContext ConnectionTestResult(
                            success = false,
                            error = attachPeerPin(overviewRes.error, pin),
                            serverCertSha256 = pin
                        )
                    }
                }
            }

            // Try /api/auth/search to verify key & fetch exact user metadata
            val authRes = executor.getJson(
                profile.copy(detectedPanelVersion = panelVersion),
                McsmCapability.AUTH_SEARCH,
                query = mapOf("page" to "1", "page_size" to "5", "userName" to draftSecrets.username),
                retryCount = 0
            )
            when (authRes) {
                is McsmResult.Success -> {
                    val dataObj = authRes.data.optJSONObject("data")
                    val arr = dataObj?.optJSONArray("data") ?: authRes.data.optJSONArray("data")
                    if (arr != null && arr.length() > 0) {
                        val first = arr.getJSONObject(0)
                        username = first.optString("userName").ifBlank { username }
                        userUuid = first.optString("uuid")
                        val perm = first.optInt("permission", 10)
                        userRole = UserRole.fromPermission(perm)
                    } else if (overviewRes is McsmResult.Success) {
                        userRole = UserRole.ADMIN
                    }
                }
                is McsmResult.Failure -> {
                    if (overviewRes is McsmResult.Failure) {
                        if (authRes.error is DiagnosticError.Forbidden403) {
                            // Standard USER API keys cannot access /api/overview or /api/auth/search;
                            // verify with remote_services_list / instance probe before failing
                            val userProbe = executor.getJson(
                                profile,
                                McsmCapability.SCHEDULE_MANAGE,
                                query = mapOf("daemonId" to "", "uuid" to ""),
                                retryCount = 0
                            )
                            if (userProbe is McsmResult.Failure && userProbe.error is DiagnosticError.Unauthorized401) {
                                return@withContext ConnectionTestResult(false, error = userProbe.error)
                            }
                            userRole = UserRole.USER
                        } else {
                            val pin = inspectCertIfTlsError(authRes.error, normalizedUrl)
                            return@withContext ConnectionTestResult(
                                success = false,
                                error = attachPeerPin(authRes.error, pin),
                                serverCertSha256 = pin
                            )
                        }
                    }
                }
            }

            val latency = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            ConnectionTestResult(
                success = true,
                latencyMs = latency,
                panelVersion = panelVersion,
                panelVersionLabel = versionLabel.ifBlank { "v10" },
                userRole = userRole,
                username = username.ifBlank { "API User" },
                userUuid = userUuid
            )
        } finally {
            // Do not keep temporary client cached if user hasn't saved yet
            coordinator.evictPanel(profile.id)
        }
    }

    private fun inspectCertIfTlsError(err: DiagnosticError, url: String): String? {
        return if (err is DiagnosticError.TlsCertError || err is DiagnosticError.PinMismatchError) {
            TlsFactoryProvider.inspectServerCertPin(url).getOrNull()
        } else {
            null
        }
    }

    private fun attachPeerPin(err: DiagnosticError, pin: String?): DiagnosticError {
        return when {
            err is DiagnosticError.TlsCertError && pin != null ->
                DiagnosticError.TlsCertError(err.messageEn, peerSha256 = pin)
            err is DiagnosticError.PinMismatchError && pin != null ->
                DiagnosticError.PinMismatchError(actualSha256 = pin)
            else -> err
        }
    }

    suspend fun savePanelAndActivate(profile: PanelProfile, secrets: PanelSecrets) {
        val normalized = SecretRedactor.normalizeBaseUrl(profile.baseUrl) ?: profile.baseUrl
        val finalProfile = profile.copy(
            baseUrl = normalized,
            lastCheckedAt = System.currentTimeMillis(),
            isReachable = true,
            lastErrorSummary = null
        )
        secureStore.saveSecrets(finalProfile.id, secrets)
        panelDao.upsert(PanelMetadataEntity.fromModel(finalProfile))
        switchActivePanel(finalProfile.id)
    }

    suspend fun updatePanelProfile(profile: PanelProfile) {
        panelDao.upsert(PanelMetadataEntity.fromModel(profile))
    }

    suspend fun deletePanel(panelId: String) {
        coordinator.evictPanel(panelId)
        secureStore.removeSecrets(panelId)
        offlineCacheDao.clearNodes(panelId)
        offlineCacheDao.clearInstances(panelId)
        panelDao.deleteById(panelId)
        val remaining = panelDao.getAllOnce()
        switchActivePanel(remaining.firstOrNull()?.id)
    }

    suspend fun logoutPanel(profile: PanelProfile) {
        executor.postJson(profile, McsmCapability.AUTH_LOGOUT, retryCount = 0)
        coordinator.cancelPanelWork(profile.id)
        SessionTrustRegistry.revoke(profile.id)
    }

    suspend fun healthCheckAllPanels(): List<PanelProfile> = coroutineScope {
        val all = getPanelsOnce()
        all.map { panel ->
            async {
                val secrets = secureStore.getSecrets(panel.id)
                val res = testConnection(panel, secrets)
                val updated = if (res.success) {
                    panel.copy(
                        detectedPanelVersion = if (res.panelVersion != PanelVersion.UNKNOWN) res.panelVersion else panel.detectedPanelVersion,
                        detectedVersionLabel = res.panelVersionLabel.ifBlank { panel.detectedVersionLabel },
                        lastLatencyMs = res.latencyMs,
                        lastCheckedAt = System.currentTimeMillis(),
                        isReachable = true,
                        lastErrorSummary = null
                    )
                } else {
                    panel.copy(
                        lastCheckedAt = System.currentTimeMillis(),
                        isReachable = false,
                        lastErrorSummary = res.error?.messageEn
                    )
                }
                panelDao.upsert(PanelMetadataEntity.fromModel(updated))
                updated
            }
        }.awaitAll()
    }

    suspend fun exportBackup(passphrase: String, includeSecrets: Boolean): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val profiles = getPanelsOnce()
            val items = profiles.map { p ->
                val sec = if (includeSecrets) secureStore.getSecrets(p.id) else null
                PanelBackupItem(
                    profile = p,
                    apiKey = sec?.apiKey?.takeIf { it.isNotBlank() },
                    usernameSecret = sec?.username?.takeIf { it.isNotBlank() },
                    passwordSecret = sec?.password?.takeIf { it.isNotBlank() }
                )
            }
            val bundle = PanelBackupBundle(
                exportedAt = System.currentTimeMillis(),
                includesSecrets = includeSecrets,
                items = items
            )
            BackupCryptoManager.encryptBundle(bundle, passphrase)
        }
    }

    suspend fun importBackup(payload: String, passphrase: String, overwriteExisting: Boolean): Result<PanelBackupBundle> =
        withContext(Dispatchers.IO) {
            val decrypted = BackupCryptoManager.decryptBundle(payload, passphrase)
            decrypted.onSuccess { bundle ->
                bundle.items.forEach { item ->
                    val existing = panelDao.getById(item.profile.id)
                    val targetId = if (existing != null && !overwriteExisting) {
                        UUID.randomUUID().toString()
                    } else {
                        item.profile.id
                    }
                    val profile = item.profile.copy(
                        id = targetId,
                        tlsMode = if (item.profile.tlsMode == TlsTrustMode.TRUST_ONCE) TlsTrustMode.SYSTEM else item.profile.tlsMode
                    )
                    panelDao.upsert(PanelMetadataEntity.fromModel(profile))
                    if (bundle.includesSecrets) {
                        secureStore.saveSecrets(
                            targetId,
                            PanelSecrets(
                                apiKey = item.apiKey.orEmpty(),
                                username = item.usernameSecret.orEmpty(),
                                password = item.passwordSecret.orEmpty()
                            )
                        )
                    }
                }
            }
            decrypted
        }

    suspend fun generateOwnApiKey(profile: PanelProfile, enable: Boolean): McsmResult<String> {
        val body = JSONObject().apply {
            put("uuid", profile.userUuid)
            put("config", JSONObject().apply {
                put("apiKey", if (enable) UUID.randomUUID().toString().replace("-", "") else "")
            })
        }
        return when (val res = executor.putJson(profile, McsmCapability.USER_API_KEY, body = body)) {
            is McsmResult.Success -> {
                val newKey = res.data.optJSONObject("data")?.optString("apiKey")
                    ?: res.data.optString("data")
                McsmResult.Success(newKey)
            }
            is McsmResult.Failure -> res
        }
    }

    suspend fun fetchOverview(profile: PanelProfile): McsmResult<OverviewSnapshot> {
        return when (val res = executor.getJson(profile, McsmCapability.PANEL_PROBE)) {
            is McsmResult.Success -> {
                val data = res.data.optJSONObject("data") ?: JSONObject()
                val sys = data.optJSONObject("system") ?: JSONObject()
                val process = data.optJSONObject("process") ?: JSONObject()
                val chart = data.optJSONObject("chart") ?: JSONObject()
                val versionStr = data.optString("version", profile.detectedVersionLabel.ifBlank { "10.x" })
                val detected = McsmVersionAdapter.detectPanelVersion(versionStr)
                if (detected != PanelVersion.UNKNOWN && detected != profile.detectedPanelVersion) {
                    panelDao.upsert(PanelMetadataEntity.fromModel(profile.copy(detectedPanelVersion = detected, detectedVersionLabel = versionStr)))
                }

                val totalMem = sys.optLong("totalmem", 0L)
                val freeMem = sys.optLong("freemem", 0L)
                val usedMem = (totalMem - freeMem).coerceAtLeast(0L)
                val cpuPct = (sys.optDouble("cpuUsage", 0.0) * 100.0).toFloat().coerceIn(0f, 100f)

                val nodesList = parseRemoteNodesArray(data.optJSONArray("remote"))
                val cpuChart = parseChartArray(chart.optJSONArray("system"), "cpu")
                val memChart = parseChartArray(chart.optJSONArray("system"), "mem")

                val runningInst = nodesList.sumOf { it.runningInstances }
                val totalInst = nodesList.sumOf { it.totalInstances }
                val onlineNodes = nodesList.count { it.available }

                if (nodesList.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    offlineCacheDao.upsertNodes(nodesList.map { n ->
                        CachedNodeEntity(
                            panelId = profile.id,
                            uuid = n.uuid,
                            ip = n.ip,
                            port = n.port,
                            remarks = n.remarks,
                            available = n.available,
                            version = n.version,
                            cpuUsagePercent = n.cpuUsagePercent,
                            memUsagePercent = n.memUsagePercent,
                            runningInstances = n.runningInstances,
                            totalInstances = n.totalInstances,
                            updatedAt = now
                        )
                    })
                }

                McsmResult.Success(
                    OverviewSnapshot(
                        panelVersion = versionStr,
                        detectedVersion = detected,
                        systemHostname = sys.optString("hostname", process.optString("platform")),
                        systemPlatform = sys.optString("platform", sys.optString("type")),
                        systemRelease = sys.optString("release"),
                        cpuUsagePercent = cpuPct,
                        memoryTotalBytes = totalMem,
                        memoryUsedBytes = usedMem,
                        runningInstances = runningInst,
                        totalInstances = totalInst,
                        onlineNodes = onlineNodes,
                        totalNodes = nodesList.size,
                        cpuChart = cpuChart,
                        memChart = memChart,
                        nodes = nodesList
                    )
                )
            }
            is McsmResult.Failure -> res
        }
    }

    suspend fun fetchNodesList(profile: PanelProfile): McsmResult<List<RemoteNode>> {
        return when (val res = executor.getJson(profile, McsmCapability.REMOTE_SERVICES_LIST)) {
            is McsmResult.Success -> {
                val arr = res.data.optJSONArray("data") ?: JSONArray()
                val nodes = parseRemoteNodesArray(arr)
                McsmResult.Success(nodes)
            }
            is McsmResult.Failure -> res
        }
    }

    suspend fun reconnectNode(profile: PanelProfile, daemonId: String): McsmResult<Unit> {
        val query = mapOf("uuid" to daemonId)
        return when (val res = executor.postJson(profile, McsmCapability.REMOTE_SERVICE_LINK, query = query)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun fetchNodeDetail(profile: PanelProfile, daemonId: String): McsmResult<RemoteNode> {
        return when (val res = executor.getJson(profile, McsmCapability.REMOTE_SERVICE_DETAIL, query = mapOf("uuid" to daemonId))) {
            is McsmResult.Success -> {
                val data = res.data.optJSONObject("data") ?: JSONObject()
                val node = parseSingleNode(data)
                McsmResult.Success(node)
            }
            is McsmResult.Failure -> res
        }
    }

    suspend fun createNode(
        profile: PanelProfile,
        ip: String,
        port: Int,
        remarks: String,
        apiKey: String,
        prefix: String = ""
    ): McsmResult<Unit> {
        val body = JSONObject().apply {
            put("ip", ip.trim())
            put("port", port)
            put("remarks", remarks.trim())
            put("apiKey", apiKey.trim())
            put("prefix", prefix.trim())
        }
        return when (val res = executor.postJson(profile, McsmCapability.REMOTE_SERVICE_MANAGE, body = body)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun deleteNode(profile: PanelProfile, daemonId: String): McsmResult<Unit> {
        return when (val res = executor.deleteJson(profile, McsmCapability.REMOTE_SERVICE_MANAGE, query = mapOf("uuid" to daemonId))) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun fetchUsers(
        profile: PanelProfile,
        page: Int = 1,
        userName: String = "",
        roleFilter: String = ""
    ): McsmResult<List<PanelUserItem>> {
        val query = buildMap {
            put("page", page.toString())
            put("page_size", "50")
            if (userName.isNotBlank()) put("userName", userName)
            if (roleFilter.isNotBlank()) put("role", roleFilter)
        }
        return when (val res = executor.getJson(profile, McsmCapability.AUTH_SEARCH, query = query)) {
            is McsmResult.Success -> {
                val dataObj = res.data.optJSONObject("data")
                val arr = dataObj?.optJSONArray("data") ?: res.data.optJSONArray("data") ?: JSONArray()
                val users = buildList {
                    for (i in 0 until arr.length()) {
                        val u = arr.getJSONObject(i)
                        val instArr = u.optJSONArray("instances") ?: JSONArray()
                        val refs = buildList {
                            for (j in 0 until instArr.length()) {
                                val ref = instArr.optJSONObject(j) ?: continue
                                add(AssignedInstanceRef(ref.optString("instanceUuid"), ref.optString("daemonId")))
                            }
                        }
                        add(
                            PanelUserItem(
                                uuid = u.optString("uuid"),
                                userName = u.optString("userName"),
                                permission = u.optInt("permission", 1),
                                registerTime = u.optString("registerTime"),
                                loginTime = u.optString("loginTime"),
                                instancesCount = refs.size,
                                assignedInstances = refs,
                                apiKey = u.optString("apiKey")
                            )
                        )
                    }
                }
                McsmResult.Success(users)
            }
            is McsmResult.Failure -> res
        }
    }

    suspend fun createUser(
        profile: PanelProfile,
        userName: String,
        password: String,
        permission: Int
    ): McsmResult<Unit> {
        val body = JSONObject().apply {
            put("username", userName.trim())
            put("password", password)
            put("permission", permission)
        }
        return when (val res = executor.postJson(profile, McsmCapability.USER_MANAGE, body = body)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun updateUser(
        profile: PanelProfile,
        uuid: String,
        permission: Int,
        newPassword: String? = null,
        assignedInstances: List<AssignedInstanceRef>? = null
    ): McsmResult<Unit> {
        val config = JSONObject().apply {
            put("permission", permission)
            if (!newPassword.isNullOrBlank()) put("passWord", newPassword)
            if (assignedInstances != null) {
                val arr = JSONArray()
                assignedInstances.forEach {
                    arr.put(JSONObject().put("instanceUuid", it.instanceUuid).put("daemonId", it.daemonId))
                }
                put("instances", arr)
            }
        }
        val body = JSONObject().apply {
            put("uuid", uuid)
            put("config", config)
        }
        return when (val res = executor.putJson(profile, McsmCapability.USER_MANAGE, body = body)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun deleteUser(profile: PanelProfile, uuid: String): McsmResult<Unit> {
        val body = JSONArray().put(uuid)
        val wrapper = JSONObject().put("uuids", body)
        return when (val res = executor.deleteJson(profile, McsmCapability.USER_MANAGE, query = mapOf("uuid" to uuid), body = wrapper)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun fetchDockerImages(profile: PanelProfile, daemonId: String): McsmResult<List<DockerImageItem>> {
        return when (val res = executor.getJson(profile, McsmCapability.DOCKER_IMAGES, query = mapOf("daemonId" to daemonId))) {
            is McsmResult.Success -> {
                val arr = res.data.optJSONArray("data") ?: JSONArray()
                val items = buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val tagsArr = obj.optJSONArray("RepoTags") ?: JSONArray()
                        val tags = (0 until tagsArr.length()).map { tagsArr.optString(it) }
                        add(
                            DockerImageItem(
                                id = obj.optString("Id").removePrefix("sha256:").take(12),
                                repoTags = tags.ifEmpty { listOf("<none>") },
                                sizeBytes = obj.optLong("Size", 0L),
                                created = obj.optString("Created")
                            )
                        )
                    }
                }
                McsmResult.Success(items)
            }
            is McsmResult.Failure -> res
        }
    }

    suspend fun fetchDockerContainers(profile: PanelProfile, daemonId: String): McsmResult<List<DockerContainerItem>> {
        return when (val res = executor.getJson(profile, McsmCapability.DOCKER_CONTAINERS, query = mapOf("daemonId" to daemonId))) {
            is McsmResult.Success -> {
                val arr = res.data.optJSONArray("data") ?: JSONArray()
                val items = buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val namesArr = obj.optJSONArray("Names") ?: JSONArray()
                        val names = (0 until namesArr.length()).map { namesArr.optString(it).removePrefix("/") }
                        val portsArr = obj.optJSONArray("Ports") ?: JSONArray()
                        val portsStr = (0 until portsArr.length()).mapNotNull { idx ->
                            val p = portsArr.optJSONObject(idx) ?: return@mapNotNull null
                            val pub = p.optInt("PublicPort", 0)
                            val priv = p.optInt("PrivatePort", 0)
                            if (pub > 0) "$pub:$priv" else priv.takeIf { it > 0 }?.toString()
                        }.joinToString(", ")
                        add(
                            DockerContainerItem(
                                id = obj.optString("Id").take(12),
                                names = names.ifEmpty { listOf(obj.optString("Id").take(12)) },
                                image = obj.optString("Image"),
                                state = obj.optString("State"),
                                status = obj.optString("Status"),
                                ports = portsStr
                            )
                        )
                    }
                }
                McsmResult.Success(items)
            }
            is McsmResult.Failure -> res
        }
    }

    suspend fun fetchDockerNetworks(profile: PanelProfile, daemonId: String): McsmResult<List<DockerNetworkItem>> {
        return when (val res = executor.getJson(profile, McsmCapability.DOCKER_NETWORKS, query = mapOf("daemonId" to daemonId))) {
            is McsmResult.Success -> {
                val arr = res.data.optJSONArray("data") ?: JSONArray()
                val items = buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val ipam = obj.optJSONObject("IPAM")?.optJSONArray("Config")?.optJSONObject(0)
                        add(
                            DockerNetworkItem(
                                id = obj.optString("Id").take(12),
                                name = obj.optString("Name"),
                                driver = obj.optString("Driver"),
                                scope = obj.optString("Scope"),
                                subnet = ipam?.optString("Subnet").orEmpty()
                            )
                        )
                    }
                }
                McsmResult.Success(items)
            }
            is McsmResult.Failure -> res
        }
    }

    suspend fun fetchMarketTemplates(profile: PanelProfile): McsmResult<List<MarketTemplateItem>> {
        return when (val res = executor.getJson(profile, McsmCapability.MARKET_TEMPLATES)) {
            is McsmResult.Success -> {
                val data = res.data.optJSONObject("data")
                val arr = data?.optJSONArray("packages") ?: res.data.optJSONArray("data") ?: JSONArray()
                val list = buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        add(
                            MarketTemplateItem(
                                id = item.optString("id").ifBlank { i.toString() },
                                title = item.optString("title").ifBlank { item.optString("name", "Template") },
                                description = item.optString("description"),
                                category = item.optString("category", "General"),
                                image = item.optString("image"),
                                runtime = item.optString("runtime"),
                                setupCommand = item.optString("setupInfo"),
                                startCommand = item.optString("command")
                            )
                        )
                    }
                }
                McsmResult.Success(list)
            }
            is McsmResult.Failure -> res
        }
    }

    private fun parseRemoteNodesArray(arr: JSONArray?): List<RemoteNode> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(parseSingleNode(obj))
            }
        }
    }

    private fun parseSingleNode(obj: JSONObject): RemoteNode {
        val sys = obj.optJSONObject("system") ?: JSONObject()
        val inst = obj.optJSONObject("instance") ?: JSONObject()
        val cpuMemChart = obj.optJSONArray("cpuMemChart")
        val version = obj.optString("version")
        val cpuPct = (sys.optDouble("cpuUsage", 0.0) * 100.0).toFloat().coerceIn(0f, 100f)
        val memUsageRatio = sys.optDouble("memUsage", -1.0)
        val totalMem = sys.optLong("totalmem", 0L)
        val freeMem = sys.optLong("freemem", 0L)
        val memPct = when {
            memUsageRatio >= 0 -> (memUsageRatio * 100.0).toFloat().coerceIn(0f, 100f)
            totalMem > 0 -> ((totalMem - freeMem).toFloat() / totalMem * 100f).coerceIn(0f, 100f)
            else -> 0f
        }
        return RemoteNode(
            uuid = obj.optString("uuid"),
            ip = obj.optString("ip"),
            port = obj.optInt("port", 24444),
            prefix = obj.optString("prefix"),
            remarks = obj.optString("remarks"),
            available = obj.optBoolean("available", false),
            version = version,
            daemonVersion = McsmVersionAdapter.detectDaemonVersion(version),
            cpuUsagePercent = cpuPct,
            memUsagePercent = memPct,
            totalMemoryBytes = totalMem,
            freeMemoryBytes = freeMem,
            runningInstances = inst.optInt("running", 0),
            totalInstances = inst.optInt("total", 0),
            platform = sys.optString("platform", sys.optString("type")),
            hostname = sys.optString("hostname"),
            cpuHistory = parseChartArray(cpuMemChart, "cpu"),
            memHistory = parseChartArray(cpuMemChart, "mem")
        )
    }

    private fun parseChartArray(arr: JSONArray?, key: String): List<Float> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val pt = arr.optJSONObject(i) ?: continue
                add(pt.optDouble(key, 0.0).toFloat().coerceIn(0f, 100f))
            }
        }
    }
}
