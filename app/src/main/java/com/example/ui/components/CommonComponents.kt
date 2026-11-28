package com.example.ui.components

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.cloud.CloudInstanceState
import com.example.data.model.DiagnosticError
import com.example.data.model.InstanceStatus
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusOffline
import com.example.ui.theme.StatusOfflineContainer
import com.example.ui.theme.StatusRunning
import com.example.ui.theme.StatusRunningContainer
import com.example.ui.theme.StatusStopped
import com.example.ui.theme.StatusStoppedContainer
import com.example.ui.theme.StatusTransitional
import com.example.ui.theme.StatusTransitionalContainer

@Composable
fun FlagSecureEffect(enabled: Boolean) {
    val context = LocalContext.current
    DisposableEffect(enabled) {
        val window = (context as? Activity)?.window
        if (enabled) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

enum class InstanceUiStatus {
    RUNNING,
    BUSY,
    STOPPED
}

fun mapInstanceStatus(numericStatus: Int?): InstanceUiStatus = when (numericStatus) {
    3 -> InstanceUiStatus.RUNNING
    1, 2, -1 -> InstanceUiStatus.BUSY
    0 -> InstanceUiStatus.STOPPED
    else -> InstanceUiStatus.STOPPED
}

fun mapInstanceStatus(status: InstanceStatus): InstanceUiStatus = mapInstanceStatus(status.code)

fun mapCloudStateToUiStatus(state: CloudInstanceState): InstanceUiStatus = when (state) {
    CloudInstanceState.RUNNING -> InstanceUiStatus.RUNNING
    CloudInstanceState.BUSY -> InstanceUiStatus.BUSY
    CloudInstanceState.STOPPED, CloudInstanceState.UNKNOWN -> InstanceUiStatus.STOPPED
}

private val McsmBadgeGreen = Color(0xFF52C41A)
private val McsmBadgeRed = Color(0xFFF5222D)
private val McsmBadgeGray = Color(0xFF8C8C8C)

@Composable
fun InstanceStatusBadge(status: InstanceStatus, modifier: Modifier = Modifier) {
    InstanceStatusBadge(uiStatus = mapInstanceStatus(status), modifier = modifier)
}

@Composable
fun InstanceStatusBadge(numericStatus: Int, modifier: Modifier = Modifier) {
    InstanceStatusBadge(uiStatus = mapInstanceStatus(numericStatus), modifier = modifier)
}

@Composable
fun InstanceStatusBadge(uiStatus: InstanceUiStatus, modifier: Modifier = Modifier) {
    val isZh = LocalIsZh.current
    val (label, fgColor, icon) = when (uiStatus) {
        InstanceUiStatus.RUNNING -> Triple(tr(isZh, "运行中", "Running"), McsmBadgeGreen, Icons.Filled.CheckCircle)
        InstanceUiStatus.BUSY -> Triple(tr(isZh, "忙碌中", "Busy"), McsmBadgeRed, Icons.Outlined.Sync)
        InstanceUiStatus.STOPPED -> Triple(tr(isZh, "已停止", "Stopped"), McsmBadgeGray, Icons.Outlined.Info)
    }

    val spinAngle = if (uiStatus == InstanceUiStatus.BUSY) {
        val transition = rememberInfiniteTransition(label = "status_busy_spin")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "busy_rotation"
        )
        angle
    } else {
        0f
    }

    Surface(
        color = fgColor.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp),
        modifier = modifier.semantics { contentDescription = label }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier
                    .size(14.dp)
                    .then(if (uiStatus == InstanceUiStatus.BUSY) Modifier.rotate(spinAngle) else Modifier)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = fgColor,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun ShimmerSkeletonBox(
    modifier: Modifier = Modifier,
    height: Dp = 84.dp
) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val shift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1000f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shift"
    )
    val base = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
    val highlight = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(MaterialTheme.shapes.medium)
            .background(
                Brush.linearGradient(
                    colors = listOf(base, highlight, base),
                    start = Offset(shift - 300f, 0f),
                    end = Offset(shift, 180f)
                )
            )
    )
}

@Composable
fun EmptyStatePanel(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun DiagnosticErrorCard(
    error: DiagnosticError,
    onRetry: (() -> Unit)? = null,
    extraActionLabel: String? = null,
    onExtraAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isZh = LocalIsZh.current
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = error.code,
                    tint = MaterialTheme.colorScheme.error
                )
                Text(
                    text = error.code,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFamily,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Text(
                text = error.localized(isZh),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (onRetry != null || (extraActionLabel != null && onExtraAction != null)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onRetry != null) {
                        TextButton(onClick = onRetry) {
                            Text(tr(isZh, "重试", "Retry"))
                        }
                    }
                    if (extraActionLabel != null && onExtraAction != null) {
                        OutlinedButton(onClick = onExtraAction) {
                            Text(extraActionLabel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DangerConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val isZh = LocalIsZh.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = StatusStopped
            )
        },
        title = { Text(title) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = StatusStopped),
                modifier = Modifier.testTag("danger_confirm_button")
            ) {
                Text(confirmLabel, color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr(isZh, "取消", "Cancel"))
            }
        }
    )
}

@Composable
fun ResourceRingGauge(
    label: String,
    percent: Float,
    accentColor: Color,
    detailText: String,
    modifier: Modifier = Modifier
) {
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(76.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidth = 8.dp.toPx()
                val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
                drawArc(
                    color = trackColor,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
                drawArc(
                    color = accentColor,
                    startAngle = 135f,
                    sweepAngle = 270f * (percent.coerceIn(0f, 100f) / 100f),
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
            }
            Text(
                text = "${percent.toInt()}%",
                style = MaterialTheme.typography.titleSmall,
                fontFamily = JetBrainsMonoFamily
            )
        }
        Text(text = label, style = MaterialTheme.typography.labelMedium)
        Text(
            text = detailText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
fun TelemetrySparkline(
    values: List<Float>,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    val fillBrush = Brush.verticalGradient(
        colors = listOf(lineColor.copy(alpha = 0.25f), Color.Transparent)
    )
    Canvas(modifier = modifier) {
        if (values.size < 2) return@Canvas
        val w = size.width
        val h = size.height
        val stepX = w / (values.size - 1).coerceAtLeast(1)
        val linePath = Path()
        val fillPath = Path()
        values.forEachIndexed { index, raw ->
            val x = index * stepX
            val y = h - (raw.coerceIn(0f, 100f) / 100f) * h
            if (index == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(w, h)
        fillPath.close()
        drawPath(path = fillPath, brush = fillBrush)
        drawPath(path = linePath, color = lineColor, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
fun BiometricLockScreen(
    onRequestUnlock: () -> Unit,
    errorText: String? = null
) {
    val isZh = LocalIsZh.current
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(72.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = tr(isZh, "Strata 已锁定", "Strata is Locked"),
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = tr(isZh, "请验证指纹或面部识别以继续操作面板", "Verify your identity to access server consoles"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (!errorText.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onRequestUnlock,
                modifier = Modifier.testTag("biometric_unlock_button")
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(tr(isZh, "立即解锁", "Unlock Now"))
            }
        }
    }
}
