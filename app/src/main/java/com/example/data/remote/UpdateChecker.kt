package com.example.data.remote

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

object UpdateChecker {
    private const val GITHUB_RELEASES_URL = "https://api.github.com/repos/lrxstudio/Strata/releases/latest"

    data class ReleaseInfo(
        val versionName: String,
        val releaseUrl: String,
        val releaseNotes: String
    )

    suspend fun checkForUpdate(client: OkHttpClient, currentVersion: String): ReleaseInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(GITHUB_RELEASES_URL).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val tagName = json.optString("tag_name", "").removePrefix("v")
                val htmlUrl = json.optString("html_url", "https://github.com/lrxstudio/Strata/releases")
                val notes = json.optString("body", "")
                if (tagName.isNotBlank() && tagName != currentVersion) {
                    ReleaseInfo(versionName = tagName, releaseUrl = htmlUrl, releaseNotes = notes)
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    fun openReleaseBrowser(context: Context, url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
