package com.example.data.cloud

import com.example.data.local.CloudBindingDao
import com.example.data.local.CloudBindingEntity
import com.example.data.local.SecurePanelStore
import com.example.data.model.PanelProfile
import com.example.data.remote.PanelSessionCoordinator
import com.example.data.repository.PanelRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private sealed interface PipelineCommand {
    data object RetryFailedStep : PipelineCommand
    data object SkipFailedStep : PipelineCommand
    data class ResolveUrlSwitch(val confirm: Boolean) : PipelineCommand
    data class ResolveDnsStopChoice(val policy: DnsStopPolicy) : PipelineCommand
}

/**
 * Stateful local cloud orchestration engine (Start 7-step & Stop 4-step pipelines).
 * Driven by Coroutines + Channel + StateFlow with zero third-party relay servers.
 */
class CloudOrchestrator(
    private val cloudBindingDao: CloudBindingDao,
    private val secureStore: SecurePanelStore,
    private val panelRepository: PanelRepository,
    private val coordinator: PanelSessionCoordinator,
    private val dnsClient: CloudflareDnsClient = CloudflareDnsClient()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _pipelineState = MutableStateFlow(PipelineUiState())
    val pipelineState: StateFlow<PipelineUiState> = _pipelineState.asStateFlow()

    private var activeCommandChannel: Channel<PipelineCommand>? = null
    private var activeJob: kotlinx.coroutines.Job? = null

    fun observeAllBindings(): Flow<Map<String, CloudBindingConfig>> =
        cloudBindingDao.observeAll().map { list ->
            list.associate { it.panelId to it.toModel() }
        }

    fun observeBinding(panelId: String): Flow<CloudBindingConfig?> =
        cloudBindingDao.observeByPanel(panelId).map { it?.toModel() }

    suspend fun getBinding(panelId: String): CloudBindingConfig? =
        cloudBindingDao.getByPanel(panelId)?.toModel()

    fun getSecrets(panelId: String): CloudSecrets =
        secureStore.getCloudSecrets(panelId)

    suspend fun saveBinding(config: CloudBindingConfig, secrets: CloudSecrets) {
        secureStore.saveCloudSecrets(config.panelId, secrets)
        cloudBindingDao.upsert(CloudBindingEntity.fromModel(config))
    }

    suspend fun deleteBinding(panelId: String) {
        secureStore.removeCloudSecrets(panelId)
        cloudBindingDao.deleteByPanel(panelId)
    }

    suspend fun refreshCloudState(panelId: String): Result<CloudInstanceSnapshot> {
        val binding = getBinding(panelId) ?: return Result.failure(IllegalStateException("Cloud binding not configured"))
        val secrets = getSecrets(panelId)
        val adapter = CloudProviderFactory.forProvider(binding.provider)
        val res = adapter.describeInstance(binding.region, binding.instanceId, secrets)
        res.onSuccess { snap ->
            cloudBindingDao.upsert(
                CloudBindingEntity.fromModel(
                    binding.copy(
                        cloudState = snap.state,
                        lastPublicIp = snap.publicIp ?: binding.lastPublicIp,
                        lastUpdatedAt = System.currentTimeMillis()
                    )
                )
            )
        }
        return res
    }

    fun startPipeline(
        panel: PanelProfile,
        binding: CloudBindingConfig,
        timeoutMinutes: Int = 5,
        isZh: Boolean = false
    ) {
        activeJob?.cancel()
        val channel = Channel<PipelineCommand>(Channel.UNLIMITED)
        activeCommandChannel = channel

        val steps = listOf(
            PipelineStep("check_state", if (isZh) "1. 实例状态检查" else "1. Check Instance State", StepStatus.WAITING, isOptional = false),
            PipelineStep("start_vm", if (isZh) "2. 启动云服务器" else "2. Start Cloud Server", StepStatus.WAITING, isOptional = false),
            PipelineStep("wait_running", if (isZh) "3. 等待 Running 状态" else "3. Wait for Running", StepStatus.WAITING, isOptional = false),
            PipelineStep("fetch_ip", if (isZh) "4. 获取最新公网 IP" else "4. Fetch Fresh Public IP", StepStatus.WAITING, isOptional = false),
            PipelineStep("update_cf", if (isZh) "5. 更新 / 重建 Cloudflare A 记录" else "5. Update / Recreate Cloudflare DNS", StepStatus.WAITING, isOptional = true),
            PipelineStep("verify_doh", if (isZh) "6. DoH 验证 DNS 解析" else "6. Verify DNS via DoH", StepStatus.WAITING, isOptional = true),
            PipelineStep("switch_url", if (isZh) "7. 切换面板 Base URL" else "7. Update Panel Base URL", StepStatus.WAITING, isOptional = true)
        )

        val startedAt = System.currentTimeMillis()
        val oldIp = binding.lastPublicIp.ifBlank { "-" }

        _pipelineState.value = PipelineUiState(
            panelId = panel.id,
            direction = PipelineDirection.START,
            currentStepIndex = 0,
            steps = steps,
            isRunning = true,
            isCompleted = false
        )

        activeJob = scope.launch {
            val secrets = getSecrets(panel.id)
            val adapter = CloudProviderFactory.forProvider(binding.provider)
            var currentSnapshot: CloudInstanceSnapshot? = null
            var freshIp = ""
            var cfRecordIp = if (binding.hasCloudflare) binding.lastPublicIp.ifBlank { "-" } else "-"
            var dohIp = "-"
            var dnsVerified = false
            var alreadyRunning = false

            // Step 1: Idempotent check
            val s1 = runStepWithRetryOrSkip(0, channel) {
                val snap = adapter.describeInstance(binding.region, binding.instanceId, secrets).getOrThrow()
                currentSnapshot = snap
                if (snap.state == CloudInstanceState.RUNNING) {
                    alreadyRunning = true
                }
                true
            }
            if (!s1) {
                finishFailed(startedAt, oldIp, freshIp, cfRecordIp, dohIp, dnsVerified)
                return@launch
            }

            // Step 2 & 3: Start & Poll Running
            if (alreadyRunning) {
                markStepStatus(1, StepStatus.SKIPPED)
                markStepStatus(2, StepStatus.SKIPPED)
            } else {
                val s2 = runStepWithRetryOrSkip(1, channel) {
                    adapter.startInstance(binding.region, binding.instanceId, secrets).getOrThrow()
                    true
                }
                if (!s2) {
                    finishFailed(startedAt, oldIp, freshIp, cfRecordIp, dohIp, dnsVerified)
                    return@launch
                }

                val deadlineMs = System.currentTimeMillis() + timeoutMinutes.coerceIn(1, 15) * 60_000L
                val s3 = runStepWithRetryOrSkip(2, channel) {
                    var delayMs = 5_000L
                    while (true) {
                        val snap = adapter.describeInstance(binding.region, binding.instanceId, secrets).getOrThrow()
                        currentSnapshot = snap
                        if (snap.state == CloudInstanceState.RUNNING) break
                        if (System.currentTimeMillis() >= deadlineMs) {
                            error(if (isZh) "等待云主机进入 Running 超时 (${timeoutMinutes}m)" else "Timed out waiting for Running state")
                        }
                        delay(delayMs)
                        delayMs = (delayMs * 2).coerceAtMost(60_000L)
                    }
                    true
                }
                if (!s3) {
                    finishFailed(startedAt, oldIp, freshIp, cfRecordIp, dohIp, dnsVerified)
                    return@launch
                }
            }

            // Step 4: Fresh Public IP fetch (never reuse cached IP)
            val s4 = runStepWithRetryOrSkip(3, channel) {
                val snap = adapter.describeInstance(binding.region, binding.instanceId, secrets).getOrThrow()
                currentSnapshot = snap
                val ip = snap.publicIp?.takeIf { it.isNotBlank() }
                    ?: error(if (isZh) "未获取到有效公网 IP" else "No public IP assigned to instance")
                freshIp = ip
                cloudBindingDao.upsert(
                    CloudBindingEntity.fromModel(
                        binding.copy(
                            cloudState = snap.state,
                            lastPublicIp = ip,
                            hasEip = snap.hasEip || binding.hasEip,
                            lastUpdatedAt = System.currentTimeMillis()
                        )
                    )
                )
                true
            }
            if (!s4) {
                finishFailed(startedAt, oldIp, freshIp, cfRecordIp, dohIp, dnsVerified)
                return@launch
            }

            // Step 5: Optional Cloudflare A Record update/recreate
            if (!binding.hasCloudflare || secrets.cloudflareToken.isBlank()) {
                markStepStatus(4, StepStatus.SKIPPED)
            } else {
                val s5 = runStepWithRetryOrSkip(4, channel) {
                    val existing = dnsClient.findARecord(binding.cloudflareZoneId, binding.cloudflareRecordName, secrets.cloudflareToken).getOrThrow()
                    if (existing != null && existing.contentIp == freshIp) {
                        cfRecordIp = existing.contentIp
                    } else {
                        val updated = dnsClient.upsertARecord(
                            zoneId = binding.cloudflareZoneId,
                            recordName = binding.cloudflareRecordName,
                            newIp = freshIp,
                            apiToken = secrets.cloudflareToken,
                            existingRecord = existing
                        ).getOrThrow()
                        cfRecordIp = updated.contentIp
                    }
                    true
                }
                if (!s5) {
                    finishFailed(startedAt, oldIp, freshIp, cfRecordIp, dohIp, dnsVerified)
                    return@launch
                }
            }

            // Step 6: Optional DoH DNS verification
            if (!binding.hasCloudflare) {
                markStepStatus(5, StepStatus.SKIPPED)
            } else {
                val s6 = runStepWithRetryOrSkip(5, channel) {
                    val resolved = dnsClient.queryDohA(binding.cloudflareRecordName).getOrThrow()
                    dohIp = resolved ?: "-"
                    dnsVerified = resolved != null && resolved == freshIp
                    true
                }
                if (!s6) {
                    finishFailed(startedAt, oldIp, freshIp, cfRecordIp, dohIp, dnsVerified)
                    return@launch
                }
            }

            // Step 7: Optional Panel Base URL switch (only if panel uses raw IP host matching oldIp)
            val parsedOldUrl = panel.baseUrl.toHttpUrlOrNull()
            val canSwitchHost = parsedOldUrl != null &&
                freshIp.isNotBlank() &&
                isIpv4Literal(parsedOldUrl.host) &&
                parsedOldUrl.host != freshIp

            if (!canSwitchHost) {
                markStepStatus(6, StepStatus.SKIPPED)
            } else {
                val newUrl = parsedOldUrl!!.newBuilder().host(freshIp).build().toString()
                runStepWithRetryOrSkip(6, channel) {
                    _pipelineState.value = _pipelineState.value.copy(
                        pendingBaseUrlSwitch = PendingUrlSwitch(oldUrl = panel.baseUrl, newUrl = newUrl)
                    )
                    var confirmed = false
                    while (true) {
                        val cmd = channel.receive()
                        if (cmd is PipelineCommand.ResolveUrlSwitch) {
                            confirmed = cmd.confirm
                            break
                        }
                    }
                    _pipelineState.value = _pipelineState.value.copy(pendingBaseUrlSwitch = null)
                    if (confirmed) {
                        panelRepository.updatePanelProfile(panel.copy(baseUrl = newUrl))
                        coordinator.evictPanel(panel.id)
                        true
                    } else {
                        false // mark skipped below
                    }
                }.also { performed ->
                    if (!performed) markStepStatus(6, StepStatus.SKIPPED)
                }
            }

            finishCompleted(startedAt, oldIp, freshIp.ifBlank { "-" }, cfRecordIp, dohIp, dnsVerified)
        }
    }

    fun stopPipeline(
        panel: PanelProfile,
        binding: CloudBindingConfig,
        stopMode: StopMode,
        isZh: Boolean = false
    ) {
        activeJob?.cancel()
        val channel = Channel<PipelineCommand>(Channel.UNLIMITED)
        activeCommandChannel = channel

        val steps = listOf(
            PipelineStep("disconnect_panel", if (isZh) "1. 优雅断开本地面板连接" else "1. Disconnect Local Panel Connections", StepStatus.WAITING, isOptional = false),
            PipelineStep("stop_vm", if (isZh) "2. 执行云厂商停机" else "2. Stop Cloud Server", StepStatus.WAITING, isOptional = false),
            PipelineStep("wait_stopped", if (isZh) "3. 等待 Stopped 状态" else "3. Wait for Stopped", StepStatus.WAITING, isOptional = false),
            PipelineStep("dns_policy", if (isZh) "4. 处理 Cloudflare DNS 策略" else "4. Apply Cloudflare DNS Policy", StepStatus.WAITING, isOptional = true)
        )

        val startedAt = System.currentTimeMillis()
        val oldIp = binding.lastPublicIp.ifBlank { "-" }
        var tipMessage: String? = null
        if (stopMode == StopMode.SAVE_COST && binding.hasEip) {
            tipMessage = if (isZh) {
                "已启用节省停机，但检测到 EIP 绑定，公网 IP 将保留。"
            } else {
                "Save-cost stop enabled, EIP detected — public IP will be retained."
            }
        }

        _pipelineState.value = PipelineUiState(
            panelId = panel.id,
            direction = PipelineDirection.STOP,
            currentStepIndex = 0,
            steps = steps,
            isRunning = true,
            isCompleted = false,
            dnsTipMessage = tipMessage
        )

        activeJob = scope.launch {
            val secrets = getSecrets(panel.id)
            val adapter = CloudProviderFactory.forProvider(binding.provider)
            var cfRecordIp = if (binding.hasCloudflare) oldIp else "-"
            var dohIp = "-"

            // Step 1: Disconnect active panel HTTP + Socket.IO connections cleanly
            val s1 = runStepWithRetryOrSkip(0, channel) {
                coordinator.cancelPanelWork(panel.id)
                true
            }
            if (!s1) {
                finishFailed(startedAt, oldIp, "-", cfRecordIp, dohIp, false)
                return@launch
            }

            // Step 2: Stop instance
            val s2 = runStepWithRetryOrSkip(1, channel) {
                adapter.stopInstance(binding.region, binding.instanceId, stopMode, secrets).getOrThrow()
                true
            }
            if (!s2) {
                finishFailed(startedAt, oldIp, "-", cfRecordIp, dohIp, false)
                return@launch
            }

            // Step 3: Poll until Stopped
            val deadlineMs = System.currentTimeMillis() + 5 * 60_000L
            val s3 = runStepWithRetryOrSkip(2, channel) {
                var delayMs = 5_000L
                while (true) {
                    val snap = adapter.describeInstance(binding.region, binding.instanceId, secrets).getOrThrow()
                    if (snap.state == CloudInstanceState.STOPPED) {
                        cloudBindingDao.upsert(
                            CloudBindingEntity.fromModel(
                                binding.copy(
                                    cloudState = CloudInstanceState.STOPPED,
                                    lastUpdatedAt = System.currentTimeMillis()
                                )
                            )
                        )
                        break
                    }
                    if (System.currentTimeMillis() >= deadlineMs) {
                        error(if (isZh) "等待停机超时" else "Timed out waiting for Stopped state")
                    }
                    delay(delayMs)
                    delayMs = (delayMs * 2).coerceAtMost(60_000L)
                }
                true
            }
            if (!s3) {
                finishFailed(startedAt, oldIp, "-", cfRecordIp, dohIp, false)
                return@launch
            }

            // Step 4: Exact decision tree per 防错补丁 3
            val dnsPolicy: DnsStopPolicy = if (stopMode == StopMode.SAVE_COST) {
                if (binding.hasEip) {
                    DnsStopPolicy.DNS_KEEP
                } else if (binding.hasCloudflare && secrets.cloudflareToken.isNotBlank()) {
                    _pipelineState.value = _pipelineState.value.copy(pendingDnsDecision = true)
                    var chosen = DnsStopPolicy.DNS_KEEP
                    while (true) {
                        val cmd = channel.receive()
                        if (cmd is PipelineCommand.ResolveDnsStopChoice) {
                            chosen = cmd.policy
                            break
                        }
                    }
                    _pipelineState.value = _pipelineState.value.copy(pendingDnsDecision = false)
                    chosen
                } else {
                    DnsStopPolicy.DNS_KEEP
                }
            } else {
                DnsStopPolicy.DNS_KEEP
            }

            if (!binding.hasCloudflare || secrets.cloudflareToken.isBlank() || dnsPolicy == DnsStopPolicy.DNS_KEEP) {
                markStepStatus(3, StepStatus.SKIPPED)
            } else {
                val s4 = runStepWithRetryOrSkip(3, channel) {
                    val existing = dnsClient.findARecord(binding.cloudflareZoneId, binding.cloudflareRecordName, secrets.cloudflareToken).getOrThrow()
                    if (existing != null) {
                        dnsClient.deleteARecord(binding.cloudflareZoneId, existing.id, secrets.cloudflareToken).getOrThrow()
                    }
                    cfRecordIp = if (isZh) "已删除" else "Deleted"
                    dohIp = dnsClient.queryDohA(binding.cloudflareRecordName).getOrNull() ?: "-"
                    true
                }
                if (!s4) {
                    finishFailed(startedAt, oldIp, "-", cfRecordIp, dohIp, false)
                    return@launch
                }
            }

            finishCompleted(startedAt, oldIp, if (stopMode == StopMode.SAVE_COST && !binding.hasEip) "-" else oldIp, cfRecordIp, dohIp, true)
        }
    }

    fun retryFailedStep() {
        activeCommandChannel?.trySend(PipelineCommand.RetryFailedStep)
    }

    fun skipFailedStep() {
        activeCommandChannel?.trySend(PipelineCommand.SkipFailedStep)
    }

    fun resolveBaseUrlSwitch(confirm: Boolean) {
        activeCommandChannel?.trySend(PipelineCommand.ResolveUrlSwitch(confirm))
    }

    fun resolveDnsStopChoice(policy: DnsStopPolicy) {
        activeCommandChannel?.trySend(PipelineCommand.ResolveDnsStopChoice(policy))
    }

    fun resetPipeline() {
        activeJob?.cancel()
        activeCommandChannel?.close()
        activeCommandChannel = null
        _pipelineState.value = PipelineUiState()
    }

    private suspend fun runStepWithRetryOrSkip(
        index: Int,
        channel: Channel<PipelineCommand>,
        block: suspend () -> Boolean
    ): Boolean {
        while (true) {
            markStepStatus(index, StepStatus.RUNNING, errorMsg = null)
            val outcome = runCatching { block() }
            if (outcome.isSuccess) {
                val executed = outcome.getOrDefault(true)
                if (executed) {
                    markStepStatus(index, StepStatus.SUCCESS, errorMsg = null)
                }
                return executed
            } else {
                val err = outcome.exceptionOrNull()?.message ?: "Step failed"
                markStepStatus(index, StepStatus.FAILED, errorMsg = err)
                while (true) {
                    when (channel.receive()) {
                        is PipelineCommand.RetryFailedStep -> break
                        is PipelineCommand.SkipFailedStep -> {
                            val step = _pipelineState.value.steps.getOrNull(index)
                            if (step?.isOptional == true) {
                                markStepStatus(index, StepStatus.SKIPPED, errorMsg = null)
                                return true
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }
    }

    private fun markStepStatus(index: Int, status: StepStatus, errorMsg: String? = null) {
        val current = _pipelineState.value
        val updated = current.steps.mapIndexed { idx, step ->
            if (idx == index) step.copy(status = status, errorMsg = errorMsg) else step
        }
        _pipelineState.value = current.copy(
            currentStepIndex = index,
            steps = updated
        )
    }

    private fun finishCompleted(
        startedAt: Long,
        oldIp: String,
        newIp: String,
        cfRecordIp: String,
        dohIp: String,
        dnsVerified: Boolean
    ) {
        val current = _pipelineState.value
        val skipped = current.steps.filter { it.status == StepStatus.SKIPPED }.map { it.stepName }
        _pipelineState.value = current.copy(
            isRunning = false,
            isCompleted = true,
            resultSummary = ResultSummary(
                oldIp = oldIp,
                newIp = newIp,
                cfRecordIp = cfRecordIp,
                actualResolvedIp = dohIp,
                dnsVerified = dnsVerified,
                startedAt = startedAt,
                finishedAt = System.currentTimeMillis(),
                skippedStepNames = skipped
            )
        )
    }

    private fun finishFailed(
        startedAt: Long,
        oldIp: String,
        newIp: String,
        cfRecordIp: String,
        dohIp: String,
        dnsVerified: Boolean
    ) {
        val current = _pipelineState.value
        val failed = current.steps.firstOrNull { it.status == StepStatus.FAILED }
        val skipped = current.steps.filter { it.status == StepStatus.SKIPPED }.map { it.stepName }
        _pipelineState.value = current.copy(
            isRunning = false,
            isCompleted = true,
            resultSummary = ResultSummary(
                oldIp = oldIp,
                newIp = newIp.ifBlank { "-" },
                cfRecordIp = cfRecordIp,
                actualResolvedIp = dohIp,
                dnsVerified = dnsVerified,
                startedAt = startedAt,
                finishedAt = System.currentTimeMillis(),
                skippedStepNames = skipped,
                failedStepName = failed?.stepName,
                errorMessage = failed?.errorMsg
            )
        )
    }

    companion object {
        fun isIpv4Literal(host: String): Boolean {
            val parts = host.split('.')
            if (parts.size != 4) return false
            return parts.all { p -> p.toIntOrNull()?.let { it in 0..255 } == true }
        }

        /**
         * Pure function implementing the Stop DNS Decision Tree (防错补丁 3) for unit testing and UI clarity.
         */
        fun evaluateStopDnsAction(stopMode: StopMode, hasEip: Boolean, hasCloudflare: Boolean): Pair<DnsStopPolicy, Boolean> {
            return when {
                stopMode == StopMode.KEEP_CHARGING -> DnsStopPolicy.DNS_KEEP to false
                stopMode == StopMode.SAVE_COST && hasEip -> DnsStopPolicy.DNS_KEEP to false
                stopMode == StopMode.SAVE_COST && !hasEip && hasCloudflare -> DnsStopPolicy.DNS_DELETE to true // requires dialog confirmation
                else -> DnsStopPolicy.DNS_KEEP to false
            }
        }
    }
}
