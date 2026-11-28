package com.example.ui.screens.cloud

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.AppContainer
import com.example.data.cloud.CloudBindingConfig
import com.example.data.cloud.CloudProvider
import com.example.data.cloud.DnsStopPolicy
import com.example.data.cloud.PipelineDirection
import com.example.data.cloud.PipelineStep
import com.example.data.cloud.ResultSummary
import com.example.data.cloud.StepStatus
import com.example.data.cloud.StopMode
import com.example.data.model.PanelProfile
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import com.example.ui.theme.JetBrainsMonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val StepGreen = Color(0xFF52C41A)
private val StepRed = Color(0xFFF5222D)
private val StepGray = Color(0xFF8C8C8C)
private val StepYellow = Color(0xFFFAAD14)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudPipelineSheet(
    container: AppContainer,
    panel: PanelProfile,
    binding: CloudBindingConfig,
    initialDirection: PipelineDirection,
    onDismiss: () -> Unit,
    onCompletedRefresh: () -> Unit
) {
    val isZh = LocalIsZh.current
    val uiState by container.cloudOrchestrator.pipelineState.collectAsStateWithLifecycle()

    var timeoutMinutes by remember { mutableIntStateOf(5) }
    var stopMode by remember {
        mutableStateOf(
            if (binding.provider == CloudProvider.AWS) StopMode.KEEP_CHARGING else StopMode.SAVE_COST
        )
    }

    val isActiveForThisPanel = uiState.panelId == panel.id && uiState.steps.isNotEmpty()

    ModalBottomSheet(
        onDismissRequest = {
            if (!uiState.isRunning) {
                onDismiss()
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text(
                            text = if (initialDirection == PipelineDirection.START) {
                                tr(isZh, "云服务器启动编排", "Cloud Start Pipeline")
                            } else {
                                tr(isZh, "云服务器停止编排", "Cloud Stop Pipeline")
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${if (isZh) binding.provider.displayNameZh else binding.provider.displayNameEn} · ${binding.instanceId}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (!uiState.isRunning && isActiveForThisPanel) {
                    TextButton(onClick = {
                        container.cloudOrchestrator.resetPipeline()
                    }) {
                        Text(tr(isZh, "重置", "Reset"))
                    }
                }
            }

            if (!isActiveForThisPanel) {
                if (initialDirection == PipelineDirection.START) {
                    Text(
                        tr(isZh, "等待 Running 超时阈值", "Wait-for-Running Timeout"),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(3, 5, 10).forEach { min ->
                            FilterChip(
                                selected = timeoutMinutes == min,
                                onClick = { timeoutMinutes = min },
                                label = { Text("${min}m") }
                            )
                        }
                    }
                    Button(
                        onClick = {
                            container.cloudOrchestrator.startPipeline(panel, binding, timeoutMinutes, isZh)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("launch_cloud_start_pipeline")
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(tr(isZh, "开始执行 7 步启动流水线", "Run 7-Step Start Pipeline"))
                    }
                } else {
                    Text(tr(isZh, "选择云主机停机模式", "Select Cloud Stop Mode"), style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val awsLocked = binding.provider == CloudProvider.AWS
                        FilterChip(
                            selected = stopMode == StopMode.SAVE_COST,
                            enabled = !awsLocked,
                            onClick = { stopMode = StopMode.SAVE_COST },
                            label = { Text(tr(isZh, "节省停机 (停止计费)", "Save-Cost Stop")) }
                        )
                        FilterChip(
                            selected = stopMode == StopMode.KEEP_CHARGING,
                            onClick = { stopMode = StopMode.KEEP_CHARGING },
                            label = { Text(tr(isZh, "普通停机 (保留计费)", "Keep-Charging")) }
                        )
                    }
                    if (binding.provider == CloudProvider.AWS) {
                        Text(
                            text = tr(
                                isZh,
                                "提示：AWS EC2 无节省停机模式，停机后按实际停止状态不再收实例算力费，但 EBS 卷仍持续计费。",
                                "Note: AWS EC2 has no save-cost mode; instance compute pauses on stop while EBS volumes continue billing."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = StepYellow
                        )
                    } else if (stopMode == StopMode.SAVE_COST && binding.hasEip) {
                        Text(
                            text = tr(
                                isZh,
                                "已启用节省停机，但检测到 EIP 绑定，公网 IP 将保留。",
                                "Save-cost stop enabled, EIP detected — public IP will be retained."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = StepGreen
                        )
                    }
                    Button(
                        onClick = {
                            container.cloudOrchestrator.stopPipeline(panel, binding, stopMode, isZh)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StepRed),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("launch_cloud_stop_pipeline")
                    ) {
                        Icon(Icons.Outlined.Stop, contentDescription = null, tint = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Text(tr(isZh, "开始执行 4 步停止流水线", "Run 4-Step Stop Pipeline"), color = Color.White)
                    }
                }
            } else {
                uiState.dnsTipMessage?.let { tip ->
                    Surface(
                        color = StepGreen.copy(alpha = 0.14f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = tip,
                            style = MaterialTheme.typography.bodySmall,
                            color = StepGreen,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(uiState.steps, key = { _, s -> s.id }) { _, step ->
                        PipelineStepCard(
                            step = step,
                            isZh = isZh,
                            onRetry = { container.cloudOrchestrator.retryFailedStep() },
                            onSkip = { container.cloudOrchestrator.skipFailedStep() }
                        )
                    }

                    uiState.resultSummary?.let { summary ->
                        item(key = "result_comparison_card") {
                            CloudResultComparisonCard(
                                summary = summary,
                                isZh = isZh,
                                onDone = {
                                    onCompletedRefresh()
                                    onDismiss()
                                }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    // Save-cost stop without EIP: prompt user for Cloudflare DNS action (防错补丁 3)
    if (uiState.pendingDnsDecision && isActiveForThisPanel) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(tr(isZh, "节省停机 DNS 处理策略", "Save-Cost DNS Policy")) },
            text = {
                Text(
                    tr(
                        isZh,
                        "节省停机将释放公网 IP。请选择 DNS 处理策略：\n1. 删除 A 记录（推荐，下次启动时自动重建）\n2. 保留记录（可能指向旧 IP）",
                        "Save-cost stop will release the dynamic public IP. Choose DNS handling:\n1. Delete A record (recommended; recreated on next start)\n2. Keep record (may point to stale IP)"
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = { container.cloudOrchestrator.resolveDnsStopChoice(DnsStopPolicy.DNS_DELETE) },
                    modifier = Modifier.testTag("dns_decision_delete")
                ) {
                    Text(tr(isZh, "1. 删除 A 记录（推荐）", "1. Delete A Record"))
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { container.cloudOrchestrator.resolveDnsStopChoice(DnsStopPolicy.DNS_KEEP) },
                    modifier = Modifier.testTag("dns_decision_keep")
                ) {
                    Text(tr(isZh, "2. 保留记录", "2. Keep Record"))
                }
            }
        )
    }

    // Step 7: Base URL Old vs New confirmation dialog
    uiState.pendingBaseUrlSwitch?.let { pending ->
        if (isActiveForThisPanel) {
            AlertDialog(
                onDismissRequest = { container.cloudOrchestrator.resolveBaseUrlSwitch(false) },
                title = { Text(tr(isZh, "更新面板连接地址？", "Update Panel Base URL?")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tr(isZh, "检测到云服务器公网 IP 已变更，是否同步更新当前面板地址？", "Cloud public IP changed. Update panel Base URL to match?"))
                        Text("Old: ${pending.oldUrl}", fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.bodySmall)
                        Text("New: ${pending.newUrl}", fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.bodySmall, color = StepGreen)
                    }
                },
                confirmButton = {
                    Button(onClick = { container.cloudOrchestrator.resolveBaseUrlSwitch(true) }) {
                        Text(tr(isZh, "确认切换", "Switch URL"))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { container.cloudOrchestrator.resolveBaseUrlSwitch(false) }) {
                        Text(tr(isZh, "跳过", "Skip"))
                    }
                }
            )
        }
    }
}

@Composable
private fun PipelineStepCard(
    step: PipelineStep,
    isZh: Boolean,
    onRetry: () -> Unit,
    onSkip: () -> Unit
) {
    val (accent, statusLabel, icon) = when (step.status) {
        StepStatus.WAITING -> Triple(StepGray, tr(isZh, "等待", "Waiting"), Icons.Outlined.HourglassEmpty)
        StepStatus.RUNNING -> Triple(MaterialTheme.colorScheme.primary, tr(isZh, "进行中", "Running"), Icons.Outlined.Sync)
        StepStatus.SUCCESS -> Triple(StepGreen, tr(isZh, "成功", "Success"), Icons.Filled.CheckCircle)
        StepStatus.FAILED -> Triple(StepRed, tr(isZh, "失败", "Failed"), Icons.Outlined.ErrorOutline)
        StepStatus.SKIPPED -> Triple(StepGray, tr(isZh, "跳过", "Skipped"), Icons.Outlined.SkipNext)
    }

    val spinAngle = if (step.status == StepStatus.RUNNING) {
        val transition = rememberInfiniteTransition(label = "step_spin")
        val a by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
            label = "angle"
        )
        a
    } else 0f

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (step.status == StepStatus.FAILED) StepRed.copy(alpha = 0.08f)
            else MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pipeline_step_${step.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = statusLabel,
                        tint = accent,
                        modifier = Modifier
                            .size(18.dp)
                            .then(if (step.status == StepStatus.RUNNING) Modifier.rotate(spinAngle) else Modifier)
                    )
                    Text(
                        text = step.stepName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (!step.errorMsg.isNullOrBlank()) {
                Text(
                    text = step.errorMsg,
                    style = MaterialTheme.typography.bodySmall,
                    color = StepRed
                )
            }

            if (step.status == StepStatus.FAILED) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onRetry,
                        modifier = Modifier.testTag("step_retry_${step.id}")
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr(isZh, "重试", "Retry"))
                    }
                    if (step.isOptional) {
                        OutlinedButton(
                            onClick = onSkip,
                            modifier = Modifier.testTag("step_skip_${step.id}")
                        ) {
                            Icon(Icons.Outlined.SkipNext, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(tr(isZh, "跳过", "Skip"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CloudResultComparisonCard(
    summary: ResultSummary,
    isZh: Boolean,
    onDone: () -> Unit
) {
    val isFailed = summary.failedStepName != null
    val durationSec = ((summary.finishedAt - summary.startedAt) / 1000L).coerceAtLeast(0L)
    val durationText = if (durationSec >= 60) "${durationSec / 60}m ${durationSec % 60}s" else "${durationSec}s"
    val timeText = remember(summary.finishedAt) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(summary.finishedAt))
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isFailed) StepRed.copy(alpha = 0.1f) else StepGreen.copy(alpha = 0.08f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cloud_result_comparison_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (isFailed) {
                    tr(isZh, "编排执行中断", "Pipeline Interrupted")
                } else {
                    tr(isZh, "编排执行结果对比", "Orchestration Result Summary")
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (isFailed) StepRed else StepGreen
            )

            // 4-Column Comparison Matrix: Old IP | New IP | Cloudflare Record | Actual DoH
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ComparisonColumn(
                    label = tr(isZh, "旧 IP", "Old IP"),
                    value = summary.oldIp,
                    modifier = Modifier.weight(1f)
                )
                ComparisonColumn(
                    label = tr(isZh, "新 IP", "New IP"),
                    value = summary.newIp,
                    modifier = Modifier.weight(1f)
                )
                ComparisonColumn(
                    label = tr(isZh, "CF 记录", "CF Record"),
                    value = summary.cfRecordIp,
                    modifier = Modifier.weight(1f)
                )
                ComparisonColumn(
                    label = tr(isZh, "实际解析", "DNS DoH"),
                    value = "${summary.actualResolvedIp} ${if (summary.dnsVerified) "✓" else "✗"}",
                    valueColor = if (summary.dnsVerified) StepGreen else StepRed,
                    modifier = Modifier.weight(1f)
                )
            }

            if (summary.skippedStepNames.isNotEmpty()) {
                Text(
                    text = "${tr(isZh, "已跳过步骤", "Skipped steps")}: ${summary.skippedStepNames.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (summary.failedStepName != null) {
                Text(
                    text = "${tr(isZh, "失败步骤", "Failed step")}: ${summary.failedStepName} — ${summary.errorMessage.orEmpty()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = StepRed
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tr(
                        isZh,
                        "最后更新 $timeText · 耗时 $durationText · ${if (summary.dnsVerified) "DNS 验证通过" else "DNS 未匹配/跳过"}",
                        "Updated $timeText · Duration $durationText · ${if (summary.dnsVerified) "DNS verified" else "DNS skipped/pending"}"
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDone) {
                    Text(tr(isZh, "完成", "Done"))
                }
            }
        }
    }
}

@Composable
private fun ComparisonColumn(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
        shape = MaterialTheme.shapes.small,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFamily,
                color = valueColor,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2
            )
        }
    }
}
