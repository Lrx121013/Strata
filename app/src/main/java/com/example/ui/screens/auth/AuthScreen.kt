package com.example.ui.screens.auth

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.AppContainer
import com.example.data.model.AuthType
import com.example.data.model.ConnectionTestResult
import com.example.data.model.DiagnosticError
import com.example.data.model.PanelProfile
import com.example.data.model.PanelSecrets
import com.example.data.model.TlsTrustMode
import com.example.data.remote.SessionTrustRegistry
import com.example.data.remote.TlsFactoryProvider
import com.example.ui.components.DiagnosticErrorCard
import com.example.ui.components.FlagSecureEffect
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusRunning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthScreen(
    container: AppContainer,
    editPanelId: String?,
    canNavigateBack: Boolean,
    onBack: () -> Unit,
    onAuthenticated: () -> Unit
) {
    FlagSecureEffect(enabled = true)

    val isZh = LocalIsZh.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val draftId = remember(editPanelId) { editPanelId ?: UUID.randomUUID().toString() }
    var panelName by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var authTabIndex by remember { mutableIntStateOf(0) } // 0 = API Key, 1 = Password
    var apiKey by remember { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var legacyQueryAuth by remember { mutableStateOf(false) }
    var tlsMode by remember { mutableStateOf(TlsTrustMode.SYSTEM) }
    var customCaPem by remember { mutableStateOf<String?>(null) }
    var certPinSha256 by remember { mutableStateOf("") }
    var showTrustOnceRiskDialog by remember { mutableStateOf<String?>(null) }

    var isTesting by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<ConnectionTestResult?>(null) }

    LaunchedEffect(editPanelId) {
        if (editPanelId != null) {
            val existing = container.panelRepository.getPanelById(editPanelId)
            val secrets = container.panelRepository.getPanelSecrets(editPanelId)
            if (existing != null) {
                panelName = existing.name
                baseUrl = existing.baseUrl
                authTabIndex = if (existing.authType == AuthType.API_KEY) 0 else 1
                legacyQueryAuth = existing.legacyQueryAuthMode
                tlsMode = existing.tlsMode
                customCaPem = existing.customCaPem
                certPinSha256 = existing.certPinSha256.orEmpty()
                apiKey = secrets.apiKey
                username = secrets.username
                password = secrets.password
            }
        }
    }

    val caPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val pem = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (!pem.isNullOrBlank()) {
                customCaPem = pem
                tlsMode = TlsTrustMode.CUSTOM_CA
                testResult = null
            }
        }
    }

    fun buildDraftProfile(): PanelProfile = PanelProfile(
        id = draftId,
        name = panelName.trim().ifBlank {
            baseUrl.trim().removePrefix("https://").removePrefix("http://").substringBefore("/").ifBlank { "Panel" }
        },
        baseUrl = baseUrl.trim(),
        authType = if (authTabIndex == 0) AuthType.API_KEY else AuthType.USERNAME_PASSWORD,
        legacyQueryAuthMode = legacyQueryAuth,
        tlsMode = tlsMode,
        customCaPem = customCaPem,
        certPinSha256 = certPinSha256.trim().takeIf { it.isNotBlank() }
    )

    fun buildDraftSecrets(): PanelSecrets = PanelSecrets(
        apiKey = apiKey.trim(),
        username = username.trim(),
        password = password
    )

    fun runConnectionTest() {
        scope.launch {
            isTesting = true
            testResult = null
            val res = container.panelRepository.testConnection(buildDraftProfile(), buildDraftSecrets())
            testResult = res
            isTesting = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (editPanelId != null) tr(isZh, "编辑面板连接", "Edit Panel Connection")
                        else tr(isZh, "连接 MCSManager 面板", "Connect MCSManager Panel")
                    )
                },
                navigationIcon = {
                    if (canNavigateBack) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr(isZh, "返回", "Back"))
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 600.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Brand Banner
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                        Column {
                            Text("Strata for MCSManager", style = MaterialTheme.typography.titleLarge)
                            Text(
                                tr(isZh, "MCSManager 面板控制台 · Keystore 硬件加密存储", "MCSManager Operations Console · Hardware Keystore"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = panelName,
                    onValueChange = { panelName = it },
                    label = { Text(tr(isZh, "面板备注名称（可选）", "Panel Label (Optional)")) },
                    placeholder = { Text("Production MC Cluster") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("panel_name_input")
                )

                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = {
                        baseUrl = it
                        testResult = null
                    },
                    label = { Text(tr(isZh, "面板地址 (支持 http/https 与反代子路径)", "Panel URL (http/https & proxy subpath)")) },
                    placeholder = { Text("https://panel.example.com/mcsm/") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("panel_url_input")
                )

                SecondaryTabRow(selectedTabIndex = authTabIndex) {
                    Tab(
                        selected = authTabIndex == 0,
                        onClick = {
                            authTabIndex = 0
                            testResult = null
                        },
                        text = { Text("API Key") }
                    )
                    Tab(
                        selected = authTabIndex == 1,
                        onClick = {
                            authTabIndex = 1
                            testResult = null
                        },
                        text = { Text(tr(isZh, "账号密码", "Credentials")) }
                    )
                }

                if (authTabIndex == 0) {
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = {
                            apiKey = it
                            testResult = null
                        },
                        label = { Text("API Key") },
                        singleLine = true,
                        visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            Row {
                                IconButton(onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val clip = cm?.primaryClip?.getItemAt(0)?.text?.toString()
                                    if (!clip.isNullOrBlank()) {
                                        apiKey = clip.trim()
                                        testResult = null
                                    }
                                }) {
                                    Icon(Icons.Outlined.ContentPaste, contentDescription = tr(isZh, "粘贴", "Paste"))
                                }
                                IconButton(onClick = { showApiKey = !showApiKey }) {
                                    Icon(
                                        if (showApiKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = tr(isZh, "切换可见性", "Toggle visibility")
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("api_key_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                tr(isZh, "旧版/反代兼容模式 (?apikey=)", "Legacy / Proxy Mode (?apikey=)"),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                tr(
                                    isZh,
                                    "默认仅发 Bearer 请求头；仅当面板或反代拦截 Bearer 时开启",
                                    "Uses Authorization: Bearer by default; enable only if needed"
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = legacyQueryAuth,
                            onCheckedChange = {
                                legacyQueryAuth = it
                                testResult = null
                            }
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = username,
                        onValueChange = {
                            username = it
                            testResult = null
                        },
                        label = { Text(tr(isZh, "用户名", "Username")) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("username_input")
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            testResult = null
                        },
                        label = { Text(tr(isZh, "密码", "Password")) },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = null
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("password_input")
                    )
                }

                // TLS & Certificate Policy
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Outlined.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                tr(isZh, "TLS 证书策略 (HTTP 与 WSS 共用)", "TLS Certificate Policy (HTTP & WSS)"),
                                style = MaterialTheme.typography.titleSmall
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = tlsMode == TlsTrustMode.SYSTEM,
                                onClick = {
                                    tlsMode = TlsTrustMode.SYSTEM
                                    testResult = null
                                },
                                label = { Text(tr(isZh, "系统信任链", "System")) }
                            )
                            FilterChip(
                                selected = tlsMode == TlsTrustMode.CUSTOM_CA,
                                onClick = {
                                    tlsMode = TlsTrustMode.CUSTOM_CA
                                    testResult = null
                                },
                                label = { Text(tr(isZh, "自定义 CA", "Custom CA")) }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val pinningActive = tlsMode == TlsTrustMode.PINNING
                            FilterChip(
                                selected = tlsMode == TlsTrustMode.TRUST_ONCE,
                                enabled = !pinningActive,
                                onClick = {
                                    scope.launch {
                                        val pin = withContext(Dispatchers.IO) {
                                            TlsFactoryProvider.inspectServerCertPin(baseUrl.trim()).getOrNull()
                                        }
                                        showTrustOnceRiskDialog = pin ?: "UNKNOWN"
                                    }
                                },
                                label = {
                                    Text(
                                        if (pinningActive) tr(isZh, "仅本次信任(与Pin互斥)", "Trust Once (Locked)")
                                        else tr(isZh, "仅本次会话信任", "Trust Once")
                                    )
                                }
                            )
                            FilterChip(
                                selected = tlsMode == TlsTrustMode.PINNING,
                                onClick = {
                                    // Mutually exclusive with TRUST_ONCE: revokes any session trust
                                    SessionTrustRegistry.revoke(draftId)
                                    tlsMode = TlsTrustMode.PINNING
                                    testResult = null
                                },
                                label = { Text(tr(isZh, "证书固定 (Pinning)", "Cert Pinning")) }
                            )
                        }

                        AnimatedVisibility(visible = tlsMode == TlsTrustMode.CUSTOM_CA) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(onClick = { caPickerLauncher.launch(arrayOf("*/*")) }) {
                                    Icon(Icons.Outlined.FileOpen, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (customCaPem.isNullOrBlank()) tr(isZh, "导入 PEM/CRT 证书", "Import PEM/CRT")
                                        else tr(isZh, "已载入 CA 证书 (点击替换)", "CA Loaded (Replace)")
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(visible = tlsMode == TlsTrustMode.PINNING) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = certPinSha256,
                                    onValueChange = {
                                        certPinSha256 = it
                                        testResult = null
                                    },
                                    label = { Text("SHA-256 Pin (sha256/...)") },
                                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                TextButton(onClick = {
                                    scope.launch {
                                        val pin = withContext(Dispatchers.IO) {
                                            TlsFactoryProvider.inspectServerCertPin(baseUrl.trim()).getOrNull()
                                        }
                                        if (pin != null) certPinSha256 = pin
                                    }
                                }) {
                                    Icon(Icons.Outlined.Key, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr(isZh, "读取当前服务器证书指纹", "Fetch Server Cert Pin"))
                                }
                            }
                        }
                    }
                }

                // Test Connection Result
                testResult?.let { res ->
                    if (res.success) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = StatusRunning.copy(alpha = 0.14f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = StatusRunning)
                                Column {
                                    Text(
                                        tr(isZh, "连接验证通过", "Connection Verified"),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = StatusRunning
                                    )
                                    Text(
                                        "Panel ${res.panelVersionLabel} · ${res.userRole.name} (${res.username}) · ${res.latencyMs}ms",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = JetBrainsMonoFamily
                                    )
                                }
                            }
                        }
                    } else if (res.error != null) {
                        val err = res.error
                        val extraAction = when {
                            err is DiagnosticError.TlsCertError && res.serverCertSha256 != null ->
                                tr(isZh, "仅本次会话信任", "Trust Once") to {
                                    showTrustOnceRiskDialog = res.serverCertSha256
                                }
                            err is DiagnosticError.PinMismatchError ->
                                tr(isZh, "关闭 Pinning 并重试", "Disable Pinning") to {
                                    tlsMode = TlsTrustMode.SYSTEM
                                    certPinSha256 = ""
                                    testResult = null
                                }
                            else -> null
                        }
                        DiagnosticErrorCard(
                            error = err,
                            onRetry = { runConnectionTest() },
                            extraActionLabel = extraAction?.first,
                            onExtraAction = extraAction?.second
                        )
                    }
                }

                // Action Buttons
                val hasInput = baseUrl.isNotBlank() &&
                    ((authTabIndex == 0 && apiKey.isNotBlank()) ||
                        (authTabIndex == 1 && username.isNotBlank() && password.isNotBlank()))

                OutlinedButton(
                    onClick = { runConnectionTest() },
                    enabled = hasInput && !isTesting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("test_connection_button")
                ) {
                    if (isTesting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(tr(isZh, "测试连接", "Test Connection"))
                }

                Button(
                    onClick = {
                        val verified = testResult ?: return@Button
                        if (!verified.success) return@Button
                        scope.launch {
                            val finalProfile = buildDraftProfile().copy(
                                detectedPanelVersion = verified.panelVersion,
                                detectedVersionLabel = verified.panelVersionLabel,
                                userRole = verified.userRole,
                                username = verified.username,
                                userUuid = verified.userUuid,
                                lastLatencyMs = verified.latencyMs
                            )
                            container.panelRepository.savePanelAndActivate(finalProfile, buildDraftSecrets())
                            onAuthenticated()
                        }
                    },
                    enabled = testResult?.success == true && !isTesting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("save_enter_button")
                ) {
                    Text(tr(isZh, "保存并进入", "Save & Enter"))
                }
            }
        }
    }

    showTrustOnceRiskDialog?.let { fingerprint ->
        AlertDialog(
            onDismissRequest = { showTrustOnceRiskDialog = null },
            title = { Text(tr(isZh, "仅本次会话信任自签证书？", "Trust Certificate for This Session Only?")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr(
                            isZh,
                            "自签证书无法通过系统 CA 校验，存在中间人监听风险。该临时信任仅保存在内存中，App 重启后自动失效。",
                            "Self-signed certificates bypass system CA verification. This temporary trust stays in memory only and expires when Strata restarts."
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Fingerprint: $fingerprint",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFamily
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    SessionTrustRegistry.grantForSession(draftId, fingerprint)
                    tlsMode = TlsTrustMode.TRUST_ONCE
                    showTrustOnceRiskDialog = null
                    runConnectionTest()
                }) {
                    Text(tr(isZh, "确认风险并本次信任", "Accept Risk & Trust Once"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showTrustOnceRiskDialog = null }) {
                    Text(tr(isZh, "取消", "Cancel"))
                }
            }
        )
    }
}
