package com.example.ui.screens.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.example.AppContainer
import com.example.data.model.DiagnosticError
import com.example.data.model.DockerContainerItem
import com.example.data.model.DockerImageItem
import com.example.data.model.DockerNetworkItem
import com.example.data.model.PanelProfile
import com.example.data.repository.McsmResult
import com.example.ui.components.DiagnosticErrorCard
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ShimmerSkeletonBox
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusRunning
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DockerScreen(
    container: AppContainer,
    panel: PanelProfile?,
    daemonId: String,
    nodeName: String,
    onBack: () -> Unit
) {
    val isZh = LocalIsZh.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var images by remember { mutableStateOf<List<DockerImageItem>>(emptyList()) }
    var containers by remember { mutableStateOf<List<DockerContainerItem>>(emptyList()) }
    var networks by remember { mutableStateOf<List<DockerNetworkItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<DiagnosticError?>(null) }

    fun loadTab() {
        val p = panel ?: return
        scope.launch {
            isLoading = true
            error = null
            when (selectedTab) {
                0 -> when (val res = container.panelRepository.fetchDockerImages(p, daemonId)) {
                    is McsmResult.Success -> images = res.data
                    is McsmResult.Failure -> error = res.error
                }
                1 -> when (val res = container.panelRepository.fetchDockerContainers(p, daemonId)) {
                    is McsmResult.Success -> containers = res.data
                    is McsmResult.Failure -> error = res.error
                }
                2 -> when (val res = container.panelRepository.fetchDockerNetworks(p, daemonId)) {
                    is McsmResult.Success -> networks = res.data
                    is McsmResult.Failure -> error = res.error
                }
            }
            isLoading = false
        }
    }

    LaunchedEffect(panel?.id, daemonId, selectedTab) {
        if (panel != null) loadTab()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = tr(isZh, "返回", "Back"))
                    }
                },
                title = {
                    Column {
                        Text("Docker · $nodeName", style = MaterialTheme.typography.titleMedium)
                        Text(daemonId.take(12), style = MaterialTheme.typography.bodySmall, fontFamily = JetBrainsMonoFamily)
                    }
                },
                actions = {
                    IconButton(onClick = { loadTab() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = tr(isZh, "刷新", "Refresh"))
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            SecondaryTabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text(tr(isZh, "镜像", "Images")) })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text(tr(isZh, "容器", "Containers")) })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text(tr(isZh, "网络", "Networks")) })
            }

            error?.let { err ->
                Box(modifier = Modifier.padding(16.dp)) {
                    DiagnosticErrorCard(error = err, onRetry = { loadTab() })
                }
            }

            PullToRefreshBox(
                isRefreshing = isLoading,
                onRefresh = { loadTab() },
                modifier = Modifier.weight(1f)
            ) {
                if (isLoading) {
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(4) { ShimmerSkeletonBox(height = 72.dp) }
                    }
                } else {
                    when (selectedTab) {
                        0 -> if (images.isEmpty()) {
                            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                                EmptyStatePanel(
                                    icon = Icons.Outlined.Layers,
                                    title = tr(isZh, "暂无 Docker 镜像", "No Docker Images"),
                                    subtitle = tr(isZh, "该节点可能未安装 Docker 或暂无本地镜像", "Docker may not be running on this daemon or has no images.")
                                )
                            }
                        } else {
                            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(images, key = { it.id }) { img ->
                                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(img.repoTags.joinToString(", "), style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                "ID ${img.id} · ${img.sizeBytes / (1024 * 1024)} MB",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = JetBrainsMonoFamily,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        1 -> if (containers.isEmpty()) {
                            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                                EmptyStatePanel(
                                    icon = Icons.Outlined.Layers,
                                    title = tr(isZh, "暂无 Docker 容器", "No Docker Containers"),
                                    subtitle = tr(isZh, "当前节点没有活跃或历史容器", "No containers reported by this node.")
                                )
                            }
                        } else {
                            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(containers, key = { it.id }) { ct ->
                                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text(ct.names.joinToString(", "), style = MaterialTheme.typography.titleSmall)
                                                Text(
                                                    "${ct.image} · ${ct.status}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontFamily = JetBrainsMonoFamily,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                if (ct.ports.isNotBlank()) {
                                                    Text("Ports: ${ct.ports}", style = MaterialTheme.typography.bodySmall, fontFamily = JetBrainsMonoFamily)
                                                }
                                            }
                                            Surface(
                                                color = if (ct.state.equals("running", true)) StatusRunning.copy(alpha = 0.2f)
                                                else MaterialTheme.colorScheme.surfaceVariant,
                                                shape = MaterialTheme.shapes.small
                                            ) {
                                                Text(ct.state, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        2 -> if (networks.isEmpty()) {
                            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                                EmptyStatePanel(
                                    icon = Icons.Outlined.Layers,
                                    title = tr(isZh, "暂无 Docker 网络", "No Docker Networks"),
                                    subtitle = tr(isZh, "当前节点没有返回 Docker 网络列表", "No networks reported by this node.")
                                )
                            }
                        } else {
                            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(networks, key = { it.id }) { net ->
                                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(net.name, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                "${net.driver} · ${net.scope} ${if (net.subnet.isNotBlank()) "· ${net.subnet}" else ""}",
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
                }
            }
        }
    }
}
