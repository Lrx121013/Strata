package com.example.data.remote

import com.example.data.model.ModSearchResult
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Isolated third-party mod search client (A9.2).
 * Never attaches MCSManager panel API keys or credentials.
 * Uses explicit User-Agent and only uses user-provided CurseForge key if supplied.
 */
class ModSearchApiService {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun searchModrinth(
        query: String,
        loader: String? = null,
        gameVersion: String? = null
    ): Result<List<ModSearchResult>> = runCatching {
        val facets = buildList {
            if (!loader.isNullOrBlank()) add("[\"categories:${loader.lowercase()}\"]")
            if (!gameVersion.isNullOrBlank()) add("[\"versions:$gameVersion\"]")
        }
        val facetParam = if (facets.isNotEmpty()) {
            "&facets=" + URLEncoder.encode("[${facets.joinToString(",")}]", "UTF-8")
        } else {
            ""
        }
        val url = "https://api.modrinth.com/v2/search?query=${URLEncoder.encode(query, "UTF-8")}&limit=20$facetParam"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "StrataForMCSManager/1.0 (Android; Lrxstudio)")
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("Modrinth HTTP ${resp.code}")
            }
            val body = resp.body?.string().orEmpty()
            val root = JSONObject(body)
            val hits = root.optJSONArray("hits") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until hits.length()) {
                    val item = hits.getJSONObject(i)
                    val slug = item.optString("slug")
                    val id = item.optString("project_id")
                    add(
                        ModSearchResult(
                            id = id,
                            title = item.optString("title"),
                            summary = item.optString("description"),
                            author = item.optString("author"),
                            iconUrl = item.optString("icon_url").takeIf { it.isNotBlank() },
                            downloads = item.optLong("downloads"),
                            latestDownloadUrl = null,
                            latestFileName = null,
                            projectUrl = "https://modrinth.com/mod/$slug",
                            source = "Modrinth"
                        )
                    )
                }
            }
        }
    }

    fun resolveModrinthLatestFile(
        projectId: String,
        loader: String?,
        gameVersion: String?
    ): Result<Pair<String, String>> = runCatching {
        val url = "https://api.modrinth.com/v2/project/$projectId/version"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "StrataForMCSManager/1.0 (Android; Lrxstudio)")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Modrinth version HTTP ${resp.code}")
            val arr = org.json.JSONArray(resp.body?.string().orEmpty())
            for (i in 0 until arr.length()) {
                val ver = arr.getJSONObject(i)
                val files = ver.optJSONArray("files") ?: continue
                if (files.length() == 0) continue
                val loadersArr = ver.optJSONArray("loaders")
                val versionsArr = ver.optJSONArray("game_versions")
                val loaderOk = loader.isNullOrBlank() || jsonArrayContains(loadersArr, loader.lowercase())
                val versionOk = gameVersion.isNullOrBlank() || jsonArrayContains(versionsArr, gameVersion)
                if (loaderOk && versionOk) {
                    val f = files.getJSONObject(0)
                    return@runCatching f.getString("url") to f.getString("filename")
                }
            }
            val firstFile = arr.getJSONObject(0).getJSONArray("files").getJSONObject(0)
            firstFile.getString("url") to firstFile.getString("filename")
        }
    }

    fun searchCurseForge(
        query: String,
        userApiKey: String
    ): Result<List<ModSearchResult>> = runCatching {
        require(userApiKey.isNotBlank()) { "CurseForge API key required" }
        val url = "https://api.curseforge.com/v1/mods/search?gameId=432&searchFilter=${URLEncoder.encode(query, "UTF-8")}&pageSize=20"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "StrataForMCSManager/1.0 (Android; Lrxstudio)")
            .header("x-api-key", userApiKey.trim())
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("CurseForge HTTP ${resp.code}")
            val data = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data")
                ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until data.length()) {
                    val item = data.getJSONObject(i)
                    val logo = item.optJSONObject("logo")?.optString("thumbnailUrl")
                    val links = item.optJSONObject("links")
                    val latestFiles = item.optJSONArray("latestFiles")
                    val firstFile = if (latestFiles != null && latestFiles.length() > 0) latestFiles.getJSONObject(0) else null
                    add(
                        ModSearchResult(
                            id = item.optInt("id").toString(),
                            title = item.optString("name"),
                            summary = item.optString("summary"),
                            author = item.optJSONArray("authors")?.optJSONObject(0)?.optString("name").orEmpty(),
                            iconUrl = logo?.takeIf { it.isNotBlank() },
                            downloads = item.optLong("downloadCount"),
                            latestDownloadUrl = firstFile?.optString("downloadUrl")?.takeIf { it.isNotBlank() },
                            latestFileName = firstFile?.optString("fileName")?.takeIf { it.isNotBlank() },
                            projectUrl = links?.optString("websiteUrl").orEmpty(),
                            source = "CurseForge"
                        )
                    )
                }
            }
        }
    }

    private fun jsonArrayContains(arr: org.json.JSONArray?, value: String): Boolean {
        if (arr == null) return false
        for (i in 0 until arr.length()) {
            if (arr.optString(i).equals(value, ignoreCase = true)) return true
        }
        return false
    }
}
