package com.example.ui.screens.instances

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Dangerous
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.AppContainer
import com.example.data.adapter.McsmCapability
import com.example.data.cloud.PipelineDirection
import com.example.data.local.AppPreferencesState
import com.example.data.model.DaemonVersion
import com.example.data.model.DiagnosticError
import com.example.data.model.InstanceDetail
import com.example.data.model.InstanceStatus
import com.example.data.model.PanelProfile
import com.example.data.model.ProcessConfigMeta
import com.example.data.model.TerminalTelemetry
import com.example.data.repository.McsmResult
import com.example.ui.components.DangerConfirmDialog
import com.example.ui.components.DiagnosticErrorCard
import com.example.ui.components.InstanceStatusBadge
import com.example.ui.components.ShimmerSkeletonBox
import com.example.ui.components.mapCloudStateToUiStatus
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import com.example.ui.screens.cloud.CloudPipelineSheet
import com.example.ui.screens.files.FilesScreen
import com.example.ui.screens.schedules.SchedulesScreen
import com.example.ui.screens.terminal.TerminalTab
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusStopped
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstanceDetailScreen(
    container: AppContainer,
    panel: PanelProfile?,
    prefs: AppPreferencesState,
    daemonId: String,
    instanceUuid: String,
    initialName: String,
    initialTab: Int = 0,
    embeddedMode: Boolean = false,
    onBack: () -> Unit,
    onOpenTextEditor: (panelId: String, daemonId: String, instanceUuid: String, remotePath: String, size: Long) -> Unit
) {
    val isZh = LocalIsZh.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var selectedTab by remember(initialTab, instanceUuid) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    var detail by remember(instanceUuid) { mutableStateOf<InstanceDetail?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<DiagnosticError?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var showKillConfirm by remember { mutableStateOf(false) }
    var terminalFullscreen by remember { mutableStateOf(false) }

    fun loadDetail() {
        val p = panel ?: return
        scope.launch {
            isLoading = true
            error = null
            when (val res = container.instanceRepository.fetchInstanceDetail(p, daemonId, instanceUuid)) {
                is McsmResult.Success -> detail = res.data
                is McsmResult.Failure -> error = res.error
            }
            isLoading = false
        }
    }

    LaunchedEffect(panel?.id, daemonId, instanceUuid) {
        if (panel != null) loadDetail()
    }

    BackHandler(enabled = terminalFullscreen || !embeddedMode) {
        if (terminalFullscreen) {
            terminalFullscreen = false
        } else {
            onBack()
        }
    }

    val title = detail?.nickname?.ifBlank { initialName } ?: initialName.ifBlank { instanceUuid.take(8) }
    val status = detail?.status ?: InstanceStatus.BUSY

    Scaffold(
        topBar = {
            if (!terminalFullscreen) {
                TopAppBar(
                    navigationIcon = {
                        if (!embeddedMode) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = tr(isZh, "返回", "Back"))
                            }
                        }
                    },
                    title = {
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(title, style = MaterialTheme.typography.titleMedium)
                                if (detail != null) InstanceStatusBadge(status)
                            }
                            detail?.let { d ->
                                Text(
                                    text = buildString {
                                        append(d.type)
                                        if (d.pid != null) append(" · PID ${d.pid}")
                                        if (d.ports.isNotBlank()) append(" · ${d.ports}")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMonoFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    actions = {
                        if (panel != null) {
                            if (status == InstanceStatus.STOPPED) {
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        scope.launch {
                                            container.instanceRepository.performPowerAction(panel, daemonId, instanceUuid, McsmCapability.INSTANCE_OPEN)
                                            loadDetail()
                                        }
                                    },
                                    modifier = Modifier.testTag("detail_start_button")
                                ) {
                                    Icon(Icons.Outlined.PlayArrow, contentDescription = tr(isZh, "启动", "Start"), tint = StatusRunning)
                                }
                            } else {
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        scope.launch {
                                            container.instanceRepository.performPowerAction(panel, daemonId, instanceUuid, McsmCapability.INSTANCE_STOP)
                                            loadDetail()
                                        }
                                    },
                                    modifier = Modifier.testTag("detail_stop_button")
                                ) {
                                    Icon(Icons.Outlined.Stop, contentDescription = tr(isZh, "停止", "Stop"), tint = StatusStopped)
                                }
                                IconButton(onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch {
                                        container.instanceRepository.performPowerAction(panel, daemonId, instanceUuid, McsmCapability.INSTANCE_RESTART)
                                        loadDetail()
                                    }
                                }) {
                                    Icon(Icons.Outlined.RestartAlt, contentDescription = tr(isZh, "重启", "Restart"))
                                }
                                IconButton(onClick = { showKillConfirm = true }) {
                                    Icon(Icons.Outlined.Dangerous, contentDescription = tr(isZh, "强杀", "Kill"), tint = MaterialTheme.colorScheme.error)
                                }
                            }
                            IconButton(onClick = { loadDetail() }) {
                                Icon(Icons.Outlined.Refresh, contentDescription = tr(isZh, "刷新", "Refresh"))
                            }
                        }
                    }
                )
            }
        }
    ) { padding ->
        if (panel == null) return@Scaffold

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (!terminalFullscreen) {
                val tabs = listOf(
                    tr(isZh, "终端", "Terminal"),
                    tr(isZh, "文件", "Files"),
                    tr(isZh, "配置", "Config"),
                    tr(isZh, "计划任务", "Schedules")
                )
                SecondaryTabRow(selectedTabIndex = selectedTab) {
                    tabs.forEachIndexed { idx, label ->
                        Tab(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            text = { Text(label) }
                        )
                    }
                }
            }

            feedback?.let { msg ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
            }

            error?.let { err ->
                Box(modifier = Modifier.padding(12.dp)) {
                    DiagnosticErrorCard(error = err, onRetry = { loadDetail() })
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selectedTab) {
                    0 -> TerminalTab(
                        container = container,
                        panel = panel,
                        daemonId = daemonId,
                        instanceUuid = instanceUuid,
                        instanceName = title,
                        daemonVersion = DaemonVersion.UNKNOWN,
                        prefs = prefs,
                        instanceStatus = status,
                        initialTelemetry = TerminalTelemetry(
                            cpuPercent = detail?.cpuPercent,
                            memoryBytes = detail?.memoryBytes,
                            memoryLimitBytes = detail?.memoryLimitBytes,
                            rxBytesPerSec = detail?.rxBytesPerSec,
                            txBytesPerSec = detail?.txBytesPerSec
                        ),
                        isFullscreen = terminalFullscreen,
                        onToggleFullscreen = { terminalFullscreen = it },
                        onPowerUpdated = { loadDetail() }
                    )
                    1 -> FilesScreen(
                        container = container,
                        panel = panel,
                        prefs = prefs,
                        initialDaemonId = daemonId,
                        initialInstanceUuid = instanceUuid,
                        embeddedInTab = true,
                        onOpenTextEditor = onOpenTextEditor
                    )
                    2 -> InstanceConfigTab(
                        container = container,
                        panel = panel,
                        daemonId = daemonId,
                        instanceUuid = instanceUuid,
                        detail = detail,
                        isLoading = isLoading,
                        isZh = isZh,
                        onSaved = { msg ->
                            feedback = msg
                            loadDetail()
                        },
                        onError = { msg -> feedback = msg }
                    )
                    3 -> SchedulesScreen(
                        container = container,
                        panel = panel,
                        initialDaemonId = daemonId,
                        initialInstanceUuid = instanceUuid,
                        embeddedInTab = true
                    )
                }
            }
        }
    }

    if (showKillConfirm && panel != null) {
        DangerConfirmDialog(
            title = tr(isZh, "确认强制终止实例？", "Force Kill Instance?"),
            message = tr(
                isZh,
                "强制终止「$title」可能导致运行数据未保存并损坏存档。",
                "Force killing '$title' may corrupt unsaved world or process data."
            ),
            confirmLabel = tr(isZh, "强制终止", "Force Kill"),
            onConfirm = {
                showKillConfirm = false
                scope.launch {
                    container.instanceRepository.performPowerAction(panel, daemonId, instanceUuid, McsmCapability.INSTANCE_KILL)
                    loadDetail()
                }
            },
            onDismiss = { showKillConfirm = false }
        )
    }
}

@Composable
private fun InstanceConfigTab(
    container: AppContainer,
    panel: PanelProfile,
    daemonId: String,
    instanceUuid: String,
    detail: InstanceDetail?,
    isLoading: Boolean,
    isZh: Boolean,
    onSaved: (String) -> Unit,
    onError: (String) -> Unit
) {
    val scope = rememberCoroutineScope()

    if (isLoading && detail == null) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            repeat(4) { ShimmerSkeletonBox(height = 72.dp) }
        }
        return
    }

    val d = detail ?: return
    var nickname by remember(d.instanceUuid, d.nickname) { mutableStateOf(d.nickname) }
    var startCommand by remember(d.instanceUuid, d.startCommand) { mutableStateOf(d.startCommand) }
    var stopCommand by remember(d.instanceUuid, d.stopCommand) { mutableStateOf(d.stopCommand) }
    var cwd by remember(d.instanceUuid, d.cwd) { mutableStateOf(d.cwd) }
    var envPairs by remember(d.instanceUuid, d.envVars) {
        mutableStateOf(d.envVars.entries.map { it.key to it.value })
    }
    var newEnvKey by remember { mutableStateOf("") }
    var newEnvVal by remember { mutableStateOf("") }
    var isSaving by remember { mutableStateOf(false) }

    // Process config file editor modal
    var editingProcessConfig by remember { mutableStateOf<ProcessConfigMeta?>(null) }
    var processConfigText by remember { mutableStateOf("") }
    var loadingProcessConfig by remember { mutableStateOf(false) }

    val cloudBinding by container.cloudOrchestrator.observeBinding(panel.id)
        .collectAsStateWithLifecycle(initialValue = null)
    var cloudPipelineDirection by remember { mutableStateOf<PipelineDirection?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val activeCloudBinding = cloudBinding?.takeIf {
            it.boundMcsInstanceUuid.isBlank() || it.boundMcsInstanceUuid == instanceUuid
        }
        if (activeCloudBinding != null) {
            item(key = "config_cloud_pipeline_card") {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Outlined.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    tr(isZh, "云主机生命周期编排", "Cloud Server Orchestration"),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            InstanceStatusBadge(uiStatus = mapCloudStateToUiStatus(activeCloudBinding.cloudState))
                        }
                        Text(
                            text = "${if (isZh) activeCloudBinding.provider.displayNameZh else activeCloudBinding.provider.displayNameEn} · ${activeCloudBinding.instanceId} · IP ${activeCloudBinding.lastPublicIp.ifBlank { "-" }}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { cloudPipelineDirection = PipelineDirection.START },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF52C41A)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(tr(isZh, "开机编排", "Start Cloud"), color = Color.White)
                            }
                            Button(
                                onClick = { cloudPipelineDirection = PipelineDirection.STOP },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF5222D)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(tr(isZh, "停机编排", "Stop Cloud"), color = Color.White)
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr(isZh, "运行参数摘要", "Runtime Metadata"), style = MaterialTheme.typography.titleSmall)
                    Text("UUID: $instanceUuid", style = MaterialTheme.typography.bodySmall, fontFamily = JetBrainsMonoFamily)
                    Text("Daemon: $daemonId", style = MaterialTheme.typography.bodySmall, fontFamily = JetBrainsMonoFamily)
                    if (d.dockerImage.isNotBlank()) {
                        Text("Docker: ${d.dockerImage}", style = MaterialTheme.typography.bodySmall, fontFamily = JetBrainsMonoFamily)
                    }
                    if (d.startedAt.isNotBlank()) {
                        Text("${tr(isZh, "最近启动", "Last Start")}: ${d.startedAt}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        if (d.configFiles.isNotEmpty()) {
            item {
                Text(tr(isZh, "专项配置文件 (process_config)", "Dedicated Config Files"), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(d.configFiles, key = { "${it.type}:${it.path}" }) { meta ->
                        AssistChip(
                            onClick = {
                                editingProcessConfig = meta
                                loadingProcessConfig = true
                                scope.launch {
                                    when (val res = container.instanceRepository.readProcessConfigFile(
                                        panel, daemonId, instanceUuid, meta.path, meta.type
                                    )) {
                                        is McsmResult.Success -> processConfigText = res.data
                                        is McsmResult.Failure -> {
                                            editingProcessConfig = null
                                            onError(res.error.localized(isZh))
                                        }
                                    }
                                    loadingProcessConfig = false
                                }
                            },
                            label = { Text(meta.fileName) }
                        )
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = nickname,
                onValueChange = { nickname = it },
                label = { Text(tr(isZh, "实例昵称", "Instance Name")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            OutlinedTextField(
                value = startCommand,
                onValueChange = { startCommand = it },
                label = { Text(tr(isZh, "启动命令", "Start Command")) },
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            OutlinedTextField(
                value = stopCommand,
                onValueChange = { stopCommand = it },
                label = { Text(tr(isZh, "停止命令 (例如 stop 或 ^C)", "Stop Command")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        item {
            OutlinedTextField(
                value = cwd,
                onValueChange = { cwd = it },
                label = { Text(tr(isZh, "工作目录", "Working Directory")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Text(tr(isZh, "环境变量 (Env)", "Environment Variables"), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            envPairs.forEachIndexed { idx, (k, v) ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("$k=$v", fontFamily = JetBrainsMonoFamily, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = { envPairs = envPairs.toMutableList().apply { removeAt(idx) } }) {
                        Icon(Icons.Outlined.Delete, contentDescription = tr(isZh, "删除", "Remove"))
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = newEnvKey,
                    onValueChange = { newEnvKey = it },
                    placeholder = { Text("KEY") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = newEnvVal,
                    onValueChange = { newEnvVal = it },
                    placeholder = { Text("VALUE") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = {
                        if (newEnvKey.isNotBlank()) {
                            envPairs = envPairs + (newEnvKey.trim() to newEnvVal)
                            newEnvKey = ""
                            newEnvVal = ""
                        }
                    }
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = tr(isZh, "添加", "Add"))
                }
            }
        }

        item {
            Button(
                enabled = !isSaving,
                onClick = {
                    scope.launch {
                        isSaving = true
                        val map = envPairs.associate { it.first to it.second }
                        when (val res = container.instanceRepository.updateInstanceConfig(
                            panel, daemonId, instanceUuid, nickname, startCommand, stopCommand, cwd, map
                        )) {
                            is McsmResult.Success -> onSaved(tr(isZh, "实例配置已保存", "Instance configuration saved."))
                            is McsmResult.Failure -> onError(res.error.localized(isZh))
                        }
                        isSaving = false
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_instance_config_button")
            ) {
                Icon(Icons.Outlined.Save, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(tr(isZh, "保存实例配置", "Save Instance Configuration"))
            }
        }
    }

    editingProcessConfig?.let { meta ->
        AlertDialog(
            onDismissRequest = { editingProcessConfig = null },
            title = { Text(meta.fileName) },
            text = {
                if (loadingProcessConfig) {
                    ShimmerSkeletonBox(height = 120.dp)
                } else {
                    OutlinedTextField(
                        value = processConfigText,
                        onValueChange = { processConfigText = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily)
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !loadingProcessConfig,
                    onClick = {
                        val target = meta
                        editingProcessConfig = null
                        scope.launch {
                            when (val res = container.instanceRepository.writeProcessConfigFile(
                                panel, daemonId, instanceUuid, target.path, target.type, processConfigText
                            )) {
                                is McsmResult.Success -> onSaved(tr(isZh, "已更新 ${target.fileName}", "Updated ${target.fileName}"))
                                is McsmResult.Failure -> onError(res.error.localized(isZh))
                            }
                        }
                    }
                ) {
                    Text(tr(isZh, "保存", "Save"))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingProcessConfig = null }) { Text(tr(isZh, "取消", "Cancel")) }
            }
        )
    }

    val dir = cloudPipelineDirection
    val activeCloudBinding = cloudBinding?.takeIf {
        it.boundMcsInstanceUuid.isBlank() || it.boundMcsInstanceUuid == instanceUuid
    }
    if (dir != null && activeCloudBinding != null) {
        CloudPipelineSheet(
            container = container,
            panel = panel,
            binding = activeCloudBinding,
            initialDirection = dir,
            onDismiss = { cloudPipelineDirection = null },
            onCompletedRefresh = { onSaved(tr(isZh, "云编排状态已同步", "Cloud pipeline synced")) }
        )
    }
}
