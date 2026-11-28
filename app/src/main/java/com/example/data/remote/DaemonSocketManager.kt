package com.example.data.remote

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.data.adapter.McsmVersionAdapter
import com.example.data.model.DaemonVersion
import com.example.data.model.DiagnosticError
import com.example.data.model.PanelProfile
import com.example.data.model.PanelVersion
import com.example.data.model.StreamChannelInfo
import com.example.data.model.TerminalTelemetry
import io.socket.client.IO
import io.socket.client.Socket
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

sealed interface DaemonStreamEvent {
    data object Connecting : DaemonStreamEvent
    data object Connected : DaemonStreamEvent
    data class Output(val chunk: String) : DaemonStreamEvent
    data class Detail(val statusCode: Int?, val telemetry: TerminalTelemetry) : DaemonStreamEvent
    data class Incompatible(val error: DiagnosticError) : DaemonStreamEvent
    data class Disconnected(val reason: String) : DaemonStreamEvent
}

/**
 * Manages a direct Socket.IO v4 terminal stream to a remote MCSManager Daemon node,
 * sharing the exact TLS / CA / Pinning OkHttpClient configured for the parent panel,
 * reacting to network transitions via ConnectivityManager, and tearing down cleanly on close().
 */
class DaemonSocketManager(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val panelProfile: PanelProfile,
    private val daemonVersion: DaemonVersion,
    private val streamInfo: StreamChannelInfo
) {
    private val _events = MutableSharedFlow<DaemonStreamEvent>(
        replay = 0,
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: Flow<DaemonStreamEvent> = _events.asSharedFlow()

    private val closed = AtomicBoolean(false)
    private var socket: Socket? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val protocol = McsmVersionAdapter.resolveSocketProtocol(
        panelVersion = panelProfile.detectedPanelVersion,
        daemonVersion = daemonVersion
    )

    fun connect() {
        if (closed.get()) return
        _events.tryEmit(DaemonStreamEvent.Connecting)
        registerNetworkObserver()
        openSocketInternal()
    }

    private fun openSocketInternal() {
        if (closed.get()) return
        runCatching {
            socket?.off()
            socket?.disconnect()

            val targetUri = normalizeDaemonUri(streamInfo.addr, panelProfile.baseUrl)
            val opts = IO.Options.builder()
                .setPath(streamInfo.path.ifBlank { protocol.path })
                .setTransports(arrayOf("websocket", "polling"))
                .setReconnection(true)
                .setReconnectionAttempts(5)
                .setReconnectionDelay(1500)
                .setReconnectionDelayMax(10000)
                .setTimeout(12000)
                .build().apply {
                    callFactory = okHttpClient
                    webSocketFactory = okHttpClient
                }

            val s = IO.socket(targetUri, opts)
            socket = s

            s.on(Socket.EVENT_CONNECT) {
                val authPayload = JSONObject().apply {
                    put("password", streamInfo.password)
                }
                s.emit(protocol.authEvent, authPayload)
            }

            s.on(protocol.authEvent) { args ->
                val obj = args.firstOrNull() as? JSONObject
                val status = obj?.optInt("status", 200) ?: 200
                if (status == 200) {
                    _events.tryEmit(DaemonStreamEvent.Connected)
                    // Request initial stream detail if supported
                    s.emit(protocol.detailEvent, JSONObject())
                } else {
                    _events.tryEmit(
                        DaemonStreamEvent.Incompatible(
                            DiagnosticError.SocketIoIncompatible("auth status=$status")
                        )
                    )
                }
            }

            protocol.outputEvents.forEach { evtName ->
                s.on(evtName) { args ->
                    val raw = args.firstOrNull()
                    val text = when (raw) {
                        is JSONObject -> raw.optString("text")
                            .ifEmpty { raw.optString("data") }
                        is String -> raw
                        else -> raw?.toString().orEmpty()
                    }
                    if (text.isNotEmpty()) {
                        _events.tryEmit(DaemonStreamEvent.Output(text))
                    }
                }
            }

            s.on(protocol.detailEvent) { args ->
                val raw = args.firstOrNull() as? JSONObject ?: return@on
                val root = raw.optJSONObject("data") ?: raw
                val info = root.optJSONObject("info") ?: JSONObject()
                val processInfo = root.optJSONObject("processInfo") ?: JSONObject()
                val net = info.optJSONObject("network") ?: info.optJSONObject("net") ?: JSONObject()
                val statusCode = if (root.has("status")) root.optInt("status", -1) else null

                val cpu = when {
                    info.has("cpuUsage") -> info.optDouble("cpuUsage", 0.0).toFloat()
                    processInfo.has("cpu") -> processInfo.optDouble("cpu", 0.0).toFloat()
                    else -> null
                }
                val memUsed = when {
                    info.has("memoryUsage") -> info.optLong("memoryUsage", -1L).takeIf { it >= 0L }
                    processInfo.has("memory") -> processInfo.optLong("memory", -1L).takeIf { it >= 0L }
                    else -> null
                }
                val memLimit = when {
                    info.has("memoryLimit") -> info.optLong("memoryLimit", -1L).takeIf { it > 0L }
                    info.has("maxMemory") -> info.optLong("maxMemory", -1L).takeIf { it > 0L }
                    else -> null
                }
                val rx = when {
                    info.has("rxBytes") -> info.optLong("rxBytes", 0L)
                    net.has("rx") -> net.optLong("rx", 0L)
                    else -> null
                }
                val tx = when {
                    info.has("txBytes") -> info.optLong("txBytes", 0L)
                    net.has("tx") -> net.optLong("tx", 0L)
                    else -> null
                }

                _events.tryEmit(
                    DaemonStreamEvent.Detail(
                        statusCode = statusCode,
                        telemetry = TerminalTelemetry(
                            cpuPercent = cpu,
                            memoryBytes = memUsed,
                            memoryLimitBytes = memLimit,
                            rxBytesPerSec = rx,
                            txBytesPerSec = tx
                        )
                    )
                )
            }

            s.on(Socket.EVENT_CONNECT_ERROR) { args ->
                val err = args.firstOrNull()
                val msg = SecretRedactor.redactMessage(err?.toString())
                val diagnostic = when {
                    err is Throwable -> {
                        val classified = PanelSessionCoordinator.classifyThrowable(err)
                        if (classified is DiagnosticError.ApiFailure) {
                            DiagnosticError.SocketIoIncompatible(msg)
                        } else {
                            classified
                        }
                    }
                    msg.contains("400") || msg.contains("EIO") || msg.contains("transport", ignoreCase = true) ->
                        DiagnosticError.SocketIoIncompatible(msg)
                    else -> DiagnosticError.DaemonUnreachable(msg)
                }
                _events.tryEmit(DaemonStreamEvent.Incompatible(diagnostic))
            }

            s.on(Socket.EVENT_DISCONNECT) { args ->
                if (!closed.get()) {
                    val reason = args.firstOrNull()?.toString() ?: "closed"
                    _events.tryEmit(DaemonStreamEvent.Disconnected(reason))
                }
            }

            s.connect()
        }.onFailure { t ->
            val classified = PanelSessionCoordinator.classifyThrowable(t)
            _events.tryEmit(
                DaemonStreamEvent.Incompatible(
                    if (classified is DiagnosticError.ApiFailure) {
                        DiagnosticError.DaemonUnreachable(classified.messageEn)
                    } else {
                        classified
                    }
                )
            )
        }
    }

    fun sendCommand(command: String) {
        if (closed.get()) return
        val payload = JSONObject().apply {
            put("command", command)
        }
        socket?.emit(protocol.inputEvent, payload)
    }

    fun sendRawInput(data: String) {
        if (closed.get()) return
        val payload = JSONObject().apply {
            put("data", data)
        }
        socket?.emit(protocol.inputEvent, payload)
    }

    fun requestDetail() {
        if (closed.get()) return
        socket?.emit(protocol.detailEvent, JSONObject())
    }

    fun sendResize(cols: Int, rows: Int) {
        if (closed.get() || cols <= 0 || rows <= 0) return
        val payload = JSONObject().apply {
            put("w", cols)
            put("h", rows)
        }
        socket?.emit(protocol.resizeEvent, payload)
    }

    fun reconnectNow() {
        if (closed.get()) return
        openSocketInternal()
    }

    private fun registerNetworkObserver() {
        if (networkCallback != null) return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (!closed.get() && socket?.connected() != true) {
                    openSocketInternal()
                }
            }

            override fun onLost(network: Network) {
                if (!closed.get()) {
                    socket?.disconnect()
                    _events.tryEmit(DaemonStreamEvent.Disconnected("network_lost"))
                }
            }
        }
        networkCallback = callback
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(req, callback) }
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching {
            networkCallback?.let { cb ->
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                cm?.unregisterNetworkCallback(cb)
            }
            networkCallback = null
        }
        runCatching {
            socket?.off()
            socket?.disconnect()
            socket?.close()
            socket = null
        }
    }

    companion object {
        private fun normalizeDaemonUri(addr: String, panelBaseUrl: String): URI {
            val cleaned = addr.trim()
            val scheme = if (panelBaseUrl.startsWith("https://", ignoreCase = true)) "https" else "http"
            val full = when {
                cleaned.startsWith("http://") || cleaned.startsWith("https://") -> cleaned
                cleaned.startsWith("ws://") -> "http://" + cleaned.removePrefix("ws://")
                cleaned.startsWith("wss://") -> "https://" + cleaned.removePrefix("wss://")
                else -> "$scheme://$cleaned"
            }
            return URI.create(full)
        }
    }
}
