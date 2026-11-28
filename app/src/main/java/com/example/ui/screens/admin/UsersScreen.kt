package com.example.ui.screens.admin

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.AppContainer
import com.example.data.model.AssignedInstanceRef
import com.example.data.model.DiagnosticError
import com.example.data.model.InstanceSummary
import com.example.data.model.PanelProfile
import com.example.data.model.PanelUserItem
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
fun UsersScreen(
    container: AppContainer,
    panel: PanelProfile?,
    onBack: () -> Unit
) {
    val isZh = LocalIsZh.current
    val scope = rememberCoroutineScope()

    var users by remember { mutableStateOf<List<PanelUserItem>>(emptyList()) }
    var allInstances by remember { mutableStateOf<List<InstanceSummary>>(emptyList()) }
    var searchName by remember { mutableStateOf("") }
    var roleFilter by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<DiagnosticError?>(null) }
    var bannerMsg by remember { mutableStateOf<String?>(null) }

    var showCreateDialog by remember { mutableStateOf(false) }
    var editingUser by remember { mutableStateOf<PanelUserItem?>(null) }
    var userToDelete by remember { mutableStateOf<PanelUserItem?>(null) }

    fun loadUsers() {
        val p = panel ?: return
        scope.launch {
            isLoading = true
            error = null
            when (val res = container.panelRepository.fetchUsers(p, 1, searchName, roleFilter)) {
                is McsmResult.Success -> users = res.data
                is McsmResult.Failure -> error = res.error
            }
            if (allInstances.isEmpty()) {
                val nodes = when (val ov = container.panelRepository.fetchOverview(p)) {
                    is McsmResult.Success -> ov.data.nodes
                    is McsmResult.Failure -> emptyList()
                }
                val ir = container.instanceRepository.fetchInstancesAcrossNodes(p, nodes)
                if (ir is McsmResult.Success) allInstances = ir.data
            }
            isLoading = false
        }
    }

    LaunchedEffect(panel?.id, searchName, roleFilter) {
        if (panel != null) loadUsers()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = tr(isZh, "返回", "Back"))
                    }
                },
                title = { Text(tr(isZh, "用户与权限管理", "Users & Permissions")) },
                actions = {
                    IconButton(onClick = { loadUsers() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = tr(isZh, "刷新", "Refresh"))
                    }
                }
            )
        },
        floatingActionButton = {
            if (panel != null && panel.userRole.isAdmin) {
                FloatingActionButton(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.testTag("add_user_fab")
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = tr(isZh, "新建用户", "Create User"))
                }
            }
        }
    ) { padding ->
        if (panel == null) return@Scaffold

        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = searchName,
                onValueChange = { searchName = it },
                placeholder = { Text(tr(isZh, "按用户名搜索...", "Search username...")) },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "" to tr(isZh, "全部", "All"),
                    "10" to "Admin",
                    "1" to "User",
                    "-1" to "Banned"
                ).forEach { (code, label) ->
                    FilterChip(
                        selected = roleFilter == code,
                        onClick = { roleFilter = code },
                        label = { Text(label) }
                    )
                }
            }

            bannerMsg?.let { msg ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
            }

            error?.let { err ->
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    DiagnosticErrorCard(error = err, onRetry = { loadUsers() })
                }
            }

            PullToRefreshBox(
                isRefreshing = isLoading,
                onRefresh = { loadUsers() },
                modifier = Modifier.weight(1f)
            ) {
                if (isLoading && users.isEmpty()) {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(4) { ShimmerSkeletonBox(height = 76.dp) }
                    }
                } else if (users.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                        EmptyStatePanel(
                            icon = Icons.Outlined.Group,
                            title = tr(isZh, "暂无用户", "No Users Found"),
                            subtitle = tr(isZh, "请尝试清空筛选条件或创建新用户", "Clear filters or tap + to add a panel account.")
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(users, key = { it.uuid }) { user ->
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(user.userName, style = MaterialTheme.typography.titleMedium)
                                            Surface(
                                                color = if (user.permission >= 10) MaterialTheme.colorScheme.primaryContainer
                                                else MaterialTheme.colorScheme.surfaceVariant,
                                                shape = MaterialTheme.shapes.small
                                            ) {
                                                Text(
                                                    text = when {
                                                        user.permission >= 10 -> "ADMIN"
                                                        user.permission < 0 -> "BANNED"
                                                        else -> "USER"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = "${tr(isZh, "授权实例", "Instances")}: ${user.instancesCount} · ${user.loginTime.ifBlank { user.registerTime }}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = JetBrainsMonoFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row {
                                        IconButton(onClick = { editingUser = user }) {
                                            Icon(Icons.Outlined.Edit, contentDescription = tr(isZh, "编辑用户", "Edit User"))
                                        }
                                        IconButton(onClick = { userToDelete = user }) {
                                            Icon(Icons.Outlined.Delete, contentDescription = tr(isZh, "删除用户", "Delete User"), tint = MaterialTheme.colorScheme.error)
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
        var username by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var perm by remember { mutableIntStateOf(1) }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text(tr(isZh, "创建面板用户", "Create Panel User")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text(tr(isZh, "用户名", "Username")) }, singleLine = true)
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(tr(isZh, "密码", "Password")) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = perm == 1, onClick = { perm = 1 }, label = { Text("USER (1)") })
                        FilterChip(selected = perm == 10, onClick = { perm = 10 }, label = { Text("ADMIN (10)") })
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = username.isNotBlank() && password.length >= 6,
                    onClick = {
                        showCreateDialog = false
                        scope.launch {
                            when (val res = container.panelRepository.createUser(panel, username, password, perm)) {
                                is McsmResult.Success -> loadUsers()
                                is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                            }
                        }
                    }
                ) {
                    Text(tr(isZh, "创建", "Create"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text(tr(isZh, "取消", "Cancel")) }
            }
        )
    }

    editingUser?.let { target ->
        if (panel != null) {
            var perm by remember { mutableIntStateOf(target.permission) }
            var newPassword by remember { mutableStateOf("") }
            var assigned by remember { mutableStateOf(target.assignedInstances.toSet()) }

            AlertDialog(
                onDismissRequest = { editingUser = null },
                title = { Text("${tr(isZh, "编辑用户", "Edit User")}: ${target.userName}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = perm >= 10, onClick = { perm = 10 }, label = { Text("ADMIN") })
                            FilterChip(selected = perm in 1..9, onClick = { perm = 1 }, label = { Text("USER") })
                            FilterChip(selected = perm < 0, onClick = { perm = -1 }, label = { Text("BANNED") })
                        }
                        OutlinedTextField(
                            value = newPassword,
                            onValueChange = { newPassword = it },
                            label = { Text(tr(isZh, "重置密码（留空不改）", "New Password (optional)")) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true
                        )
                        if (allInstances.isNotEmpty()) {
                            Text(tr(isZh, "分配可访问实例", "Assigned Instances"), style = MaterialTheme.typography.labelMedium)
                            LazyColumn(modifier = Modifier.height(160.dp)) {
                                items(allInstances, key = { "${it.daemonId}:${it.instanceUuid}" }) { inst ->
                                    val ref = AssignedInstanceRef(inst.instanceUuid, inst.daemonId)
                                    val checked = assigned.contains(ref)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = {
                                                assigned = if (checked) assigned - ref else assigned + ref
                                            }
                                        )
                                        Text("${inst.nickname} (${inst.daemonName})", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        editingUser = null
                        scope.launch {
                            when (val res = container.panelRepository.updateUser(
                                panel, target.uuid, perm, newPassword.takeIf { it.isNotBlank() }, assigned.toList()
                            )) {
                                is McsmResult.Success -> loadUsers()
                                is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                            }
                        }
                    }) {
                        Text(tr(isZh, "保存", "Save"))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { editingUser = null }) { Text(tr(isZh, "取消", "Cancel")) }
                }
            )
        }
    }

    userToDelete?.let { user ->
        if (panel != null) {
            DangerConfirmDialog(
                title = tr(isZh, "确认删除用户？", "Delete User?"),
                message = tr(isZh, "将删除面板用户「${user.userName}」，此操作不可撤销。", "Remove user '${user.userName}' permanently?"),
                confirmLabel = tr(isZh, "确认删除", "Delete"),
                onConfirm = {
                    userToDelete = null
                    scope.launch {
                        when (val res = container.panelRepository.deleteUser(panel, user.uuid)) {
                            is McsmResult.Success -> loadUsers()
                            is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                        }
                    }
                },
                onDismiss = { userToDelete = null }
            )
        }
    }
}
