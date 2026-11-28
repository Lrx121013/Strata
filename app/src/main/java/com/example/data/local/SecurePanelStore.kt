package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.data.cloud.CloudSecrets
import com.example.data.model.PanelSecrets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.GeneralSecurityException

/**
 * Hardware-backed EncryptedSharedPreferences store isolated per panelId.
 * Excluded from Android cloud backup & device transfer via backup_rules.xml and data_extraction_rules.xml.
 * Gracefully recovers from Keystore / AEADBadTagException corruption without crashing.
 */
class SecurePanelStore(private val context: Context) {

    companion object {
        const val PREFS_FILE_NAME = "strata_secure_panel_prefs"
        private const val KEY_PREFIX_API = "api_key_"
        private const val KEY_PREFIX_USER = "user_"
        private const val KEY_PREFIX_PASS = "pass_"
        private const val KEY_PREFIX_COOKIE = "cookie_"
        private const val KEY_PREFIX_CLOUD_AK = "cloud_ak_"
        private const val KEY_PREFIX_CLOUD_SK = "cloud_sk_"
        private const val KEY_PREFIX_CLOUD_CF = "cloud_cf_"
    }

    private val _corruptedPanels = MutableStateFlow<Set<String>>(emptySet())
    val corruptedPanels: StateFlow<Set<String>> = _corruptedPanels.asStateFlow()

    @Volatile
    private var cachedPrefs: SharedPreferences? = null

    private fun getOrCreatePrefs(): SharedPreferences? {
        cachedPrefs?.let { return it }
        return synchronized(this) {
            cachedPrefs?.let { return it }
            try {
                createEncryptedPrefs().also { cachedPrefs = it }
            } catch (e: GeneralSecurityException) {
                // Keystore master key mismatch (e.g. OS backup restore / hardware key reset):
                // wipe corrupted encrypted XML so the app recovers gracefully and prompts re-entry.
                wipeCorruptedFile()
                try {
                    createEncryptedPrefs().also { cachedPrefs = it }
                } catch (_: Exception) {
                    null
                }
            } catch (_: Exception) {
                wipeCorruptedFile()
                null
            }
        }
    }

    private fun createEncryptedPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            PREFS_FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun wipeCorruptedFile() {
        runCatching {
            context.deleteSharedPreferences(PREFS_FILE_NAME)
        }
        cachedPrefs = null
    }

    fun saveSecrets(panelId: String, secrets: PanelSecrets) {
        val prefs = getOrCreatePrefs() ?: return
        try {
            prefs.edit()
                .putString("$KEY_PREFIX_API$panelId", secrets.apiKey)
                .putString("$KEY_PREFIX_USER$panelId", secrets.username)
                .putString("$KEY_PREFIX_PASS$panelId", secrets.password)
                .putString("$KEY_PREFIX_COOKIE$panelId", secrets.sessionCookie)
                .apply()
            _corruptedPanels.value = _corruptedPanels.value - panelId
        } catch (_: Exception) {
            markCorruptedAndClear(panelId)
        }
    }

    fun updateSessionCookie(panelId: String, cookie: String) {
        val prefs = getOrCreatePrefs() ?: return
        try {
            prefs.edit().putString("$KEY_PREFIX_COOKIE$panelId", cookie).apply()
        } catch (_: Exception) {
            markCorruptedAndClear(panelId)
        }
    }

    fun getSecrets(panelId: String): PanelSecrets {
        val prefs = getOrCreatePrefs() ?: run {
            _corruptedPanels.value = _corruptedPanels.value + panelId
            return PanelSecrets()
        }
        return try {
            PanelSecrets(
                apiKey = prefs.getString("$KEY_PREFIX_API$panelId", "").orEmpty(),
                username = prefs.getString("$KEY_PREFIX_USER$panelId", "").orEmpty(),
                password = prefs.getString("$KEY_PREFIX_PASS$panelId", "").orEmpty(),
                sessionCookie = prefs.getString("$KEY_PREFIX_COOKIE$panelId", "").orEmpty()
            )
        } catch (_: Exception) {
            markCorruptedAndClear(panelId)
            PanelSecrets()
        }
    }

    fun saveCloudSecrets(panelId: String, secrets: CloudSecrets) {
        val prefs = getOrCreatePrefs() ?: return
        try {
            prefs.edit()
                .putString("$KEY_PREFIX_CLOUD_AK$panelId", secrets.accessKeyId)
                .putString("$KEY_PREFIX_CLOUD_SK$panelId", secrets.accessKeySecret)
                .putString("$KEY_PREFIX_CLOUD_CF$panelId", secrets.cloudflareToken)
                .apply()
            _corruptedPanels.value = _corruptedPanels.value - panelId
        } catch (_: Exception) {
            markCorruptedAndClear(panelId)
        }
    }

    fun getCloudSecrets(panelId: String): CloudSecrets {
        val prefs = getOrCreatePrefs() ?: return CloudSecrets()
        return try {
            CloudSecrets(
                accessKeyId = prefs.getString("$KEY_PREFIX_CLOUD_AK$panelId", "").orEmpty(),
                accessKeySecret = prefs.getString("$KEY_PREFIX_CLOUD_SK$panelId", "").orEmpty(),
                cloudflareToken = prefs.getString("$KEY_PREFIX_CLOUD_CF$panelId", "").orEmpty()
            )
        } catch (_: Exception) {
            markCorruptedAndClear(panelId)
            CloudSecrets()
        }
    }

    fun removeCloudSecrets(panelId: String) {
        val prefs = getOrCreatePrefs() ?: return
        runCatching {
            prefs.edit()
                .remove("$KEY_PREFIX_CLOUD_AK$panelId")
                .remove("$KEY_PREFIX_CLOUD_SK$panelId")
                .remove("$KEY_PREFIX_CLOUD_CF$panelId")
                .apply()
        }
    }

    fun removeSecrets(panelId: String) {
        val prefs = getOrCreatePrefs() ?: return
        runCatching {
            prefs.edit()
                .remove("$KEY_PREFIX_API$panelId")
                .remove("$KEY_PREFIX_USER$panelId")
                .remove("$KEY_PREFIX_PASS$panelId")
                .remove("$KEY_PREFIX_COOKIE$panelId")
                .remove("$KEY_PREFIX_CLOUD_AK$panelId")
                .remove("$KEY_PREFIX_CLOUD_SK$panelId")
                .remove("$KEY_PREFIX_CLOUD_CF$panelId")
                .apply()
        }
        _corruptedPanels.value = _corruptedPanels.value - panelId
    }

    fun acknowledgeCorruption(panelId: String) {
        _corruptedPanels.value = _corruptedPanels.value - panelId
    }

    private fun markCorruptedAndClear(panelId: String) {
        _corruptedPanels.value = _corruptedPanels.value + panelId
        runCatching {
            cachedPrefs?.edit()
                ?.remove("$KEY_PREFIX_API$panelId")
                ?.remove("$KEY_PREFIX_USER$panelId")
                ?.remove("$KEY_PREFIX_PASS$panelId")
                ?.remove("$KEY_PREFIX_COOKIE$panelId")
                ?.apply()
        }
    }
}
