package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.TerminalTelemetry
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

private val TagGreen = Color(0xFF52C41A)
private val TagYellow = Color(0xFFFAAD14)
private val TagRed = Color(0xFFF5222D)

object ResourceTagFormatter {
    fun cpuColor(cpuPercent: Float): Color = when {
        cpuPercent > 600f -> TagRed
        cpuPercent > 200f -> TagYellow
        else -> TagGreen
    }

    fun memoryColor(usedBytes: Long, limitBytes: Long?): Color {
        if (limitBytes == null || limitBytes <= 0L) return TagGreen
        val ratio = (usedBytes.toDouble() / limitBytes.toDouble()) * 100.0
        return when {
            ratio > 85.0 -> TagRed
            ratio > 65.0 -> TagYellow
            else -> TagGreen
        }
    }

    fun formatByteSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            safe >= gb -> formatCleanDecimal(safe / gb) + " GB"
            safe >= mb -> formatCleanDecimal(safe / mb) + " MB"
            safe >= kb -> formatCleanDecimal(safe / kb) + " KB"
            else -> "$safe B"
        }
    }

    fun formatMemoryPair(usedBytes: Long?, limitBytes: Long?): String {
        val used = formatByteSize(usedBytes ?: 0L)
        return if (limitBytes != null && limitBytes > 0L) {
            "$used / ${formatByteSize(limitBytes)}"
        } else {
            used
        }
    }

    fun formatRate(bytesPerSec: Long, inBytes: Boolean): String {
        val safe = bytesPerSec.coerceAtLeast(0L)
        return if (inBytes) {
            val kb = 1024.0
            val mb = kb * 1024.0
            val gb = mb * 1024.0
            when {
                safe >= gb -> formatCleanDecimal(safe / gb) + " GB/s"
                safe >= mb -> formatCleanDecimal(safe / mb) + " MB/s"
                safe >= kb -> formatCleanDecimal(safe / kb) + " KB/s"
                else -> "$safe B/s"
            }
        } else {
            val bits = safe * 8.0
            val kb = 1000.0
            val mb = kb * 1000.0
            val gb = mb * 1000.0
            when {
                bits >= gb -> formatCleanDecimal(bits / gb) + " Gb/s"
                bits >= mb -> formatCleanDecimal(bits / mb) + " Mb/s"
                bits >= kb -> formatCleanDecimal(bits / kb) + " Kb/s"
                else -> "${bits.toLong()} b/s"
            }
        }
    }

    fun formatNetworkPair(rxBytesPerSec: Long?, txBytesPerSec: Long?, inBytes: Boolean): String {
        val rx = formatRate(rxBytesPerSec ?: 0L, inBytes)
        val tx = formatRate(txBytesPerSec ?: 0L, inBytes)
        return "↓$rx · ↑$tx"
    }

    private fun formatCleanDecimal(value: Double): String {
        val oneDecimal = String.format(Locale.US, "%.1f", value)
        return if (oneDecimal.endsWith(".0")) oneDecimal.dropLast(2) else oneDecimal
    }
}

@Composable
fun ResourceTags(
    telemetry: TerminalTelemetry,
    networkSpeedInBytes: Boolean,
    onToggleNetworkUnit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cpu = telemetry.cpuPercent ?: 0f
    val cpuColor = ResourceTagFormatter.cpuColor(cpu)
    val memColor = ResourceTagFormatter.memoryColor(telemetry.memoryBytes ?: 0L, telemetry.memoryLimitBytes)
    val memText = ResourceTagFormatter.formatMemoryPair(telemetry.memoryBytes, telemetry.memoryLimitBytes)
    val netText = ResourceTagFormatter.formatNetworkPair(
        rxBytesPerSec = telemetry.rxBytesPerSec,
        txBytesPerSec = telemetry.txBytesPerSec,
        inBytes = networkSpeedInBytes
    )

    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // CPU Tag
        Surface(
            color = cpuColor.copy(alpha = 0.12f),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.testTag("resource_tag_cpu")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "CPU",
                    style = MaterialTheme.typography.labelSmall,
                    color = cpuColor,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${cpu.toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFamily,
                    color = cpuColor,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Memory Tag ("1.5 GB / 4 GB")
        Surface(
            color = memColor.copy(alpha = 0.12f),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.testTag("resource_tag_mem")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "MEM",
                    style = MaterialTheme.typography.labelSmall,
                    color = memColor,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = memText,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFamily,
                    color = memColor,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Network Tag ("↓1.2 MB/s · ↑300 KB/s", click toggles B/s <-> b/s)
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .clickable(onClick = onToggleNetworkUnit)
                .testTag("resource_tag_net")
        ) {
            Text(
                text = netText,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}
