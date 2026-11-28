package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.adapter.McsmCapability
import com.example.data.model.DiagnosticError
import com.example.data.model.FileEntry
import com.example.data.model.FileSystemStatus
import com.example.data.model.PanelProfile
import com.example.data.remote.PanelSessionCoordinator
import com.example.data.remote.SecretRedactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID

enum class UploadTaskStatus { QUEUED, UPLOADING, COMPLETED, FAILED, CANCELLED }

data class UploadTaskItem(
    val id: String = UUID.randomUUID().toString(),
    val panelProfile: PanelProfile,
    val daemonId: String,
    val instanceUuid: String,
    val targetDir: String,
    val sourceUri: Uri,
    val fileName: String,
    val totalBytes: Long,
    val uploadedBytes: Long = 0L,
    val status: UploadTaskStatus = UploadTaskStatus.QUEUED,
    val errorMessage: String? = null
) {
    val progress: Float
        get() = if (totalBytes > 0L) (uploadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

class FileRepository(
    private val context: Context,
    private val executor: McsmApiExecutor,
    private val coordinator: PanelSessionCoordinator
) {
    companion object {
        const val MAX_TEXT_EDIT_BYTES = 2L * 1024L * 1024L // 2 MB threshold
    }

    private val queueScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = mutableMapOf<String, Job>()

    private val _uploadQueue = MutableStateFlow<List<UploadTaskItem>>(emptyList())
    val uploadQueue: StateFlow<List<UploadTaskItem>> = _uploadQueue.asStateFlow()

    suspend fun listFiles(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        target: String,
        page: Int = 0,
        fileNameFilter: String = ""
    ): McsmResult<List<FileEntry>> {
        val query = buildMap {
            put("daemonId", daemonId)
            put("uuid", instanceUuid)
            put("target", target)
            put("page", page.toString())
            put("page_size", "200")
            if (fileNameFilter.isNotBlank()) put("file_name", fileNameFilter)
        }
        return when (val res = executor.getJson(profile, McsmCapability.FILE_LIST, query = query)) {
            is McsmResult.Success -> {
                val data = res.data.optJSONObject("data")
                val arr = data?.optJSONArray("items") ?: res.data.optJSONArray("data") ?: JSONArray()
                val list = buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        add(
                            FileEntry(
                                name = obj.optString("name"),
                                size = obj.optLong("size", 0L),
                                time = obj.optString("time"),
                                mode = obj.optInt("mode", 0),
                                type = obj.optInt("type", 1)
                            )
                        )
                    }
                }.sortedWith(compareBy<FileEntry> { it.type }.thenBy { it.name.lowercase() })
                McsmResult.Success(list)
            }
            is McsmResult.Failure -> res
        }
    }

    suspend fun getFileStatus(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String
    ): McsmResult<FileSystemStatus> {
        val query = mapOf("daemonId" to daemonId, "uuid" to instanceUuid)
        return when (val res = executor.getJson(profile, McsmCapability.FILE_STATUS, query = query, retryCount = 0)) {
            is McsmResult.Success -> {
                val data = res.data.optJSONObject("data") ?: JSONObject()
                val disk = data.optJSONObject("disk") ?: JSONObject()
                McsmResult.Success(
                    FileSystemStatus(
                        instanceFileTask = data.optInt("instanceFileTask", 0),
                        globalFileTask = data.optInt("globalFileTask", 0),
                        diskFreeBytes = disk.optLong("free", data.optLong("free", 0L)),
                        diskTotalBytes = disk.optLong("total", data.optLong("total", 0L)),
                        isWritable = data.optBoolean("writable", true)
                    )
                )
            }
            is McsmResult.Failure -> res
        }
    }

    suspend fun mkdir(profile: PanelProfile, daemonId: String, instanceUuid: String, target: String): McsmResult<Unit> {
        val body = JSONObject().put("target", target)
        return when (val res = executor.postJson(profile, McsmCapability.FILE_MKDIR, mapOf("daemonId" to daemonId, "uuid" to instanceUuid), body)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun touch(profile: PanelProfile, daemonId: String, instanceUuid: String, target: String): McsmResult<Unit> {
        val body = JSONObject().put("target", target)
        return when (val res = executor.postJson(profile, McsmCapability.FILE_TOUCH, mapOf("daemonId" to daemonId, "uuid" to instanceUuid), body)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun deleteFiles(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        targets: List<String>
    ): McsmResult<Unit> {
        val body = JSONObject().put("targets", JSONArray(targets))
        return when (val res = executor.deleteJson(profile, McsmCapability.FILE_DELETE, mapOf("daemonId" to daemonId, "uuid" to instanceUuid), body)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun copyFiles(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        targets: List<Pair<String, String>>
    ): McsmResult<Unit> {
        val arr = JSONArray().apply {
            targets.forEach { (src, dst) ->
                put(JSONArray().put(src).put(dst))
            }
        }
        val body = JSONObject().put("targets", arr)
        return when (val res = executor.postJson(profile, McsmCapability.FILE_COPY, mapOf("daemonId" to daemonId, "uuid" to instanceUuid), body)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun moveFiles(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        targets: List<Pair<String, String>>
    ): McsmResult<Unit> {
        val arr = JSONArray().apply {
            targets.forEach { (src, dst) ->
                put(JSONArray().put(src).put(dst))
            }
        }
        val body = JSONObject().put("targets", arr)
        return when (val res = executor.putJson(profile, McsmCapability.FILE_MOVE, mapOf("daemonId" to daemonId, "uuid" to instanceUuid), body)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun readTextFile(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        target: String,
        knownSizeBytes: Long
    ): McsmResult<String> {
        if (knownSizeBytes > MAX_TEXT_EDIT_BYTES) {
            return McsmResult.Failure(
                DiagnosticError.ApiFailure(413, "File exceeds 2 MB editor limit. Download instead.")
            )
        }
        val body = JSONObject().put("target", target)
        return when (val res = executor.putJson(profile, McsmCapability.FILE_CONTENT, mapOf("daemonId" to daemonId, "uuid" to instanceUuid), body)) {
            is McsmResult.Success -> {
                val content = res.data.optString("data")
                val bytes = content.toByteArray(Charsets.UTF_8)
                if (bytes.size > MAX_TEXT_EDIT_BYTES || !isValidUtf8Text(bytes)) {
                    McsmResult.Failure(
                        DiagnosticError.ApiFailure(415, "Binary or non-UTF-8 file cannot be edited in text editor.")
                    )
                } else {
                    McsmResult.Success(content)
                }
            }
            is McsmResult.Failure -> res
        }
    }

    suspend fun writeTextFile(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        target: String,
        text: String
    ): McsmResult<Unit> {
        val body = JSONObject().apply {
            put("target", target)
            put("text", text)
        }
        return when (val res = executor.putJson(profile, McsmCapability.FILE_CONTENT, mapOf("daemonId" to daemonId, "uuid" to instanceUuid), body)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun compressOrExtract(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        targets: List<String>,
        sourceZipOrTargetArchive: String,
        type: Int, // 1 = compress, 2 = extract
        code: String = "utf-8"
    ): McsmResult<Unit> {
        val body = JSONObject().apply {
            put("source", sourceZipOrTargetArchive)
            put("targets", JSONArray(targets))
            put("type", type)
            put("code", code)
        }
        return when (val res = executor.postJson(profile, McsmCapability.FILE_COMPRESS, mapOf("daemonId" to daemonId, "uuid" to instanceUuid), body)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun chmod(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        target: String,
        chmodOctal: Int,
        deep: Boolean
    ): McsmResult<Unit> {
        val body = JSONObject().apply {
            put("target", target)
            put("chmod", chmodOctal)
            put("deep", deep)
        }
        return when (val res = executor.putJson(profile, McsmCapability.FILE_CHMOD, mapOf("daemonId" to daemonId, "uuid" to instanceUuid), body)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    fun enqueueUpload(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        targetDir: String,
        uri: Uri,
        fileName: String,
        fileSize: Long
    ) {
        val task = UploadTaskItem(
            panelProfile = profile,
            daemonId = daemonId,
            instanceUuid = instanceUuid,
            targetDir = targetDir,
            sourceUri = uri,
            fileName = fileName,
            totalBytes = fileSize.coerceAtLeast(1L)
        )
        _uploadQueue.update { it + task }
        launchUploadTask(task.id)
    }

    fun cancelUpload(taskId: String) {
        activeJobs.remove(taskId)?.cancel()
        _uploadQueue.update { list ->
            list.map { if (it.id == taskId) it.copy(status = UploadTaskStatus.CANCELLED) else it }
        }
    }

    fun retryUpload(taskId: String) {
        _uploadQueue.update { list ->
            list.map {
                if (it.id == taskId) it.copy(status = UploadTaskStatus.QUEUED, uploadedBytes = 0L, errorMessage = null)
                else it
            }
        }
        launchUploadTask(taskId)
    }

    fun clearFinishedUploads() {
        _uploadQueue.update { list ->
            list.filter { it.status == UploadTaskStatus.QUEUED || it.status == UploadTaskStatus.UPLOADING }
        }
    }

    private fun launchUploadTask(taskId: String) {
        val job = queueScope.launch {
            val task = _uploadQueue.value.firstOrNull { it.id == taskId } ?: return@launch
            _uploadQueue.update { list ->
                list.map { if (it.id == taskId) it.copy(status = UploadTaskStatus.UPLOADING, errorMessage = null) else it }
            }
            val result = performUploadInternal(task) { uploaded ->
                _uploadQueue.update { list ->
                    list.map {
                        if (it.id == taskId) {
                            it.copy(uploadedBytes = maxOf(it.uploadedBytes, uploaded))
                        } else it
                    }
                }
            }
            when (result) {
                is McsmResult.Success -> {
                    _uploadQueue.update { list ->
                        list.map {
                            if (it.id == taskId) it.copy(status = UploadTaskStatus.COMPLETED, uploadedBytes = it.totalBytes)
                            else it
                        }
                    }
                }
                is McsmResult.Failure -> {
                    _uploadQueue.update { list ->
                        list.map {
                            if (it.id == taskId) it.copy(
                                status = UploadTaskStatus.FAILED,
                                errorMessage = result.error.messageEn
                            ) else it
                        }
                    }
                }
            }
        }
        activeJobs[taskId] = job
    }

    private suspend fun performUploadInternal(
        task: UploadTaskItem,
        onBytesProgress: (Long) -> Unit
    ): McsmResult<Unit> = withContext(Dispatchers.IO) {
        try {
            val credRes = executor.postJson(
                task.panelProfile,
                McsmCapability.FILE_UPLOAD_CREDENTIAL,
                query = mapOf(
                    "daemonId" to task.daemonId,
                    "uuid" to task.instanceUuid,
                    "upload_dir" to task.targetDir
                )
            )
            if (credRes is McsmResult.Failure) return@withContext credRes

            val data = (credRes as McsmResult.Success).data.optJSONObject("data") ?: JSONObject()
            val addr = data.optString("addr")
            val password = data.optString("password")
            val client = coordinator.getOrCreateClient(task.panelProfile)

            val tempFile = File.createTempFile("strata_up_", ".tmp", context.cacheDir)
            try {
                context.contentResolver.openInputStream(task.sourceUri)?.use { input ->
                    FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                } ?: return@withContext McsmResult.Failure(DiagnosticError.ApiFailure(-1, "Unable to open selected file"))

                val uploadUrl = if (addr.isNotBlank() && password.isNotBlank()) {
                    val base = normalizeHttpAddr(addr, task.panelProfile.baseUrl)
                    "$base/upload/$password?unzip=false"
                } else {
                    "${task.panelProfile.baseUrl}api/files/upload"
                }

                val progressBody = object : RequestBody() {
                    override fun contentType(): MediaType? = "application/octet-stream".toMediaTypeOrNull()
                    override fun contentLength(): Long = tempFile.length()
                    override fun writeTo(sink: BufferedSink) {
                        val buffer = ByteArray(16 * 1024)
                        var uploaded = 0L
                        tempFile.inputStream().use { fis ->
                            var read: Int
                            while (fis.read(buffer).also { read = it } != -1) {
                                sink.write(buffer, 0, read)
                                uploaded += read
                                onBytesProgress(uploaded)
                            }
                        }
                    }
                }
                val part = MultipartBody.Part.createFormData("file", task.fileName, progressBody)
                val resp = client.apiService.uploadMultipart(uploadUrl, emptyMap(), part)
                if (resp.isSuccessful) {
                    McsmResult.Success(Unit)
                } else {
                    McsmResult.Failure(PanelSessionCoordinator.classifyHttpCode(resp.code(), resp.errorBody()?.string()))
                }
            } finally {
                tempFile.delete()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            McsmResult.Failure(PanelSessionCoordinator.classifyThrowable(t))
        }
    }

    suspend fun downloadToUri(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        remotePath: String,
        destUri: Uri,
        onProgress: (Float) -> Unit
    ): McsmResult<Unit> = withContext(Dispatchers.IO) {
        try {
            val credRes = executor.postJson(
                profile,
                McsmCapability.FILE_DOWNLOAD_CREDENTIAL,
                query = mapOf(
                    "daemonId" to daemonId,
                    "uuid" to instanceUuid,
                    "file_name" to remotePath
                )
            )
            if (credRes is McsmResult.Failure) return@withContext credRes

            val data = (credRes as McsmResult.Success).data.optJSONObject("data") ?: JSONObject()
            val addr = data.optString("addr")
            val password = data.optString("password")
            val client = coordinator.getOrCreateClient(profile)

            val downloadUrl = if (addr.isNotBlank() && password.isNotBlank()) {
                val base = normalizeHttpAddr(addr, profile.baseUrl)
                val encodedName = URLEncoder.encode(remotePath.substringAfterLast('/'), "UTF-8")
                "$base/download/$password/$encodedName"
            } else {
                "${profile.baseUrl}api/files/download?daemonId=$daemonId&uuid=$instanceUuid&file_name=${URLEncoder.encode(remotePath, "UTF-8")}"
            }

            val resp = client.apiService.downloadStreaming(downloadUrl)
            if (!resp.isSuccessful) {
                return@withContext McsmResult.Failure(PanelSessionCoordinator.classifyHttpCode(resp.code(), resp.errorBody()?.string()))
            }

            val body = resp.body() ?: return@withContext McsmResult.Failure(DiagnosticError.ApiFailure(-1, "Empty download stream"))
            val total = body.contentLength()
            var copied = 0L
            var lastReported = 0f

            context.contentResolver.openOutputStream(destUri)?.use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(16 * 1024)
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        out.write(buf, 0, read)
                        copied += read
                        if (total > 0L) {
                            val next = (copied.toFloat() / total).coerceIn(0f, 1f)
                            if (next >= lastReported) {
                                lastReported = next
                                onProgress(next)
                            }
                        }
                    }
                }
            } ?: return@withContext McsmResult.Failure(DiagnosticError.ApiFailure(-1, "Cannot open destination URI"))

            onProgress(1f)
            McsmResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            McsmResult.Failure(PanelSessionCoordinator.classifyThrowable(t))
        }
    }

    suspend fun downloadRemoteUrlToInstance(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        targetDir: String,
        remoteFileUrl: String,
        fileName: String
    ): McsmResult<Unit> = withContext(Dispatchers.IO) {
        // Fetch external file via clean OkHttp (without panel secrets) into temp file, then upload to instance
        val cleanClient = okhttp3.OkHttpClient()
        val tempFile = File.createTempFile("strata_mod_", ".jar", context.cacheDir)
        try {
            val req = okhttp3.Request.Builder()
                .url(remoteFileUrl)
                .header("User-Agent", "StrataForMCSManager/1.0")
                .build()
            cleanClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext McsmResult.Failure(DiagnosticError.ApiFailure(resp.code, "External mod download failed"))
                }
                resp.body?.byteStream()?.use { input ->
                    FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                }
            }
            val uri = Uri.fromFile(tempFile)
            performUploadInternal(
                UploadTaskItem(
                    panelProfile = profile,
                    daemonId = daemonId,
                    instanceUuid = instanceUuid,
                    targetDir = targetDir,
                    sourceUri = uri,
                    fileName = fileName,
                    totalBytes = tempFile.length().coerceAtLeast(1L)
                ),
                onBytesProgress = {}
            )
        } catch (t: Throwable) {
            McsmResult.Failure(DiagnosticError.ApiFailure(-1, SecretRedactor.redactMessage(t.message)))
        } finally {
            tempFile.delete()
        }
    }

    private fun normalizeHttpAddr(addr: String, panelBaseUrl: String): String {
        val trimmed = addr.trim().trimEnd('/')
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        val scheme = if (panelBaseUrl.startsWith("https://", ignoreCase = true)) "https://" else "http://"
        return scheme + trimmed
    }

    private fun isValidUtf8Text(bytes: ByteArray): Boolean {
        if (bytes.any { it == 0.toByte() }) return false
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
            true
        } catch (_: Exception) {
            false
        }
    }
}
