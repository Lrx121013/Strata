package com.example.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import com.example.ui.theme.JetBrainsMonoFamily

private const val APACHE_2_LICENSE_NOTICE = """
MCSManager (https://github.com/MCSManager/MCSManager)
Copyright MCSManager Contributors

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
"""

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val isZh = LocalIsZh.current
    val uriHandler = LocalUriHandler.current

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = tr(isZh, "返回", "Back"))
                    }
                },
                title = { Text(tr(isZh, "关于 Strata", "About Strata")) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Strata for MCSManager", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "MCSManager 面板控制台",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("Developer: Lrx (Lrxstudio)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            tr(
                                isZh,
                                "原生 Jetpack Compose + Socket.IO + Xterm.js 客户端，仅直连您自主配置的 MCSManager Panel 与 Daemon 节点。",
                                "Native Jetpack Compose + Socket.IO + Xterm.js client connecting directly to your self-hosted MCSManager Panel and Daemon nodes."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr(isZh, "隐私与安全架构说明", "Privacy & Security"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            tr(
                                isZh,
                                "• 所有 API Key、密码与会话 Cookie 均使用 Android Keystore 硬件加密（EncryptedSharedPreferences），并排除系统自动云备份。\n• 网络日志与错误诊断会对认证凭据进行脱敏处理。\n• 终端默认启用 FLAG_SECURE 防截屏，文件导入导出全部走系统 SAF 零权限选择器。",
                                "• API keys, passwords, and cookies are encrypted locally with Android Keystore and excluded from cloud backup.\n• HTTP logs and error messages redact secrets automatically.\n• Terminal enables FLAG_SECURE by default and file transfers use zero-permission SAF."
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr(isZh, "开源项目与协议归属", "Upstream Open Source & License"), style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(onClick = { uriHandler.openUri("https://github.com/MCSManager/MCSManager") }) {
                            Icon(Icons.Outlined.OpenInBrowser, null)
                            Spacer(Modifier.padding(4.dp))
                            Text("MCSManager GitHub")
                        }
                        Text(
                            text = APACHE_2_LICENSE_NOTICE.trim(),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
