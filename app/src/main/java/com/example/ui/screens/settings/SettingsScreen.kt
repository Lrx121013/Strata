package com.example.ui.screens.settings

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.AppContainer
import com.example.StrataApp
import com.example.data.cloud.CloudBindingConfig
import com.example.data.cloud.CloudInstanceState
import com.example.data.cloud.CloudProvider
import com.example.data.cloud.CloudProviderFactory
import com.example.data.cloud.CloudSecrets
import com.example.data.local.AppPreferencesState
import com.example.data.local.LocalReminderEntity
import com.example.data.model.AppLanguage
import com.example.data.model.ColorPaletteStyle
import com.example.data.model.PanelProfile
import com.example.data.model.ThemeMode
import com.example.data.repository.McsmResult
import com.example.service.MonitorForegroundService
import com.example.ui.components.DangerConfirmDialog
import com.example.ui.components.InstanceStatusBadge
import com.example.ui.components.mapCloudStateToUiStatus
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusOffline
import com.example.ui.theme.StatusRunning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    panels: List<PanelProfile>,
    activePanel: PanelProfile?,
    prefs: AppPreferencesState,
    onSelectPanel: (String) -> Unit,
    onAddPanel: () -> Unit,
    onEditPanel: (String) -> Unit,
    onOpenAbout: () -> Unit
) {
    val isZh = LocalIsZh.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val reminders by container.database.localReminderDao().observeAll()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    var bannerMsg by remember { mutableStateOf<String?>(null) }
    var isHealthChecking by remember { mutableStateOf(false) }
    var panelToDelete by remember { mutableStateOf<PanelProfile?>(null) }
    var generatedApiKey by remember { mutableStateOf<String?>(null) }

    // Encrypted Backup Dialogs (B4.6)
    var showExportDialog by remember { mutableStateOf(false) }
    var exportIncludeSecrets by remember { mutableStateOf(true) }
    var exportPassphrase by remember { mutableStateOf("") }
    var pendingExportPayload by remember { mutableStateOf<String?>(null) }

    var showImportDialog by remember { mutableStateOf(false) }
    var importPassphrase by remember { mutableStateOf("") }
    var importOverwrite by remember { mutableStateOf(false) }
    var pendingImportPayload by remember { mutableStateOf<String?>(null) }

    // Reminder Dialog (B6.5)
    var showAddReminderDialog by remember { mutableStateOf(false) }

    // Mod Privacy & Key Dialog
    var curseForgeKeyInput by remember(prefs.curseForgeUserKey) { mutableStateOf(prefs.curseForgeUserKey) }

    // Cloud Server & Cloudflare Binding state (V2)
    val activeCloudBinding by (activePanel?.let { container.cloudOrchestrator.observeBinding(it.id) }
        ?: kotlinx.coroutines.flow.flowOf(null))
        .collectAsStateWithLifecycle(initialValue = null)
    val initialCloudSecrets = remember(activePanel?.id) {
        activePanel?.let { container.cloudOrchestrator.getSecrets(it.id) } ?: CloudSecrets()
    }
    var cloudProvider by remember(activePanel?.id, activeCloudBinding) {
        mutableStateOf(activeCloudBinding?.provider ?: CloudProvider.ALIYUN)
    }
    var cloudRegion by remember(activePanel?.id, activeCloudBinding) {
        mutableStateOf(activeCloudBinding?.region.orEmpty())
    }
    var cloudInstanceId by remember(activePanel?.id, activeCloudBinding) {
        mutableStateOf(activeCloudBinding?.instanceId.orEmpty())
    }
    var cloudHasEip by remember(activePanel?.id, activeCloudBinding) {
        mutableStateOf(activeCloudBinding?.hasEip ?: false)
    }
    var cloudAk by remember(activePanel?.id, initialCloudSecrets) {
        mutableStateOf(initialCloudSecrets.accessKeyId)
    }
    var cloudSk by remember(activePanel?.id, initialCloudSecrets) {
        mutableStateOf(initialCloudSecrets.accessKeySecret)
    }
    var cfZoneId by remember(activePanel?.id, activeCloudBinding) {
        mutableStateOf(activeCloudBinding?.cloudflareZoneId.orEmpty())
    }
    var cfRecordName by remember(activePanel?.id, activeCloudBinding) {
        mutableStateOf(activeCloudBinding?.cloudflareRecordName.orEmpty())
    }
    var cfToken by remember(activePanel?.id, initialCloudSecrets) {
        mutableStateOf(initialCloudSecrets.cloudflareToken)
    }
    var boundMcsUuid by remember(activePanel?.id, activeCloudBinding) {
        mutableStateOf(activeCloudBinding?.boundMcsInstanceUuid.orEmpty())
    }
    var isTestingCloud by remember { mutableStateOf(false) }

    val canUseBiometrics = remember {
        val status = BiometricManager.from(context).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
        status == BiometricManager.BIOMETRIC_SUCCESS
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            bannerMsg = tr(isZh, "未授予通知权限，后台巡检通知无法显示", "Notification permission denied.")
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val payload = pendingExportPayload
        pendingExportPayload = null
        if (uri != null && payload != null) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess {
                    bannerMsg = tr(isZh, "面板配置备份已导出", "Panel backup exported.")
                }.onFailure {
                    bannerMsg = tr(isZh, "备份导出失败", "Backup export failed.")
                }
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val raw = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                }.getOrNull()
                withContext(Dispatchers.Main) {
                    if (!raw.isNullOrBlank()) {
                        pendingImportPayload = raw
                        showImportDialog = true
                    } else {
                        bannerMsg = tr(isZh, "无法读取所选备份文件", "Unable to read selected backup file.")
                    }
                }
            }
        }
    }

    fun requestNotifPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr(isZh, "设置与多面板", "Settings & Panels")) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            bannerMsg?.let { msg ->
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                    }
                }
            }

            // 1. Multi-Panel Management (B4.1-B4.3, B4.6, A1.3, A1.5)
            item {
                SettingsSectionCard(title = tr(isZh, "面板管理与凭据备份", "Panels & Encrypted Backup")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onAddPanel,
                            modifier = Modifier.weight(1f).testTag("settings_add_panel_button")
                        ) {
                            Icon(Icons.Outlined.Add, null)
                            Spacer(Modifier.width(6.dp))
                            Text(tr(isZh, "添加面板", "Add Panel"))
                        }
                        OutlinedButton(
                            enabled = panels.isNotEmpty() && !isHealthChecking,
                            onClick = {
                                scope.launch {
                                    isHealthChecking = true
                                    container.panelRepository.healthCheckAllPanels()
                                    isHealthChecking = false
                                    bannerMsg = tr(isZh, "已完成全部面板健康检查", "Completed health check for all panels.")
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.HealthAndSafety, null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (isHealthChecking) "..." else tr(isZh, "全部体检", "Check All"))
                        }
                    }

                    panels.forEach { p ->
                        val isCurrent = p.id == activePanel?.id
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.surfaceContainerLow
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = p.name + if (isCurrent) tr(isZh, " (当前)", " (Active)") else "",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${p.baseUrl} · ${p.userRole.name}" +
                                            (p.lastLatencyMs?.let { " · ${it}ms" } ?: ""),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = JetBrainsMonoFamily,
                                        color = if (p.isReachable) MaterialTheme.colorScheme.onSurfaceVariant else StatusOffline
                                    )
                                }
                                Row {
                                    if (!isCurrent) {
                                        TextButton(onClick = { onSelectPanel(p.id) }) {
                                            Text(tr(isZh, "切换", "Use"))
                                        }
                                    }
                                    IconButton(onClick = { onEditPanel(p.id) }) {
                                        Icon(Icons.Outlined.Edit, contentDescription = tr(isZh, "编辑面板", "Edit Panel"))
                                    }
                                    IconButton(onClick = { panelToDelete = p }) {
                                        Icon(Icons.Outlined.Delete, contentDescription = tr(isZh, "删除面板", "Delete Panel"), tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }

                    if (activePanel != null) {
                        HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        when (val res = container.panelRepository.generateOwnApiKey(activePanel, true)) {
                                            is McsmResult.Success -> generatedApiKey = res.data
                                            is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.Key, null)
                                Spacer(Modifier.width(4.dp))
                                Text(tr(isZh, "刷新 API Key", "Rotate Key"))
                            }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        container.panelRepository.logoutPanel(activePanel)
                                        bannerMsg = tr(isZh, "已退出面板会话并撤销临时证书信任", "Logged out & temporary trust cleared.")
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Logout, null)
                                Spacer(Modifier.width(4.dp))
                                Text(tr(isZh, "退出会话", "Logout"))
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            enabled = panels.isNotEmpty(),
                            onClick = { showExportDialog = true },
                            modifier = Modifier.weight(1f).testTag("export_backup_button")
                        ) {
                            Icon(Icons.Outlined.Backup, null)
                            Spacer(Modifier.width(6.dp))
                            Text(tr(isZh, "导出备份", "Export"))
                        }
                        OutlinedButton(
                            onClick = { importBackupLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.weight(1f).testTag("import_backup_button")
                        ) {
                            Icon(Icons.Outlined.Restore, null)
                            Spacer(Modifier.width(6.dp))
                            Text(tr(isZh, "导入备份", "Import"))
                        }
                    }
                }
            }

            // 1.5 Cloud Server & Cloudflare Binding (V2 Section 9)
            if (activePanel != null) {
                item {
                    SettingsSectionCard(
                        title = tr(
                            isZh,
                            "云服务器与 Cloudflare 编排 (${activePanel.name})",
                            "Cloud Server & Cloudflare (${activePanel.name})"
                        )
                    ) {
                        activeCloudBinding?.let { existing ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${if (isZh) existing.provider.displayNameZh else existing.provider.displayNameEn} · ${existing.lastPublicIp.ifBlank { "-" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMonoFamily
                                )
                                InstanceStatusBadge(mapCloudStateToUiStatus(existing.cloudState))
                            }
                        }

                        Text(tr(isZh, "云厂商（直连签名，无中继）", "Cloud Provider (Direct Local Signer)"), style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CloudProvider.entries.forEach { p ->
                                FilterChip(
                                    selected = cloudProvider == p,
                                    onClick = { cloudProvider = p },
                                    label = { Text(if (isZh) p.displayNameZh else p.displayNameEn) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = cloudRegion,
                            onValueChange = { cloudRegion = it },
                            label = { Text(tr(isZh, "Region (如 cn-hangzhou / ap-guangzhou / us-east-1)", "Region (e.g. cn-hangzhou / us-east-1)")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = cloudInstanceId,
                            onValueChange = { cloudInstanceId = it },
                            label = { Text(tr(isZh, "云主机 Instance ID", "Cloud Instance ID")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        SettingSwitchRow(
                            title = tr(isZh, "已绑定弹性公网 IP (EIP)", "Elastic IP (EIP) Attached"),
                            subtitle = tr(isZh, "节省停机时保留 IP，不删除 DNS 记录", "Public IP persists during save-cost stop"),
                            checked = cloudHasEip,
                            onCheckedChange = { cloudHasEip = it }
                        )
                        OutlinedTextField(
                            value = cloudAk,
                            onValueChange = { cloudAk = it },
                            label = { Text("AccessKey ID / SecretId") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = cloudSk,
                            onValueChange = { cloudSk = it },
                            label = { Text("AccessKey Secret / SecretKey") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = boundMcsUuid,
                            onValueChange = { boundMcsUuid = it },
                            label = { Text(tr(isZh, "关联 MCSM 实例 UUID（可选，显示云标识）", "Bound MCSM Instance UUID (Optional)")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        HorizontalDivider()
                        Text(tr(isZh, "Cloudflare DNS（可选）", "Cloudflare DNS (Optional)"), style = MaterialTheme.typography.labelMedium)
                        OutlinedTextField(
                            value = cfZoneId,
                            onValueChange = { cfZoneId = it },
                            label = { Text("Cloudflare Zone ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = cfRecordName,
                            onValueChange = { cfRecordName = it },
                            label = { Text(tr(isZh, "A 记录域名 (如 mc.example.com)", "A Record Domain (e.g. mc.example.com)")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = cfToken,
                            onValueChange = { cfToken = it },
                            label = { Text("Cloudflare API Token") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                enabled = cloudRegion.isNotBlank() && cloudInstanceId.isNotBlank() && !isTestingCloud,
                                onClick = {
                                    scope.launch {
                                        isTestingCloud = true
                                        val secrets = CloudSecrets(
                                            accessKeyId = cloudAk.trim(),
                                            accessKeySecret = cloudSk.trim(),
                                            cloudflareToken = cfToken.trim()
                                        )
                                        val cfg = CloudBindingConfig(
                                            panelId = activePanel.id,
                                            provider = cloudProvider,
                                            region = cloudRegion.trim(),
                                            instanceId = cloudInstanceId.trim(),
                                            hasEip = cloudHasEip,
                                            cloudflareZoneId = cfZoneId.trim(),
                                            cloudflareRecordName = cfRecordName.trim(),
                                            lastPublicIp = activeCloudBinding?.lastPublicIp.orEmpty(),
                                            cloudState = activeCloudBinding?.cloudState ?: CloudInstanceState.UNKNOWN,
                                            lastUpdatedAt = System.currentTimeMillis(),
                                            boundMcsInstanceUuid = boundMcsUuid.trim()
                                        )
                                        container.cloudOrchestrator.saveBinding(cfg, secrets)
                                        val testRes = CloudProviderFactory.forProvider(cloudProvider)
                                            .describeInstance(cfg.region, cfg.instanceId, secrets)
                                        testRes.onSuccess { snap ->
                                            container.cloudOrchestrator.saveBinding(
                                                cfg.copy(
                                                    cloudState = snap.state,
                                                    lastPublicIp = snap.publicIp ?: cfg.lastPublicIp,
                                                    hasEip = snap.hasEip || cfg.hasEip,
                                                    lastUpdatedAt = System.currentTimeMillis()
                                                ),
                                                secrets
                                            )
                                            bannerMsg = tr(
                                                isZh,
                                                "云配置已保存并验证连通：${snap.rawState} (${snap.publicIp ?: "无公网IP"})",
                                                "Cloud binding saved & verified: ${snap.rawState} (${snap.publicIp ?: "No IP"})"
                                            )
                                        }.onFailure { err ->
                                            bannerMsg = tr(
                                                isZh,
                                                "配置已保存，但云 API 检测失败：${err.message}",
                                                "Binding saved, cloud probe failed: ${err.message}"
                                            )
                                        }
                                        isTestingCloud = false
                                    }
                                },
                                modifier = Modifier.weight(1f).testTag("save_cloud_binding_button")
                            ) {
                                Text(if (isTestingCloud) "..." else tr(isZh, "保存并测通", "Save & Test"))
                            }
                            if (activeCloudBinding != null) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            container.cloudOrchestrator.deleteBinding(activePanel.id)
                                            bannerMsg = tr(isZh, "已解除云主机绑定", "Cloud binding removed.")
                                        }
                                    }
                                ) {
                                    Text(tr(isZh, "解绑", "Remove"), color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }

            // 2. Security & Privacy (B1)
            item {
                SettingsSectionCard(title = tr(isZh, "安全与隐私锁", "Security & Privacy")) {
                    SettingSwitchRow(
                        title = tr(isZh, "生物识别 / 设备锁保护", "Biometric / Device Lock"),
                        subtitle = if (canUseBiometrics) {
                            tr(isZh, "启动或切回前台时要求解锁验证", "Require biometric/PIN unlock on launch and resume.")
                        } else {
                            tr(isZh, "当前设备未配置锁屏凭据", "No biometric or device PIN configured on this device.")
                        },
                        checked = prefs.biometricLockEnabled,
                        enabled = canUseBiometrics,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                container.prefsStore.updateSecuritySettings(
                                    enabled, prefs.autoLockMinutes, prefs.sessionTimeoutMinutes, prefs.terminalAllowScreenshots
                                )
                            }
                        }
                    )
                    if (prefs.biometricLockEnabled) {
                        Text(tr(isZh, "切后台自动锁定延迟", "Background Auto-Lock"), style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0, 1, 5, 15).forEach { min ->
                                FilterChip(
                                    selected = prefs.autoLockMinutes == min,
                                    onClick = {
                                        scope.launch {
                                            container.prefsStore.updateSecuritySettings(
                                                prefs.biometricLockEnabled, min, prefs.sessionTimeoutMinutes, prefs.terminalAllowScreenshots
                                            )
                                        }
                                    },
                                    label = { Text(if (min == 0) tr(isZh, "立即", "Now") else "${min}m") }
                                )
                            }
                        }
                    }

                    Text(tr(isZh, "无操作会话超时锁定", "Inactivity Session Timeout"), style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0, 15, 30, 60).forEach { min ->
                            FilterChip(
                                selected = prefs.sessionTimeoutMinutes == min,
                                onClick = {
                                    scope.launch {
                                        container.prefsStore.updateSecuritySettings(
                                            prefs.biometricLockEnabled, prefs.autoLockMinutes, min, prefs.terminalAllowScreenshots
                                        )
                                    }
                                },
                                label = { Text(if (min == 0) tr(isZh, "关闭", "Off") else "${min}m") }
                            )
                        }
                    }

                    SettingSwitchRow(
                        title = tr(isZh, "允许终端页面截图与录屏", "Allow Terminal Screenshots"),
                        subtitle = tr(isZh, "默认开启防截屏保护 (FLAG_SECURE)", "Disabled by default to protect sensitive console output."),
                        checked = prefs.terminalAllowScreenshots,
                        onCheckedChange = { allow ->
                            scope.launch {
                                container.prefsStore.updateSecuritySettings(
                                    prefs.biometricLockEnabled, prefs.autoLockMinutes, prefs.sessionTimeoutMinutes, allow
                                )
                            }
                        }
                    )
                }
            }

            // 3. Notifications & Periodic Monitoring (B2, B6.5)
            item {
                SettingsSectionCard(title = tr(isZh, "状态轮询通知与勿扰 (15分钟周期)", "Periodic Monitoring & Alerts")) {
                    SettingSwitchRow(
                        title = tr(isZh, "实例异常崩溃 / 意外停止提醒", "Instance Crash / Unexpected Stop"),
                        subtitle = tr(isZh, "由后台 WorkManager 定期巡检对比状态快照", "Checked periodically via WorkManager."),
                        checked = prefs.notifyCrash,
                        onCheckedChange = { v ->
                            if (v) requestNotifPermissionIfNeeded()
                            scope.launch {
                                container.prefsStore.updateNotificationPrefs(
                                    v, prefs.notifyLifecycle, prefs.notifySchedule, prefs.notifyDiskLow,
                                    prefs.diskLowThresholdPercent, prefs.notifyNodeOffline, prefs.dndEnabled,
                                    prefs.dndStartMinuteOfDay, prefs.dndEndMinuteOfDay, prefs.foregroundPollingEnabled
                                )
                            }
                        }
                    )
                    SettingSwitchRow(
                        title = tr(isZh, "节点离线提醒", "Daemon Node Offline"),
                        subtitle = tr(isZh, "检测到远程节点不可达时通知", "Notify when a remote node becomes unreachable."),
                        checked = prefs.notifyNodeOffline,
                        onCheckedChange = { v ->
                            if (v) requestNotifPermissionIfNeeded()
                            scope.launch {
                                container.prefsStore.updateNotificationPrefs(
                                    prefs.notifyCrash, prefs.notifyLifecycle, prefs.notifySchedule, prefs.notifyDiskLow,
                                    prefs.diskLowThresholdPercent, v, prefs.dndEnabled,
                                    prefs.dndStartMinuteOfDay, prefs.dndEndMinuteOfDay, prefs.foregroundPollingEnabled
                                )
                            }
                        }
                    )
                    SettingSwitchRow(
                        title = tr(isZh, "计划任务 & 低磁盘预警", "Schedule & Low Disk Alerts"),
                        subtitle = "${tr(isZh, "低于", "Alert below")} ${prefs.diskLowThresholdPercent}%",
                        checked = prefs.notifyDiskLow,
                        onCheckedChange = { v ->
                            if (v) requestNotifPermissionIfNeeded()
                            scope.launch {
                                container.prefsStore.updateNotificationPrefs(
                                    prefs.notifyCrash, prefs.notifyLifecycle, v, v,
                                    prefs.diskLowThresholdPercent, prefs.notifyNodeOffline, prefs.dndEnabled,
                                    prefs.dndStartMinuteOfDay, prefs.dndEndMinuteOfDay, prefs.foregroundPollingEnabled
                                )
                            }
                        }
                    )
                    if (prefs.notifyDiskLow) {
                        Slider(
                            value = prefs.diskLowThresholdPercent.toFloat(),
                            onValueChange = { pct ->
                                scope.launch {
                                    container.prefsStore.updateNotificationPrefs(
                                        prefs.notifyCrash, prefs.notifyLifecycle, prefs.notifySchedule, prefs.notifyDiskLow,
                                        pct.toInt(), prefs.notifyNodeOffline, prefs.dndEnabled,
                                        prefs.dndStartMinuteOfDay, prefs.dndEndMinuteOfDay, prefs.foregroundPollingEnabled
                                    )
                                }
                            },
                            valueRange = 5f..30f,
                            steps = 4
                        )
                    }
                    SettingSwitchRow(
                        title = tr(isZh, "夜间勿扰模式 (${formatMinutes(prefs.dndStartMinuteOfDay)} - ${formatMinutes(prefs.dndEndMinuteOfDay)})", "Quiet Hours DND (${formatMinutes(prefs.dndStartMinuteOfDay)} - ${formatMinutes(prefs.dndEndMinuteOfDay)})"),
                        subtitle = tr(isZh, "跨午夜时段内静默非紧急状态通知", "Silence non-critical alerts during quiet hours."),
                        checked = prefs.dndEnabled,
                        onCheckedChange = { v ->
                            scope.launch {
                                container.prefsStore.updateNotificationPrefs(
                                    prefs.notifyCrash, prefs.notifyLifecycle, prefs.notifySchedule, prefs.notifyDiskLow,
                                    prefs.diskLowThresholdPercent, prefs.notifyNodeOffline, v,
                                    prefs.dndStartMinuteOfDay, prefs.dndEndMinuteOfDay, prefs.foregroundPollingEnabled
                                )
                            }
                        }
                    )
                    SettingSwitchRow(
                        title = tr(isZh, "高频前台巡检服务 (常驻通知)", "Active Foreground Polling Service"),
                        subtitle = tr(isZh, "显示「周期巡检中」常驻通知，每分钟轮询一次", "Shows persistent 'Periodic check active' notification and checks every minute."),
                        checked = prefs.foregroundPollingEnabled,
                        onCheckedChange = { v ->
                            if (v) {
                                requestNotifPermissionIfNeeded()
                                MonitorForegroundService.start(context)
                            } else {
                                MonitorForegroundService.stop(context)
                            }
                            scope.launch {
                                container.prefsStore.updateNotificationPrefs(
                                    prefs.notifyCrash, prefs.notifyLifecycle, prefs.notifySchedule, prefs.notifyDiskLow,
                                    prefs.diskLowThresholdPercent, prefs.notifyNodeOffline, prefs.dndEnabled,
                                    prefs.dndStartMinuteOfDay, prefs.dndEndMinuteOfDay, v
                                )
                            }
                        }
                    )

                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tr(isZh, "本地运维提醒 (${reminders.size})", "Local Ops Reminders (${reminders.size})"), style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { showAddReminderDialog = true }) {
                            Text(tr(isZh, "+ 添加提醒", "+ Add"))
                        }
                    }
                    reminders.forEach { r ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${r.title} · ${"%02d:%02d".format(r.hour, r.minute)}",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = r.enabled,
                                onCheckedChange = { enabled ->
                                    scope.launch { container.database.localReminderDao().upsert(r.copy(enabled = enabled)) }
                                }
                            )
                            IconButton(onClick = {
                                scope.launch { container.database.localReminderDao().deleteById(r.id) }
                            }) {
                                Icon(Icons.Outlined.Delete, contentDescription = null)
                            }
                        }
                    }
                }
            }

            // 4. Appearance & Language (B7.1, B7.6)
            item {
                SettingsSectionCard(title = tr(isZh, "外观与语言", "Appearance & Language")) {
                    Text(tr(isZh, "主题模式", "Theme Mode"), style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            ThemeMode.SYSTEM to tr(isZh, "跟随系统", "System"),
                            ThemeMode.LIGHT to tr(isZh, "浅色", "Light"),
                            ThemeMode.DARK to tr(isZh, "深色", "Dark")
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = prefs.themeMode == mode,
                                onClick = { scope.launch { container.prefsStore.updateTheme(mode, prefs.paletteStyle) } },
                                label = { Text(label) }
                            )
                        }
                    }

                    Text(tr(isZh, "配色风格", "Color Palette"), style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = prefs.paletteStyle == ColorPaletteStyle.DYNAMIC,
                            onClick = { scope.launch { container.prefsStore.updateTheme(prefs.themeMode, ColorPaletteStyle.DYNAMIC) } },
                            label = { Text("Material You") }
                        )
                        FilterChip(
                            selected = prefs.paletteStyle == ColorPaletteStyle.CONSOLE,
                            onClick = { scope.launch { container.prefsStore.updateTheme(prefs.themeMode, ColorPaletteStyle.CONSOLE) } },
                            label = { Text(tr(isZh, "专业控制台蓝", "Pro Console")) }
                        )
                    }

                    Text(tr(isZh, "应用语言", "Language"), style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            AppLanguage.SYSTEM to tr(isZh, "跟随系统", "System"),
                            AppLanguage.ZH to "简体中文",
                            AppLanguage.EN to "English"
                        ).forEach { (lang, label) ->
                            FilterChip(
                                selected = prefs.appLanguage == lang,
                                onClick = {
                                    scope.launch {
                                        container.prefsStore.setLanguage(lang)
                                        StrataApp.applyAppLanguage(lang)
                                    }
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }

            // 5. Third-party Mod Search (A9.2)
            item {
                SettingsSectionCard(title = tr(isZh, "第三方模组搜索 (A9.2)", "Third-Party Mod Search")) {
                    SettingSwitchRow(
                        title = tr(isZh, "启用 Modrinth / CurseForge 搜索", "Enable Modrinth / CurseForge Search"),
                        subtitle = tr(isZh, "仅在主动搜索时访问第三方 API，绝不附带面板凭据", "Zero panel credentials are ever sent to third-party APIs."),
                        checked = prefs.modSearchEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                container.prefsStore.updateModSearchPrefs(enabled, prefs.modPrivacyAccepted || enabled, curseForgeKeyInput)
                            }
                        }
                    )
                    OutlinedTextField(
                        value = curseForgeKeyInput,
                        onValueChange = { curseForgeKeyInput = it },
                        label = { Text(tr(isZh, "CurseForge 用户自备 API Key（可选）", "Optional User CurseForge API Key")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(onClick = {
                        scope.launch {
                            container.prefsStore.updateModSearchPrefs(prefs.modSearchEnabled, prefs.modPrivacyAccepted, curseForgeKeyInput)
                            bannerMsg = tr(isZh, "已保存模组搜索设置", "Mod search settings saved.")
                        }
                    }) {
                        Text(tr(isZh, "保存 Key", "Save Key"))
                    }
                }
            }

            // 6. About
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Strata for MCSManager", style = MaterialTheme.typography.titleMedium)
                            Text("Developer: Lrx / Lrxstudio", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(onClick = onOpenAbout, modifier = Modifier.testTag("open_about_button")) {
                            Icon(Icons.Outlined.Info, null)
                            Spacer(Modifier.width(6.dp))
                            Text(tr(isZh, "关于与许可", "About"))
                        }
                    }
                }
            }
        }
    }

    // Delete Panel Confirmation
    panelToDelete?.let { p ->
        DangerConfirmDialog(
            title = tr(isZh, "移除面板配置？", "Remove Panel Profile?"),
            message = tr(isZh, "将从本地删除「${p.name}」及其加密凭据，不会影响远程服务器。", "Remove '${p.name}' and its local encrypted credentials? Remote server data is unaffected."),
            confirmLabel = tr(isZh, "确认移除", "Remove"),
            onConfirm = {
                panelToDelete = null
                scope.launch { container.panelRepository.deletePanel(p.id) }
            },
            onDismiss = { panelToDelete = null }
        )
    }

    // Rotated API Key Display Dialog
    generatedApiKey?.let { key ->
        AlertDialog(
            onDismissRequest = { generatedApiKey = null },
            title = { Text(tr(isZh, "新的 API Key 已生成", "New API Key Generated")) },
            text = {
                Text(key, fontFamily = JetBrainsMonoFamily)
            },
            confirmButton = {
                Button(onClick = {
                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("MCSM API Key", key))
                    generatedApiKey = null
                    bannerMsg = tr(isZh, "已复制到剪贴板", "Copied to clipboard.")
                }) {
                    Text(tr(isZh, "复制并关闭", "Copy & Close"))
                }
            }
        )
    }

    // Export Backup Dialog (B4.6)
    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text(tr(isZh, "导出面板配置备份", "Export Panel Backup")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr(
                            isZh,
                            "该备份含加密凭据，请妥善保管口令（导入时需输入同一口令解密）。",
                            "This backup contains encrypted credentials. Keep your passphrase safe."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = exportIncludeSecrets, onCheckedChange = { exportIncludeSecrets = it })
                        Text(tr(isZh, "包含 API Key / 密码凭据", "Include API Key / Credentials"))
                    }
                    OutlinedTextField(
                        value = exportPassphrase,
                        onValueChange = { exportPassphrase = it },
                        label = { Text(tr(isZh, "加密口令 (至少 8 位)", "Passphrase (min 8 chars)")) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = exportPassphrase.length >= 8,
                    onClick = {
                        showExportDialog = false
                        scope.launch {
                            container.panelRepository.exportBackup(exportPassphrase, exportIncludeSecrets)
                                .onSuccess { payload ->
                                    pendingExportPayload = payload
                                    exportPassphrase = ""
                                    exportBackupLauncher.launch("strata_panels_backup.mcsmbak")
                                }
                                .onFailure { bannerMsg = it.message }
                        }
                    }
                ) {
                    Text(tr(isZh, "导出文件", "Export File"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showExportDialog = false }) { Text(tr(isZh, "取消", "Cancel")) }
            }
        )
    }

    // Import Backup Dialog (B4.6)
    if (showImportDialog && pendingImportPayload != null) {
        AlertDialog(
            onDismissRequest = {
                showImportDialog = false
                pendingImportPayload = null
            },
            title = { Text(tr(isZh, "解密并导入备份", "Decrypt & Import Backup")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = importPassphrase,
                        onValueChange = { importPassphrase = it },
                        label = { Text(tr(isZh, "输入导出时设置的口令", "Backup Passphrase")) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = importOverwrite, onCheckedChange = { importOverwrite = it })
                        Text(tr(isZh, "覆盖同 ID 已存在面板", "Overwrite existing panels"))
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = importPassphrase.isNotBlank(),
                    onClick = {
                        val payload = pendingImportPayload ?: return@Button
                        val pass = importPassphrase
                        showImportDialog = false
                        pendingImportPayload = null
                        importPassphrase = ""
                        scope.launch {
                            container.panelRepository.importBackup(payload, pass, importOverwrite)
                                .onSuccess { bundle ->
                                    bannerMsg = tr(
                                        isZh,
                                        "成功导入 ${bundle.items.size} 个面板配置",
                                        "Imported ${bundle.items.size} panel profile(s)."
                                    )
                                }
                                .onFailure {
                                    bannerMsg = tr(isZh, "口令错误或备份文件已损坏", "Invalid passphrase or corrupted backup.")
                                }
                        }
                    }
                ) {
                    Text(tr(isZh, "导入", "Import"))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showImportDialog = false
                    pendingImportPayload = null
                }) {
                    Text(tr(isZh, "取消", "Cancel"))
                }
            }
        )
    }

    // Add Local Reminder Dialog (B6.5)
    if (showAddReminderDialog) {
        var title by remember { mutableStateOf("") }
        var hour by remember { mutableIntStateOf(20) }
        var minute by remember { mutableIntStateOf(0) }
        AlertDialog(
            onDismissRequest = { showAddReminderDialog = false },
            title = { Text(tr(isZh, "新增运维提醒", "Add Ops Reminder")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(tr(isZh, "提醒事项", "Reminder Title")) }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { hour = (hour + 1) % 24 }) { Text("H: ${"%02d".format(hour)}") }
                        OutlinedButton(onClick = { minute = (minute + 15) % 60 }) { Text("M: ${"%02d".format(minute)}") }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = title.isNotBlank(),
                    onClick = {
                        showAddReminderDialog = false
                        scope.launch {
                            container.database.localReminderDao().upsert(
                                LocalReminderEntity(title = title.trim(), hour = hour, minute = minute, enabled = true, panelId = activePanel?.id)
                            )
                        }
                    }
                ) {
                    Text(tr(isZh, "保存", "Save"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddReminderDialog = false }) { Text(tr(isZh, "取消", "Cancel")) }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

private fun formatMinutes(minutes: Int): String {
    val h = (minutes / 60) % 24
    val m = minutes % 60
    return "%02d:%02d".format(h, m)
}
