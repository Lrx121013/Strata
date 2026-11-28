package com.example.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object SecretRedactor {
    private val querySecretRegex = Regex(
        """([?&](?:apikey|api_key|token|password|pwd|secret|key)=)([^&\s]+)""",
        RegexOption.IGNORE_CASE
    )
    private val bearerRegex = Regex(
        """(Bearer\s+)([A-Za-z0-9._\-+/=]+)""",
        RegexOption.IGNORE_CASE
    )
    private val jsonSecretRegex = Regex(
        """("(?:apikey|apiKey|password|passWord|token|secret|accessKeySecret|secretKey|cookie|set-cookie)"\s*:\s*")([^"]*)(")""",
        RegexOption.IGNORE_CASE
    )
    private val cloudAuthRegex = Regex(
        """((?:Credential|Signature)=)([^,\s]+)""",
        RegexOption.IGNORE_CASE
    )

    fun redactUrl(rawUrl: String): String =
        rawUrl.replace(querySecretRegex, "$1***")

    fun redactMessage(message: String?): String {
        if (message.isNullOrBlank()) return ""
        return message
            .replace(querySecretRegex, "$1***")
            .replace(bearerRegex, "$1***")
            .replace(jsonSecretRegex, "$1***$3")
            .replace(cloudAuthRegex, "$1***")
    }

    fun redactHeaderValue(name: String, value: String): String {
        return if (name.equals("Authorization", ignoreCase = true) ||
            name.equals("Cookie", ignoreCase = true) ||
            name.equals("Set-Cookie", ignoreCase = true) ||
            name.contains("apikey", ignoreCase = true) ||
            name.startsWith("x-acs-", ignoreCase = true) ||
            name.startsWith("X-TC-", ignoreCase = true) ||
            name.startsWith("X-Amz-", ignoreCase = true)
        ) {
            "***"
        } else {
            value
        }
    }

    /**
     * Validates http/https scheme and ensures trailing slash while preserving reverse-proxy subpath prefixes.
     */
    fun normalizeBaseUrl(rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return null
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }
        val parsed = withScheme.toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "http" && parsed.scheme != "https") return null
        val normalized = parsed.toString()
        return if (normalized.endsWith("/")) normalized else "$normalized/"
    }

    fun maskApiKey(key: String): String {
        if (key.length <= 8) return "••••••••"
        return "${key.take(4)}••••${key.takeLast(4)}"
    }
}
