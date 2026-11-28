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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.outlined.Dangerous
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.WebViewAssetLoader
import com.example.AppContainer
import com.example.data.adapter.McsmCapability
import com.example.data.local.AppPreferencesState
import com.example.data.model.DaemonVersion
import com.example.data.model.InstanceStatus
import com.example.data.model.PanelProfile
import com.example.data.model.TerminalTelemetry
import com.example.data.model.TerminalThemeStyle
import com.example.ui.components.DangerConfirmDialog
import com.example.ui.components.FlagSecureEffect
import com.example.ui.components.InstanceStatusBadge
import com.example.ui.components.ResourceTags
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusOffline
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusTransitional
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Mirrors MCSManager's Terminal.vue container layout:
 * - TerminalTopBar: instance name + InstanceStatusBadge + ResourceTags + Start/Stop/Restart/Kill + terminal tools
 * - TerminalWebView (TerminalCore.vue): local offline Xterm.js with hot-updated window.STRATA_THEME
 * - TerminalBottomBar: quick commands + CommandInputState (Enter, Up/Down history, focus 10-item history, Ctrl+C pass-through)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalTab(
    container: AppContainer,
    panel: PanelProfile,
    daemonId: String,
    instanceUuid: String,
    instanceName: String,
    instanceStatus: InstanceStatus = InstanceStatus.BUSY,
    initialTelemetry: TerminalTelemetry = TerminalTelemetry(),
    daemonVersion: DaemonVersion = DaemonVersion.UNKNOWN,
    prefs: AppPreferencesState,
    isFullscreen: Boolean,
    onToggleFullscreen: (Boolean) -> Unit,
    onPowerUpdated: () -> Unit = {}
) {
    val isZh = LocalIsZh.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    FlagSecureEffect(enabled = !prefs.terminalAllowScreenshots)

    val viewModel = remember(panel.id, daemonId, instanceUuid) {
        TerminalSessionRegistry.getOrCreate(container, panel, daemonId, instanceUuid, daemonVersion)
    }
    val connState by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(instanceStatus, initialTelemetry) {
        viewModel.syncExternalStatusAndTelemetry(instanceStatus, initialTelemetry)
    }

    val commandHistory by container.terminalRepository
        .observeCommandHistory(panel.id, daemonId, instanceUuid)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val inputController = remember(panel.id, daemonId, instanceUuid) { CommandInputState() }
    LaunchedEffect(commandHistory) {
        inputController.updateHistory(commandHistory)
    }
    var commandInput by remember { mutableStateOf("") }
    var inputFocused by remember { mutableStateOf(false) }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageReady by remember { mutableStateOf(false) }
    val pendingChunks = remember { mutableStateListOf<String>() }

    var autoScroll by remember { mutableStateOf(true) }
    var isAtBottom by remember { mutableStateOf(true) }

    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchMatchIdx by remember { mutableIntStateOf(0) }
    var searchMatchTotal by remember { mutableIntStateOf(0) }

    var showStyleSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showQuickCmdEditor by remember { mutableStateOf(false) }
    var showKillConfirm by remember { mutableStateOf(false) }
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

    LaunchedEffect(viewModel) {
        viewModel.outputChunks.collect { chunk ->
            emitToXterm(chunk)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.feedback.collect { msg ->
            feedbackBanner = msg
        }
    }

    // Hot-update fontSize & Xterm theme via term.options.theme without recreating WebView
    LaunchedEffect(pageReady, prefs.terminalFontSize, prefs.terminalTheme) {
        if (pageReady) {
            val wv = webViewRef ?: return@LaunchedEffect
            wv.evaluateJavascript("window.StrataTerm && window.StrataTerm.setFontSize(${prefs.terminalFontSize.toInt()});", null)
            applyTerminalTheme(wv, prefs.terminalTheme)
            if (pendingChunks.isNotEmpty()) {
                val snapshot = pendingChunks.toList()
                pendingChunks.clear()
                snapshot.forEach { writeChunkToWebView(wv, it) }
            }
        }
    }

    DisposableEffect(panel.id, daemonId, instanceUuid) {
        viewModel.retainAndStart(isZh)
        onDispose {
            viewModel.releaseRef()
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

    fun submitCurrentCommand() {
        val cmd = inputController.consumeForSubmit() ?: return
        commandInput = inputController.text
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        viewModel.sendCommand(cmd, isZh)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TerminalTopBar(
            instanceName = instanceName,
            connState = connState,
            isZh = isZh,
            prefs = prefs,
            isFullscreen = isFullscreen,
            showSearchBar = showSearchBar,
            searchQuery = searchQuery,
            searchMatchIdx = searchMatchIdx,
            searchMatchTotal = searchMatchTotal,
            onToggleNetworkUnit = {
                scope.launch { container.prefsStore.setNetworkSpeedInBytes(!prefs.networkSpeedInBytes) }
            },
            onStartInstance = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                viewModel.performPower(McsmCapability.INSTANCE_OPEN, isZh, onPowerUpdated)
            },
            onStopInstance = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                viewModel.performPower(McsmCapability.INSTANCE_STOP, isZh, onPowerUpdated)
            },
            onRestartInstance = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                viewModel.performPower(McsmCapability.INSTANCE_RESTART, isZh, onPowerUpdated)
            },
            onKillInstance = { showKillConfirm = true },
            onRetryLive = { viewModel.retryLive(isZh) },
            onToggleSearch = { showSearchBar = !showSearchBar },
            onSearchQueryChange = { q ->
                searchQuery = q
                webViewRef?.evaluateJavascript("window.StrataTerm && window.StrataTerm.findMatches(${JSONObject.quote(q)});", null)
            },
            onStepSearch = { delta ->
                webViewRef?.evaluateJavascript("window.StrataTerm && window.StrataTerm.stepSearch($delta);", null)
            },
            onCloseSearch = {
                showSearchBar = false
                searchQuery = ""
                webViewRef?.evaluateJavascript("window.StrataTerm && window.StrataTerm.clearSearch();", null)
            },
            onOpenHistory = { showHistorySheet = true },
            onOpenStyle = { showStyleSheet = true },
            onExportBuffer = {
                webViewRef?.evaluateJavascript("window.StrataTerm && window.StrataTerm.exportBuffer();", null)
            },
            onClearScreen = {
                webViewRef?.evaluateJavascript("window.StrataTerm && window.StrataTerm.clearTerminal();", null)
            },
            onToggleFullscreen = { onToggleFullscreen(!isFullscreen) }
        )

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
                    Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    IconButton(onClick = { feedbackBanner = null }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Outlined.Clear, contentDescription = tr(isZh, "关闭", "Dismiss"))
                    }
                }
            }
        }

        // TerminalWebView (mirrors TerminalCore.vue)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            TerminalWebView(
                onWebViewReady = { wv -> webViewRef = wv },
                onPageFinished = { pageReady = true },
                onTerminalInput = { data -> viewModel.sendRawInput(data) },
                onTerminalResized = { cols, rows -> viewModel.sendResize(cols, rows) },
                onScrollStateChanged = { atBottom -> mainHandler.post { isAtBottom = atBottom } },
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

        TerminalBottomBar(
            isZh = isZh,
            prefs = prefs,
            commandInput = commandInput,
            inputFocused = inputFocused,
            recentTenHistory = inputController.recentTen(),
            onFocusChange = { focused -> inputFocused = focused },
            onValueChange = { next ->
                inputController.onValueChange(next)
                commandInput = inputController.text
            },
            onNavigateHistoryUp = {
                commandInput = inputController.navigateUp()
            },
            onNavigateHistoryDown = {
                commandInput = inputController.navigateDown()
            },
            onSelectSuggestion = { cmd ->
                commandInput = inputController.selectSuggestion(cmd)
            },
            onSubmit = { submitCurrentCommand() },
            onSendCtrlC = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                viewModel.sendInterrupt(isZh)
            },
            onQuickCommand = { cmd ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                viewModel.sendCommand(cmd, isZh)
            },
            onOpenQuickCmdEditor = { showQuickCmdEditor = true }
        )
    }

    if (showKillConfirm) {
        DangerConfirmDialog(
            title = tr(isZh, "确认强制终止实例？", "Force Kill Instance?"),
            message = tr(
                isZh,
                "强制终止「$instanceName」可能导致内存数据未保存，建议优先使用正常停止。",
                "Force killing '$instanceName' may lose unsaved server state."
            ),
            confirmLabel = tr(isZh, "强制终止", "Force Kill"),
            onConfirm = {
                showKillConfirm = false
                viewModel.performPower(McsmCapability.INSTANCE_KILL, isZh, onPowerUpdated)
            },
            onDismiss = { showKillConfirm = false }
        )
    }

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
                            TerminalThemeStyle.DARK -> tr(isZh, "官方暗黑", "Official Dark")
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
                                        commandInput = inputController.selectSuggestion(hist)
                                        showHistorySheet = false
                                    }
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(hist, fontFamily = JetBrainsMonoFamily, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    viewModel.sendCommand(hist, isZh)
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

@Composable
private fun TerminalTopBar(
    instanceName: String,
    connState: TerminalConnectionState,
    isZh: Boolean,
    prefs: AppPreferencesState,
    isFullscreen: Boolean,
    showSearchBar: Boolean,
    searchQuery: String,
    searchMatchIdx: Int,
    searchMatchTotal: Int,
    onToggleNetworkUnit: () -> Unit,
    onStartInstance: () -> Unit,
    onStopInstance: () -> Unit,
    onRestartInstance: () -> Unit,
    onKillInstance: () -> Unit,
    onRetryLive: () -> Unit,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onStepSearch: (Int) -> Unit,
    onCloseSearch: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenStyle: () -> Unit,
    onExportBuffer: () -> Unit,
    onClearScreen: () -> Unit,
    onToggleFullscreen: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Row 1: Instance Name + InstanceStatusBadge + Stream Phase + Power & Tool Actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = instanceName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    InstanceStatusBadge(connState.instanceStatus)
                    val (dotColor, phaseLabel) = when (connState.phase) {
                        TerminalConnPhase.LIVE -> StatusRunning to tr(isZh, "实时", "Live")
                        TerminalConnPhase.CONNECTING -> StatusTransitional to tr(isZh, "连接", "Conn")
                        TerminalConnPhase.FALLBACK -> StatusTransitional to tr(isZh, "轮询", "Poll")
                        TerminalConnPhase.ERROR -> StatusOffline to tr(isZh, "异常", "Err")
                    }
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .background(dotColor, RoundedCornerShape(50))
                    )
                    Text(
                        text = phaseLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFamily,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (connState.instanceStatus == InstanceStatus.STOPPED) {
                        IconButton(onClick = onStartInstance, modifier = Modifier.testTag("term_top_start")) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = tr(isZh, "启动", "Start"), tint = Color(0xFF52C41A))
                        }
                    } else {
                        IconButton(onClick = onStopInstance, modifier = Modifier.testTag("term_top_stop")) {
                            Icon(Icons.Outlined.Stop, contentDescription = tr(isZh, "停止", "Stop"), tint = Color(0xFFF5222D))
                        }
                        IconButton(onClick = onRestartInstance, modifier = Modifier.testTag("term_top_restart")) {
                            Icon(Icons.Outlined.RestartAlt, contentDescription = tr(isZh, "重启", "Restart"))
                        }
                        IconButton(onClick = onKillInstance, modifier = Modifier.testTag("term_top_kill")) {
                            Icon(Icons.Outlined.Dangerous, contentDescription = tr(isZh, "强杀", "Kill"), tint = Color(0xFFF5222D))
                        }
                    }
                    IconButton(onClick = onToggleSearch, modifier = Modifier.testTag("terminal_search_toggle")) {
                        Icon(Icons.Outlined.Search, contentDescription = tr(isZh, "搜索日志", "Search log"))
                    }
                    IconButton(onClick = onOpenHistory, modifier = Modifier.testTag("terminal_history_button")) {
                        Icon(Icons.Outlined.History, contentDescription = tr(isZh, "历史命令", "Command history"))
                    }
                    IconButton(onClick = onOpenStyle, modifier = Modifier.testTag("terminal_style_button")) {
                        Icon(Icons.Outlined.TextFields, contentDescription = tr(isZh, "字体与主题", "Font & theme"))
                    }
                    IconButton(onClick = onExportBuffer, modifier = Modifier.testTag("terminal_export_button")) {
                        Icon(Icons.Outlined.Download, contentDescription = tr(isZh, "导出日志", "Export log"))
                    }
                    IconButton(onClick = onClearScreen, modifier = Modifier.testTag("terminal_clear_button")) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = tr(isZh, "清屏", "Clear screen"))
                    }
                    IconButton(onClick = onToggleFullscreen, modifier = Modifier.testTag("terminal_fullscreen_button")) {
                        Icon(
                            if (isFullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                            contentDescription = tr(isZh, "横屏全屏", "Fullscreen")
                        )
                    }
                }
            }

            // Row 2: MCSManager-aligned ResourceTags (CPU, Memory, Clickable Network B/s <-> b/s)
            ResourceTags(
                telemetry = connState.telemetry,
                networkSpeedInBytes = prefs.networkSpeedInBytes,
                onToggleNetworkUnit = onToggleNetworkUnit,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )

            if (connState.isFallbackMode && connState.phase == TerminalConnPhase.FALLBACK) {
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
                        TextButton(onClick = onRetryLive) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(tr(isZh, "重试实时连接", "Retry Live"))
                        }
                    }
                }
            } else if (!connState.statusMessage.isNullOrBlank() && connState.phase == TerminalConnPhase.ERROR) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(connState.statusMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = onRetryLive) {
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
                        onValueChange = onSearchQueryChange,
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
                    IconButton(onClick = { onStepSearch(-1) }) {
                        Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = tr(isZh, "上一个", "Previous"))
                    }
                    IconButton(onClick = { onStepSearch(1) }) {
                        Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = tr(isZh, "下一个", "Next"))
                    }
                    IconButton(onClick = onCloseSearch) {
                        Icon(Icons.Outlined.Clear, contentDescription = tr(isZh, "关闭搜索", "Close search"))
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalBottomBar(
    isZh: Boolean,
    prefs: AppPreferencesState,
    commandInput: String,
    inputFocused: Boolean,
    recentTenHistory: List<String>,
    onFocusChange: (Boolean) -> Unit,
    onValueChange: (String) -> Unit,
    onNavigateHistoryUp: () -> Unit,
    onNavigateHistoryDown: () -> Unit,
    onSelectSuggestion: (String) -> Unit,
    onSubmit: () -> Unit,
    onSendCtrlC: () -> Unit,
    onQuickCommand: (String) -> Unit,
    onOpenQuickCmdEditor: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // Focus-triggered Recent 10 History Overlay
        if (inputFocused && recentTenHistory.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 160.dp)
            ) {
                LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                    item {
                        Text(
                            text = tr(isZh, "最近 10 条历史命令（点击填入 / ↑↓ 切换）", "Recent 10 commands (tap to fill / Up-Down keys)"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                    items(recentTenHistory, key = { it }) { item ->
                        Text(
                            text = item,
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectSuggestion(item) }
                                .padding(vertical = 6.dp)
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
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
                    onClick = onSendCtrlC,
                    label = { Text("^C", fontFamily = JetBrainsMonoFamily) },
                    leadingIcon = { Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }
            items(prefs.quickCommands, key = { it }) { cmd ->
                AssistChip(
                    onClick = { onQuickCommand(cmd) },
                    label = { Text(cmd, fontFamily = JetBrainsMonoFamily) }
                )
            }
            item {
                IconButton(onClick = onOpenQuickCmdEditor) {
                    Icon(Icons.Outlined.Edit, contentDescription = tr(isZh, "编辑快捷指令", "Edit quick commands"))
                }
            }
        }

        // Command Input Bar with Enter / DirectionUp / DirectionDown / Ctrl+C handling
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
                onValueChange = onValueChange,
                placeholder = { Text(tr(isZh, "输入控制台命令...", "Enter console command...")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSubmit() }),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { onFocusChange(it.isFocused) }
                    .onPreviewKeyEvent { keyEvent ->
                        if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when {
                            keyEvent.isCtrlPressed && keyEvent.key == Key.C -> {
                                onSendCtrlC()
                                true
                            }
                            keyEvent.key == Key.Enter -> {
                                onSubmit()
                                true
                            }
                            keyEvent.key == Key.DirectionUp -> {
                                onNavigateHistoryUp()
                                true
                            }
                            keyEvent.key == Key.DirectionDown -> {
                                onNavigateHistoryDown()
                                true
                            }
                            else -> false
                        }
                    }
                    .testTag("terminal_command_input")
            )
            Button(
                onClick = onSubmit,
                enabled = commandInput.isNotBlank(),
                modifier = Modifier.testTag("terminal_send_button")
            ) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = tr(isZh, "发送命令", "Send command"))
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun TerminalWebView(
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
                setBackgroundColor(android.graphics.Color.parseColor("#1E1E1E"))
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

private fun applyTerminalTheme(webView: WebView, style: TerminalThemeStyle) {
    when (style) {
        TerminalThemeStyle.DARK -> {
            webView.evaluateJavascript(
                "window.StrataTerm && window.STRATA_THEME && window.StrataTerm.setTheme(JSON.stringify(window.STRATA_THEME));",
                null
            )
        }
        TerminalThemeStyle.LIGHT -> {
            val json = """{"background":"#F8FAFC","foreground":"#0F172A","cursor":"#2563EB","selectionBackground":"rgba(37,99,235,0.22)"}"""
            webView.evaluateJavascript("window.StrataTerm && window.StrataTerm.setTheme(${JSONObject.quote(json)});", null)
        }
        TerminalThemeStyle.HIGH_CONTRAST -> {
            val json = """{"background":"#000000","foreground":"#FFFFFF","cursor":"#FACC15","selectionBackground":"rgba(250,204,21,0.35)"}"""
            webView.evaluateJavascript("window.StrataTerm && window.StrataTerm.setTheme(${JSONObject.quote(json)});", null)
        }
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
            Button(onClick = { onSave(listState) }) { Text(tr(isZh, "保存", "Save")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr(isZh, "取消", "Cancel")) }
        }
    )
}
