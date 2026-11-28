package com.example.ui.screens.files

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.AppContainer
import com.example.data.model.DiagnosticError
import com.example.data.model.PanelProfile
import com.example.data.repository.McsmResult
import com.example.ui.components.DiagnosticErrorCard
import com.example.ui.components.ShimmerSkeletonBox
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextEditorScreen(
    container: AppContainer,
    panel: PanelProfile?,
    daemonId: String,
    instanceUuid: String,
    remotePath: String,
    fileSize: Long,
    onBack: () -> Unit
) {
    val isZh = LocalIsZh.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<DiagnosticError?>(null) }
    var originalText by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var showDiscardDialog by remember { mutableStateOf(false) }

    val isDirty = content != originalText

    LaunchedEffect(panel?.id, remotePath) {
        val p = panel ?: return@LaunchedEffect
        isLoading = true
        error = null
        when (val res = container.fileRepository.readTextFile(p, daemonId, instanceUuid, remotePath, fileSize)) {
            is McsmResult.Success -> {
                originalText = res.data
                content = res.data
            }
            is McsmResult.Failure -> error = res.error
        }
        isLoading = false
    }

    fun attemptBack() {
        if (isDirty) showDiscardDialog = true else onBack()
    }

    BackHandler { attemptBack() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { attemptBack() }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = tr(isZh, "返回", "Back"))
                    }
                },
                title = {
                    Column {
                        Text(remotePath.substringAfterLast('/'), style = MaterialTheme.typography.titleMedium)
                        Text(
                            remotePath + if (isDirty) " •" else "",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = JetBrainsMonoFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(
                        enabled = !isLoading && !isSaving && error == null,
                        onClick = {
                            val p = panel ?: return@IconButton
                            scope.launch {
                                isSaving = true
                                when (val res = container.fileRepository.writeTextFile(p, daemonId, instanceUuid, remotePath, content)) {
                                    is McsmResult.Success -> {
                                        originalText = content
                                        snackbarHostState.showSnackbar(tr(isZh, "已保存", "Saved"))
                                    }
                                    is McsmResult.Failure -> {
                                        snackbarHostState.showSnackbar(res.error.localized(isZh))
                                    }
                                }
                                isSaving = false
                            }
                        },
                        modifier = Modifier.testTag("text_editor_save_button")
                    ) {
                        Icon(Icons.Outlined.Save, contentDescription = tr(isZh, "保存", "Save"))
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp)
        ) {
            when {
                isLoading -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(4) { ShimmerSkeletonBox(height = 40.dp) }
                }
                error != null -> DiagnosticErrorCard(error = error!!, onRetry = null)
                else -> {
                    val lineCount = remember(content) { content.count { it == '\n' } + 1 }
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = (1..lineCount).joinToString("\n"),
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                        BasicTextField(
                            value = content,
                            onValueChange = { content = it },
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .testTag("text_editor_body")
                        )
                    }
                }
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(tr(isZh, "放弃未保存更改？", "Discard Unsaved Changes?")) },
            text = { Text(tr(isZh, "当前文件有未保存内容，返回将丢失更改。", "You have unsaved edits. Leave without saving?")) },
            confirmButton = {
                Button(onClick = {
                    showDiscardDialog = false
                    onBack()
                }) {
                    Text(tr(isZh, "放弃", "Discard"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(tr(isZh, "继续编辑", "Keep Editing"))
                }
            }
        )
    }
}
