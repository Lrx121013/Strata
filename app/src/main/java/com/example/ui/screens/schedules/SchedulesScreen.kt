package com.example.ui.screens.schedules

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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.AppContainer
import com.example.data.model.DiagnosticError
import com.example.data.model.InstanceSummary
import com.example.data.model.PanelProfile
import com.example.data.model.ScheduleTaskItem
import com.example.data.repository.McsmResult
import com.example.ui.components.DangerConfirmDialog
import com.example.ui.components.DiagnosticErrorCard
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ShimmerSkeletonBox
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchedulesScreen(
    container: AppContainer,
    panel: PanelProfile?,
    initialDaemonId: String? = null,
    initialInstanceUuid: String? = null,
    embeddedInTab: Boolean = false
) {
    val isZh = LocalIsZh.current
    val scope = rememberCoroutineScope()

    var instances by remember { mutableStateOf<List<InstanceSummary>>(emptyList()) }
    var selectedDaemonId by remember(initialDaemonId) { mutableStateOf(initialDaemonId.orEmpty()) }
    var selectedUuid by remember(initialInstanceUuid) { mutableStateOf(initialInstanceUuid.orEmpty()) }

    var tasks by remember { mutableStateOf<List<ScheduleTaskItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<DiagnosticError?>(null) }
    var bannerMsg by remember { mutableStateOf<String?>(null) }

    var editingTask by remember { mutableStateOf<ScheduleTaskItem?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var taskToDelete by remember { mutableStateOf<ScheduleTaskItem?>(null) }

    fun loadTasks() {
        val p = panel ?: return
        if (selectedDaemonId.isBlank() || selectedUuid.isBlank()) return
        scope.launch {
            isLoading = true
            error = null
            when (val res = container.scheduleRepository.listSchedules(p, selectedDaemonId, selectedUuid)) {
                is McsmResult.Success -> tasks = res.data
                is McsmResult.Failure -> error = res.error
            }
            isLoading = false
        }
    }

    LaunchedEffect(panel?.id, initialDaemonId, initialInstanceUuid) {
        val p = panel ?: return@LaunchedEffect
        if (selectedDaemonId.isBlank() || selectedUuid.isBlank()) {
            val nodes = when (val ov = container.panelRepository.fetchOverview(p)) {
                is McsmResult.Success -> ov.data.nodes
                is McsmResult.Failure -> container.instanceRepository.getCachedNodes(p.id)
            }
            val list = when (val ir = container.instanceRepository.fetchInstancesAcrossNodes(p, nodes)) {
                is McsmResult.Success -> ir.data
                is McsmResult.Failure -> container.instanceRepository.getCachedInstances(p.id).first
            }
            instances = list
            list.firstOrNull()?.let {
                selectedDaemonId = it.daemonId
                selectedUuid = it.instanceUuid
            }
        }
        loadTasks()
    }

    LaunchedEffect(selectedDaemonId, selectedUuid) {
        if (selectedDaemonId.isNotBlank() && selectedUuid.isNotBlank()) loadTasks()
    }

    Scaffold(
        topBar = {
            if (!embeddedInTab) {
                TopAppBar(
                    title = { Text(tr(isZh, "计划任务", "Schedules")) },
                    actions = {
                        IconButton(onClick = { loadTasks() }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = tr(isZh, "刷新", "Refresh"))
                        }
                    }
                )
            }
        },
        floatingActionButton = {
            if (panel != null && selectedDaemonId.isNotBlank() && selectedUuid.isNotBlank()) {
                FloatingActionButton(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.testTag("add_schedule_fab")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = tr(isZh, "新建计划任务", "New Schedule"))
                }
            }
        }
    ) { padding ->
        if (panel == null) {
            Box(Modifier.fillMaxSize().padding(padding).padding(16.dp), contentAlignment = Alignment.Center) {
                EmptyStatePanel(
                    icon = Icons.Outlined.Schedule,
                    title = tr(isZh, "尚未连接面板", "No Panel Connected"),
                    subtitle = tr(isZh, "连接面板后可创建并管理计划任务", "Connect a panel first to manage scheduled tasks.")
                )
            }
            return@Scaffold
        }

        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (!embeddedInTab && instances.isNotEmpty()) {
                var expandedInst by remember { mutableStateOf(false) }
                val activeInst = instances.firstOrNull { it.daemonId == selectedDaemonId && it.instanceUuid == selectedUuid }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(tr(isZh, "目标实例:", "Instance:"), style = MaterialTheme.typography.labelMedium)
                    Box {
                        OutlinedButton(onClick = { expandedInst = true }) {
                            Text(activeInst?.nickname ?: tr(isZh, "选择实例", "Select Instance"))
                        }
                        DropdownMenu(expanded = expandedInst, onDismissRequest = { expandedInst = false }) {
                            instances.forEach { inst ->
                                DropdownMenuItem(
                                    text = { Text("${inst.nickname} (${inst.daemonName})") },
                                    onClick = {
                                        expandedInst = false
                                        selectedDaemonId = inst.daemonId
                                        selectedUuid = inst.instanceUuid
                                    }
                                )
                            }
                        }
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
                    Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                }
            }

            error?.let { err ->
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    DiagnosticErrorCard(error = err, onRetry = { loadTasks() })
                }
            }

            PullToRefreshBox(
                isRefreshing = isLoading,
                onRefresh = { loadTasks() },
                modifier = Modifier.weight(1f)
            ) {
                if (isLoading && tasks.isEmpty()) {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(3) { ShimmerSkeletonBox(height = 88.dp) }
                    }
                } else if (tasks.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                        EmptyStatePanel(
                            icon = Icons.Outlined.Schedule,
                            title = tr(isZh, "暂无计划任务", "No Scheduled Tasks"),
                            subtitle = tr(isZh, "点击右下角 + 使用模板快速创建定时重启、公告或备份命令", "Tap + below to create restart, save-all, or announcement schedules."),
                            actionLabel = tr(isZh, "创建任务", "Create Task"),
                            onAction = { showCreateDialog = true }
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(tasks, key = { it.name }) { task ->
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(task.name, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = if (task.type == 2) "Cron" else tr(isZh, "间隔", "Interval"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Text(
                                        text = "${task.time} · ${task.action} ${task.payload} · ${tr(isZh, "剩余次数", "Count")}: ${if (task.count < 0) "∞" else task.count}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = JetBrainsMonoFamily,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    when (val res = container.scheduleRepository.triggerScheduleNow(panel, selectedDaemonId, selectedUuid, task)) {
                                                        is McsmResult.Success -> bannerMsg = tr(isZh, "已触发执行「${task.name}」", "Triggered '${task.name}'")
                                                        is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                                                    }
                                                }
                                            }
                                        ) {
                                            Icon(Icons.Outlined.PlayArrow, null)
                                            Spacer(Modifier.width(4.dp))
                                            Text(tr(isZh, "立即执行", "Run Now"))
                                        }
                                        IconButton(onClick = { editingTask = task }) {
                                            Icon(Icons.Outlined.Edit, contentDescription = tr(isZh, "编辑", "Edit"))
                                        }
                                        IconButton(onClick = { taskToDelete = task }) {
                                            Icon(Icons.Outlined.Delete, contentDescription = tr(isZh, "删除", "Delete"), tint = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog && panel != null) {
        ScheduleEditorDialog(
            isZh = isZh,
            initial = null,
            onDismiss = { showCreateDialog = false },
            onSubmit = { item ->
                showCreateDialog = false
                scope.launch {
                    when (val res = container.scheduleRepository.createSchedule(panel, selectedDaemonId, selectedUuid, item)) {
                        is McsmResult.Success -> loadTasks()
                        is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                    }
                }
            }
        )
    }

    editingTask?.let { initial ->
        if (panel != null) {
            ScheduleEditorDialog(
                isZh = isZh,
                initial = initial,
                onDismiss = { editingTask = null },
                onSubmit = { item ->
                    editingTask = null
                    scope.launch {
                        when (val res = container.scheduleRepository.updateSchedule(panel, selectedDaemonId, selectedUuid, item)) {
                            is McsmResult.Success -> loadTasks()
                            is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                        }
                    }
                }
            )
        }
    }

    taskToDelete?.let { task ->
        if (panel != null) {
            DangerConfirmDialog(
                title = tr(isZh, "确认删除计划任务？", "Delete Scheduled Task?"),
                message = tr(isZh, "将删除「${task.name}」，无法恢复。", "Remove '${task.name}' from this instance?"),
                confirmLabel = tr(isZh, "删除", "Delete"),
                onConfirm = {
                    taskToDelete = null
                    scope.launch {
                        when (val res = container.scheduleRepository.deleteSchedule(panel, selectedDaemonId, selectedUuid, task.name)) {
                            is McsmResult.Success -> loadTasks()
                            is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                        }
                    }
                },
                onDismiss = { taskToDelete = null }
            )
        }
    }
}

@Composable
private fun ScheduleEditorDialog(
    isZh: Boolean,
    initial: ScheduleTaskItem?,
    onDismiss: () -> Unit,
    onSubmit: (ScheduleTaskItem) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var type by remember { mutableStateOf(initial?.type ?: 2) } // 1 interval, 2 cron
    var time by remember { mutableStateOf(initial?.time ?: "0 0 4 * * *") }
    var action by remember { mutableStateOf(initial?.action ?: "command") }
    var payload by remember { mutableStateOf(initial?.payload ?: "save-all") }
    var countText by remember { mutableStateOf((initial?.count ?: -1).toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) tr(isZh, "新建计划任务", "Create Schedule") else tr(isZh, "编辑计划任务", "Edit Schedule")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // B6.8 One-Tap Templates
                if (initial == null) {
                    Text(tr(isZh, "常用模板", "Quick Templates"), style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            AssistChip(
                                onClick = {
                                    name = "daily_restart_0400"
                                    type = 2
                                    time = "0 0 4 * * *"
                                    action = "restart"
                                    payload = ""
                                    countText = "-1"
                                },
                                label = { Text(tr(isZh, "每日 4 点重启", "Daily 4AM Restart")) }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    name = "hourly_save"
                                    type = 2
                                    time = "0 0 * * * *"
                                    action = "command"
                                    payload = "save-all"
                                    countText = "-1"
                                },
                                label = { Text(tr(isZh, "每小时保存", "Hourly save-all")) }
                            )
                        }
                        item {
                            AssistChip(
                                onClick = {
                                    name = "announce_30m"
                                    type = 1
                                    time = "1800"
                                    action = "command"
                                    payload = "say Server backup running smoothly!"
                                    countText = "-1"
                                },
                                label = { Text(tr(isZh, "30分钟公告", "30m Notice")) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    enabled = initial == null,
                    label = { Text(tr(isZh, "任务名称", "Task Name")) },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = type == 2, onClick = { type = 2 }, label = { Text("Cron") })
                    FilterChip(selected = type == 1, onClick = { type = 1 }, label = { Text(tr(isZh, "间隔(秒)", "Interval(s)")) })
                }
                OutlinedTextField(
                    value = time,
                    onValueChange = { time = it },
                    label = { Text(if (type == 2) "Cron (sec min hour day mon week)" else tr(isZh, "间隔秒数", "Interval Seconds")) },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("command", "restart", "start", "stop", "kill").forEach { act ->
                        FilterChip(selected = action == act, onClick = { action = act }, label = { Text(act) })
                    }
                }
                if (action == "command") {
                    OutlinedTextField(
                        value = payload,
                        onValueChange = { payload = it },
                        label = { Text(tr(isZh, "命令内容", "Command Payload")) },
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = countText,
                    onValueChange = { countText = it },
                    label = { Text(tr(isZh, "执行次数 (-1 为无限)", "Repeat Count (-1 = infinite)")) },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSubmit(
                        ScheduleTaskItem(
                            name = name.trim(),
                            count = countText.toIntOrNull() ?: -1,
                            time = time.trim(),
                            action = action,
                            payload = if (action == "command") payload else "",
                            type = type
                        )
                    )
                },
                enabled = name.isNotBlank() && time.isNotBlank()
            ) {
                Text(tr(isZh, "保存", "Save"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr(isZh, "取消", "Cancel")) }
        }
    )
}
