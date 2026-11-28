package com.example.ui.screens.terminal

import com.example.AppContainer
import com.example.data.adapter.McsmCapability
import com.example.data.adapter.OutputLogDeduplicator
import com.example.data.model.DaemonVersion
import com.example.data.model.DiagnosticError
import com.example.data.model.InstanceStatus
import com.example.data.model.PanelProfile
import com.example.data.model.TerminalTelemetry
import com.example.data.remote.DaemonSocketManager
import com.example.data.remote.DaemonStreamEvent
import com.example.data.repository.McsmResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

enum class TerminalConnPhase { CONNECTING, LIVE, FALLBACK, ERROR }

data class TerminalConnectionState(
    val phase: TerminalConnPhase = TerminalConnPhase.CONNECTING,
    val statusMessage: String? = null,
    val isFallbackMode: Boolean = false,
    val instanceStatus: InstanceStatus = InstanceStatus.BUSY,
    val telemetry: TerminalTelemetry = TerminalTelemetry()
)

/**
 * Mirrors MCSManager's `useTerminal` singleton per (panelId, daemonId, instanceUuid).
 * TerminalTopBar, TerminalWebView, and TerminalBottomBar share this single state holder and Socket connection.
 */
class TerminalViewModel(
    private val container: AppContainer,
    private val panel: PanelProfile,
    private val daemonId: String,
    private val instanceUuid: String,
    private val daemonVersion: DaemonVersion
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val deduplicator = OutputLogDeduplicator()

    private val _state = MutableStateFlow(TerminalConnectionState())
    val state: StateFlow<TerminalConnectionState> = _state.asStateFlow()

    private val _outputChunks = MutableSharedFlow<String>(
        replay = 20,
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val outputChunks: SharedFlow<String> = _outputChunks.asSharedFlow()

    private val _feedback = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val feedback: SharedFlow<String> = _feedback.asSharedFlow()

    private var socketManager: DaemonSocketManager? = null
    private var connectionJob: Job? = null
    private var pollingJob: Job? = null
    private var telemetryJob: Job? = null
    private var activeRefs = 0

    fun retainAndStart(isZh: Boolean) {
        activeRefs++
        if (connectionJob?.isActive != true && socketManager == null) {
            connect(isZh)
        }
    }

    fun releaseRef() {
        activeRefs = (activeRefs - 1).coerceAtLeast(0)
        if (activeRefs == 0) {
            disconnectAll()
        }
    }

    fun retryLive(isZh: Boolean) {
        disconnectAll()
        connect(isZh)
    }

    fun syncExternalStatusAndTelemetry(status: InstanceStatus, telemetry: TerminalTelemetry) {
        val current = _state.value
        _state.value = current.copy(
            instanceStatus = status,
            telemetry = mergeTelemetry(current.telemetry, telemetry)
        )
    }

    private fun connect(isZh: Boolean) {
        connectionJob?.cancel()
        pollingJob?.cancel()
        telemetryJob?.cancel()
        deduplicator.reset()
        _state.value = _state.value.copy(
            phase = TerminalConnPhase.CONNECTING,
            statusMessage = null,
            isFallbackMode = false
        )

        connectionJob = scope.launch {
            when (val logRes = container.terminalRepository.fetchOutputLog(panel, daemonId, instanceUuid)) {
                is McsmResult.Success -> {
                    val (snapshot, isFull) = logRes.data
                    val initial = deduplicator.extractDelta(snapshot, isFull)
                    if (initial.isNotEmpty()) _outputChunks.tryEmit(initial)
                }
                is McsmResult.Failure -> Unit
            }

            when (val chRes = container.terminalRepository.requestStreamChannel(panel, daemonId, instanceUuid)) {
                is McsmResult.Success -> {
                    val mgr = container.terminalRepository.openSocketManager(
                        profile = panel,
                        daemonId = daemonId,
                        instanceUuid = instanceUuid,
                        daemonVersion = daemonVersion,
                        streamInfo = chRes.data
                    )
                    socketManager = mgr
                    mgr.connect()
                    startTelemetryLoop()
                    mgr.events.collect { evt ->
                        when (evt) {
                            is DaemonStreamEvent.Connecting -> {
                                _state.value = _state.value.copy(phase = TerminalConnPhase.CONNECTING)
                            }
                            is DaemonStreamEvent.Connected -> {
                                _state.value = _state.value.copy(
                                    phase = TerminalConnPhase.LIVE,
                                    isFallbackMode = false,
                                    statusMessage = null
                                )
                            }
                            is DaemonStreamEvent.Output -> {
                                _outputChunks.tryEmit(evt.chunk)
                            }
                            is DaemonStreamEvent.Detail -> {
                                val nextStatus = evt.statusCode?.let { InstanceStatus.fromCode(it) }
                                    ?: _state.value.instanceStatus
                                _state.value = _state.value.copy(
                                    instanceStatus = nextStatus,
                                    telemetry = mergeTelemetry(_state.value.telemetry, evt.telemetry)
                                )
                            }
                            is DaemonStreamEvent.Disconnected -> {
                                if (_state.value.phase == TerminalConnPhase.LIVE) {
                                    _state.value = _state.value.copy(
                                        phase = TerminalConnPhase.CONNECTING,
                                        statusMessage = evt.reason
                                    )
                                }
                            }
                            is DaemonStreamEvent.Incompatible -> {
                                enterFallback(evt.error.localized(isZh))
                            }
                        }
                    }
                }
                is McsmResult.Failure -> {
                    val phase = if (chRes.error is DiagnosticError.Forbidden403 || chRes.error is DiagnosticError.Unauthorized401) {
                        TerminalConnPhase.ERROR
                    } else {
                        TerminalConnPhase.FALLBACK
                    }
                    if (phase == TerminalConnPhase.FALLBACK) {
                        enterFallback(chRes.error.localized(isZh))
                    } else {
                        _state.value = _state.value.copy(
                            phase = TerminalConnPhase.ERROR,
                            isFallbackMode = true,
                            statusMessage = chRes.error.localized(isZh)
                        )
                    }
                }
            }
        }
    }

    private fun enterFallback(reason: String) {
        container.terminalRepository.closeSocketManager(panel.id, daemonId, instanceUuid)
        socketManager = null
        _state.value = _state.value.copy(
            phase = TerminalConnPhase.FALLBACK,
            isFallbackMode = true,
            statusMessage = reason
        )
        pollingJob?.cancel()
        pollingJob = scope.launch {
            while (isActive && _state.value.isFallbackMode) {
                delay(4000L)
                when (val res = container.terminalRepository.fetchOutputLog(panel, daemonId, instanceUuid)) {
                    is McsmResult.Success -> {
                        val (snapshot, isFull) = res.data
                        val delta = deduplicator.extractDelta(snapshot, isFull)
                        if (delta.isNotEmpty()) _outputChunks.tryEmit(delta)
                    }
                    is McsmResult.Failure -> Unit
                }
            }
        }
        startTelemetryLoop()
    }

    private fun startTelemetryLoop() {
        telemetryJob?.cancel()
        telemetryJob = scope.launch {
            while (isActive) {
                socketManager?.requestDetail()
                when (val res = container.instanceRepository.fetchInstanceDetail(panel, daemonId, instanceUuid)) {
                    is McsmResult.Success -> {
                        val d = res.data
                        syncExternalStatusAndTelemetry(
                            status = d.status,
                            telemetry = TerminalTelemetry(
                                cpuPercent = d.cpuPercent,
                                memoryBytes = d.memoryBytes,
                                memoryLimitBytes = d.memoryLimitBytes,
                                rxBytesPerSec = d.rxBytesPerSec,
                                txBytesPerSec = d.txBytesPerSec
                            )
                        )
                    }
                    is McsmResult.Failure -> Unit
                }
                delay(4000L)
            }
        }
    }

    fun sendCommand(rawCmd: String, isZh: Boolean) {
        val trimmed = rawCmd.trim()
        if (trimmed.isEmpty()) return
        scope.launch {
            container.terminalRepository.recordCommand(panel.id, daemonId, instanceUuid, trimmed)
            val mgr = socketManager
            if (mgr != null && !_state.value.isFallbackMode) {
                mgr.sendCommand(trimmed)
            } else {
                when (val res = container.terminalRepository.sendRestCommand(panel, daemonId, instanceUuid, trimmed)) {
                    is McsmResult.Failure -> _feedback.tryEmit(res.error.localized(isZh))
                    is McsmResult.Success -> Unit
                }
            }
        }
    }

    fun sendRawInput(data: String) {
        socketManager?.sendRawInput(data)
    }

    fun sendInterrupt(isZh: Boolean) {
        val mgr = socketManager
        if (mgr != null && !_state.value.isFallbackMode) {
            mgr.sendRawInput("\u0003")
        } else {
            sendCommand("^C", isZh)
        }
    }

    fun sendResize(cols: Int, rows: Int) {
        socketManager?.sendResize(cols, rows)
    }

    fun performPower(capability: McsmCapability, isZh: Boolean, onUpdated: (() -> Unit)? = null) {
        scope.launch {
            when (val res = container.instanceRepository.performPowerAction(panel, daemonId, instanceUuid, capability)) {
                is McsmResult.Success -> {
                    onUpdated?.invoke()
                }
                is McsmResult.Failure -> _feedback.tryEmit(res.error.localized(isZh))
            }
        }
    }

    private fun disconnectAll() {
        connectionJob?.cancel()
        pollingJob?.cancel()
        telemetryJob?.cancel()
        container.terminalRepository.closeSocketManager(panel.id, daemonId, instanceUuid)
        socketManager = null
    }

    private fun mergeTelemetry(old: TerminalTelemetry, incoming: TerminalTelemetry): TerminalTelemetry =
        TerminalTelemetry(
            cpuPercent = incoming.cpuPercent ?: old.cpuPercent,
            memoryBytes = incoming.memoryBytes ?: old.memoryBytes,
            memoryLimitBytes = incoming.memoryLimitBytes ?: old.memoryLimitBytes,
            rxBytesPerSec = incoming.rxBytesPerSec ?: old.rxBytesPerSec,
            txBytesPerSec = incoming.txBytesPerSec ?: old.txBytesPerSec
        )
}

object TerminalSessionRegistry {
    private val sessions = ConcurrentHashMap<String, TerminalViewModel>()

    fun getOrCreate(
        container: AppContainer,
        panel: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        daemonVersion: DaemonVersion
    ): TerminalViewModel {
        val key = "${panel.id}:$daemonId:$instanceUuid"
        return sessions.getOrPut(key) {
            TerminalViewModel(container, panel, daemonId, instanceUuid, daemonVersion)
        }
    }
}
