package com.example.ui.screens.terminal

import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.WebViewAssetLoader
import com.example.AppContainer
import com.example.data.adapter.OutputLogDeduplicator
import com.example.data.local.AppPreferencesState
import com.example.data.model.DaemonVersion
import com.example.data.model.DiagnosticError
import com.example.data.model.PanelProfile
import com.example.data.model.TerminalThemeStyle
import com.example.data.remote.DaemonSocketManager
import com.example.data.remote.DaemonStreamEvent
import com.example.data.repository.McsmResult
import com.example.ui.components.FlagSecureEffect
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusOffline
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusTransitional
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private enum class TerminalConnState { CONNECTING, LIVE, FALLBACK, ERROR }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalTab(
    container: AppContainer,
    panel: PanelProfile,
    daemonId: String,
    instanceUuid: String,
    instanceName: String,
    daemonVersion: DaemonVersion = DaemonVersion.UNKNOWN,
    prefs: AppPreferencesState,
    isFullscreen: Boolean,
    onToggleFullscreen: (Boolean) -> Unit
) {
    val isZh = LocalIsZh.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    // Default FLAG_SECURE enabled for Terminal unless user explicitly allows screenshots
    FlagSecureEffect(enabled = !prefs.terminalAllowScreenshots)

    val commandHistory by container.terminalRepository
        .observeCommandHistory(panel.id, daemonId, instanceUuid)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    var connState by remember { mutableStateOf(TerminalConnState.CONNECTING) }
    var connMessage by remember { mutableStateOf<String?>(null) }
    var isFallbackMode by remember { mutableStateOf(false) }
    var retryCounter by remember { mutableIntStateOf(0) }

    var socketManager by remember { mutableStateOf<DaemonSocketManager?>(null) }
    val deduplicator = remember(panel.id, daemonId, instanceUuid) { OutputLogDeduplicator() }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageReady by remember { mutableStateOf(false) }
    val pendingChunks = remember { mutableStateListOf<String>() }

    var commandInput by remember { mutableStateOf("") }
    var autoScroll by remember { mutableStateOf(true) }
    var isAtBottom by remember { mutableStateOf(true) }

    // Search state (B5.5)
    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchMatchIdx by remember { mutableIntStateOf(0) }
    var searchMatchTotal by remember { mutableIntStateOf(0) }

    // Style & Sheets (B5.1, B5.2, B5.3, B5.4, B5.6)
    var showStyleSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showQuickCmdEditor by remember { mutableStateOf(false) }
    var pendingExportText by remember { mutableStateOf<String?>(null) }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        val text = pendingExportText
        pendingExportText = null
        if (uri != null && text != null) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess {
                    feedbackBanner = tr(isZh, "终端日志已导出", "Terminal log exported.")
                }.onFailure {
                    feedbackBanner = tr(isZh, "导出失败", "Export failed.")
                }
            }
        }
    }

    fun emitToXterm(chunk: String) {
        if (chunk.isEmpty()) return
        val wv = webViewRef
        if (wv != null && pageReady) {
            writeChunkToWebView(wv, chunk)
        } else {
            pendingChunks.add(chunk)
        }
    }

    fun applyStyleToWebView(wv: WebView?, fontSize: Float, theme: TerminalThemeStyle) {
        if (wv == null || !pageReady) return
        wv.evaluateJavascript("window.StrataTerm && window.StrataTerm.setFontSize(${fontSize.toInt()});", null)
        val themeJson = terminalThemeJson(theme)
        wv.evaluateJavascript("window.StrataTerm && window.StrataTerm.setTheme(${JSONObject.quote(themeJson)});", null)
    }

    LaunchedEffect(pageReady, prefs.terminalFontSize, prefs.terminalTheme) {
        if (pageReady) {
            val wv = webViewRef ?: return@LaunchedEffect
            applyStyleToWebView(wv, prefs.terminalFontSize, prefs.terminalTheme)
            if (pendingChunks.isNotEmpty()) {
                val snapshot = pendingChunks.toList()
                pendingChunks.clear()
                snapshot.forEach { writeChunkToWebView(wv, it) }
            }
        }
    }

    // Main terminal lifecycle: fetch initial outputlog + connect stream_channel -> DaemonSocketManager
    LaunchedEffect(panel.id, daemonId, instanceUuid, retryCounter) {
        connState = TerminalConnState.CONNECTING
        connMessage = null
        isFallbackMode = false
        deduplicator.reset()
        container.terminalRepository.closeSocketManager(panel.id, daemonId, instanceUuid)
        socketManager = null

        // 1. Preload historical output log (A4.2)
        when (val logRes = container.terminalRepository.fetchOutputLog(panel, daemonId, instanceUuid)) {
            is McsmResult.Success -> {
                val (snapshot, isFull) = logRes.data
                val initial = deduplicator.extractDelta(snapshot, isFull)
                if (initial.isNotEmpty()) {
                    emitToXterm(initial)
                }
            }
            is McsmResult.Failure -> Unit
        }

        // 2. Request stream_channel from Panel (A4.1)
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
                mgr.events.collect { evt ->
                    when (evt) {
                        is DaemonStreamEvent.Connecting -> {
                            connState = TerminalConnState.CONNECTING
                        }
                        is DaemonStreamEvent.Connected -> {
                            connState = TerminalConnState.LIVE
                            isFallbackMode = false
                            connMessage = null
                        }
                        is DaemonStreamEvent.Output -> {
                            emitToXterm(evt.chunk)
                        }
                        is DaemonStreamEvent.Disconnected -> {
                            if (connState == TerminalConnState.LIVE) {
                                connState = TerminalConnState.CONNECTING
                                connMessage = evt.reason
                            }
                        }
                        is DaemonStreamEvent.Incompatible -> {
                            isFallbackMode = true
                            connState = TerminalConnState.FALLBACK
                            connMessage = evt.error.localized(isZh)
                            container.terminalRepository.closeSocketManager(panel.id, daemonId, instanceUuid)
                            socketManager = null
                        }
                    }
                }
            }
            is McsmResult.Failure -> {
                // If stream_channel fails, enter Fallback polling mode rather than dead-ending
                isFallbackMode = true
                connState = if (chRes.error is DiagnosticError.Forbidden403 || chRes.error is DiagnosticError.Unauthorized401) {
                    TerminalConnState.ERROR
                } else {
                    TerminalConnState.FALLBACK
                }
                connMessage = chRes.error.localized(isZh)
            }
        }
    }

    // Non-realtime fallback polling when Socket.IO is unavailable/incompatible
    LaunchedEffect(isFallbackMode, panel.id, daemonId, instanceUuid) {
        if (!isFallbackMode) return@LaunchedEffect
        while (isActive && isFallbackMode) {
            delay(4000L)
            when (val res = container.terminalRepository.fetchOutputLog(panel, daemonId, instanceUuid)) {
                is McsmResult.Success -> {
                    val (snapshot, isFull) = res.data
                    val delta = deduplicator.extractDelta(snapshot, isFull)
                    if (delta.isNotEmpty()) {
                        emitToXterm(delta)
                    }
                }
                is McsmResult.Failure -> Unit
            }
        }
    }

    // Orientation sync for fullscreen mode (B5.7) + clean teardown on leave (<2s)
    DisposableEffect(isFullscreen) {
        val activity = context as? Activity
        if (isFullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose {
            if (isFullscreen) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    DisposableEffect(panel.id, daemonId, instanceUuid) {
        onDispose {
            container.terminalRepository.closeSocketManager(panel.id, daemonId, instanceUuid)
            socketManager = null
            webViewRef?.apply {
                removeJavascriptInterface("AndroidBridge")
                stopLoading()
                loadUrl("about:blank")
                clearHistory()
                destroy()
            }
            webViewRef = null
        }
    }

    fun sendCommand(rawCmd: String) {
        val trimmed = rawCmd.trim()
        if (trimmed.isEmpty()) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            container.terminalRepository.recordCommand(panel.id, daemonId, instanceUuid, trimmed)
            val mgr = socketManager
            if (mgr != null && !isFallbackMode) {
                mgr.sendCommand(trimmed)
            } else {
                when (val res = container.terminalRepository.sendRestCommand(panel, daemonId, instanceUuid, trimmed)) {
                    is McsmResult.Failure -> feedbackBanner = res.error.localized(isZh)
                    is McsmResult.Success -> Unit
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Status & Controls Header Bar
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 1.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val (dotColor, statusText) = when (connState) {
                            TerminalConnState.LIVE -> StatusRunning to tr(isZh, "实时流", "Live")
                            TerminalConnState.CONNECTING -> StatusTransitional to tr(isZh, "连接中", "Connecting")
                            TerminalConnState.FALLBACK -> StatusTransitional to tr(isZh, "降级轮询", "Polling")
                            TerminalConnState.ERROR -> StatusOffline to tr(isZh, "异常", "Error")
                        }
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(dotColor, RoundedCornerShape(50))
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = JetBrainsMonoFamily
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { showSearchBar = !showSearchBar },
                            modifier = Modifier.testTag("terminal_search_toggle")
                        ) {
                            Icon(Icons.Outlined.Search, contentDescription = tr(isZh, "搜索日志", "Search log"))
                        }
                        IconButton(
                            onClick = { showHistorySheet = true },
                            modifier = Modifier.testTag("terminal_history_button")
                        ) {
                            Icon(Icons.Outlined.History, contentDescription = tr(isZh, "历史命令", "Command history"))
                        }
                        IconButton(
                            onClick = { showStyleSheet = true },
                            modifier = Modifier.testTag("terminal_style_button")
                        ) {
                            Icon(Icons.Outlined.TextFields, contentDescription = tr(isZh, "字体与主题", "Font & theme"))
                        }
                        IconButton(
                            onClick = {
                                webViewRef?.evaluateJavascript("window.StrataTerm && window.StrataTerm.exportBuffer();", null)
                            },
                            modifier = Modifier.testTag("terminal_export_button")
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = tr(isZh, "导出日志", "Export log"))
                        }
                        IconButton(
                            onClick = {
                                webViewRef?.evaluateJavascript("window.StrataTerm && window.StrataTerm.clearTerminal();", null)
                            },
                            modifier = Modifier.testTag("terminal_clear_button")
                        ) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = tr(isZh, "清屏", "Clear screen"))
                        }
                        IconButton(
                            onClick = { onToggleFullscreen(!isFullscreen) },
                            modifier = Modifier.testTag("terminal_fullscreen_button")
                        ) {
                            Icon(
                                if (isFullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                                contentDescription = tr(isZh, "横屏全屏", "Fullscreen")
                            )
                        }
                    }
                }

                if (isFallbackMode) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Outlined.WarningAmber, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(
                                    text = tr(
                                        isZh,
                                        "降级模式：非实时（每 4 秒轮询输出）",
                                        "Fallback Mode: Non-Realtime (4s output polling)"
                                    ),
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            TextButton(onClick = { retryCounter++ }) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(tr(isZh, "重试实时连接", "Retry Live"))
                            }
                        }
                    }
                } else if (!connMessage.isNullOrBlank() && connState == TerminalConnState.ERROR) {
                    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(connMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { retryCounter++ }) {
                                Text(tr(isZh, "重试", "Retry"))
                            }
                        }
                    }
                }

                if (showSearchBar) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { q ->
                                searchQuery = q
                                webViewRef?.evaluateJavascript(
                                    "window.StrataTerm && window.StrataTerm.findMatches(${JSONObject.quote(q)});",
                                    null
                                )
                            },
                            placeholder = { Text(tr(isZh, "查找缓冲区关键词", "Search output buffer")) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("terminal_search_input")
                        )
                        Text(
                            text = "$searchMatchIdx/$searchMatchTotal",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = JetBrainsMonoFamily
                        )
                        IconButton(onClick = {
                            webViewRef?.evaluateJavascript("window.StrataTerm && window.StrataTerm.stepSearch(-1);", null)
                        }) {
                            Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = tr(isZh, "上一个", "Previous"))
                        }
                        IconButton(onClick = {
                            webViewRef?.evaluateJavascript("window.StrataTerm && window.StrataTerm.stepSearch(1);", null)
                        }) {
                            Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = tr(isZh, "下一个", "Next"))
                        }
                        IconButton(onClick = {
                            showSearchBar = false
                            searchQuery = ""
                            webViewRef?.evaluateJavascript("window.StrataTerm && window.StrataTerm.clearSearch();", null)
                        }) {
                            Icon(Icons.Outlined.Clear, contentDescription = tr(isZh, "关闭搜索", "Close search"))
                        }
                    }
                }
            }
        }

        feedbackBanner?.let { msg ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(msg, style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = { feedbackBanner = null }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Outlined.Clear, contentDescription = tr(isZh, "关闭", "Dismiss"))
                    }
                }
            }
        }

        // Xterm.js WebView Sandbox
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            XtermWebView(
                onWebViewReady = { wv -> webViewRef = wv },
                onPageFinished = { pageReady = true },
                onTerminalInput = { data ->
                    socketManager?.sendRawInput(data)
                },
                onTerminalResized = { cols, rows ->
                    socketManager?.sendResize(cols, rows)
                },
                onScrollStateChanged = { atBottom ->
                    mainHandler.post { isAtBottom = atBottom }
                },
                onSearchResult = { current, total ->
                    mainHandler.post {
                        searchMatchIdx = current
                        searchMatchTotal = total
                    }
                },
                onBufferExported = { exported ->
                    mainHandler.post {
                        pendingExportText = exported
                        val safeName = instanceName.ifBlank { "instance" }.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                        exportLauncher.launch("${safeName}_console.log")
                    }
                }
            )

            // Jump to bottom / Follow toggle pill (A4.5)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = autoScroll,
                    onClick = {
                        autoScroll = !autoScroll
                        webViewRef?.evaluateJavascript("window.StrataTerm && window.StrataTerm.setAutoScroll($autoScroll);", null)
                    },
                    label = { Text(tr(isZh, "自动滚屏", "Follow")) }
                )
                if (!isAtBottom) {
                    AssistChip(
                        onClick = {
                            autoScroll = true
                            webViewRef?.evaluateJavascript("window.StrataTerm && window.StrataTerm.scrollToBottom();", null)
                        },
                        label = { Text(tr(isZh, "回到底部", "Bottom")) },
                        leadingIcon = { Icon(Icons.Outlined.ArrowDownward, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
            }
        }

        // Quick Commands Bar (B5.1)
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(vertical = 6.dp),
            contentPadding = PaddingValues(horizontal = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item {
                AssistChip(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        val mgr = socketManager
                        if (mgr != null && !isFallbackMode) {
                            mgr.sendRawInput("\u0003")
                        } else {
                            sendCommand("^C")
                        }
                    },
                    label = { Text("^C", fontFamily = JetBrainsMonoFamily) },
                    leadingIcon = { Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }
            items(prefs.quickCommands, key = { it }) { cmd ->
                AssistChip(
                    onClick = { sendCommand(cmd) },
                    label = { Text(cmd, fontFamily = JetBrainsMonoFamily) }
                )
            }
            item {
                IconButton(onClick = { showQuickCmdEditor = true }) {
                    Icon(Icons.Outlined.Edit, contentDescription = tr(isZh, "编辑快捷指令", "Edit quick commands"))
                }
            }
        }

        // Command Input Bar (A4.3)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = commandInput,
                onValueChange = { commandInput = it },
                placeholder = { Text(tr(isZh, "输入控制台命令...", "Enter console command...")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    sendCommand(commandInput)
                    commandInput = ""
                }),
                modifier = Modifier
                    .weight(1f)
                    .testTag("terminal_command_input")
            )
            Button(
                onClick = {
                    sendCommand(commandInput)
                    commandInput = ""
                },
                enabled = commandInput.isNotBlank(),
                modifier = Modifier.testTag("terminal_send_button")
            ) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = tr(isZh, "发送命令", "Send command"))
            }
        }
    }

    // Font Size & Theme Modal Sheet (B5.3, B5.4)
    if (showStyleSheet) {
        ModalBottomSheet(onDismissRequest = { showStyleSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(tr(isZh, "终端字号与配色", "Terminal Font & Theme"), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${tr(isZh, "字号", "Font size")}: ${prefs.terminalFontSize.toInt()} sp",
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = JetBrainsMonoFamily
                )
                Slider(
                    value = prefs.terminalFontSize,
                    onValueChange = { size ->
                        scope.launch { container.prefsStore.updateTerminalPrefs(size, prefs.terminalTheme) }
                    },
                    valueRange = 10f..20f,
                    steps = 9
                )
                Text(tr(isZh, "终端主题", "Terminal Theme"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TerminalThemeStyle.entries.forEach { style ->
                        val label = when (style) {
                            TerminalThemeStyle.DARK -> tr(isZh, "深空黑", "Dark")
                            TerminalThemeStyle.LIGHT -> tr(isZh, "浅色", "Light")
                            TerminalThemeStyle.HIGH_CONTRAST -> tr(isZh, "高对比", "High Contrast")
                        }
                        FilterChip(
                            selected = prefs.terminalTheme == style,
                            onClick = {
                                scope.launch { container.prefsStore.updateTerminalPrefs(prefs.terminalFontSize, style) }
                            },
                            label = { Text(label) }
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Command History Sheet (B5.2)
    if (showHistorySheet) {
        ModalBottomSheet(onDismissRequest = { showHistorySheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(tr(isZh, "历史命令", "Command History"), style = MaterialTheme.typography.titleMedium)
                    if (commandHistory.isNotEmpty()) {
                        TextButton(onClick = {
                            scope.launch { container.terminalRepository.clearHistory(panel.id, daemonId, instanceUuid) }
                        }) {
                            Text(tr(isZh, "清空", "Clear"))
                        }
                    }
                }
                if (commandHistory.isEmpty()) {
                    Text(
                        tr(isZh, "暂无历史命令记录", "No command history yet."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(modifier = Modifier.height(280.dp)) {
                        items(commandHistory, key = { it }) { hist ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        commandInput = hist
                                        showHistorySheet = false
                                    }
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(hist, fontFamily = JetBrainsMonoFamily, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    sendCommand(hist)
                                    showHistorySheet = false
                                }) {
                                    Text(tr(isZh, "执行", "Run"))
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Quick Commands Editor Dialog (B5.1)
    if (showQuickCmdEditor) {
        QuickCommandsEditorDialog(
            isZh = isZh,
            commands = prefs.quickCommands,
            onDismiss = { showQuickCmdEditor = false },
            onSave = { updated ->
                showQuickCmdEditor = false
                scope.launch { container.prefsStore.setQuickCommands(updated) }
            }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun XtermWebView(
    onWebViewReady: (WebView) -> Unit,
    onPageFinished: () -> Unit,
    onTerminalInput: (String) -> Unit,
    onTerminalResized: (Int, Int) -> Unit,
    onScrollStateChanged: (Boolean) -> Unit,
    onSearchResult: (Int, Int) -> Unit,
    onBufferExported: (String) -> Unit
) {
    val context = LocalContext.current
    val assetLoader = remember {
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.parseColor("#0B111A"))
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest
                    ): WebResourceResponse? {
                        return assetLoader.shouldInterceptRequest(request.url)
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean = true

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        onPageFinished()
                    }
                }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onTerminalInput(data: String) = onTerminalInput(data)

                        @JavascriptInterface
                        fun onTerminalResized(cols: Int, rows: Int) = onTerminalResized(cols, rows)

                        @JavascriptInterface
                        fun onScrollStateChanged(atBottom: Boolean) = onScrollStateChanged(atBottom)

                        @JavascriptInterface
                        fun onSearchResult(current: Int, total: Int) = onSearchResult(current, total)

                        @JavascriptInterface
                        fun onBufferExported(text: String) = onBufferExported(text)
                    },
                    "AndroidBridge"
                )
                loadUrl("https://appassets.androidplatform.net/assets/xterm/index.html")
                onWebViewReady(this)
            }
        }
    )
}

private fun writeChunkToWebView(webView: WebView, chunk: String) {
    val b64 = Base64.encodeToString(chunk.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    webView.evaluateJavascript("window.StrataTerm && window.StrataTerm.writeBase64('$b64');", null)
}

private fun terminalThemeJson(style: TerminalThemeStyle): String {
    return when (style) {
        TerminalThemeStyle.DARK -> """{"background":"#0B111A","foreground":"#E2E8F0","cursor":"#38BDF8"}"""
        TerminalThemeStyle.LIGHT -> """{"background":"#F8FAFC","foreground":"#0F172A","cursor":"#2563EB"}"""
        TerminalThemeStyle.HIGH_CONTRAST -> """{"background":"#000000","foreground":"#FFFFFF","cursor":"#FACC15"}"""
    }
}

@Composable
private fun QuickCommandsEditorDialog(
    isZh: Boolean,
    commands: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit
) {
    var listState by remember { mutableStateOf(commands) }
    var newCmd by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(isZh, "管理快捷指令", "Manage Quick Commands")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = newCmd,
                        onValueChange = { newCmd = it },
                        placeholder = { Text("e.g. whitelist list") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = {
                            if (newCmd.isNotBlank()) {
                                listState = (listState + newCmd.trim()).distinct()
                                newCmd = ""
                            }
                        }
                    ) {
                        Text(tr(isZh, "添加", "Add"))
                    }
                }
                LazyColumn(modifier = Modifier.height(180.dp)) {
                    items(listState, key = { it }) { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(item, fontFamily = JetBrainsMonoFamily)
                            IconButton(onClick = { listState = listState.filterNot { it == item } }) {
                                Icon(Icons.Outlined.Clear, contentDescription = tr(isZh, "移除", "Remove"))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(listState) }) {
                Text(tr(isZh, "保存", "Save"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr(isZh, "取消", "Cancel")) }
        }
    )
}
