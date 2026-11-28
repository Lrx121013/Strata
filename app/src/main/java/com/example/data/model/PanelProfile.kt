package com.example.data.model

import kotlinx.serialization.Serializable

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class ColorPaletteStyle { DYNAMIC, CONSOLE }
enum class AppLanguage { SYSTEM, ZH, EN }
enum class TerminalThemeStyle { DARK, LIGHT, HIGH_CONTRAST }

@Serializable
enum class AuthType { API_KEY, USERNAME_PASSWORD }

@Serializable
enum class TlsTrustMode {
    SYSTEM,
    CUSTOM_CA,
    TRUST_ONCE,
    PINNING
}

@Serializable
enum class UserRole(val permissionLevel: Int) {
    GUEST(1),
    USER(5),
    ADMIN(10);

    val isAdmin: Boolean get() = permissionLevel >= 10
    val canOperate: Boolean get() = permissionLevel >= 5

    companion object {
        fun fromPermission(level: Int?): UserRole = when {
            level == null -> GUEST
            level >= 10 -> ADMIN
            level >= 1 -> USER
            else -> GUEST
        }

        fun fromString(name: String?): UserRole = when (name?.uppercase()) {
            "ADMIN", "10" -> ADMIN
            "USER", "1", "5" -> USER
            else -> GUEST
        }
    }
}

@Serializable
enum class PanelVersion { V9, V10, UNKNOWN }

@Serializable
enum class DaemonVersion { V3, V4, UNKNOWN }

@Serializable
data class PanelProfile(
    val id: String,
    val name: String,
    val baseUrl: String,
    val authType: AuthType = AuthType.API_KEY,
    val legacyQueryAuthMode: Boolean = false,
    val tlsMode: TlsTrustMode = TlsTrustMode.SYSTEM,
    val customCaPem: String? = null,
    val certPinSha256: String? = null,
    val detectedPanelVersion: PanelVersion = PanelVersion.UNKNOWN,
    val detectedVersionLabel: String = "",
    val username: String = "",
    val userUuid: String = "",
    val userRole: UserRole = UserRole.GUEST,
    val lastLatencyMs: Long? = null,
    val lastCheckedAt: Long? = null,
    val isReachable: Boolean = true,
    val lastErrorSummary: String? = null
)

@Serializable
data class PanelBackupBundle(
    val formatVersion: Int = 1,
    val exportedAt: Long,
    val includesSecrets: Boolean,
    val items: List<PanelBackupItem>
)

@Serializable
data class PanelBackupItem(
    val profile: PanelProfile,
    val apiKey: String? = null,
    val usernameSecret: String? = null,
    val passwordSecret: String? = null
)

data class PanelSecrets(
    val apiKey: String = "",
    val username: String = "",
    val password: String = "",
    val sessionCookie: String = ""
)

data class ConnectionTestResult(
    val success: Boolean,
    val latencyMs: Long = 0,
    val panelVersion: PanelVersion = PanelVersion.UNKNOWN,
    val panelVersionLabel: String = "",
    val userRole: UserRole = UserRole.GUEST,
    val username: String = "",
    val userUuid: String = "",
    val error: DiagnosticError? = null,
    val serverCertSha256: String? = null
)
