package com.example.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import com.example.data.model.AppLanguage
import kotlinx.serialization.Serializable

@Serializable
sealed interface StrataRoute {
    @Serializable data class Auth(val editPanelId: String? = null) : StrataRoute
    @Serializable data object Overview : StrataRoute
    @Serializable data object Instances : StrataRoute
    @Serializable data class InstanceDetail(
        val panelId: String,
        val daemonId: String,
        val instanceUuid: String,
        val instanceName: String = "",
        val initialTab: Int = 0
    ) : StrataRoute
    @Serializable data class Files(
        val panelId: String? = null,
        val daemonId: String? = null,
        val instanceUuid: String? = null
    ) : StrataRoute
    @Serializable data class TextEditor(
        val panelId: String,
        val daemonId: String,
        val instanceUuid: String,
        val remotePath: String,
        val fileSize: Long
    ) : StrataRoute
    @Serializable data class Schedules(
        val panelId: String? = null,
        val daemonId: String? = null,
        val instanceUuid: String? = null
    ) : StrataRoute
    @Serializable data class Users(val panelId: String) : StrataRoute
    @Serializable data class Docker(val panelId: String, val daemonId: String, val nodeName: String) : StrataRoute
    @Serializable data object Settings : StrataRoute
    @Serializable data object About : StrataRoute
}

val LocalIsZh = compositionLocalOf { false }

@Composable
fun rememberIsZh(language: AppLanguage): Boolean {
    val sysLang = LocalConfiguration.current.locales[0]?.language.orEmpty()
    return when (language) {
        AppLanguage.ZH -> true
        AppLanguage.EN -> false
        AppLanguage.SYSTEM -> sysLang.startsWith("zh", ignoreCase = true)
    }
}

fun tr(isZh: Boolean, zh: String, en: String): String = if (isZh) zh else en
