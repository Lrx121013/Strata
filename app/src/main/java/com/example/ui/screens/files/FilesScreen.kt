package com.example.ui.screens.files

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.AppContainer
import com.example.data.local.AppPreferencesState
import com.example.data.model.DiagnosticError
import com.example.data.model.FileEntry
import com.example.data.model.FileSystemStatus
import com.example.data.model.InstanceSummary
import com.example.data.model.ModSearchResult
import com.example.data.model.PanelProfile
import com.example.data.repository.FileRepository
import com.example.data.repository.McsmResult
import com.example.data.repository.UploadTaskStatus
import com.example.ui.components.DangerConfirmDialog
import com.example.ui.components.DiagnosticErrorCard
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ShimmerSkeletonBox
import com.example.ui.navigation.LocalIsZh
import com.example.ui.navigation.tr
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FilesScreen(
    container: AppContainer,
    panel: PanelProfile?,
    prefs: AppPreferencesState,
    initialDaemonId: String? = null,
    initialInstanceUuid: String? = null,
    embeddedInTab: Boolean = false,
    onOpenTextEditor: (panelId: String, daemonId: String, instanceUuid: String, remotePath: String, size: Long) -> Unit
) {
    val isZh = LocalIsZh.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current

    val uploadQueue by container.fileRepository.uploadQueue.collectAsStateWithLifecycle()

    var instances by remember { mutableStateOf<List<InstanceSummary>>(emptyList()) }
    var selectedDaemonId by remember(initialDaemonId) { mutableStateOf(initialDaemonId.orEmpty()) }
    var selectedUuid by remember(initialInstanceUuid) { mutableStateOf(initialInstanceUuid.orEmpty()) }

    var currentDir by remember { mutableStateOf("/") }
    var searchFilter by remember { mutableStateOf("") }
    var showSearchField by remember { mutableStateOf(false) }

    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var fsStatus by remember { mutableStateOf<FileSystemStatus?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<DiagnosticError?>(null) }
    var bannerMsg by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }

    // Selection & dialogs
    var selectedNames by remember { mutableStateOf<Set<String>>(emptySet()) }
    var activeEntryMenu by remember { mutableStateOf<String?>(null) }
    var showCreateMenu by remember { mutableStateOf(false) }
    var createDirDialog by remember { mutableStateOf(false) }
    var createFileDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var chmodTarget by remember { mutableStateOf<FileEntry?>(null) }
    var moveOrCopyState by remember { mutableStateOf<Pair<Boolean, List<String>>?>(null) } // true=move, false=copy
    var compressTargets by remember { mutableStateOf<List<String>?>(null) }
    var deleteTargets by remember { mutableStateOf<List<String>?>(null) }
    var pendingDownloadPath by remember { mutableStateOf<String?>(null) }
    var showUploadQueueSheet by remember { mutableStateOf(false) }
    var showModSearchDialog by remember { mutableStateOf(false) }
    var showModPrivacyDialog by remember { mutableStateOf(false) }

    fun joinRemotePath(dir: String, name: String): String {
        val cleanDir = if (dir == "/") "" else dir.trimEnd('/')
        return "$cleanDir/$name"
    }

    fun loadDirectory() {
        val p = panel ?: return
        if (selectedDaemonId.isBlank() || selectedUuid.isBlank()) return
        scope.launch {
            isLoading = true
            error = null
            when (val res = container.fileRepository.listFiles(p, selectedDaemonId, selectedUuid, currentDir, 0, searchFilter)) {
                is McsmResult.Success -> entries = res.data
                is McsmResult.Failure -> error = res.error
            }
            when (val st = container.fileRepository.getFileStatus(p, selectedDaemonId, selectedUuid)) {
                is McsmResult.Success -> fsStatus = st.data
                is McsmResult.Failure -> Unit
            }
            isLoading = false
        }
    }

    // Load available instances when accessed as top-level tab
    LaunchedEffect(panel?.id, initialDaemonId, initialInstanceUuid) {
        val p = panel ?: return@LaunchedEffect
        if (selectedDaemonId.isBlank() || selectedUuid.isBlank()) {
            val nodes = when (val ov = container.panelRepository.fetchOverview(p)) {
                is McsmResult.Success -> ov.data.nodes
                is McsmResult.Failure -> container.instanceRepository.getCachedNodes(p.id)
            }
            val list = when (val ir = container.instanceRepository.fetchInstancesAcrossNodes(p, nodes)) {
                is McsmResult.Success -> ir.data
                is McsmResult.Failure -> container.instanceRepository.getCachedInstances(p.id).first
            }
            instances = list
            val savedParts = prefs.lastFileInstanceKey?.split(":")
            val matched = if (savedParts?.size == 2) {
                list.firstOrNull { it.daemonId == savedParts[0] && it.instanceUuid == savedParts[1] }
            } else null
            val chosen = matched ?: list.firstOrNull()
            if (chosen != null) {
                selectedDaemonId = chosen.daemonId
                selectedUuid = chosen.instanceUuid
            }
        }
        loadDirectory()
    }

    LaunchedEffect(selectedDaemonId, selectedUuid, currentDir, searchFilter) {
        if (selectedDaemonId.isNotBlank() && selectedUuid.isNotBlank()) {
            loadDirectory()
        }
    }

    // Directory BackHandler
    BackHandler(enabled = currentDir != "/" || selectedNames.isNotEmpty()) {
        if (selectedNames.isNotEmpty()) {
            selectedNames = emptySet()
        } else if (currentDir != "/") {
            val parent = currentDir.trimEnd('/').substringBeforeLast('/', "")
            currentDir = if (parent.isBlank()) "/" else parent
        }
    }

    fun resolveUriMeta(uri: Uri): Pair<String, Long> {
        var name = "upload_${System.currentTimeMillis()}"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst()) {
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        return name to size
    }

    // Zero-permission SAF OpenDocument for arbitrary files (A5.11)
    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val p = panel ?: return@rememberLauncherForActivityResult
        if (uri != null && selectedDaemonId.isNotBlank() && selectedUuid.isNotBlank()) {
            val (name, size) = resolveUriMeta(uri)
            container.fileRepository.enqueueUpload(p, selectedDaemonId, selectedUuid, currentDir, uri, name, size)
            showUploadQueueSheet = true
        }
    }

    // Optional Photo Picker strictly for media files
    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val p = panel ?: return@rememberLauncherForActivityResult
        if (uri != null && selectedDaemonId.isNotBlank() && selectedUuid.isNotBlank()) {
            val (name, size) = resolveUriMeta(uri)
            container.fileRepository.enqueueUpload(p, selectedDaemonId, selectedUuid, currentDir, uri, name, size)
            showUploadQueueSheet = true
        }
    }

    // Zero-permission SAF CreateDocument for downloads (A5.12)
    val createDownloadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { destUri ->
        val p = panel ?: return@rememberLauncherForActivityResult
        val remote = pendingDownloadPath ?: return@rememberLauncherForActivityResult
        pendingDownloadPath = null
        if (destUri != null) {
            scope.launch {
                downloadProgress = 0f
                when (val res = container.fileRepository.downloadToUri(p, selectedDaemonId, selectedUuid, remote, destUri) { pct ->
                    downloadProgress = pct
                }) {
                    is McsmResult.Success -> bannerMsg = tr(isZh, "文件已保存", "File downloaded successfully.")
                    is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                }
                downloadProgress = null
            }
        }
    }

    val activeUploadCount = uploadQueue.count {
        it.status == UploadTaskStatus.QUEUED || it.status == UploadTaskStatus.UPLOADING
    }

    Scaffold(
        topBar = {
            if (!embeddedInTab) {
                TopAppBar(
                    title = { Text(tr(isZh, "文件管理", "Files")) },
                    actions = {
                        FilesTopActions(
                            isZh = isZh,
                            activeUploadCount = activeUploadCount,
                            showCreateMenu = showCreateMenu,
                            onToggleCreateMenu = { showCreateMenu = it },
                            onToggleSearch = { showSearchField = !showSearchField },
                            onOpenUploadQueue = { showUploadQueueSheet = true },
                            onOpenModSearch = {
                                if (prefs.modSearchEnabled && prefs.modPrivacyAccepted) {
                                    showModSearchDialog = true
                                } else {
                                    showModPrivacyDialog = true
                                }
                            },
                            onUploadFile = { openDocumentLauncher.launch(arrayOf("*/*")) },
                            onUploadMedia = { mediaPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                            onNewFolder = { createDirDialog = true },
                            onNewFile = { createFileDialog = true },
                            onRefresh = { loadDirectory() }
                        )
                    }
                )
            }
        },
        bottomBar = {
            if (selectedNames.isNotEmpty() && panel != null) {
                val paths = selectedNames.map { joinRemotePath(currentDir, it) }
                BottomAppBar {
                    Text(
                        "${selectedNames.size} ${tr(isZh, "已选", "selected")}",
                        modifier = Modifier.padding(start = 12.dp),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { moveOrCopyState = false to paths }) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = tr(isZh, "复制", "Copy"))
                    }
                    IconButton(onClick = { moveOrCopyState = true to paths }) {
                        Icon(Icons.Outlined.DriveFileMove, contentDescription = tr(isZh, "移动", "Move"))
                    }
                    IconButton(onClick = { compressTargets = paths }) {
                        Icon(Icons.Outlined.Archive, contentDescription = tr(isZh, "压缩", "Compress"))
                    }
                    IconButton(onClick = { deleteTargets = paths }) {
                        Icon(Icons.Outlined.Delete, contentDescription = tr(isZh, "删除", "Delete"), tint = MaterialTheme.colorScheme.error)
                    }
                    IconButton(onClick = { selectedNames = emptySet() }) {
                        Icon(Icons.Outlined.Clear, contentDescription = tr(isZh, "取消选择", "Clear selection"))
                    }
                }
            }
        }
    ) { padding ->
        if (panel == null) {
            Box(Modifier.fillMaxSize().padding(padding).padding(16.dp), contentAlignment = Alignment.Center) {
                EmptyStatePanel(
                    icon = Icons.Outlined.Folder,
                    title = tr(isZh, "请先连接面板", "No Active Panel"),
                    subtitle = tr(isZh, "连接面板后可浏览与编辑实例文件", "Connect a panel first to browse instance files.")
                )
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Instance picker strip when top-level Files tab is used
            if (!embeddedInTab && instances.isNotEmpty()) {
                var expandedInst by remember { mutableStateOf(false) }
                val activeInst = instances.firstOrNull { it.daemonId == selectedDaemonId && it.instanceUuid == selectedUuid }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(tr(isZh, "目标实例:", "Target:"), style = MaterialTheme.typography.labelMedium)
                    Box {
                        OutlinedButton(onClick = { expandedInst = true }) {
                            Text(activeInst?.nickname ?: tr(isZh, "选择实例", "Select Instance"))
                        }
                        DropdownMenu(expanded = expandedInst, onDismissRequest = { expandedInst = false }) {
                            instances.forEach { inst ->
                                DropdownMenuItem(
                                    text = { Text("${inst.nickname} (${inst.daemonName})") },
                                    onClick = {
                                        expandedInst = false
                                        selectedDaemonId = inst.daemonId
                                        selectedUuid = inst.instanceUuid
                                        currentDir = "/"
                                        scope.launch {
                                            container.prefsStore.setLastFileInstanceKey("${inst.daemonId}:${inst.instanceUuid}")
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (embeddedInTab) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilesTopActions(
                        isZh = isZh,
                        activeUploadCount = activeUploadCount,
                        showCreateMenu = showCreateMenu,
                        onToggleCreateMenu = { showCreateMenu = it },
                        onToggleSearch = { showSearchField = !showSearchField },
                        onOpenUploadQueue = { showUploadQueueSheet = true },
                        onOpenModSearch = {
                            if (prefs.modSearchEnabled && prefs.modPrivacyAccepted) {
                                showModSearchDialog = true
                            } else {
                                showModPrivacyDialog = true
                            }
                        },
                        onUploadFile = { openDocumentLauncher.launch(arrayOf("*/*")) },
                        onUploadMedia = { mediaPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                        onNewFolder = { createDirDialog = true },
                        onNewFile = { createFileDialog = true },
                        onRefresh = { loadDirectory() }
                    )
                }
            }

            // Breadcrumbs (A5.1)
            val segments = remember(currentDir) {
                currentDir.split('/').filter { it.isNotBlank() }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AssistChip(
                    onClick = { currentDir = "/" },
                    label = { Text("/", fontFamily = JetBrainsMonoFamily) }
                )
                segments.forEachIndexed { index, seg ->
                    Text("/", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val targetPath = "/" + segments.take(index + 1).joinToString("/")
                    AssistChip(
                        onClick = { currentDir = targetPath },
                        label = { Text(seg, fontFamily = JetBrainsMonoFamily) }
                    )
                }
            }

            // Disk quota & task status bar (A5.2)
            fsStatus?.let { st ->
                if (st.diskTotalBytes > 0L) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "${tr(isZh, "磁盘可用", "Disk Free")}: ${formatFileSize(st.diskFreeBytes)} / ${formatFileSize(st.diskTotalBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = JetBrainsMonoFamily
                            )
                            if (st.instanceFileTask > 0) {
                                Text(
                                    "${tr(isZh, "后台任务", "Tasks")}: ${st.instanceFileTask}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { st.diskUsedFraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            downloadProgress?.let { pct ->
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(tr(isZh, "正在下载: ${(pct * 100).toInt()}%", "Downloading: ${(pct * 100).toInt()}%"), style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth())
                }
            }

            if (showSearchField) {
                OutlinedTextField(
                    value = searchFilter,
                    onValueChange = { searchFilter = it },
                    placeholder = { Text(tr(isZh, "搜索当前目录文件名...", "Filter files in folder...")) },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = {
                            searchFilter = ""
                            showSearchField = false
                        }) {
                            Icon(Icons.Outlined.Clear, contentDescription = tr(isZh, "清除", "Clear"))
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            bannerMsg?.let { msg ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = { bannerMsg = null }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Outlined.Clear, contentDescription = null)
                        }
                    }
                }
            }

            error?.let { err ->
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    DiagnosticErrorCard(error = err, onRetry = { loadDirectory() })
                }
            }

            PullToRefreshBox(
                isRefreshing = isLoading,
                onRefresh = { loadDirectory() },
                modifier = Modifier.weight(1f)
            ) {
                if (isLoading && entries.isEmpty()) {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(5) { ShimmerSkeletonBox(height = 64.dp) }
                    }
                } else if (entries.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                        EmptyStatePanel(
                            icon = Icons.Outlined.Folder,
                            title = tr(isZh, "目录为空", "Empty Directory"),
                            subtitle = tr(isZh, "可点击右上角上传文件、新建目录或搜索插件", "Use top actions to upload files, create folders, or browse mods.")
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(entries, key = { "${it.type}:${it.name}" }) { entry ->
                            val isSelected = selectedNames.contains(entry.name)
                            val fullPath = joinRemotePath(currentDir, entry.name)
                            val canEditText = !entry.isDirectory && entry.size <= FileRepository.MAX_TEXT_EDIT_BYTES
                            val isArchive = !entry.isDirectory && (entry.name.endsWith(".zip", true) || entry.name.endsWith(".tar.gz", true) || entry.name.endsWith(".tar", true))

                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                    else MaterialTheme.colorScheme.surface
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {
                                            if (selectedNames.isNotEmpty()) {
                                                selectedNames = if (isSelected) selectedNames - entry.name else selectedNames + entry.name
                                            } else if (entry.isDirectory) {
                                                currentDir = fullPath
                                            } else if (canEditText) {
                                                onOpenTextEditor(panel.id, selectedDaemonId, selectedUuid, fullPath, entry.size)
                                            } else {
                                                bannerMsg = tr(
                                                    isZh,
                                                    "该文件超过 2 MB，请使用菜单下载到本地查看",
                                                    "File exceeds 2 MB editor limit. Use Download from the menu."
                                                )
                                            }
                                        },
                                        onLongClick = {
                                            selectedNames = if (isSelected) selectedNames - entry.name else selectedNames + entry.name
                                        }
                                    )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (selectedNames.isNotEmpty()) {
                                        Icon(
                                            imageVector = if (isSelected) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (entry.isDirectory) Icons.Outlined.Folder else Icons.AutoMirrored.Outlined.InsertDriveFile,
                                            contentDescription = null,
                                            tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(entry.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                                        Text(
                                            text = buildString {
                                                if (!entry.isDirectory) append("${formatFileSize(entry.size)} · ")
                                                append(entry.octalPermissions)
                                                if (entry.time.isNotBlank()) append(" · ${entry.time}")
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = JetBrainsMonoFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    Box {
                                        IconButton(onClick = { activeEntryMenu = entry.name }) {
                                            Icon(Icons.Outlined.MoreVert, contentDescription = tr(isZh, "更多操作", "More actions"))
                                        }
                                        DropdownMenu(
                                            expanded = activeEntryMenu == entry.name,
                                            onDismissRequest = { activeEntryMenu = null }
                                        ) {
                                            if (canEditText) {
                                                DropdownMenuItem(
                                                    text = { Text(tr(isZh, "文本编辑", "Edit Text")) },
                                                    leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                                                    onClick = {
                                                        activeEntryMenu = null
                                                        onOpenTextEditor(panel.id, selectedDaemonId, selectedUuid, fullPath, entry.size)
                                                    }
                                                )
                                            }
                                            if (!entry.isDirectory) {
                                                DropdownMenuItem(
                                                    text = { Text(tr(isZh, "下载到本机", "Download")) },
                                                    leadingIcon = { Icon(Icons.Outlined.Download, null) },
                                                    onClick = {
                                                        activeEntryMenu = null
                                                        pendingDownloadPath = fullPath
                                                        createDownloadLauncher.launch(entry.name)
                                                    }
                                                )
                                            }
                                            if (isArchive) {
                                                DropdownMenuItem(
                                                    text = { Text(tr(isZh, "解压到当前目录", "Extract Here")) },
                                                    leadingIcon = { Icon(Icons.Outlined.Unarchive, null) },
                                                    onClick = {
                                                        activeEntryMenu = null
                                                        scope.launch {
                                                            when (val res = container.fileRepository.compressOrExtract(
                                                                panel, selectedDaemonId, selectedUuid, listOf(currentDir), fullPath, type = 2
                                                            )) {
                                                                is McsmResult.Success -> loadDirectory()
                                                                is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                                                            }
                                                        }
                                                    }
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = { Text(tr(isZh, "重命名", "Rename")) },
                                                leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) },
                                                onClick = {
                                                    activeEntryMenu = null
                                                    renameTarget = entry
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(tr(isZh, "复制", "Copy")) },
                                                leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                                                onClick = {
                                                    activeEntryMenu = null
                                                    moveOrCopyState = false to listOf(fullPath)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(tr(isZh, "移动", "Move")) },
                                                leadingIcon = { Icon(Icons.Outlined.DriveFileMove, null) },
                                                onClick = {
                                                    activeEntryMenu = null
                                                    moveOrCopyState = true to listOf(fullPath)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(tr(isZh, "修改权限 (chmod)", "Permissions")) },
                                                leadingIcon = { Icon(Icons.Outlined.Security, null) },
                                                onClick = {
                                                    activeEntryMenu = null
                                                    chmodTarget = entry
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(tr(isZh, "删除", "Delete"), color = MaterialTheme.colorScheme.error) },
                                                leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                                                onClick = {
                                                    activeEntryMenu = null
                                                    deleteTargets = listOf(fullPath)
                                                }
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

    // Create Folder Dialog (A5.3)
    if (createDirDialog && panel != null) {
        SingleNameDialog(
            title = tr(isZh, "新建文件夹", "New Folder"),
            label = tr(isZh, "文件夹名称", "Folder Name"),
            initial = "",
            onDismiss = { createDirDialog = false },
            onConfirm = { name ->
                createDirDialog = false
                scope.launch {
                    when (val res = container.fileRepository.mkdir(panel, selectedDaemonId, selectedUuid, joinRemotePath(currentDir, name))) {
                        is McsmResult.Success -> loadDirectory()
                        is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                    }
                }
            }
        )
    }

    // Create File Dialog (A5.4)
    if (createFileDialog && panel != null) {
        SingleNameDialog(
            title = tr(isZh, "新建空白文件", "New Blank File"),
            label = tr(isZh, "文件名", "File Name"),
            initial = "notes.txt",
            onDismiss = { createFileDialog = false },
            onConfirm = { name ->
                createFileDialog = false
                scope.launch {
                    when (val res = container.fileRepository.touch(panel, selectedDaemonId, selectedUuid, joinRemotePath(currentDir, name))) {
                        is McsmResult.Success -> loadDirectory()
                        is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                    }
                }
            }
        )
    }

    // Rename Dialog (A5.7)
    renameTarget?.let { entry ->
        if (panel != null) {
            SingleNameDialog(
                title = tr(isZh, "重命名", "Rename"),
                label = tr(isZh, "新名称", "New Name"),
                initial = entry.name,
                onDismiss = { renameTarget = null },
                onConfirm = { newName ->
                    renameTarget = null
                    val src = joinRemotePath(currentDir, entry.name)
                    val dst = joinRemotePath(currentDir, newName)
                    scope.launch {
                        when (val res = container.fileRepository.moveFiles(panel, selectedDaemonId, selectedUuid, listOf(src to dst))) {
                            is McsmResult.Success -> loadDirectory()
                            is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                        }
                    }
                }
            )
        }
    }

    // Copy / Move Dialog (A5.6, A5.7, B6.6)
    moveOrCopyState?.let { (isMove, sources) ->
        if (panel != null) {
            SingleNameDialog(
                title = if (isMove) tr(isZh, "移动到目标目录", "Move to Directory") else tr(isZh, "复制到目标目录", "Copy to Directory"),
                label = tr(isZh, "目标目录路径", "Destination Directory"),
                initial = currentDir,
                onDismiss = { moveOrCopyState = null },
                onConfirm = { destDir ->
                    moveOrCopyState = null
                    val pairs = sources.map { src ->
                        val fileName = src.substringAfterLast('/')
                        src to joinRemotePath(destDir, fileName)
                    }
                    scope.launch {
                        val res = if (isMove) {
                            container.fileRepository.moveFiles(panel, selectedDaemonId, selectedUuid, pairs)
                        } else {
                            container.fileRepository.copyFiles(panel, selectedDaemonId, selectedUuid, pairs)
                        }
                        when (res) {
                            is McsmResult.Success -> {
                                selectedNames = emptySet()
                                loadDirectory()
                            }
                            is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                        }
                    }
                }
            )
        }
    }

    // Compress Dialog (A5.10)
    compressTargets?.let { targets ->
        if (panel != null) {
            SingleNameDialog(
                title = tr(isZh, "打包压缩", "Compress Archive"),
                label = tr(isZh, "归档文件名 (.zip)", "Archive Name (.zip)"),
                initial = "archive_${System.currentTimeMillis() / 1000}.zip",
                onDismiss = { compressTargets = null },
                onConfirm = { archiveName ->
                    compressTargets = null
                    val archivePath = joinRemotePath(currentDir, archiveName)
                    scope.launch {
                        when (val res = container.fileRepository.compressOrExtract(
                            panel, selectedDaemonId, selectedUuid, targets, archivePath, type = 1
                        )) {
                            is McsmResult.Success -> {
                                selectedNames = emptySet()
                                loadDirectory()
                            }
                            is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                        }
                    }
                }
            )
        }
    }

    // Chmod Matrix Dialog (A5.13)
    chmodTarget?.let { entry ->
        if (panel != null) {
            ChmodDialog(
                isZh = isZh,
                entry = entry,
                onDismiss = { chmodTarget = null },
                onApply = { octalInt, recursive ->
                    chmodTarget = null
                    scope.launch {
                        when (val res = container.fileRepository.chmod(
                            panel, selectedDaemonId, selectedUuid, joinRemotePath(currentDir, entry.name), octalInt, recursive
                        )) {
                            is McsmResult.Success -> loadDirectory()
                            is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                        }
                    }
                }
            )
        }
    }

    // Delete Confirmation (A5.5)
    deleteTargets?.let { targets ->
        if (panel != null) {
            DangerConfirmDialog(
                title = tr(isZh, "确认删除文件？", "Delete Selected Files?"),
                message = tr(isZh, "即将永久删除 ${targets.size} 个项目，无法撤销。", "Permanently delete ${targets.size} item(s)? This cannot be undone."),
                confirmLabel = tr(isZh, "确认删除", "Delete"),
                onConfirm = {
                    deleteTargets = null
                    scope.launch {
                        when (val res = container.fileRepository.deleteFiles(panel, selectedDaemonId, selectedUuid, targets)) {
                            is McsmResult.Success -> {
                                selectedNames = emptySet()
                                loadDirectory()
                            }
                            is McsmResult.Failure -> bannerMsg = res.error.localized(isZh)
                        }
                    }
                },
                onDismiss = { deleteTargets = null }
            )
        }
    }

    // Upload Queue Modal Sheet (B6.7)
    if (showUploadQueueSheet) {
        ModalBottomSheet(onDismissRequest = { showUploadQueueSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(tr(isZh, "上传队列 (${uploadQueue.size})", "Upload Queue (${uploadQueue.size})"), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { container.fileRepository.clearFinishedUploads() }) {
                        Text(tr(isZh, "清理已完成", "Clear Done"))
                    }
                }
                if (uploadQueue.isEmpty()) {
                    Text(tr(isZh, "暂无上传任务", "No upload tasks."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(modifier = Modifier.height(280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(uploadQueue, key = { it.id }) { task ->
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(task.fileName, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                "${task.status.name} · ${formatFileSize(task.uploadedBytes)} / ${formatFileSize(task.totalBytes)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = JetBrainsMonoFamily
                                            )
                                        }
                                        when (task.status) {
                                            UploadTaskStatus.UPLOADING, UploadTaskStatus.QUEUED -> {
                                                TextButton(onClick = { container.fileRepository.cancelUpload(task.id) }) {
                                                    Text(tr(isZh, "取消", "Cancel"))
                                                }
                                            }
                                            UploadTaskStatus.FAILED, UploadTaskStatus.CANCELLED -> {
                                                TextButton(onClick = { container.fileRepository.retryUpload(task.id) }) {
                                                    Text(tr(isZh, "重试", "Retry"))
                                                }
                                            }
                                            UploadTaskStatus.COMPLETED -> Unit
                                        }
                                    }
                                    LinearProgressIndicator(progress = { task.progress }, modifier = Modifier.fillMaxWidth())
                                    task.errorMessage?.let { err ->
                                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // A9.2 Opt-in Privacy Prompt
    if (showModPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showModPrivacyDialog = false },
            title = { Text(tr(isZh, "启用第三方模组搜索？", "Enable Third-Party Mod Search?")) },
            text = {
                Text(
                    tr(
                        isZh,
                        "开启后，搜索请求将直接发送至 Modrinth（或您填写密钥的 CurseForge）第三方接口，不会携带任何 MCSManager 面板凭据。确认启用？",
                        "Enabling this sends mod search queries directly to Modrinth (or CurseForge with your own API key). No MCSManager panel credentials are ever sent."
                    )
                )
            },
            confirmButton = {
                Button(onClick = {
                    showModPrivacyDialog = false
                    scope.launch {
                        container.prefsStore.updateModSearchPrefs(true, true, prefs.curseForgeUserKey)
                        showModSearchDialog = true
                    }
                }) {
                    Text(tr(isZh, "同意并启用", "Enable"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showModPrivacyDialog = false }) { Text(tr(isZh, "暂不启用", "Cancel")) }
            }
        )
    }

    // A9.2 Mod / Plugin Search Sheet
    if (showModSearchDialog && panel != null) {
        ModSearchSheet(
            container = container,
            prefs = prefs,
            isZh = isZh,
            panel = panel,
            daemonId = selectedDaemonId,
            instanceUuid = selectedUuid,
            currentDir = currentDir,
            onDismiss = { showModSearchDialog = false },
            onInstalled = { msg ->
                bannerMsg = msg
                loadDirectory()
            },
            onOpenInBrowser = { url -> uriHandler.openUri(url) }
        )
    }
}

@Composable
private fun FilesTopActions(
    isZh: Boolean,
    activeUploadCount: Int,
    showCreateMenu: Boolean,
    onToggleCreateMenu: (Boolean) -> Unit,
    onToggleSearch: () -> Unit,
    onOpenUploadQueue: () -> Unit,
    onOpenModSearch: () -> Unit,
    onUploadFile: () -> Unit,
    onUploadMedia: () -> Unit,
    onNewFolder: () -> Unit,
    onNewFile: () -> Unit,
    onRefresh: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onToggleSearch) {
            Icon(Icons.Outlined.Search, contentDescription = tr(isZh, "搜索", "Search"))
        }
        IconButton(onClick = onOpenModSearch) {
            Icon(Icons.Outlined.Extension, contentDescription = tr(isZh, "模组/插件搜索", "Mod Search"))
        }
        IconButton(onClick = onOpenUploadQueue) {
            BadgedBox(badge = { if (activeUploadCount > 0) Badge { Text("$activeUploadCount") } }) {
                Icon(Icons.Outlined.CloudUpload, contentDescription = tr(isZh, "上传队列", "Upload Queue"))
            }
        }
        Box {
            IconButton(onClick = { onToggleCreateMenu(true) }, modifier = Modifier.testTag("files_create_menu_button")) {
                Icon(Icons.Outlined.CreateNewFolder, contentDescription = tr(isZh, "新建与上传", "New / Upload"))
            }
            DropdownMenu(expanded = showCreateMenu, onDismissRequest = { onToggleCreateMenu(false) }) {
                DropdownMenuItem(
                    text = { Text(tr(isZh, "上传任意文件 (SAF)", "Upload File")) },
                    leadingIcon = { Icon(Icons.Outlined.CloudUpload, null) },
                    onClick = {
                        onToggleCreateMenu(false)
                        onUploadFile()
                    }
                )
                DropdownMenuItem(
                    text = { Text(tr(isZh, "从相册选择图片/视频", "Pick Photo / Video")) },
                    leadingIcon = { Icon(Icons.Outlined.PhotoLibrary, null) },
                    onClick = {
                        onToggleCreateMenu(false)
                        onUploadMedia()
                    }
                )
                DropdownMenuItem(
                    text = { Text(tr(isZh, "新建文件夹", "New Folder")) },
                    leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null) },
                    onClick = {
                        onToggleCreateMenu(false)
                        onNewFolder()
                    }
                )
                DropdownMenuItem(
                    text = { Text(tr(isZh, "新建文件", "New File")) },
                    leadingIcon = { Icon(Icons.Outlined.NoteAdd, null) },
                    onClick = {
                        onToggleCreateMenu(false)
                        onNewFile()
                    }
                )
            }
        }
        IconButton(onClick = onRefresh) {
            Icon(Icons.Outlined.Refresh, contentDescription = tr(isZh, "刷新", "Refresh"))
        }
    }
}

@Composable
private fun SingleNameDialog(
    title: String,
    label: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val isZh = LocalIsZh.current
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(value.trim()) }, enabled = value.isNotBlank()) {
                Text(tr(isZh, "确定", "Confirm"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr(isZh, "取消", "Cancel")) }
        }
    )
}

@Composable
private fun ChmodDialog(
    isZh: Boolean,
    entry: FileEntry,
    onDismiss: () -> Unit,
    onApply: (Int, Boolean) -> Unit
) {
    val octal = entry.octalPermissions
    var oR by remember { mutableStateOf((octal[0].digitToIntOrNull() ?: 7) and 4 != 0) }
    var oW by remember { mutableStateOf((octal[0].digitToIntOrNull() ?: 5) and 2 != 0) }
    var oX by remember { mutableStateOf((octal[0].digitToIntOrNull() ?: 5) and 1 != 0) }
    var gR by remember { mutableStateOf((octal[1].digitToIntOrNull() ?: 5) and 4 != 0) }
    var gW by remember { mutableStateOf((octal[1].digitToIntOrNull() ?: 5) and 2 != 0) }
    var gX by remember { mutableStateOf((octal[1].digitToIntOrNull() ?: 5) and 1 != 0) }
    var pR by remember { mutableStateOf((octal[2].digitToIntOrNull() ?: 5) and 4 != 0) }
    var pW by remember { mutableStateOf((octal[2].digitToIntOrNull() ?: 5) and 2 != 0) }
    var pX by remember { mutableStateOf((octal[2].digitToIntOrNull() ?: 5) and 1 != 0) }
    var recursive by remember { mutableStateOf(false) }

    val code = ((if (oR) 4 else 0) + (if (oW) 2 else 0) + (if (oX) 1 else 0)) * 100 +
        ((if (gR) 4 else 0) + (if (gW) 2 else 0) + (if (gX) 1 else 0)) * 10 +
        ((if (pR) 4 else 0) + (if (pW) 2 else 0) + (if (pX) 1 else 0))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${tr(isZh, "权限设置", "Permissions")}: ${entry.name} (${code.toString().padStart(3, '0')})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PermRow(tr(isZh, "所有者", "Owner"), oR, { oR = it }, oW, { oW = it }, oX, { oX = it })
                PermRow(tr(isZh, "用户组", "Group"), gR, { gR = it }, gW, { gW = it }, gX, { gX = it })
                PermRow(tr(isZh, "其他", "Public"), pR, { pR = it }, pW, { pW = it }, pX, { pX = it })
                if (entry.isDirectory) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = recursive, onCheckedChange = { recursive = it })
                        Text(tr(isZh, "递归应用到子目录", "Apply recursively"))
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(code, recursive) }) {
                Text(tr(isZh, "应用", "Apply"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr(isZh, "取消", "Cancel")) }
        }
    )
}

@Composable
private fun PermRow(
    label: String,
    r: Boolean, onR: (Boolean) -> Unit,
    w: Boolean, onW: (Boolean) -> Unit,
    x: Boolean, onX: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, modifier = Modifier.width(64.dp), style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = r, onCheckedChange = onR)
            Text("R")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = w, onCheckedChange = onW)
            Text("W")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = x, onCheckedChange = onX)
            Text("X")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModSearchSheet(
    container: AppContainer,
    prefs: AppPreferencesState,
    isZh: Boolean,
    panel: PanelProfile,
    daemonId: String,
    instanceUuid: String,
    currentDir: String,
    onDismiss: () -> Unit,
    onInstalled: (String) -> Unit,
    onOpenInBrowser: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var loader by remember { mutableStateOf("") }
    var useCurseForge by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var isInstallingId by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<ModSearchResult>>(emptyList()) }
    var errMsg by remember { mutableStateOf<String?>(null) }

    fun runSearch() {
        if (query.isBlank()) return
        scope.launch {
            isSearching = true
            errMsg = null
            val res = withContext(Dispatchers.IO) {
                if (useCurseForge) {
                    container.modSearchService.searchCurseForge(query, prefs.curseForgeUserKey)
                } else {
                    container.modSearchService.searchModrinth(query, loader.takeIf { it.isNotBlank() })
                }
            }
            res.onSuccess { results = it }.onFailure { errMsg = it.message }
            isSearching = false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(tr(isZh, "模组与插件搜索 (Modrinth / CurseForge)", "Mod & Plugin Search"), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !useCurseForge, onClick = { useCurseForge = false }, label = { Text("Modrinth") })
                if (prefs.curseForgeUserKey.isNotBlank()) {
                    FilterChip(selected = useCurseForge, onClick = { useCurseForge = true }, label = { Text("CurseForge") })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(tr(isZh, "输入模组或插件名称...", "Search mods or plugins...")) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = { runSearch() }, enabled = query.isNotBlank() && !isSearching) {
                    Text(tr(isZh, "搜索", "Search"))
                }
            }
            if (!useCurseForge) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("", "paper", "fabric", "forge", "spigot").forEach { tag ->
                        FilterChip(
                            selected = loader == tag,
                            onClick = { loader = tag },
                            label = { Text(tag.ifBlank { tr(isZh, "全部端", "All") }) }
                        )
                    }
                }
            }
            errMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            if (isSearching) {
                ShimmerSkeletonBox(height = 72.dp)
            } else {
                LazyColumn(modifier = Modifier.height(300.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(results, key = { "${it.source}:${it.id}" }) { mod ->
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (!mod.iconUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = mod.iconUrl,
                                        contentDescription = mod.title,
                                        modifier = Modifier.size(44.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(mod.title, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${mod.author} · ${mod.source}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(mod.summary, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    OutlinedButton(
                                        enabled = isInstallingId == null,
                                        onClick = {
                                            scope.launch {
                                                isInstallingId = mod.id
                                                val fileInfo = if (mod.latestDownloadUrl != null && mod.latestFileName != null) {
                                                    Result.success(mod.latestDownloadUrl to mod.latestFileName)
                                                } else {
                                                    withContext(Dispatchers.IO) {
                                                        container.modSearchService.resolveModrinthLatestFile(mod.id, loader.takeIf { it.isNotBlank() }, null)
                                                    }
                                                }
                                                fileInfo.onSuccess { (dlUrl, fileName) ->
                                                    when (val up = container.fileRepository.downloadRemoteUrlToInstance(
                                                        panel, daemonId, instanceUuid, currentDir, dlUrl, fileName
                                                    )) {
                                                        is McsmResult.Success -> {
                                                            onInstalled(tr(isZh, "已安装 $fileName 到 $currentDir", "Installed $fileName to $currentDir"))
                                                            onDismiss()
                                                        }
                                                        is McsmResult.Failure -> errMsg = up.error.localized(isZh)
                                                    }
                                                }.onFailure {
                                                    onOpenInBrowser(mod.projectUrl)
                                                }
                                                isInstallingId = null
                                            }
                                        }
                                    ) {
                                        Text(if (isInstallingId == mod.id) "..." else tr(isZh, "安装", "Install"))
                                    }
                                    TextButton(onClick = { onOpenInBrowser(mod.projectUrl) }) {
                                        Text(tr(isZh, "网页", "Web"))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "${"%.1f".format(kb)} KB"
    val mb = kb / 1024.0
    if (mb < 1024.0) return "${"%.1f".format(mb)} MB"
    return "${"%.2f".format(mb / 1024.0)} GB"
}
