package com.example.data.model

data class OverviewSnapshot(
    val panelVersion: String = "Unknown",
    val detectedVersion: PanelVersion = PanelVersion.UNKNOWN,
    val systemHostname: String = "",
    val systemPlatform: String = "",
    val systemRelease: String = "",
    val cpuUsagePercent: Float = 0f,
    val memoryTotalBytes: Long = 0L,
    val memoryUsedBytes: Long = 0L,
    val runningInstances: Int = 0,
    val totalInstances: Int = 0,
    val onlineNodes: Int = 0,
    val totalNodes: Int = 0,
    val cpuChart: List<Float> = emptyList(),
    val memChart: List<Float> = emptyList(),
    val nodes: List<RemoteNode> = emptyList()
)

data class RemoteNode(
    val uuid: String,
    val ip: String,
    val port: Int,
    val prefix: String = "",
    val remarks: String = "",
    val available: Boolean = false,
    val version: String = "",
    val daemonVersion: DaemonVersion = DaemonVersion.UNKNOWN,
    val cpuUsagePercent: Float = 0f,
    val memUsagePercent: Float = 0f,
    val totalMemoryBytes: Long = 0L,
    val freeMemoryBytes: Long = 0L,
    val runningInstances: Int = 0,
    val totalInstances: Int = 0,
    val platform: String = "",
    val hostname: String = "",
    val cpuHistory: List<Float> = emptyList(),
    val memHistory: List<Float> = emptyList()
)

enum class InstanceStatus(val code: Int) {
    STOPPED(0),
    STOPPING(1),
    STARTING(2),
    RUNNING(3),
    BUSY(-1);

    companion object {
        fun fromCode(code: Int?): InstanceStatus = entries.firstOrNull { it.code == code } ?: BUSY
    }
}

data class InstanceSummary(
    val instanceUuid: String,
    val daemonId: String,
    val daemonName: String = "",
    val nickname: String,
    val status: InstanceStatus,
    val type: String = "universal",
    val startedCount: Int = 0,
    val pid: Long? = null,
    val lastDatetime: String = "",
    val ports: String = "",
    val customTag: String = ""
)

data class InstanceDetail(
    val instanceUuid: String,
    val daemonId: String,
    val nickname: String,
    val status: InstanceStatus,
    val type: String,
    val startCommand: String = "",
    val stopCommand: String = "^C",
    val cwd: String = "",
    val ie: String = "utf-8",
    val oe: String = "utf-8",
    val pid: Long? = null,
    val startedAt: String = "",
    val endTime: String = "",
    val ports: String = "",
    val envVars: Map<String, String> = emptyMap(),
    val cpuPercent: Float? = null,
    val memoryBytes: Long? = null,
    val memoryLimitBytes: Long? = null,
    val rxBytesPerSec: Long? = null,
    val txBytesPerSec: Long? = null,
    val dockerImage: String = "",
    val configFiles: List<ProcessConfigMeta> = emptyList()
)

data class TerminalTelemetry(
    val cpuPercent: Float? = null,
    val memoryBytes: Long? = null,
    val memoryLimitBytes: Long? = null,
    val rxBytesPerSec: Long? = null,
    val txBytesPerSec: Long? = null
)

data class ProcessConfigMeta(
    val fileName: String,
    val type: String,
    val info: String = "",
    val path: String
)

data class StreamChannelInfo(
    val addr: String,
    val password: String,
    val namespace: String = "/",
    val path: String = "/socket.io/"
)

data class FileEntry(
    val name: String,
    val size: Long,
    val time: String,
    val mode: Int,
    val type: Int // 0 = dir, 1 = file
) {
    val isDirectory: Boolean get() = type == 0
    val octalPermissions: String get() = mode.and(0x1FF).toString(8).padStart(3, '0')
}

data class FileSystemStatus(
    val instanceFileTask: Int = 0,
    val globalFileTask: Int = 0,
    val diskFreeBytes: Long = 0L,
    val diskTotalBytes: Long = 0L,
    val isWritable: Boolean = true
) {
    val diskUsedFraction: Float
        get() = if (diskTotalBytes > 0L) ((diskTotalBytes - diskFreeBytes).toFloat() / diskTotalBytes).coerceIn(0f, 1f) else 0f
    val diskFreePercent: Float
        get() = if (diskTotalBytes > 0L) (diskFreeBytes.toFloat() / diskTotalBytes * 100f).coerceIn(0f, 100f) else 100f
}

data class ScheduleTaskItem(
    val name: String,
    val count: Int,
    val time: String,
    val action: String,
    val payload: String,
    val type: Int // 1 = interval, 2 = cron
)

data class PanelUserItem(
    val uuid: String,
    val userName: String,
    val permission: Int,
    val registerTime: String = "",
    val loginTime: String = "",
    val instancesCount: Int = 0,
    val assignedInstances: List<AssignedInstanceRef> = emptyList(),
    val apiKey: String = ""
) {
    val role: UserRole get() = UserRole.fromPermission(permission)
}

data class AssignedInstanceRef(
    val instanceUuid: String,
    val daemonId: String
)

data class DockerImageItem(
    val id: String,
    val repoTags: List<String>,
    val sizeBytes: Long,
    val created: String
)

data class DockerContainerItem(
    val id: String,
    val names: List<String>,
    val image: String,
    val state: String,
    val status: String,
    val ports: String
)

data class DockerNetworkItem(
    val id: String,
    val name: String,
    val driver: String,
    val scope: String,
    val subnet: String = ""
)

data class MarketTemplateItem(
    val id: String,
    val title: String,
    val description: String,
    val category: String,
    val image: String = "",
    val runtime: String = "",
    val setupCommand: String = "",
    val startCommand: String = ""
)

data class ModSearchResult(
    val id: String,
    val title: String,
    val summary: String,
    val author: String,
    val iconUrl: String?,
    val downloads: Long,
    val latestDownloadUrl: String?,
    val latestFileName: String?,
    val projectUrl: String,
    val source: String // "Modrinth" or "CurseForge"
)
