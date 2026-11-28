package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppLanguage
import com.example.data.model.ColorPaletteStyle
import com.example.data.model.TerminalThemeStyle
import com.example.data.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.strataPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "strata_settings"
)

data class AppPreferencesState(
    val activePanelId: String? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val paletteStyle: ColorPaletteStyle = ColorPaletteStyle.DYNAMIC,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val biometricLockEnabled: Boolean = false,
    val autoLockMinutes: Int = 5,
    val sessionTimeoutMinutes: Int = 0,
    val terminalAllowScreenshots: Boolean = false,
    val terminalFontSize: Float = 13f,
    val terminalTheme: TerminalThemeStyle = TerminalThemeStyle.DARK,
    val quickCommands: List<String> = listOf("help", "list", "save-all", "stop"),
    val notifyCrash: Boolean = true,
    val notifyLifecycle: Boolean = false,
    val notifySchedule: Boolean = true,
    val notifyDiskLow: Boolean = true,
    val diskLowThresholdPercent: Int = 10,
    val notifyNodeOffline: Boolean = true,
    val dndEnabled: Boolean = false,
    val dndStartMinuteOfDay: Int = 23 * 60,
    val dndEndMinuteOfDay: Int = 7 * 60,
    val foregroundPollingEnabled: Boolean = false,
    val modSearchEnabled: Boolean = false,
    val modPrivacyAccepted: Boolean = false,
    val curseForgeUserKey: String = "",
    val lastFileInstanceKey: String? = null,
    val groupByCustomTags: Boolean = false,
    val networkSpeedInBytes: Boolean = true,
    val showSplashScreen: Boolean = true,
    val pinHash: String = "",
    val pinSalt: String = "",
    val pinTimeoutSeconds: Int = 0, // 0=off, 60=1m, 300=5m, -1=immediate
    val cornerRadiusDp: Int = 12,
    val hapticLevel: String = "MEDIUM", // OFF, LIGHT, MEDIUM, HEAVY
    val performanceMode: Boolean = false,
    val floatingBallEnabled: Boolean = false
)

class AppPreferencesStore(private val context: Context) {

    private object Keys {
        val ACTIVE_PANEL_ID = stringPreferencesKey("active_panel_id")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PALETTE_STYLE = stringPreferencesKey("palette_style")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val BIOMETRIC_LOCK = booleanPreferencesKey("biometric_lock")
        val AUTO_LOCK_MIN = intPreferencesKey("auto_lock_min")
        val SESSION_TIMEOUT_MIN = intPreferencesKey("session_timeout_min")
        val TERMINAL_SCREENSHOTS = booleanPreferencesKey("terminal_screenshots")
        val TERMINAL_FONT_SIZE = floatPreferencesKey("terminal_font_size")
        val TERMINAL_THEME = stringPreferencesKey("terminal_theme")
        val QUICK_COMMANDS_JSON = stringPreferencesKey("quick_commands_json")
        val NOTIFY_CRASH = booleanPreferencesKey("notify_crash")
        val NOTIFY_LIFECYCLE = booleanPreferencesKey("notify_lifecycle")
        val NOTIFY_SCHEDULE = booleanPreferencesKey("notify_schedule")
        val NOTIFY_DISK_LOW = booleanPreferencesKey("notify_disk_low")
        val DISK_THRESHOLD_PCT = intPreferencesKey("disk_threshold_pct")
        val NOTIFY_NODE_OFFLINE = booleanPreferencesKey("notify_node_offline")
        val DND_ENABLED = booleanPreferencesKey("dnd_enabled")
        val DND_START = intPreferencesKey("dnd_start")
        val DND_END = intPreferencesKey("dnd_end")
        val FOREGROUND_POLLING = booleanPreferencesKey("foreground_polling")
        val MOD_SEARCH_ENABLED = booleanPreferencesKey("mod_search_enabled")
        val MOD_PRIVACY_ACCEPTED = booleanPreferencesKey("mod_privacy_accepted")
        val CURSEFORGE_USER_KEY = stringPreferencesKey("curseforge_user_key")
        val LAST_FILE_INSTANCE = stringPreferencesKey("last_file_instance")
        val GROUP_BY_TAGS = booleanPreferencesKey("group_by_tags")
        val NETWORK_SPEED_IN_BYTES = booleanPreferencesKey("network_speed_in_bytes")
        val SHOW_SPLASH = booleanPreferencesKey("show_splash")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val PIN_TIMEOUT = intPreferencesKey("pin_timeout")
        val CORNER_RADIUS = intPreferencesKey("corner_radius")
        val HAPTIC_LEVEL = stringPreferencesKey("haptic_level")
        val PERFORMANCE_MODE = booleanPreferencesKey("performance_mode")
        val FLOATING_BALL = booleanPreferencesKey("floating_ball")
    }

    val state: Flow<AppPreferencesState> = context.strataPrefsDataStore.data.map { prefs ->
        val quickCmds = prefs[Keys.QUICK_COMMANDS_JSON]?.let { raw ->
            runCatching { Json.decodeFromString<List<String>>(raw) }.getOrNull()
        } ?: listOf("help", "list", "save-all", "stop")

        AppPreferencesState(
            activePanelId = prefs[Keys.ACTIVE_PANEL_ID],
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            paletteStyle = prefs[Keys.PALETTE_STYLE]?.let { runCatching { ColorPaletteStyle.valueOf(it) }.getOrNull() } ?: ColorPaletteStyle.DYNAMIC,
            appLanguage = prefs[Keys.APP_LANGUAGE]?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() } ?: AppLanguage.SYSTEM,
            biometricLockEnabled = prefs[Keys.BIOMETRIC_LOCK] ?: false,
            autoLockMinutes = prefs[Keys.AUTO_LOCK_MIN] ?: 5,
            sessionTimeoutMinutes = prefs[Keys.SESSION_TIMEOUT_MIN] ?: 0,
            terminalAllowScreenshots = prefs[Keys.TERMINAL_SCREENSHOTS] ?: false,
            terminalFontSize = (prefs[Keys.TERMINAL_FONT_SIZE] ?: 13f).coerceIn(10f, 20f),
            terminalTheme = prefs[Keys.TERMINAL_THEME]?.let { runCatching { TerminalThemeStyle.valueOf(it) }.getOrNull() } ?: TerminalThemeStyle.DARK,
            quickCommands = quickCmds,
            notifyCrash = prefs[Keys.NOTIFY_CRASH] ?: true,
            notifyLifecycle = prefs[Keys.NOTIFY_LIFECYCLE] ?: false,
            notifySchedule = prefs[Keys.NOTIFY_SCHEDULE] ?: true,
            notifyDiskLow = prefs[Keys.NOTIFY_DISK_LOW] ?: true,
            diskLowThresholdPercent = prefs[Keys.DISK_THRESHOLD_PCT] ?: 10,
            notifyNodeOffline = prefs[Keys.NOTIFY_NODE_OFFLINE] ?: true,
            dndEnabled = prefs[Keys.DND_ENABLED] ?: false,
            dndStartMinuteOfDay = prefs[Keys.DND_START] ?: (23 * 60),
            dndEndMinuteOfDay = prefs[Keys.DND_END] ?: (7 * 60),
            foregroundPollingEnabled = prefs[Keys.FOREGROUND_POLLING] ?: false,
            modSearchEnabled = prefs[Keys.MOD_SEARCH_ENABLED] ?: false,
            modPrivacyAccepted = prefs[Keys.MOD_PRIVACY_ACCEPTED] ?: false,
            curseForgeUserKey = prefs[Keys.CURSEFORGE_USER_KEY].orEmpty(),
            lastFileInstanceKey = prefs[Keys.LAST_FILE_INSTANCE],
            groupByCustomTags = prefs[Keys.GROUP_BY_TAGS] ?: false,
            networkSpeedInBytes = prefs[Keys.NETWORK_SPEED_IN_BYTES] ?: true,
            showSplashScreen = prefs[Keys.SHOW_SPLASH] ?: true,
            pinHash = prefs[Keys.PIN_HASH].orEmpty(),
            pinSalt = prefs[Keys.PIN_SALT].orEmpty(),
            pinTimeoutSeconds = prefs[Keys.PIN_TIMEOUT] ?: 0,
            cornerRadiusDp = prefs[Keys.CORNER_RADIUS] ?: 12,
            hapticLevel = prefs[Keys.HAPTIC_LEVEL] ?: "MEDIUM",
            performanceMode = prefs[Keys.PERFORMANCE_MODE] ?: false,
            floatingBallEnabled = prefs[Keys.FLOATING_BALL] ?: false
        )
    }

    suspend fun setActivePanelId(panelId: String?) {
        context.strataPrefsDataStore.edit { prefs ->
            if (panelId == null) prefs.remove(Keys.ACTIVE_PANEL_ID) else prefs[Keys.ACTIVE_PANEL_ID] = panelId
        }
    }

    suspend fun updateTheme(mode: ThemeMode, palette: ColorPaletteStyle) {
        context.strataPrefsDataStore.edit {
            it[Keys.THEME_MODE] = mode.name
            it[Keys.PALETTE_STYLE] = palette.name
        }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.strataPrefsDataStore.edit { it[Keys.APP_LANGUAGE] = language.name }
    }

    suspend fun updateSecuritySettings(
        biometricEnabled: Boolean,
        autoLockMinutes: Int,
        sessionTimeoutMinutes: Int,
        terminalAllowScreenshots: Boolean
    ) {
        context.strataPrefsDataStore.edit {
            it[Keys.BIOMETRIC_LOCK] = biometricEnabled
            it[Keys.AUTO_LOCK_MIN] = autoLockMinutes
            it[Keys.SESSION_TIMEOUT_MIN] = sessionTimeoutMinutes
            it[Keys.TERMINAL_SCREENSHOTS] = terminalAllowScreenshots
        }
    }

    suspend fun updateTerminalPrefs(fontSize: Float, theme: TerminalThemeStyle) {
        context.strataPrefsDataStore.edit {
            it[Keys.TERMINAL_FONT_SIZE] = fontSize.coerceIn(10f, 20f)
            it[Keys.TERMINAL_THEME] = theme.name
        }
    }

    suspend fun setQuickCommands(commands: List<String>) {
        context.strataPrefsDataStore.edit {
            it[Keys.QUICK_COMMANDS_JSON] = Json.encodeToString(commands.distinct().take(20))
        }
    }

    suspend fun updateNotificationPrefs(
        notifyCrash: Boolean,
        notifyLifecycle: Boolean,
        notifySchedule: Boolean,
        notifyDiskLow: Boolean,
        diskLowThresholdPercent: Int,
        notifyNodeOffline: Boolean,
        dndEnabled: Boolean,
        dndStartMinuteOfDay: Int,
        dndEndMinuteOfDay: Int,
        foregroundPollingEnabled: Boolean
    ) {
        context.strataPrefsDataStore.edit {
            it[Keys.NOTIFY_CRASH] = notifyCrash
            it[Keys.NOTIFY_LIFECYCLE] = notifyLifecycle
            it[Keys.NOTIFY_SCHEDULE] = notifySchedule
            it[Keys.NOTIFY_DISK_LOW] = notifyDiskLow
            it[Keys.DISK_THRESHOLD_PCT] = diskLowThresholdPercent.coerceIn(2, 50)
            it[Keys.NOTIFY_NODE_OFFLINE] = notifyNodeOffline
            it[Keys.DND_ENABLED] = dndEnabled
            it[Keys.DND_START] = dndStartMinuteOfDay
            it[Keys.DND_END] = dndEndMinuteOfDay
            it[Keys.FOREGROUND_POLLING] = foregroundPollingEnabled
        }
    }

    suspend fun updateModSearchPrefs(enabled: Boolean, privacyAccepted: Boolean, curseForgeKey: String) {
        context.strataPrefsDataStore.edit {
            it[Keys.MOD_SEARCH_ENABLED] = enabled
            it[Keys.MOD_PRIVACY_ACCEPTED] = privacyAccepted
            it[Keys.CURSEFORGE_USER_KEY] = curseForgeKey.trim()
        }
    }

    suspend fun setLastFileInstanceKey(key: String) {
        context.strataPrefsDataStore.edit { it[Keys.LAST_FILE_INSTANCE] = key }
    }

    suspend fun setGroupByCustomTags(enabled: Boolean) {
        context.strataPrefsDataStore.edit { it[Keys.GROUP_BY_TAGS] = enabled }
    }

    suspend fun setNetworkSpeedInBytes(inBytes: Boolean) {
        context.strataPrefsDataStore.edit { it[Keys.NETWORK_SPEED_IN_BYTES] = inBytes }
    }

    suspend fun setShowSplashScreen(enabled: Boolean) {
        context.strataPrefsDataStore.edit { it[Keys.SHOW_SPLASH] = enabled }
    }

    suspend fun setPinCredentials(hash: String, salt: String, timeoutSec: Int) {
        context.strataPrefsDataStore.edit {
            it[Keys.PIN_HASH] = hash
            it[Keys.PIN_SALT] = salt
            it[Keys.PIN_TIMEOUT] = timeoutSec
        }
    }

    suspend fun clearPin() {
        context.strataPrefsDataStore.edit {
            it[Keys.PIN_HASH] = ""
            it[Keys.PIN_SALT] = ""
            it[Keys.PIN_TIMEOUT] = 0
        }
    }

    suspend fun setCornerRadius(radius: Int) {
        context.strataPrefsDataStore.edit { it[Keys.CORNER_RADIUS] = radius.coerceIn(4, 24) }
    }

    suspend fun setHapticLevel(level: String) {
        context.strataPrefsDataStore.edit { it[Keys.HAPTIC_LEVEL] = level }
    }

    suspend fun setPerformanceMode(enabled: Boolean) {
        context.strataPrefsDataStore.edit { it[Keys.PERFORMANCE_MODE] = enabled }
    }

    suspend fun setFloatingBallEnabled(enabled: Boolean) {
        context.strataPrefsDataStore.edit { it[Keys.FLOATING_BALL] = enabled }
    }
}
