package com.example.data.adapter

import com.example.data.model.DaemonVersion
import com.example.data.model.PanelVersion

enum class McsmCapability {
    PANEL_PROBE,
    AUTH_SEARCH,
    AUTH_LOGIN,
    AUTH_LOGOUT,
    USER_API_KEY,
    USER_MANAGE,
    REMOTE_SERVICES_LIST,
    REMOTE_SERVICE_DETAIL,
    REMOTE_SERVICE_LINK,
    REMOTE_SERVICE_MANAGE,
    INSTANCE_LIST,
    INSTANCE_DETAIL,
    INSTANCE_OPEN,
    INSTANCE_STOP,
    INSTANCE_RESTART,
    INSTANCE_KILL,
    INSTANCE_CREATE,
    INSTANCE_UPDATE_ADMIN,
    INSTANCE_UPDATE_USER,
    INSTANCE_DELETE,
    PROCESS_CONFIG_LIST,
    PROCESS_CONFIG_FILE,
    TERMINAL_STREAM_CHANNEL,
    TERMINAL_OUTPUT_LOG,
    TERMINAL_COMMAND,
    FILE_LIST,
    FILE_STATUS,
    FILE_MKDIR,
    FILE_TOUCH,
    FILE_DELETE,
    FILE_COPY,
    FILE_MOVE,
    FILE_CONTENT,
    FILE_COMPRESS,
    FILE_UPLOAD_CREDENTIAL,
    FILE_DOWNLOAD_CREDENTIAL,
    FILE_CHMOD,
    SCHEDULE_MANAGE,
    SCHEDULE_TRIGGER,
    DOCKER_IMAGES,
    DOCKER_CONTAINERS,
    DOCKER_NETWORKS,
    MARKET_TEMPLATES
}

data class EndpointSpec(
    val relativePath: String,
    val supported: Boolean = true,
    val supportsChunkedTransfer: Boolean = true,
    val outputLogIsFullSnapshot: Boolean = true
)

data class SocketProtocolSpec(
    val path: String = "/socket.io/",
    val authEvent: String = "stream/auth",
    val inputEvent: String = "stream/input",
    val outputEvents: List<String> = listOf("instance/stdout", "stream/detail"),
    val detailEvent: String = "stream/detail",
    val resizeEvent: String = "stream/resize"
)

/**
 * Central version adapter mapping Panel v9/v10 and Daemon v3/v4 capabilities to relative paths,
 * Socket.IO event schemas, and fallback characteristics. Repositories and ViewModels never hardcode
 * raw endpoint strings or Socket.IO event names.
 */
object McsmVersionAdapter {

    fun detectPanelVersion(rawVersion: String?): PanelVersion {
        val cleaned = rawVersion?.trim()?.lowercase().orEmpty()
        return when {
            cleaned.startsWith("9") || cleaned.contains("v9") -> PanelVersion.V9
            cleaned.startsWith("10") || cleaned.startsWith("11") || cleaned.contains("v10") -> PanelVersion.V10
            cleaned.isNotBlank() -> PanelVersion.V10
            else -> PanelVersion.UNKNOWN
        }
    }

    fun detectDaemonVersion(rawVersion: String?): DaemonVersion {
        val cleaned = rawVersion?.trim()?.lowercase().orEmpty()
        return when {
            cleaned.startsWith("3") || cleaned.startsWith("2") -> DaemonVersion.V3
            cleaned.startsWith("4") || cleaned.startsWith("5") -> DaemonVersion.V4
            cleaned.isNotBlank() -> DaemonVersion.V4
            else -> DaemonVersion.UNKNOWN
        }
    }

    fun resolveEndpoint(
        capability: McsmCapability,
        panelVersion: PanelVersion,
        daemonVersion: DaemonVersion = DaemonVersion.UNKNOWN
    ): EndpointSpec {
        return when (capability) {
            McsmCapability.PANEL_PROBE -> EndpointSpec("api/overview")
            McsmCapability.AUTH_SEARCH -> EndpointSpec("api/auth/search")
            McsmCapability.AUTH_LOGIN -> EndpointSpec("api/auth/login")
            McsmCapability.AUTH_LOGOUT -> EndpointSpec("api/auth/logout")
            McsmCapability.USER_API_KEY -> EndpointSpec(
                if (panelVersion == PanelVersion.V9) "api/auth/update" else "api/auth"
            )
            McsmCapability.USER_MANAGE -> EndpointSpec("api/auth")
            McsmCapability.REMOTE_SERVICES_LIST -> EndpointSpec("api/service/remote_services_list")
            McsmCapability.REMOTE_SERVICE_DETAIL -> EndpointSpec("api/service/remote_service")
            McsmCapability.REMOTE_SERVICE_LINK -> EndpointSpec("api/service/link_remote_service")
            McsmCapability.REMOTE_SERVICE_MANAGE -> EndpointSpec("api/service/remote_service")
            McsmCapability.INSTANCE_LIST -> EndpointSpec(
                if (panelVersion == PanelVersion.V9) "api/instance/list" else "api/service/remote_service_instances"
            )
            McsmCapability.INSTANCE_DETAIL -> EndpointSpec("api/instance")
            McsmCapability.INSTANCE_OPEN -> EndpointSpec("api/protected_instance/open")
            McsmCapability.INSTANCE_STOP -> EndpointSpec("api/protected_instance/stop")
            McsmCapability.INSTANCE_RESTART -> EndpointSpec("api/protected_instance/restart")
            McsmCapability.INSTANCE_KILL -> EndpointSpec("api/protected_instance/kill")
            McsmCapability.INSTANCE_CREATE -> EndpointSpec("api/instance")
            McsmCapability.INSTANCE_UPDATE_ADMIN -> EndpointSpec("api/instance")
            McsmCapability.INSTANCE_UPDATE_USER -> EndpointSpec("api/protected_instance/instance_update")
            McsmCapability.INSTANCE_DELETE -> EndpointSpec("api/instance")
            McsmCapability.PROCESS_CONFIG_LIST -> EndpointSpec("api/protected_instance/process_config/list")
            McsmCapability.PROCESS_CONFIG_FILE -> EndpointSpec("api/protected_instance/process_config/file")
            McsmCapability.TERMINAL_STREAM_CHANNEL -> EndpointSpec("api/protected_instance/stream_channel")
            McsmCapability.TERMINAL_OUTPUT_LOG -> EndpointSpec(
                relativePath = "api/protected_instance/outputlog",
                outputLogIsFullSnapshot = true
            )
            McsmCapability.TERMINAL_COMMAND -> EndpointSpec("api/protected_instance/command")
            McsmCapability.FILE_LIST -> EndpointSpec("api/files/list")
            McsmCapability.FILE_STATUS -> EndpointSpec(
                relativePath = "api/files/status",
                supported = panelVersion != PanelVersion.V9
            )
            McsmCapability.FILE_MKDIR -> EndpointSpec("api/files/mkdir")
            McsmCapability.FILE_TOUCH -> EndpointSpec("api/files/touch")
            McsmCapability.FILE_DELETE -> EndpointSpec("api/files")
            McsmCapability.FILE_COPY -> EndpointSpec("api/files/copy")
            McsmCapability.FILE_MOVE -> EndpointSpec("api/files/move")
            McsmCapability.FILE_CONTENT -> EndpointSpec("api/files")
            McsmCapability.FILE_COMPRESS -> EndpointSpec("api/files/compress")
            McsmCapability.FILE_UPLOAD_CREDENTIAL -> EndpointSpec(
                relativePath = "api/files/upload",
                supportsChunkedTransfer = daemonVersion != DaemonVersion.V3
            )
            McsmCapability.FILE_DOWNLOAD_CREDENTIAL -> EndpointSpec(
                relativePath = "api/files/download",
                supportsChunkedTransfer = daemonVersion != DaemonVersion.V3
            )
            McsmCapability.FILE_CHMOD -> EndpointSpec("api/files/chmod")
            McsmCapability.SCHEDULE_MANAGE -> EndpointSpec("api/protected_schedule")
            McsmCapability.SCHEDULE_TRIGGER -> EndpointSpec(
                relativePath = "api/protected_schedule/trigger",
                supported = true
            )
            McsmCapability.DOCKER_IMAGES -> EndpointSpec("api/environment/image")
            McsmCapability.DOCKER_CONTAINERS -> EndpointSpec("api/environment/container")
            McsmCapability.DOCKER_NETWORKS -> EndpointSpec("api/environment/network")
            McsmCapability.MARKET_TEMPLATES -> EndpointSpec(
                relativePath = if (panelVersion == PanelVersion.V9) "api/instance/quick_install" else "api/overview/setting"
            )
        }
    }

    fun resolveSocketProtocol(
        panelVersion: PanelVersion,
        daemonVersion: DaemonVersion
    ): SocketProtocolSpec {
        return when (daemonVersion) {
            DaemonVersion.V3 -> SocketProtocolSpec(
                path = "/socket.io/",
                authEvent = "stream/auth",
                inputEvent = "stream/input",
                outputEvents = listOf("instance/stdout", "stream/detail"),
                detailEvent = "stream/detail",
                resizeEvent = "stream/resize"
            )
            DaemonVersion.V4, DaemonVersion.UNKNOWN -> SocketProtocolSpec(
                path = "/socket.io/",
                authEvent = if (panelVersion == PanelVersion.V9) "stream/auth" else "stream/auth",
                inputEvent = "stream/input",
                outputEvents = listOf("instance/stdout", "stream/detail"),
                detailEvent = "stream/detail",
                resizeEvent = "stream/resize"
            )
        }
    }
}

/**
 * Deduplicates full-log polling snapshots returned by outputlog in terminal fallback mode
 * using byte/character offset and trailing line hash overlap detection.
 */
class OutputLogDeduplicator {
    private var lastSnapshotLength: Int = 0
    private var tailLines: List<String> = emptyList()

    fun reset() {
        lastSnapshotLength = 0
        tailLines = emptyList()
    }

    fun extractDelta(snapshot: String, isFullSnapshot: Boolean): String {
        if (snapshot.isEmpty()) return ""
        if (!isFullSnapshot) return snapshot

        if (lastSnapshotLength == 0) {
            recordTail(snapshot)
            return snapshot
        }

        val lines = normalizeLines(snapshot)
        if (lines.isEmpty()) return ""

        // Fast path: unchanged or pure append since last poll
        if (snapshot.length >= lastSnapshotLength) {
            val overlapIndex = findTailOverlapEnd(lines)
            if (overlapIndex == lines.lastIndex) {
                lastSnapshotLength = snapshot.length
                return ""
            }
            if (overlapIndex in 0 until lines.lastIndex) {
                val deltaLines = lines.subList(overlapIndex + 1, lines.size)
                recordTail(snapshot)
                return deltaLines.joinToString("\n") + "\n"
            }
        }

        // Fallback if buffer rotated / shrunk: find longest suffix-prefix line overlap
        val overlap = findTailOverlapEnd(lines)
        val delta = when {
            overlap == lines.lastIndex -> ""
            overlap in 0 until lines.lastIndex -> lines.subList(overlap + 1, lines.size).joinToString("\n") + "\n"
            else -> snapshot
        }
        recordTail(snapshot)
        return delta
    }

    private fun normalizeLines(snapshot: String): List<String> {
        val raw = snapshot.lines()
        return if (raw.lastOrNull()?.isEmpty() == true) raw.dropLast(1) else raw
    }

    private fun recordTail(snapshot: String) {
        lastSnapshotLength = snapshot.length
        tailLines = normalizeLines(snapshot).filter { it.isNotEmpty() }.takeLast(8)
    }

    private fun findTailOverlapEnd(newLines: List<String>): Int {
        if (tailLines.isEmpty() || newLines.isEmpty()) return -1
        val maxWindow = minOf(tailLines.size, newLines.size)
        for (k in maxWindow downTo 1) {
            val expected = tailLines.takeLast(k)
            for (start in (newLines.size - k) downTo 0) {
                if (newLines.subList(start, start + k) == expected) {
                    return start + k - 1
                }
            }
        }
        return -1
    }
}
