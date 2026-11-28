package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backspace
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.PinCryptoManager
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import kotlinx.coroutines.delay

@Composable
fun PinLockScreen(
    storedHash: String,
    storedSalt: String,
    onUnlocked: () -> Unit,
    onTriggerBiometric: () -> Unit
) {
    val isZh = LocalIsZh.current
    var pinInput by remember { mutableStateOf("") }
    var failedAttempts by remember { mutableIntStateOf(0) }
    var lockoutUntilMs by remember { mutableLongStateOf(0L) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var secondsLeft by remember { mutableIntStateOf(0) }

    LaunchedEffect(lockoutUntilMs) {
        if (lockoutUntilMs > System.currentTimeMillis()) {
            while (true) {
                val diff = lockoutUntilMs - System.currentTimeMillis()
                if (diff <= 0) {
                    secondsLeft = 0
                    lockoutUntilMs = 0L
                    break
                }
                secondsLeft = (diff / 1000).toInt() + 1
                delay(1000L)
            }
        }
    }

    val isLockedOut = secondsLeft > 0

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(64.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = tr(isZh, "输入访问密码", "Enter PIN Code"),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (isLockedOut) {
                    tr(isZh, "连续输错 5 次，已锁定 ${secondsLeft}s", "Locked out for ${secondsLeft}s due to 5 failed attempts")
                } else {
                    tr(isZh, "请输入 4-6 位安全 PIN 码", "Enter your 4-6 digit security PIN")
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (isLockedOut) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(24.dp))

            // PIN Dots Indicator (4-6)
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(6) { index ->
                    val filled = index < pinInput.length
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(
                                if (filled) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                    )
                }
            }

            if (!errorMsg.isNullOrBlank() && !isLockedOut) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = errorMsg.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(Modifier.height(32.dp))

            // Keypad 1-9, 0, Backspace / Biometric
            if (!isLockedOut) {
                val buttons = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("bio", "0", "del")
                )
                buttons.forEach { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        modifier = Modifier.padding(vertical = 8.dp)
                    ) {
                        row.forEach { key ->
                            when (key) {
                                "bio" -> {
                                    IconButton(
                                        onClick = onTriggerBiometric,
                                        modifier = Modifier.size(64.dp)
                                    ) {
                                        Icon(Icons.Outlined.Fingerprint, contentDescription = "Biometric", tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                "del" -> {
                                    IconButton(
                                        onClick = {
                                            if (pinInput.isNotEmpty()) pinInput = pinInput.dropLast(1)
                                        },
                                        enabled = pinInput.isNotEmpty(),
                                        modifier = Modifier.size(64.dp)
                                    ) {
                                        Icon(Icons.Outlined.Backspace, contentDescription = "Delete")
                                    }
                                }
                                else -> {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        modifier = Modifier
                                            .size(64.dp)
                                            .testTag("pin_key_$key")
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clickable(onClick = {
                                                    if (pinInput.length < 6) {
                                                        val next = pinInput + key
                                                        pinInput = next
                                                        if (next.length >= 4) {
                                                            if (PinCryptoManager.verifyPin(next, storedHash, storedSalt)) {
                                                                onUnlocked()
                                                            } else if (next.length == 6) {
                                                                failedAttempts++
                                                                if (failedAttempts >= 5) {
                                                                    lockoutUntilMs = System.currentTimeMillis() + 60_000L
                                                                    failedAttempts = 0
                                                                    onTriggerBiometric()
                                                                } else {
                                                                    errorMsg = tr(isZh, "PIN 码错误（还剩 ${5 - failedAttempts} 次机会）", "Incorrect PIN (${5 - failedAttempts} tries left)")
                                                                    pinInput = ""
                                                                }
                                                            }
                                                        }
                                                    }
                                                }),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = key,
                                                style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(48.dp))
                Button(onClick = onTriggerBiometric) {
                    Icon(Icons.Outlined.Fingerprint, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(tr(isZh, "使用生物识别解锁", "Unlock with Biometrics"))
                }
            }
        }
    }
}
