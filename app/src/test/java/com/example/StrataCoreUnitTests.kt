package com.example

import com.example.data.adapter.McsmCapability
import com.example.data.adapter.McsmVersionAdapter
import com.example.data.adapter.OutputLogDeduplicator
import com.example.data.local.BackupCryptoManager
import com.example.data.model.PanelBackupBundle
import com.example.data.model.PanelBackupItem
import com.example.data.model.PanelProfile
import com.example.data.model.PanelVersion
import com.example.data.remote.SecretRedactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrataCoreUnitTests {

    @Test
    fun `version adapter maps v9 vs v10 instance list cleanly without leading slash`() {
        val v9 = McsmVersionAdapter.resolveEndpoint(McsmCapability.INSTANCE_LIST, PanelVersion.V9)
        val v10 = McsmVersionAdapter.resolveEndpoint(McsmCapability.INSTANCE_LIST, PanelVersion.V10)
        assertFalse(v9.relativePath.startsWith("/"))
        assertFalse(v10.relativePath.startsWith("/"))
        assertTrue(v9.relativePath != v10.relativePath)
    }

    @Test
    fun `output log deduplicator extracts only appended lines`() {
        val dedup = OutputLogDeduplicator()
        val first = "[10:00:01] Server starting\n[10:00:02] Done!\n"
        val d1 = dedup.extractDelta(first, isFullSnapshot = true)
        assertEquals(first, d1)

        val d2 = dedup.extractDelta(first, isFullSnapshot = true)
        assertEquals("", d2)

        val second = first + "[10:00:03] Player joined\n"
        val d3 = dedup.extractDelta(second, isFullSnapshot = true)
        assertTrue(d3.contains("Player joined"))
        assertFalse(d3.contains("Server starting"))
    }

    @Test
    fun `backup crypto manager roundtrips encrypted bundle and rejects wrong passphrase`() {
        val bundle = PanelBackupBundle(
            exportedAt = 123456789L,
            includesSecrets = true,
            items = listOf(
                PanelBackupItem(
                    profile = PanelProfile(id = "p1", name = "Prod", baseUrl = "https://panel.example.com/mcsm/"),
                    apiKey = "secret-api-key-123"
                )
            )
        )
        val encrypted = BackupCryptoManager.encryptBundle(bundle, "strong-passphrase")
        assertFalse(encrypted.contains("secret-api-key-123"))

        val decrypted = BackupCryptoManager.decryptBundle(encrypted, "strong-passphrase")
        assertTrue(decrypted.isSuccess)
        assertEquals("secret-api-key-123", decrypted.getOrNull()?.items?.first()?.apiKey)

        val wrong = BackupCryptoManager.decryptBundle(encrypted, "wrong-passphrase")
        assertTrue(wrong.isFailure)
    }

    @Test
    fun `secret redactor strips bearer tokens, apikey query params, and normalizes base url`() {
        val redacted = SecretRedactor.redactMessage("GET https://host/api/overview?apikey=abc123def Authorization: Bearer tok999")
        assertFalse(redacted.contains("abc123def"))
        assertFalse(redacted.contains("tok999"))
        assertEquals("https://host.example.com/mcsm/", SecretRedactor.normalizeBaseUrl("https://host.example.com/mcsm"))
    }
}
