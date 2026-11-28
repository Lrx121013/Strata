package com.example.ui.screens.overview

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.foundation.background
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.AppContainer
import com.example.data.cloud.CloudBindingConfig
import com.example.data.cloud.CloudInstanceState
import com.example.data.cloud.PipelineDirection
import com.example.data.model.DiagnosticError
import com.example.data.model.InstanceSummary
import com.example.data.model.OverviewSnapshot
import com.example.data.model.PanelProfile
import com.example.data.model.RemoteNode
import com.example.data.repository.McsmResult
import com.example.ui.components.DangerConfirmDialog
import com.example.ui.components.DiagnosticErrorCard
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.InstanceStatusBadge
import com.example.ui.components.ResourceRingGauge
import com.example.ui.components.ShimmerSkeletonBox
import com.example.ui.components.TelemetrySparkline
import com.example.ui.components.mapCloudStateToUiStatus
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import com.example.ui.screens.cloud.CloudPipelineSheet
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusOffline
import com.example.ui.theme.StatusRunning
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewScreen(
    container: AppContainer,
    panels: List<PanelProfile>,
    activePanel: PanelProfile?,
    onSelectPanel: (String) -> Unit,
    onAddPanel: () -> Unit,
    onOpenUsers: (String) -> Unit,
    onOpenDocker: (String, String, String) -> Unit,
    onOpenInstance: (String, String, String, String) -> Unit
) {
    val isZh = LocalIsZh.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var isLoading by remember { mutableStateOf(false) }
    var overview by remember { mutableStateOf<OverviewSnapshot?>(null) }
    var error by remember { mutableStateOf<DiagnosticError?>(null) }
    var isOfflineCache by remember { mutableStateOf(false) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }

    var showPanelDropdown by remember { mutableStateOf(false) }
    var selectedNodeDetail by remember { mutableStateOf<RemoteNode?>(null) }
    var nodeToDelete by remember { mutableStateOf<RemoteNode?>(null) }
    var showAddNodeDialog by remember { mutableStateOf(false) }
    var showGlobalSearchSheet by remember { mutableStateOf(false) }
    var cloudPipelineDirection by remember { mutableStateOf<PipelineDirection?>(null) }
    var isRefreshingCloud by remember { mutableStateOf(false) }

    val allCloudBindings by container.cloudOrchestrator.observeAllBindings()
        .collectAsStateWithLifecycle(initialValue = emptyMap())
    val activeCloudBinding = activePanel?.let { allCloudBindings[it.id] }

    fun loadOverview() {
        val panel = activePanel ?: return
        scope.launch {
            isLoading = true
            error = null
            when (val res = container.panelRepository.fetchOverview(panel)) {
                is McsmResult.Success -> {
                    overview = res.data
                    isOfflineCache = false
                }
                is McsmResult.Failure -> {
                    if (res.error is DiagnosticError.Forbidden403) {
                        // Standard USER accounts may lack /api/overview access; build graceful non-admin overview
                        overview = OverviewSnapshot(
                            panelVersion = panel.detectedVersionLabel.ifBlank { "v10" },
                            detectedVersion = panel.detectedPanelVersion
                        )
                        isOfflineCache = false
                    } else {
                        error = res.error
                        val cachedNodes = container.instanceRepository.getCachedNodes(panel.id)
                        if (cachedNodes.isNotEmpty()) {
                            isOfflineCache = true
                            overview = OverviewSnapshot(
                                panelVersion = panel.detectedVersionLabel,
                                nodes = cachedNodes,
                                onlineNodes = cachedNodes.count { it.available },
                                totalNodes = cachedNodes.size,
                                runningInstances = cachedNodes.sumOf { it.runningInstances },
                                totalInstances = cachedNodes.sumOf { it.totalInstances }
                            )
                        }
                    }
                }
            }
            isLoading = false
        }
    }

    LaunchedEffect(activePanel?.id) {
        if (activePanel != null) loadOverview()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Box {
                        Row(
                            modifier = Modifier
                                .clickable { showPanelDropdown = true }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            activeCloudBinding?.let { cb ->
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (cb.cloudState == CloudInstanceState.RUNNING) Color(0xFF52C41A)
                                            else Color(0xFFF5222D)
                                        )
                                )
                            }
                            Text(activePanel?.name ?: "Strata")
                            Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = tr(isZh, "切换面板", "Switch panel"))
                        }
                        DropdownMenu(
                            expanded = showPanelDropdown,
                            onDismissRequest = { showPanelDropdown = false }
                        ) {
                            panels.forEach { p ->
                                val panelCloud = allCloudBindings[p.id]
                                DropdownMenuItem(
                                    leadingIcon = panelCloud?.let { cb ->
                                        {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (cb.cloudState == CloudInstanceState.RUNNING) Color(0xFF52C41A)
                                                        else Color(0xFFF5222D)
                                                    )
                                            )
                                        }
                                    },
                                    text = { Text("${p.name} (${p.userRole.name})") },
                                    onClick = {
                                        showPanelDropdown = false
                                        onSelectPanel(p.id)
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(tr(isZh, "+ 添加新面板", "+ Add New Panel")) },
                                onClick = {
                                    showPanelDropdown = false
                                    onAddPanel()
                                }
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showGlobalSearchSheet = true },
                        modifier = Modifier.testTag("global_search_button")
                    ) {
                        Icon(Icons.Outlined.Search, contentDescription = tr(isZh, "跨面板搜索", "Global Search"))
                    }
                    IconButton(
                        onClick = { loadOverview() },
                        modifier = Modifier.testTag("overview_refresh_button")
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = tr(isZh, "刷新", "Refresh"))
                    }
                }
            )
        }
    ) { padding ->
        if (activePanel == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                EmptyStatePanel(
                    icon = Icons.Outlined.Dns,
                    title = tr(isZh, "尚未连接面板", "No Panel Connected"),
                    subtitle = tr(isZh, "添加你的第一个 MCSManager 面板以查看概览与节点状态", "Connect an MCSManager panel to view system overview and nodes."),
                    actionLabel = tr(isZh, "连接面板", "Connect Panel"),
                    onAction = onAddPanel
                )
            }
            return@Scaffold
        }

        PullToRefreshBox(
            isRefreshing = isLoading,
            onRefresh = { loadOverview() },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isOfflineCache) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Outlined.CloudOff, contentDescription = null)
                                Text(
                                    tr(isZh, "离线缓存模式：仅展示上次同步快照", "Offline cache mode: showing last synced snapshot."),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }

                error?.let { err ->
                    item {
                        DiagnosticErrorCard(error = err, onRetry = { loadOverview() })
                    }
                }

                actionFeedback?.let { msg ->
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

                activeCloudBinding?.let { binding ->
                    item(key = "cloud_server_status_card") {
                        CloudServerStatusCard(
                            binding = binding,
                            isZh = isZh,
                            isRefreshing = isRefreshingCloud,
                            onRefresh = {
                                scope.launch {
                                    isRefreshingCloud = true
                                    container.cloudOrchestrator.refreshCloudState(activePanel.id)
                                        .onFailure { actionFeedback = it.localizedMessage }
                                    isRefreshingCloud = false
                                }
                            },
                            onStartPipeline = { cloudPipelineDirection = PipelineDirection.START },
                            onStopPipeline = { cloudPipelineDirection = PipelineDirection.STOP }
                        )
                    }
                }

                if (isLoading && overview == null) {
                    items(3) { ShimmerSkeletonBox(height = 104.dp) }
                } else {
                    val ov = overview
                    if (ov != null) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(
                                                text = ov.systemHostname.ifBlank { activePanel.name },
                                                style = MaterialTheme.typography.titleLarge
                                            )
                                            Text(
                                                text = "MCSM ${ov.panelVersion} · ${activePanel.userRole.name} (${activePanel.username})",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = JetBrainsMonoFamily,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            shape = MaterialTheme.shapes.small
                                        ) {
                                            Text(
                                                text = "${ov.runningInstances}/${ov.totalInstances} ${tr(isZh, "运行中", "Running")}",
                                                style = MaterialTheme.typography.labelMedium,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }

                                    if (activePanel.userRole.isAdmin) {
                                        val memPct = if (ov.memoryTotalBytes > 0L) {
                                            (ov.memoryUsedBytes.toFloat() / ov.memoryTotalBytes * 100f).coerceIn(0f, 100f)
                                        } else 0f
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceEvenly
                                        ) {
                                            ResourceRingGauge(
                                                label = "CPU",
                                                percent = ov.cpuUsagePercent,
                                                accentColor = MaterialTheme.colorScheme.primary,
                                                detailText = ov.systemPlatform.ifBlank { "Host" }
                                            )
                                            ResourceRingGauge(
                                                label = tr(isZh, "内存", "RAM"),
                                                percent = memPct,
                                                accentColor = MaterialTheme.colorScheme.secondary,
                                                detailText = "${formatBytes(ov.memoryUsedBytes)} / ${formatBytes(ov.memoryTotalBytes)}"
                                            )
                                            ResourceRingGauge(
                                                label = tr(isZh, "节点在线", "Nodes"),
                                                percent = if (ov.totalNodes > 0) ov.onlineNodes.toFloat() / ov.totalNodes * 100f else 0f,
                                                accentColor = StatusRunning,
                                                detailText = "${ov.onlineNodes} / ${ov.totalNodes}"
                                            )
                                        }

                                        if (ov.cpuChart.size >= 2) {
                                            Text(
                                                tr(isZh, "面板系统 CPU 趋势", "Host CPU Trend"),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            TelemetrySparkline(
                                                values = ov.cpuChart,
                                                lineColor = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(52.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Admin shortcuts (hidden for USER / GUEST roles)
                        if (activePanel.userRole.isAdmin) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = { onOpenUsers(activePanel.id) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("open_users_button")
                                    ) {
                                        Icon(Icons.Outlined.Group, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text(tr(isZh, "用户与权限", "Users"))
                                    }
                                    FilledTonalButton(
                                        onClick = { showAddNodeDialog = true },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("add_node_button")
                                    ) {
                                        Icon(Icons.Outlined.Add, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text(tr(isZh, "添加节点", "Add Node"))
                                    }
                                }
                            }
                        }

                        // Remote Daemon Nodes Section
                        item {
                            Text(
                                text = tr(isZh, "远程 Daemon 节点 (${ov.nodes.size})", "Daemon Nodes (${ov.nodes.size})"),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }

                        if (ov.nodes.isEmpty()) {
                            item {
                                EmptyStatePanel(
                                    icon = Icons.Outlined.Dns,
                                    title = tr(isZh, "暂无节点数据", "No Daemon Nodes Visible"),
                                    subtitle = if (activePanel.userRole.isAdmin) {
                                        tr(isZh, "点击上方“添加节点”绑定远程 Daemon", "Tap Add Node above to register a remote Daemon.")
                                    } else {
                                        tr(isZh, "当前账号角色为 USER，请前往实例页操作已授权实例", "Your account role is USER; switch to Instances to manage assigned servers.")
                                    }
                                )
                            }
                        } else {
                            items(ov.nodes, key = { it.uuid }) { node ->
                                NodeCard(
                                    node = node,
                                    isAdmin = activePanel.userRole.isAdmin,
                                    onClick = {
                                        if (activePanel.userRole.isAdmin) {
                                            selectedNodeDetail = node
                                        }
                                    },
                                    onReconnect = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        scope.launch {
                                            when (val res = container.panelRepository.reconnectNode(activePanel, node.uuid)) {
                                                is McsmResult.Success -> {
                                                    actionFeedback = tr(isZh, "已触发重连 ${node.remarks.ifBlank { node.ip }}", "Reconnecting ${node.remarks.ifBlank { node.ip }}...")
                                                    loadOverview()
                                                }
                                                is McsmResult.Failure -> actionFeedback = res.error.localized(isZh)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Node Detail Sheet (A2.4, A2.6, A8 Docker)
    selectedNodeDetail?.let { node ->
        ModalBottomSheet(onDismissRequest = { selectedNodeDetail = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(node.remarks.ifBlank { "${node.ip}:${node.port}" }, style = MaterialTheme.typography.headlineSmall)
                Text(
                    "${node.ip}:${node.port} · Daemon ${node.version.ifBlank { "?" }} · ${node.platform}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = JetBrainsMonoFamily
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    ResourceRingGauge(
                        label = "CPU",
                        percent = node.cpuUsagePercent,
                        accentColor = MaterialTheme.colorScheme.primary,
                        detailText = node.hostname.ifBlank { "Node" }
                    )
                    ResourceRingGauge(
                        label = tr(isZh, "内存", "RAM"),
                        percent = node.memUsagePercent,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        detailText = "${node.runningInstances}/${node.totalInstances} ${tr(isZh, "实例", "Inst")}"
                    )
                }
                if (node.cpuHistory.size >= 2) {
                    TelemetrySparkline(
                        values = node.cpuHistory,
                        lineColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                    )
                }
                if (activePanel != null && activePanel.userRole.isAdmin) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                selectedNodeDetail = null
                                onOpenDocker(activePanel.id, node.uuid, node.remarks.ifBlank { node.ip })
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.Layers, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Docker")
                        }
                        OutlinedButton(
                            onClick = {
                                selectedNodeDetail = null
                                nodeToDelete = node
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(6.dp))
                            Text(tr(isZh, "删除节点", "Delete"), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Delete Node Confirmation
    nodeToDelete?.let { node ->
        DangerConfirmDialog(
            title = tr(isZh, "确认删除节点？", "Delete Daemon Node?"),
            message = tr(
                isZh,
                "确定要移除节点「${node.remarks.ifBlank { node.ip }}」吗？此操作不可撤销。",
                "Remove daemon node '${node.remarks.ifBlank { node.ip }}' from panel? This cannot be undone."
            ),
            confirmLabel = tr(isZh, "删除节点", "Delete"),
            onConfirm = {
                val target = node
                nodeToDelete = null
                val panel = activePanel ?: return@DangerConfirmDialog
                scope.launch {
                    when (val res = container.panelRepository.deleteNode(panel, target.uuid)) {
                        is McsmResult.Success -> loadOverview()
                        is McsmResult.Failure -> actionFeedback = res.error.localized(isZh)
                    }
                }
            },
            onDismiss = { nodeToDelete = null }
        )
    }

    // Add Node Dialog
    if (showAddNodeDialog && activePanel != null) {
        AddNodeDialog(
            isZh = isZh,
            onDismiss = { showAddNodeDialog = false },
            onCreate = { ip, port, remarks, key ->
                showAddNodeDialog = false
                scope.launch {
                    when (val res = container.panelRepository.createNode(activePanel, ip, port, remarks, key)) {
                        is McsmResult.Success -> loadOverview()
                        is McsmResult.Failure -> actionFeedback = res.error.localized(isZh)
                    }
                }
            }
        )
    }

    // Global Cross-Panel Search Sheet (B6.3)
    if (showGlobalSearchSheet) {
        GlobalCrossPanelSearchSheet(
            container = container,
            panels = panels,
            isZh = isZh,
            onDismiss = { showGlobalSearchSheet = false },
            onSelectInstance = { panelId, inst ->
                showGlobalSearchSheet = false
                onOpenInstance(panelId, inst.daemonId, inst.instanceUuid, inst.nickname)
            }
        )
    }

    // Cloud Orchestration Pipeline Bottom Sheet
    val dir = cloudPipelineDirection
    if (dir != null && activePanel != null && activeCloudBinding != null) {
        CloudPipelineSheet(
            container = container,
            panel = activePanel,
            binding = activeCloudBinding,
            initialDirection = dir,
            onDismiss = { cloudPipelineDirection = null },
            onCompletedRefresh = { loadOverview() }
        )
    }
}

@Composable
private fun CloudServerStatusCard(
    binding: CloudBindingConfig,
    isZh: Boolean,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onStartPipeline: () -> Unit,
    onStopPipeline: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cloud_server_status_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text(
                            text = "${if (isZh) binding.provider.displayNameZh else binding.provider.displayNameEn} (${binding.region})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = binding.instanceId,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    InstanceStatusBadge(uiStatus = mapCloudStateToUiStatus(binding.cloudState))
                    IconButton(onClick = onRefresh, enabled = !isRefreshing) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = tr(isZh, "刷新云主机状态", "Refresh Cloud State")
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${tr(isZh, "公网 IP", "Public IP")}: ${binding.lastPublicIp.ifBlank { "-" }}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = JetBrainsMonoFamily
                )
                Text(
                    text = if (binding.hasCloudflare) "DNS: ${binding.cloudflareRecordName}"
                    else tr(isZh, "DNS: 未配置", "DNS: None"),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = JetBrainsMonoFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onStartPipeline,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF52C41A)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("overview_cloud_start_button")
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text(tr(isZh, "开机编排", "Start"), color = Color.White)
                }
                Button(
                    onClick = onStopPipeline,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF5222D)),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("overview_cloud_stop_button")
                ) {
                    Icon(Icons.Outlined.Stop, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text(tr(isZh, "停机编排", "Stop"), color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun NodeCard(
    node: RemoteNode,
    isAdmin: Boolean,
    onClick: () -> Unit,
    onReconnect: () -> Unit
) {
    val isZh = LocalIsZh.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = isAdmin, onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            androidx.compose.foundation.Canvas(modifier = Modifier.size(10.dp)) {
                drawCircle(if (node.available) StatusRunning else StatusOffline)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.remarks.ifBlank { "${node.ip}:${node.port}" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${node.ip}:${node.port} · CPU ${node.cpuUsagePercent.toInt()}% · RAM ${node.memUsagePercent.toInt()}% · ${node.runningInstances}/${node.totalInstances}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = JetBrainsMonoFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (isAdmin) {
                IconButton(onClick = onReconnect) {
                    Icon(Icons.Outlined.Sync, contentDescription = tr(isZh, "重连节点", "Reconnect node"))
                }
            }
        }
    }
}

@Composable
private fun AddNodeDialog(
    isZh: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String, Int, String, String) -> Unit
) {
    var ip by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf("24444") }
    var remarks by remember { mutableStateOf("") }
    var daemonKey by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(isZh, "添加远程 Daemon 节点", "Add Remote Daemon Node")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = ip, onValueChange = { ip = it }, label = { Text("IP / Host") }, singleLine = true)
                OutlinedTextField(value = portText, onValueChange = { portText = it }, label = { Text(tr(isZh, "端口", "Port")) }, singleLine = true)
                OutlinedTextField(value = remarks, onValueChange = { remarks = it }, label = { Text(tr(isZh, "备注名", "Remarks")) }, singleLine = true)
                OutlinedTextField(value = daemonKey, onValueChange = { daemonKey = it }, label = { Text("Daemon Key") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(ip, portText.toIntOrNull() ?: 24444, remarks, daemonKey) },
                enabled = ip.isNotBlank() && daemonKey.isNotBlank()
            ) {
                Text(tr(isZh, "添加", "Add"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr(isZh, "取消", "Cancel")) }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GlobalCrossPanelSearchSheet(
    container: AppContainer,
    panels: List<PanelProfile>,
    isZh: Boolean,
    onDismiss: () -> Unit,
    onSelectInstance: (String, InstanceSummary) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<Pair<PanelProfile, InstanceSummary>>>(emptyList()) }

    LaunchedEffect(query) {
        isSearching = true
        val aggregated = coroutineScope {
            panels.map { p ->
                async {
                    val nodes = when (val ov = container.panelRepository.fetchOverview(p)) {
                        is McsmResult.Success -> ov.data.nodes
                        is McsmResult.Failure -> container.instanceRepository.getCachedNodes(p.id)
                    }
                    val insts = when (val ir = container.instanceRepository.fetchInstancesAcrossNodes(p, nodes, query)) {
                        is McsmResult.Success -> ir.data
                        is McsmResult.Failure -> container.instanceRepository.getCachedInstances(p.id).first
                    }
                    insts.filter {
                        query.isBlank() || it.nickname.contains(query, ignoreCase = true) ||
                            it.daemonName.contains(query, ignoreCase = true)
                    }.map { p to it }
                }
            }.awaitAll().flatten()
        }
        results = aggregated
        isSearching = false
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(tr(isZh, "跨面板全局搜索", "Cross-Panel Global Search"), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(tr(isZh, "搜索全部面板中的实例...", "Search instances across all panels...")) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (isSearching) {
                ShimmerSkeletonBox(height = 60.dp)
            } else if (results.isEmpty()) {
                Text(
                    tr(isZh, "未找到匹配实例", "No matching instances found."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(modifier = Modifier.height(340.dp)) {
                    items(results, key = { "${it.first.id}:${it.second.daemonId}:${it.second.instanceUuid}" }) { (panel, inst) ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clickable { onSelectInstance(panel.id, inst) }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(inst.nickname, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${panel.name} · ${inst.daemonName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                InstanceStatusBadge(inst.status)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) "${"%.1f".format(gb)} GB" else "${bytes / (1024L * 1024L)} MB"
}
