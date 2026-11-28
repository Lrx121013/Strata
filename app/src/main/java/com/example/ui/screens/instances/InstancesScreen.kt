package com.example.ui.screens.instances

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Dangerous
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.graphics.Color
import com.example.AppContainer
import com.example.data.adapter.McsmCapability
import com.example.data.cloud.PipelineDirection
import com.example.data.local.AppPreferencesState
import com.example.data.model.DiagnosticError
import com.example.data.model.InstanceStatus
import com.example.data.model.InstanceSummary
import com.example.data.model.MarketTemplateItem
import com.example.data.model.PanelProfile
import com.example.data.model.RemoteNode
import com.example.data.repository.McsmResult
import com.example.ui.components.DangerConfirmDialog
import com.example.ui.components.DiagnosticErrorCard
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.InstanceStatusBadge
import com.example.ui.components.ShimmerSkeletonBox
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import com.example.ui.screens.cloud.CloudPipelineSheet
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusStopped
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class StatusFilter { ALL, RUNNING, STOPPED, TRANSITIONAL }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun InstancesScreen(
    container: AppContainer,
    panel: PanelProfile?,
    prefs: AppPreferencesState,
    isExpandedScreen: Boolean,
    onOpenInstance: (panelId: String, daemonId: String, instanceUuid: String, name: String) -> Unit,
    onOpenTextEditor: (panelId: String, daemonId: String, instanceUuid: String, remotePath: String, size: Long) -> Unit,
    onAddPanel: () -> Unit
) {
    val isZh = LocalIsZh.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var nodes by remember { mutableStateOf<List<RemoteNode>>(emptyList()) }
    var instances by remember { mutableStateOf<List<InstanceSummary>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<DiagnosticError?>(null) }
    var cachedTimestamp by remember { mutableStateOf<Long?>(null) }
    var bannerMsg by remember { mutableStateOf<String?>(null) }

    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf(StatusFilter.ALL) }
    var selectedKeys by remember { mutableStateOf<Set<String>>(emptySet()) } // "daemonId:uuid"

    var selectedInlineInstance by remember { mutableStateOf<InstanceSummary?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var tagTarget by remember { mutableStateOf<InstanceSummary?>(null) }
    var killTarget by remember { mutableStateOf<InstanceSummary?>(null) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var deleteWithFiles by remember { mutableStateOf(false) }
    var cloudActionTarget by remember { mutableStateOf<InstanceSummary?>(null) }
    var cloudPipelineDirection by remember { mutableStateOf<PipelineDirection?>(null) }

    val tagsMap by (panel?.let { container.instanceRepository.observeTags(it.id) }
        ?: flowOf(emptyMap()))
        .collectAsStateWithLifecycle(initialValue = emptyMap())
    val cloudBinding by (panel?.let { container.cloudOrchestrator.observeBinding(it.id) }
        ?: flowOf(null))
        .collectAsStateWithLifecycle(initialValue = null)

    fun instanceKey(inst: InstanceSummary) = "${inst.daemonId}:${inst.instanceUuid}"

    fun loadAll() {
        val p = panel ?: return
        scope.launch {
            isLoading = true
            error = null
            cachedTimestamp = null
            val nodeList = when (val ov = container.panelRepository.fetchOverview(p)) {
                is McsmResult.Success -> ov.data.nodes
                is McsmResult.Failure -> {
                    val nl = container.panelRepository.fetchNodesList(p)
                    if (nl is McsmResult.Success) nl.data else container.instanceRepository.getCachedNodes(p.id)
                }
            }
            nodes = nodeList
            when (val res = container.instanceRepository.fetchInstancesAcrossNodes(p, nodeList, "")) {
                is McsmResult.Success -> {
                    instances = res.data
                    if (isExpandedScreen && selectedInlineInstance == null) {
                        selectedInlineInstance = res.data.firstOrNull()
                    }
                }
                is McsmResult.Failure -> {
                    error = res.error
                    val (cached, ts) = container.instanceRepository.getCachedInstances(p.id)
                    if (cached.isNotEmpty()) {
                        instances = cached
                        cachedTimestamp = ts
                    }
                }
            }
            isLoading = false
        }
    }

    LaunchedEffect(panel?.id) {
        selectedKeys = emptySet()
        selectedInlineInstance = null
        if (panel != null) loadAll()
    }

    BackHandler(enabled = selectedKeys.isNotEmpty()) {
        selectedKeys = emptySet()
    }

    val enrichedInstances = remember(instances, tagsMap) {
        instances.map { it.copy(customTag = tagsMap["${it.daemonId}:${it.instanceUuid}"].orEmpty()) }
    }

    val filteredInstances = remember(enrichedInstances, searchQuery, statusFilter) {
        enrichedInstances.filter { inst ->
            val matchesQuery = searchQuery.isBlank() ||
                inst.nickname.contains(searchQuery, ignoreCase = true) ||
                inst.daemonName.contains(searchQuery, ignoreCase = true) ||
                inst.customTag.contains(searchQuery, ignoreCase = true)
            val matchesStatus = when (statusFilter) {
                StatusFilter.ALL -> true
                StatusFilter.RUNNING -> inst.status == InstanceStatus.RUNNING
                StatusFilter.STOPPED -> inst.status == InstanceStatus.STOPPED
                StatusFilter.TRANSITIONAL -> inst.status == InstanceStatus.STARTING ||
                    inst.status == InstanceStatus.STOPPING || inst.status == InstanceStatus.BUSY
            }
            matchesQuery && matchesStatus
        }
    }

    val grouped = remember(filteredInstances, prefs.groupByCustomTags) {
        if (prefs.groupByCustomTags) {
            filteredInstances.groupBy { it.customTag.ifBlank { tr(isZh, "未分组", "Untagged") } }
        } else {
            filteredInstances.groupBy { it.daemonName.ifBlank { it.daemonId.take(8) } }
        }
    }

    fun executeBatchPower(capability: McsmCapability) {
        val p = panel ?: return
        val targets = filteredInstances.filter { selectedKeys.contains(instanceKey(it)) }
        if (targets.isEmpty()) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            coroutineScope {
                targets.map { inst ->
                    async {
                        container.instanceRepository.performPowerAction(p, inst.daemonId, inst.instanceUuid, capability)
                    }
                }.awaitAll()
            }
            selectedKeys = emptySet()
            bannerMsg = tr(isZh, "批量操作已下发 (${targets.size})", "Batch action sent (${targets.size})")
            loadAll()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr(isZh, "实例管理", "Instances")) },
                actions = {
                    if (panel != null) {
                        FilterChip(
                            selected = prefs.groupByCustomTags,
                            onClick = { scope.launch { container.prefsStore.setGroupByCustomTags(!prefs.groupByCustomTags) } },
                            label = { Text(tr(isZh, "按标签", "By Tag")) },
                            leadingIcon = { Icon(Icons.Outlined.Label, null, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.padding(end = 4.dp)
                        )
                    }
                    IconButton(onClick = { loadAll() }, modifier = Modifier.testTag("instances_refresh_button")) {
                        Icon(Icons.Outlined.Refresh, contentDescription = tr(isZh, "刷新", "Refresh"))
                    }
                }
            )
        },
        floatingActionButton = {
            if (panel != null && panel.userRole.isAdmin && selectedKeys.isEmpty()) {
                FloatingActionButton(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.testTag("create_instance_fab")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = tr(isZh, "新建实例", "Create Instance"))
                }
            }
        },
        bottomBar = {
            if (selectedKeys.isNotEmpty() && panel != null) {
                BottomAppBar {
                    Text(
                        "${selectedKeys.size} ${tr(isZh, "已选", "selected")}",
                        modifier = Modifier.padding(start = 12.dp),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(Modifier.weight(1f))
                    val boundSelected = cloudBinding?.let { cb ->
                        filteredInstances.firstOrNull {
                            selectedKeys.contains(instanceKey(it)) &&
                                (cb.boundMcsInstanceUuid.isBlank() || cb.boundMcsInstanceUuid == it.instanceUuid)
                        }
                    }
                    if (boundSelected != null) {
                        IconButton(onClick = { cloudActionTarget = boundSelected }) {
                            Icon(
                                Icons.Outlined.Cloud,
                                contentDescription = tr(isZh, "云主机编排", "Cloud Pipeline"),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(onClick = { executeBatchPower(McsmCapability.INSTANCE_OPEN) }) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = tr(isZh, "批量启动", "Batch Start"), tint = StatusRunning)
                    }
                    IconButton(onClick = { executeBatchPower(McsmCapability.INSTANCE_STOP) }) {
                        Icon(Icons.Outlined.Stop, contentDescription = tr(isZh, "批量停止", "Batch Stop"), tint = StatusStopped)
                    }
                    if (panel.userRole.isAdmin) {
                        IconButton(onClick = { showBatchDeleteConfirm = true }) {
                            Icon(Icons.Outlined.Delete, contentDescription = tr(isZh, "批量删除", "Batch Delete"), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                    IconButton(onClick = { selectedKeys = emptySet() }) {
                        Icon(Icons.Outlined.Clear, contentDescription = tr(isZh, "取消", "Cancel"))
                    }
                }
            }
        }
    ) { padding ->
        if (panel == null) {
            Box(Modifier.fillMaxSize().padding(padding).padding(16.dp), contentAlignment = Alignment.Center) {
                EmptyStatePanel(
                    icon = Icons.Outlined.Dns,
                    title = tr(isZh, "尚未连接面板", "No Panel Connected"),
                    subtitle = tr(isZh, "添加面板后可管理所有节点上的实例", "Connect a panel to manage server instances."),
                    actionLabel = tr(isZh, "连接面板", "Connect Panel"),
                    onAction = onAddPanel
                )
            }
            return@Scaffold
        }

        val listPane: @Composable (Modifier) -> Unit = { paneMod ->
            Column(modifier = paneMod) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(tr(isZh, "搜索实例名 / 节点 / 标签...", "Search name, node, or tag...")) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .testTag("instances_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        StatusFilter.ALL to tr(isZh, "全部", "All"),
                        StatusFilter.RUNNING to tr(isZh, "运行中", "Running"),
                        StatusFilter.STOPPED to tr(isZh, "已停止", "Stopped"),
                        StatusFilter.TRANSITIONAL to tr(isZh, "过渡/忙碌", "Busy")
                    ).forEach { (filter, label) ->
                        FilterChip(
                            selected = statusFilter == filter,
                            onClick = { statusFilter = filter },
                            label = { Text(label) }
                        )
                    }
                }

                cachedTimestamp?.let { ts ->
                    val timeStr = remember(ts) { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts)) }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.CloudOff, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                tr(isZh, "离线缓存快照（上次同步 $timeStr）", "Offline cached snapshot (synced $timeStr)"),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                bannerMsg?.let { msg ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                    }
                }

                error?.let { err ->
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        DiagnosticErrorCard(error = err, onRetry = { loadAll() })
                    }
                }

                PullToRefreshBox(
                    isRefreshing = isLoading,
                    onRefresh = { loadAll() },
                    modifier = Modifier.weight(1f)
                ) {
                    if (isLoading && instances.isEmpty()) {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(4) { ShimmerSkeletonBox(height = 96.dp) }
                        }
                    } else if (filteredInstances.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                            EmptyStatePanel(
                                icon = Icons.Outlined.Terminal,
                                title = tr(isZh, "没有匹配的实例", "No Instances Found"),
                                subtitle = tr(isZh, "可尝试调整筛选条件或下拉刷新", "Try adjusting search filters or pull down to refresh.")
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 84.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            grouped.forEach { (groupHeader, groupItems) ->
                                stickyHeader(key = "hdr_$groupHeader") {
                                    Surface(
                                        color = MaterialTheme.colorScheme.background,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "$groupHeader (${groupItems.size})",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(vertical = 6.dp)
                                        )
                                    }
                                }
                                items(groupItems, key = { "${it.daemonId}:${it.instanceUuid}" }) { inst ->
                                    val key = instanceKey(inst)
                                    val isSelected = selectedKeys.contains(key)
                                    val isBoundCloud = cloudBinding?.boundMcsInstanceUuid?.takeIf { it.isNotBlank() } == inst.instanceUuid
                                    InstanceListCard(
                                        instance = inst,
                                        isZh = isZh,
                                        isCloudBound = isBoundCloud,
                                        selectionMode = selectedKeys.isNotEmpty(),
                                        isSelected = isSelected,
                                        onClick = {
                                            if (selectedKeys.isNotEmpty()) {
                                                selectedKeys = if (isSelected) selectedKeys - key else selectedKeys + key
                                            } else if (isExpandedScreen) {
                                                selectedInlineInstance = inst
                                            } else {
                                                onOpenInstance(panel.id, inst.daemonId, inst.instanceUuid, inst.nickname)
                                            }
                                        },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            selectedKeys = if (isSelected) selectedKeys - key else selectedKeys + key
                                        },
                                        onCloudAction = { cloudActionTarget = inst },
                                        onStart = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            scope.launch {
                                                container.instanceRepository.performPowerAction(panel, inst.daemonId, inst.instanceUuid, McsmCapability.INSTANCE_OPEN)
                                                loadAll()
                                            }
                                        },
                                        onStop = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            scope.launch {
                                                container.instanceRepository.performPowerAction(panel, inst.daemonId, inst.instanceUuid, McsmCapability.INSTANCE_STOP)
                                                loadAll()
                                            }
                                        },
                                        onRestart = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            scope.launch {
                                                container.instanceRepository.performPowerAction(panel, inst.daemonId, inst.instanceUuid, McsmCapability.INSTANCE_RESTART)
                                                loadAll()
                                            }
                                        },
                                        onKill = { killTarget = inst },
                                        onEditTag = { tagTarget = inst }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (isExpandedScreen) {
            Row(modifier = Modifier.fillMaxSize().padding(padding)) {
                listPane(Modifier.weight(0.42f).fillMaxHeight())
                Box(modifier = Modifier.weight(0.58f).fillMaxHeight()) {
                    val active = selectedInlineInstance
                    if (active == null) {
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            EmptyStatePanel(
                                icon = Icons.Outlined.Terminal,
                                title = tr(isZh, "选择左侧实例", "Select an Instance"),
                                subtitle = tr(isZh, "点击左侧实例卡片即可在此直接打开控制台、文件与配置", "Select any instance on the left to open its terminal, files, and config side-by-side.")
                            )
                        }
                    } else {
                        InstanceDetailScreen(
                            container = container,
                            panel = panel,
                            prefs = prefs,
                            daemonId = active.daemonId,
                            instanceUuid = active.instanceUuid,
                            initialName = active.nickname,
                            initialTab = 0,
                            embeddedMode = true,
                            onBack = { selectedInlineInstance = null },
                            onOpenTextEditor = onOpenTextEditor
                        )
                    }
                }
            }
        } else {
            listPane(Modifier.fillMaxSize().padding(padding))
        }
    }

    // Kill Confirmation (A3.6)
    killTarget?.let { inst ->
        if (panel != null) {
            DangerConfirmDialog(
                title = tr(isZh, "确认强制终止实例？", "Force Kill Instance?"),
                message = tr(
                    isZh,
                    "强制终止「${inst.nickname}」可能导致内存数据未保存并损坏存档，建议优先使用正常停止。",
                    "Force killing '${inst.nickname}' may corrupt unsaved world/server data. Prefer graceful Stop first."
                ),
                confirmLabel = tr(isZh, "强制终止", "Force Kill"),
                onConfirm = {
                    killTarget = null
                    scope.launch {
                        container.instanceRepository.performPowerAction(panel, inst.daemonId, inst.instanceUuid, McsmCapability.INSTANCE_KILL)
                        loadAll()
                    }
                },
                onDismiss = { killTarget = null }
            )
        }
    }

    // Batch Delete Confirmation (A3.10)
    if (showBatchDeleteConfirm && panel != null) {
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = { Text(tr(isZh, "确认删除所选实例？", "Delete Selected Instances?")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr(
                            isZh,
                            "即将删除 ${selectedKeys.size} 个实例配置。",
                            "Delete ${selectedKeys.size} selected instance(s) from panel."
                        )
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = deleteWithFiles, onCheckedChange = { deleteWithFiles = it })
                        Text(tr(isZh, "同时彻底删除实例目录文件（高危）", "Also delete instance disk files (irreversible)"))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showBatchDeleteConfirm = false
                    val groupedSelected = filteredInstances
                        .filter { selectedKeys.contains(instanceKey(it)) }
                        .groupBy { it.daemonId }
                    scope.launch {
                        groupedSelected.forEach { (dId, list) ->
                            container.instanceRepository.deleteInstances(panel, dId, list.map { it.instanceUuid }, deleteWithFiles)
                        }
                        selectedKeys = emptySet()
                        deleteWithFiles = false
                        loadAll()
                    }
                }) {
                    Text(tr(isZh, "确认删除", "Delete"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) { Text(tr(isZh, "取消", "Cancel")) }
            }
        )
    }

    // Custom Tag Editor (B6.2)
    tagTarget?.let { inst ->
        if (panel != null) {
            var tagInput by remember { mutableStateOf(inst.customTag) }
            AlertDialog(
                onDismissRequest = { tagTarget = null },
                title = { Text("${tr(isZh, "设置实例标签", "Set Custom Tag")}: ${inst.nickname}") },
                text = {
                    OutlinedTextField(
                        value = tagInput,
                        onValueChange = { tagInput = it },
                        label = { Text(tr(isZh, "分组标签（留空移除）", "Group Tag (blank to clear)")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        tagTarget = null
                        scope.launch {
                            container.instanceRepository.setInstanceTag(panel.id, inst.daemonId, inst.instanceUuid, tagInput)
                        }
                    }) {
                        Text(tr(isZh, "保存", "Save"))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { tagTarget = null }) { Text(tr(isZh, "取消", "Cancel")) }
                }
            )
        }
    }

    // Create Instance Dialog + Market Templates (A3.8, A9.1)
    if (showCreateDialog && panel != null) {
        CreateInstanceDialog(
            container = container,
            panel = panel,
            nodes = nodes,
            isZh = isZh,
            onDismiss = { showCreateDialog = false },
            onCreated = {
                showCreateDialog = false
                loadAll()
            },
            onError = { msg -> bannerMsg = msg }
        )
    }

    cloudActionTarget?.let { target ->
        val binding = cloudBinding
        if (binding != null && panel != null) {
            AlertDialog(
                onDismissRequest = { cloudActionTarget = null },
                title = { Text("${tr(isZh, "云主机启停编排", "Cloud Server Pipeline")} · ${target.nickname}") },
                text = {
                    Text(
                        "${if (isZh) binding.provider.displayNameZh else binding.provider.displayNameEn} · ${binding.instanceId}\n" +
                            "${tr(isZh, "公网 IP", "Public IP")}: ${binding.lastPublicIp.ifBlank { "-" }}"
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            cloudActionTarget = null
                            selectedKeys = emptySet()
                            cloudPipelineDirection = PipelineDirection.START
                        }
                    ) {
                        Text(tr(isZh, "开机编排", "Start Cloud"))
                    }
                },
                dismissButton = {
                    OutlinedButton(
                        onClick = {
                            cloudActionTarget = null
                            selectedKeys = emptySet()
                            cloudPipelineDirection = PipelineDirection.STOP
                        }
                    ) {
                        Text(tr(isZh, "停机编排", "Stop Cloud"), color = Color(0xFFF5222D))
                    }
                }
            )
        }
    }

    val dir = cloudPipelineDirection
    val binding = cloudBinding
    if (dir != null && panel != null && binding != null) {
        CloudPipelineSheet(
            container = container,
            panel = panel,
            binding = binding,
            initialDirection = dir,
            onDismiss = { cloudPipelineDirection = null },
            onCompletedRefresh = { loadAll() }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InstanceListCard(
    instance: InstanceSummary,
    isZh: Boolean,
    isCloudBound: Boolean,
    selectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCloudAction: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onKill: () -> Unit,
    onEditTag: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.surface
        ),
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("instance_card_${instance.instanceUuid}")
    ) {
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
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (selectionMode) {
                        Icon(
                            imageVector = if (isSelected) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(instance.nickname, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            if (isCloudBound) {
                                IconButton(
                                    onClick = onCloudAction,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .testTag("instance_cloud_badge_${instance.instanceUuid}")
                                ) {
                                    Icon(
                                        Icons.Outlined.Cloud,
                                        contentDescription = tr(isZh, "云主机编排", "Cloud Server Pipeline"),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = buildString {
                                append(instance.type)
                                if (instance.pid != null) append(" · PID ${instance.pid}")
                                if (instance.ports.isNotBlank()) append(" · ${instance.ports}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                InstanceStatusBadge(instance.status)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = onEditTag,
                    leadingIcon = { Icon(Icons.Outlined.Label, null, modifier = Modifier.size(16.dp)) },
                    label = { Text(instance.customTag.ifBlank { tr(isZh, "标签", "Tag") }) }
                )

                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (instance.status == InstanceStatus.STOPPED) {
                        IconButton(onClick = onStart) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = tr(isZh, "启动", "Start"), tint = StatusRunning)
                        }
                    } else {
                        IconButton(onClick = onStop) {
                            Icon(Icons.Outlined.Stop, contentDescription = tr(isZh, "停止", "Stop"), tint = StatusStopped)
                        }
                        IconButton(onClick = onRestart) {
                            Icon(Icons.Outlined.RestartAlt, contentDescription = tr(isZh, "重启", "Restart"))
                        }
                        IconButton(onClick = onKill) {
                            Icon(Icons.Outlined.Dangerous, contentDescription = tr(isZh, "强杀", "Kill"), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateInstanceDialog(
    container: AppContainer,
    panel: PanelProfile,
    nodes: List<RemoteNode>,
    isZh: Boolean,
    onDismiss: () -> Unit,
    onCreated: () -> Unit,
    onError: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var selectedNodeId by remember { mutableStateOf(nodes.firstOrNull()?.uuid.orEmpty()) }
    var nickname by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("minecraft/java") }
    var startCommand by remember { mutableStateOf("java -Xmx2G -jar server.jar nogui") }
    var stopCommand by remember { mutableStateOf("stop") }
    var cwd by remember { mutableStateOf("") }
    var templates by remember { mutableStateOf<List<MarketTemplateItem>>(emptyList()) }
    var nodeDropdown by remember { mutableStateOf(false) }

    LaunchedEffect(panel.id) {
        when (val res = container.panelRepository.fetchMarketTemplates(panel)) {
            is McsmResult.Success -> templates = res.data
            is McsmResult.Failure -> Unit
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(isZh, "新建实例", "Create Instance")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (nodes.isNotEmpty()) {
                    Box {
                        val nodeLabel = nodes.firstOrNull { it.uuid == selectedNodeId }?.let {
                            it.remarks.ifBlank { "${it.ip}:${it.port}" }
                        } ?: tr(isZh, "选择目标节点", "Select Node")
                        OutlinedButton(onClick = { nodeDropdown = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(nodeLabel)
                        }
                        DropdownMenu(expanded = nodeDropdown, onDismissRequest = { nodeDropdown = false }) {
                            nodes.forEach { n ->
                                DropdownMenuItem(
                                    text = { Text(n.remarks.ifBlank { "${n.ip}:${n.port}" }) },
                                    onClick = {
                                        selectedNodeId = n.uuid
                                        nodeDropdown = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (templates.isNotEmpty()) {
                    Text(tr(isZh, "应用市场快速模板", "Market Quick Templates"), style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(templates, key = { it.id }) { tpl ->
                            AssistChip(
                                onClick = {
                                    if (nickname.isBlank()) nickname = tpl.title
                                    if (tpl.startCommand.isNotBlank()) startCommand = tpl.startCommand
                                },
                                label = { Text(tpl.title) }
                            )
                        }
                    }
                }

                OutlinedTextField(value = nickname, onValueChange = { nickname = it }, label = { Text(tr(isZh, "实例名称", "Nickname")) }, singleLine = true)
                OutlinedTextField(value = type, onValueChange = { type = it }, label = { Text(tr(isZh, "类型", "Type")) }, singleLine = true)
                OutlinedTextField(value = startCommand, onValueChange = { startCommand = it }, label = { Text(tr(isZh, "启动命令", "Start Command")) })
                OutlinedTextField(value = stopCommand, onValueChange = { stopCommand = it }, label = { Text(tr(isZh, "停止命令", "Stop Command")) }, singleLine = true)
                OutlinedTextField(value = cwd, onValueChange = { cwd = it }, label = { Text(tr(isZh, "工作目录 (可选)", "Working Dir (Optional)")) }, singleLine = true)
            }
        },
        confirmButton = {
            Button(
                enabled = selectedNodeId.isNotBlank() && nickname.isNotBlank() && startCommand.isNotBlank(),
                onClick = {
                    scope.launch {
                        when (val res = container.instanceRepository.createInstance(
                            panel, selectedNodeId, nickname, type, startCommand, stopCommand, cwd
                        )) {
                            is McsmResult.Success -> onCreated()
                            is McsmResult.Failure -> onError(res.error.localized(isZh))
                        }
                    }
                }
            ) {
                Text(tr(isZh, "创建", "Create"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr(isZh, "取消", "Cancel")) }
        }
    )
}
