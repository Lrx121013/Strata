package com.example.data.cloud

import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Pure Kotlin cryptographic request signers for Aliyun (ACS3-HMAC-SHA256),
 * Tencent Cloud (TC3-HMAC-SHA256), and AWS (AWS4-HMAC-SHA256 / SigV4).
 * Zero third-party cloud SDK dependencies.
 */
object CloudSigner {

    fun sha256Hex(input: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input)
        return digest.toHex()
    }

    fun sha256Hex(input: String): String = sha256Hex(input.toByteArray(Charsets.UTF_8))

    fun hmacSha256(key: ByteArray, data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
    }

    fun hmacSha256Hex(key: ByteArray, data: String): String = hmacSha256(key, data).toHex()

    fun percentEncode(value: String): String =
        URLEncoder.encode(value, "UTF-8")
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~")

    fun canonicalQuery(params: Map<String, String>): String =
        params.entries
            .sortedBy { it.key }
            .joinToString("&") { "${percentEncode(it.key)}=${percentEncode(it.value)}" }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    /**
     * Aliyun OpenAPI V3 Signature (ACS3-HMAC-SHA256).
     * Returns full HTTP headers to attach to the POST/GET request.
     */
    fun signAliyunAcs3(
        accessKeyId: String,
        accessKeySecret: String,
        host: String,
        action: String,
        version: String,
        queryParams: Map<String, String> = emptyMap(),
        body: String = "",
        timestampMillis: Long = System.currentTimeMillis(),
        nonce: String = UUID.randomUUID().toString()
    ): Map<String, String> {
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val xAcsDate = isoFormat.format(Date(timestampMillis))
        val bodyHash = sha256Hex(body)
        val canonicalQueryString = canonicalQuery(queryParams)

        val headersMap = sortedMapOf(
            "host" to host,
            "x-acs-action" to action,
            "x-acs-content-sha256" to bodyHash,
            "x-acs-date" to xAcsDate,
            "x-acs-signature-nonce" to nonce,
            "x-acs-version" to version
        )
        val canonicalHeaders = headersMap.entries.joinToString("\n") { "${it.key}:${it.value}" } + "\n"
        val signedHeaders = headersMap.keys.joinToString(";")
        val method = if (body.isEmpty()) "GET" else "POST"
        val canonicalRequest = buildString {
            append(method).append('\n')
            append("/").append('\n')
            append(canonicalQueryString).append('\n')
            append(canonicalHeaders).append('\n')
            append(signedHeaders).append('\n')
            append(bodyHash)
        }
        val hashedCanonicalRequest = sha256Hex(canonicalRequest)
        val stringToSign = "ACS3-HMAC-SHA256\n$hashedCanonicalRequest"
        val signature = hmacSha256Hex(accessKeySecret.toByteArray(Charsets.UTF_8), stringToSign)

        val authorization = "ACS3-HMAC-SHA256 Credential=$accessKeyId,SignedHeaders=$signedHeaders,Signature=$signature"
        return linkedMapOf(
            "Host" to host,
            "x-acs-action" to action,
            "x-acs-version" to version,
            "x-acs-date" to xAcsDate,
            "x-acs-signature-nonce" to nonce,
            "x-acs-content-sha256" to bodyHash,
            "Authorization" to authorization
        )
    }

    /**
     * Tencent Cloud API v3 Signature (TC3-HMAC-SHA256).
     */
    fun signTencentTc3(
        secretId: String,
        secretKey: String,
        service: String,
        host: String,
        region: String,
        action: String,
        version: String,
        payloadJson: String,
        timestampSeconds: Long = System.currentTimeMillis() / 1000L
    ): Map<String, String> {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val date = dateFormat.format(Date(timestampSeconds * 1000L))
        val contentType = "application/json; charset=utf-8"
        val canonicalHeaders = "content-type:$contentType\nhost:$host\nx-tc-action:${action.lowercase(Locale.US)}\n"
        val signedHeaders = "content-type;host;x-tc-action"
        val hashedPayload = sha256Hex(payloadJson)

        val canonicalRequest = buildString {
            append("POST\n")
            append("/\n")
            append("\n")
            append(canonicalHeaders).append('\n')
            append(signedHeaders).append('\n')
            append(hashedPayload)
        }
        val credentialScope = "$date/$service/tc3_request"
        val stringToSign = buildString {
            append("TC3-HMAC-SHA256\n")
            append(timestampSeconds).append('\n')
            append(credentialScope).append('\n')
            append(sha256Hex(canonicalRequest))
        }

        val secretDate = hmacSha256("TC3$secretKey".toByteArray(Charsets.UTF_8), date)
        val secretService = hmacSha256(secretDate, service)
        val secretSigning = hmacSha256(secretService, "tc3_request")
        val signature = hmacSha256Hex(secretSigning, stringToSign)

        val authorization = "TC3-HMAC-SHA256 Credential=$secretId/$credentialScope, SignedHeaders=$signedHeaders, Signature=$signature"
        return linkedMapOf(
            "Host" to host,
            "Content-Type" to contentType,
            "X-TC-Action" to action,
            "X-TC-Version" to version,
            "X-TC-Timestamp" to timestampSeconds.toString(),
            "X-TC-Region" to region,
            "Authorization" to authorization
        )
    }

    /**
     * AWS Signature Version 4 (AWS4-HMAC-SHA256) for EC2 Query API POST requests.
     */
    fun signAwsSigV4(
        accessKeyId: String,
        secretAccessKey: String,
        region: String,
        service: String,
        host: String,
        formBody: String,
        timestampMillis: Long = System.currentTimeMillis()
    ): Map<String, String> {
        val amzDateFmt = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val dateStampFmt = SimpleDateFormat("yyyyMMdd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val amzDate = amzDateFmt.format(Date(timestampMillis))
        val dateStamp = dateStampFmt.format(Date(timestampMillis))
        val contentType = "application/x-www-form-urlencoded; charset=utf-8"
        val payloadHash = sha256Hex(formBody)

        val canonicalHeaders = "content-type:$contentType\nhost:$host\nx-amz-content-sha256:$payloadHash\nx-amz-date:$amzDate\n"
        val signedHeaders = "content-type;host;x-amz-content-sha256;x-amz-date"

        val canonicalRequest = buildString {
            append("POST\n")
            append("/\n")
            append("\n")
            append(canonicalHeaders).append('\n')
            append(signedHeaders).append('\n')
            append(payloadHash)
        }
        val credentialScope = "$dateStamp/$region/$service/aws4_request"
        val stringToSign = buildString {
            append("AWS4-HMAC-SHA256\n")
            append(amzDate).append('\n')
            append(credentialScope).append('\n')
            append(sha256Hex(canonicalRequest))
        }

        val kDate = hmacSha256("AWS4$secretAccessKey".toByteArray(Charsets.UTF_8), dateStamp)
        val kRegion = hmacSha256(kDate, region)
        val kService = hmacSha256(kRegion, service)
        val kSigning = hmacSha256(kService, "aws4_request")
        val signature = hmacSha256Hex(kSigning, stringToSign)

        val authorization = "AWS4-HMAC-SHA256 Credential=$accessKeyId/$credentialScope, SignedHeaders=$signedHeaders, Signature=$signature"
        return linkedMapOf(
            "Host" to host,
            "Content-Type" to contentType,
            "X-Amz-Date" to amzDate,
            "X-Amz-Content-Sha256" to payloadHash,
            "Authorization" to authorization
        )
    }
}
