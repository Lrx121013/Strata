package com.example.data.cloud

import kotlinx.serialization.Serializable

@Serializable
enum class CloudProvider(val displayNameZh: String, val displayNameEn: String) {
    ALIYUN("阿里云 ECS", "Aliyun ECS"),
    TENCENT("腾讯云 CVM", "Tencent Cloud CVM"),
    AWS("AWS EC2", "AWS EC2")
}

enum class StopMode {
    SAVE_COST,
    KEEP_CHARGING
}

enum class DnsStopPolicy {
    DNS_KEEP,
    DNS_DELETE
}

enum class CloudInstanceState(val statusCode: Int) {
    RUNNING(3),
    BUSY(2),
    STOPPED(0),
    UNKNOWN(-1)
}

enum class PipelineDirection {
    START,
    STOP
}

enum class StepStatus {
    WAITING,
    RUNNING,
    SUCCESS,
    FAILED,
    SKIPPED
}

data class PipelineStep(
    val id: String,
    val stepName: String,
    val status: StepStatus = StepStatus.WAITING,
    val errorMsg: String? = null,
    val isOptional: Boolean = false
)

data class ResultSummary(
    val oldIp: String,
    val newIp: String,
    val cfRecordIp: String,
    val actualResolvedIp: String,
    val dnsVerified: Boolean,
    val startedAt: Long,
    val finishedAt: Long,
    val skippedStepNames: List<String> = emptyList(),
    val failedStepName: String? = null,
    val errorMessage: String? = null
)

data class PendingUrlSwitch(
    val oldUrl: String,
    val newUrl: String
)

data class PipelineUiState(
    val panelId: String = "",
    val direction: PipelineDirection = PipelineDirection.START,
    val currentStepIndex: Int = 0,
    val steps: List<PipelineStep> = emptyList(),
    val isRunning: Boolean = false,
    val isCompleted: Boolean = false,
    val resultSummary: ResultSummary? = null,
    val pendingBaseUrlSwitch: PendingUrlSwitch? = null,
    val pendingDnsDecision: Boolean = false,
    val dnsTipMessage: String? = null
)

data class CloudInstanceSnapshot(
    val instanceId: String,
    val state: CloudInstanceState,
    val rawState: String,
    val publicIp: String?,
    val hasEip: Boolean
)

data class CloudSecrets(
    val accessKeyId: String = "",
    val accessKeySecret: String = "",
    val cloudflareToken: String = ""
)

data class CloudBindingConfig(
    val panelId: String,
    val provider: CloudProvider,
    val region: String,
    val instanceId: String,
    val hasEip: Boolean = false,
    val cloudflareZoneId: String = "",
    val cloudflareRecordName: String = "",
    val lastPublicIp: String = "",
    val cloudState: CloudInstanceState = CloudInstanceState.UNKNOWN,
    val lastUpdatedAt: Long = 0L,
    val boundMcsInstanceUuid: String = ""
) {
    val hasCloudflare: Boolean
        get() = cloudflareZoneId.isNotBlank() && cloudflareRecordName.isNotBlank()
}
