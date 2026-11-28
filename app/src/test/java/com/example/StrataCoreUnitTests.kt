package com.example

import androidx.compose.ui.graphics.Color
import com.example.data.adapter.McsmCapability
import com.example.data.adapter.McsmVersionAdapter
import com.example.data.adapter.OutputLogDeduplicator
import com.example.data.cloud.CloudOrchestrator
import com.example.data.cloud.CloudSigner
import com.example.data.cloud.DnsStopPolicy
import com.example.data.cloud.StopMode
import com.example.data.local.BackupCryptoManager
import com.example.data.model.PanelBackupBundle
import com.example.data.model.PanelBackupItem
import com.example.data.model.PanelProfile
import com.example.data.model.PanelVersion
import com.example.data.remote.SecretRedactor
import com.example.ui.components.InstanceUiStatus
import com.example.ui.components.ResourceTagFormatter
import com.example.ui.components.mapInstanceStatus
import com.example.ui.screens.terminal.CommandInputState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    fun `secret redactor strips bearer tokens, apikey query params, cloud secrets, and normalizes base url`() {
        val redacted = SecretRedactor.redactMessage(
            "GET https://host/api/overview?apikey=abc123def Authorization: Bearer tok999 Credential=AKID123/2026, Signature=sig999"
        )
        assertFalse(redacted.contains("abc123def"))
        assertFalse(redacted.contains("tok999"))
        assertFalse(redacted.contains("AKID123"))
        assertFalse(redacted.contains("sig999"))
        assertEquals("https://host.example.com/mcsm/", SecretRedactor.normalizeBaseUrl("https://host.example.com/mcsm"))
    }

    @Test
    fun `instance status mapping aligns with MCSManager numeric codes`() {
        assertEquals(InstanceUiStatus.RUNNING, mapInstanceStatus(3))
        assertEquals(InstanceUiStatus.BUSY, mapInstanceStatus(1))
        assertEquals(InstanceUiStatus.BUSY, mapInstanceStatus(2))
        assertEquals(InstanceUiStatus.BUSY, mapInstanceStatus(-1))
        assertEquals(InstanceUiStatus.STOPPED, mapInstanceStatus(0))
    }

    @Test
    fun `resource tag formatter enforces color thresholds and byte or bit unit formatting`() {
        assertEquals(Color(0xFFF5222D), ResourceTagFormatter.cpuColor(650f))
        assertEquals(Color(0xFFFAAD14), ResourceTagFormatter.cpuColor(250f))
        assertEquals(Color(0xFF52C41A), ResourceTagFormatter.cpuColor(45f))

        val used = (1.5 * 1024 * 1024 * 1024).toLong()
        val limit = 4L * 1024 * 1024 * 1024
        assertEquals("1.5 GB / 4 GB", ResourceTagFormatter.formatMemoryPair(used, limit))

        val bytePair = ResourceTagFormatter.formatNetworkPair(1258291L, 307200L, inBytes = true)
        assertTrue(bytePair.contains("MB/s") && bytePair.contains("KB/s"))
        val bitPair = ResourceTagFormatter.formatNetworkPair(1250000L, 125000L, inBytes = false)
        assertTrue(bitPair.contains("Mb/s"))
    }

    @Test
    fun `command input state cycles history on up and down and limits recent suggestions to 10`() {
        val hist = (1..15).map { "cmd $it" }
        val input = CommandInputState(hist)
        assertEquals(10, input.recentTen().size)
        assertEquals("cmd 1", input.recentTen().first())

        input.onValueChange("draft")
        assertEquals("cmd 1", input.navigateUp())
        assertEquals("cmd 2", input.navigateUp())
        assertEquals("cmd 1", input.navigateDown())
        assertEquals("draft", input.navigateDown())

        input.selectSuggestion("say hello")
        assertEquals("say hello", input.consumeForSubmit())
        assertEquals("", input.text)
    }

    @Test
    fun `cloud signers generate required ACS3, TC3, and AWS SigV4 authorization headers`() {
        val acs3 = CloudSigner.signAliyunAcs3(
            accessKeyId = "akTest",
            accessKeySecret = "skTest",
            host = "ecs.cn-hangzhou.aliyuncs.com",
            action = "DescribeInstances",
            version = "2014-05-26",
            queryParams = mapOf("RegionId" to "cn-hangzhou"),
            timestampMillis = 1700000000000L,
            nonce = "nonce-1"
        )
        assertTrue(acs3["Authorization"]!!.startsWith("ACS3-HMAC-SHA256 Credential=akTest"))
        assertEquals("DescribeInstances", acs3["x-acs-action"])

        val tc3 = CloudSigner.signTencentTc3(
            secretId = "tcId",
            secretKey = "tcKey",
            service = "cvm",
            host = "cvm.tencentcloudapi.com",
            region = "ap-guangzhou",
            action = "DescribeInstances",
            version = "2017-03-12",
            payloadJson = """{"InstanceIds":["ins-1"]}""",
            timestampSeconds = 1700000000L
        )
        assertTrue(tc3["Authorization"]!!.startsWith("TC3-HMAC-SHA256 Credential=tcId/"))
        assertNotNull(tc3["X-TC-Timestamp"])

        val aws = CloudSigner.signAwsSigV4(
            accessKeyId = "AKIAEXAMPLE",
            secretAccessKey = "secretKey",
            region = "us-east-1",
            service = "ec2",
            host = "ec2.us-east-1.amazonaws.com",
            formBody = "Action=DescribeInstances&Version=2016-11-15",
            timestampMillis = 1700000000000L
        )
        assertTrue(aws["Authorization"]!!.startsWith("AWS4-HMAC-SHA256 Credential=AKIAEXAMPLE/"))
        assertNotNull(aws["X-Amz-Date"])
    }

    @Test
    fun `stop dns decision tree enforces save-cost and eip policy`() {
        assertEquals(
            DnsStopPolicy.DNS_KEEP to false,
            CloudOrchestrator.evaluateStopDnsAction(StopMode.KEEP_CHARGING, hasEip = false, hasCloudflare = true)
        )
        assertEquals(
            DnsStopPolicy.DNS_KEEP to false,
            CloudOrchestrator.evaluateStopDnsAction(StopMode.SAVE_COST, hasEip = true, hasCloudflare = true)
        )
        assertEquals(
            DnsStopPolicy.DNS_DELETE to true,
            CloudOrchestrator.evaluateStopDnsAction(StopMode.SAVE_COST, hasEip = false, hasCloudflare = true)
        )
    }
}
