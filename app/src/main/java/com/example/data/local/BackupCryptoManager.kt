package com.example.data.local

import com.example.data.model.PanelBackupBundle
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts and decrypts multi-panel configuration backups using PBKDF2WithHmacSHA256 + AES-256-GCM.
 * Supports both full encrypted-secret export and metadata-only export.
 */
object BackupCryptoManager {
    private const val HEADER = "STRATA_BACKUP_V1"
    private const val KDF_ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encryptBundle(bundle: PanelBackupBundle, passphrase: String): String {
        require(passphrase.length >= 4) { "Passphrase must be at least 4 characters" }
        val sanitized = if (bundle.includesSecrets) {
            bundle
        } else {
            bundle.copy(
                items = bundle.items.map {
                    it.copy(apiKey = null, usernameSecret = null, passwordSecret = null)
                }
            )
        }
        val plaintext = json.encodeToString(sanitized).toByteArray(Charsets.UTF_8)
        val rng = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { rng.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { rng.nextBytes(it) }
        val key = deriveKey(passphrase, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext)

        return listOf(
            HEADER,
            salt.toByteString().base64(),
            iv.toByteString().base64(),
            ciphertext.toByteString().base64()
        ).joinToString(":")
    }

    fun decryptBundle(encodedPayload: String, passphrase: String): Result<PanelBackupBundle> {
        return runCatching {
            val parts = encodedPayload.trim().split(":")
            require(parts.size == 4 && parts[0] == HEADER) { "Invalid backup format" }
            val salt = parts[1].decodeBase64()?.toByteArray() ?: error("Invalid salt")
            val iv = parts[2].decodeBase64()?.toByteArray() ?: error("Invalid iv")
            val ciphertext = parts[3].decodeBase64()?.toByteArray() ?: error("Invalid payload")

            val key = deriveKey(passphrase, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            val plaintext = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
            json.decodeFromString<PanelBackupBundle>(plaintext)
        }
    }

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, KDF_ITERATIONS, KEY_LENGTH_BITS)
        val raw = factory.generateSecret(spec).encoded
        return SecretKeySpec(raw, "AES")
    }
}
