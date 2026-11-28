package com.example.data.repository

import android.content.Context
import com.example.data.adapter.McsmCapability
import com.example.data.adapter.McsmVersionAdapter
import com.example.data.local.CommandHistoryDao
import com.example.data.local.CommandHistoryEntity
import com.example.data.model.DaemonVersion
import com.example.data.model.DiagnosticError
import com.example.data.model.PanelProfile
import com.example.data.model.StreamChannelInfo
import com.example.data.remote.DaemonSocketManager
import com.example.data.remote.PanelSessionCoordinator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

class TerminalRepository(
    private val context: Context,
    private val executor: McsmApiExecutor,
    private val coordinator: PanelSessionCoordinator,
    private val commandHistoryDao: CommandHistoryDao
) {
    fun observeCommandHistory(panelId: String, daemonId: String, instanceUuid: String): Flow<List<String>> =
        commandHistoryDao.observeHistory(panelId, daemonId, instanceUuid).map { list ->
            list.map { it.command }.distinct()
        }

    suspend fun recordCommand(panelId: String, daemonId: String, instanceUuid: String, command: String) {
        val trimmed = command.trim()
        if (trimmed.isBlank()) return
        commandHistoryDao.insert(
            CommandHistoryEntity(
                panelId = panelId,
                daemonId = daemonId,
                instanceUuid = instanceUuid,
                command = trimmed
            )
        )
    }

    suspend fun clearHistory(panelId: String, daemonId: String, instanceUuid: String) {
        commandHistoryDao.clearForInstance(panelId, daemonId, instanceUuid)
    }

    suspend fun requestStreamChannel(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String
    ): McsmResult<StreamChannelInfo> {
        val query = mapOf("daemonId" to daemonId, "uuid" to instanceUuid)
        val body = JSONObject().apply {
            put("daemonId", daemonId)
            put("uuid", instanceUuid)
        }
        return when (val res = executor.postJson(
            profile,
            McsmCapability.TERMINAL_STREAM_CHANNEL,
            query = query,
            body = body,
            retryCount = 0
        )) {
            is McsmResult.Success -> {
                val data = res.data.optJSONObject("data") ?: JSONObject()
                val addr = data.optString("addr")
                val password = data.optString("password")
                if (addr.isBlank() || password.isBlank()) {
                    McsmResult.Failure(DiagnosticError.StreamChannelFailed("Missing addr or token in response"))
                } else {
                    McsmResult.Success(
                        StreamChannelInfo(
                            addr = addr,
                            password = password,
                            namespace = data.optString("namespace", "/"),
                            path = data.optString("path", "/socket.io/")
                        )
                    )
                }
            }
            is McsmResult.Failure -> {
                val mapped = if (res.error is DiagnosticError.ApiFailure || res.error is DiagnosticError.NotFound404) {
                    DiagnosticError.StreamChannelFailed(res.error.messageEn)
                } else {
                    res.error
                }
                McsmResult.Failure(mapped)
            }
        }
    }

    fun openSocketManager(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        daemonVersion: DaemonVersion,
        streamInfo: StreamChannelInfo
    ): DaemonSocketManager {
        val key = "${profile.id}:$daemonId:$instanceUuid"
        val okHttp = coordinator.buildDaemonSocketOkHttp(profile)
        val manager = DaemonSocketManager(
            context = context,
            okHttpClient = okHttp,
            panelProfile = profile,
            daemonVersion = daemonVersion,
            streamInfo = streamInfo
        )
        coordinator.registerSocket(key, manager)
        return manager
    }

    fun closeSocketManager(panelId: String, daemonId: String, instanceUuid: String) {
        coordinator.unregisterSocket("$panelId:$daemonId:$instanceUuid")
    }

    suspend fun fetchOutputLog(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        size: Int = 51200
    ): McsmResult<Pair<String, Boolean>> {
        val spec = McsmVersionAdapter.resolveEndpoint(
            McsmCapability.TERMINAL_OUTPUT_LOG,
            profile.detectedPanelVersion
        )
        val query = mapOf(
            "daemonId" to daemonId,
            "uuid" to instanceUuid,
            "size" to size.toString()
        )
        return when (val res = executor.getJson(profile, McsmCapability.TERMINAL_OUTPUT_LOG, query = query, retryCount = 0)) {
            is McsmResult.Success -> {
                val logText = res.data.optString("data")
                McsmResult.Success(logText to spec.outputLogIsFullSnapshot)
            }
            is McsmResult.Failure -> res
        }
    }

    suspend fun sendRestCommand(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        command: String
    ): McsmResult<Unit> {
        val query = mapOf(
            "daemonId" to daemonId,
            "uuid" to instanceUuid,
            "command" to command
        )
        return when (val res = executor.getJson(profile, McsmCapability.TERMINAL_COMMAND, query = query, retryCount = 0)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }
}
