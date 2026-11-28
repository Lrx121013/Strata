package com.example.data.remote

import com.example.data.model.PanelProfile
import com.example.data.model.TlsTrustMode
import okhttp3.CertificatePinner
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Process-memory-only store for "Trust Once for This Session". Never persisted to disk or Keystore.
 * Strictly mutually exclusive with Certificate Pinning.
 */
object SessionTrustRegistry {
    private val trustedFingerprints = ConcurrentHashMap<String, String>()

    fun grantForSession(panelId: String, sha256Pin: String) {
        trustedFingerprints[panelId] = sha256Pin
    }

    fun getTrustedSha256(panelId: String): String? = trustedFingerprints[panelId]

    fun revoke(panelId: String) {
        trustedFingerprints.remove(panelId)
    }

    fun clearAll() {
        trustedFingerprints.clear()
    }
}

data class ResolvedTlsConfig(
    val sslSocketFactory: SSLSocketFactory,
    val trustManager: X509TrustManager,
    val hostnameVerifier: HostnameVerifier,
    val certificatePinner: CertificatePinner?
)

object TlsFactoryProvider {

    fun buildTlsConfig(profile: PanelProfile): ResolvedTlsConfig {
        val defaultTrustManager = systemDefaultTrustManager()
        val host = profile.baseUrl.toHttpUrlOrNull()?.host.orEmpty()

        return when (profile.tlsMode) {
            TlsTrustMode.SYSTEM -> {
                val ctx = SSLContext.getInstance("TLS").apply {
                    init(null, arrayOf<TrustManager>(defaultTrustManager), null)
                }
                ResolvedTlsConfig(
                    sslSocketFactory = ctx.socketFactory,
                    trustManager = defaultTrustManager,
                    hostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier(),
                    certificatePinner = null
                )
            }

            TlsTrustMode.CUSTOM_CA -> {
                val customTm = buildCustomCaTrustManager(profile.customCaPem, defaultTrustManager)
                val ctx = SSLContext.getInstance("TLS").apply {
                    init(null, arrayOf<TrustManager>(customTm), null)
                }
                ResolvedTlsConfig(
                    sslSocketFactory = ctx.socketFactory,
                    trustManager = customTm,
                    hostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier(),
                    certificatePinner = null
                )
            }

            TlsTrustMode.TRUST_ONCE -> {
                val expectedPin = SessionTrustRegistry.getTrustedSha256(profile.id)
                val sessionTm = EphemeralSessionTrustManager(defaultTrustManager, expectedPin)
                val ctx = SSLContext.getInstance("TLS").apply {
                    init(null, arrayOf<TrustManager>(sessionTm), null)
                }
                ResolvedTlsConfig(
                    sslSocketFactory = ctx.socketFactory,
                    trustManager = sessionTm,
                    hostnameVerifier = HostnameVerifier { _, _ -> expectedPin != null },
                    certificatePinner = null
                )
            }

            TlsTrustMode.PINNING -> {
                // Strictly mutually exclusive with TRUST_ONCE: uses system trust or custom CA + strict Pin.
                val tm = if (!profile.customCaPem.isNullOrBlank()) {
                    buildCustomCaTrustManager(profile.customCaPem, defaultTrustManager)
                } else {
                    defaultTrustManager
                }
                val ctx = SSLContext.getInstance("TLS").apply {
                    init(null, arrayOf<TrustManager>(tm), null)
                }
                val pin = profile.certPinSha256?.trim().orEmpty()
                val pinner = if (host.isNotBlank() && pin.isNotBlank()) {
                    val formattedPin = if (pin.startsWith("sha256/")) pin else "sha256/$pin"
                    CertificatePinner.Builder().add(host, formattedPin).build()
                } else {
                    null
                }
                ResolvedTlsConfig(
                    sslSocketFactory = ctx.socketFactory,
                    trustManager = tm,
                    hostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier(),
                    certificatePinner = pinner
                )
            }
        }
    }

    fun sha256Pin(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.publicKey.encoded)
        return "sha256/" + android.util.Base64.encodeToString(digest, android.util.Base64.NO_WRAP)
    }

    fun sha256Hex(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    /**
     * Connects to a TLS endpoint solely to inspect the peer leaf certificate SHA-256 pin
     * when diagnosing TLS failures or configuring Certificate Pinning / Trust Once.
     */
    fun inspectServerCertPin(rawUrl: String): Result<String> = runCatching {
        val parsed = rawUrl.toHttpUrlOrNull() ?: error("Invalid URL")
        require(parsed.isHttps) { "Not an HTTPS endpoint" }
        var capturedPin: String? = null
        val inspectorTm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull() ?: return
                capturedPin = sha256Pin(leaf)
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ctx = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(inspectorTm), null)
        }
        (ctx.socketFactory.createSocket(parsed.host, parsed.port) as SSLSocket).use { socket ->
            socket.soTimeout = 5000
            socket.startHandshake()
        }
        capturedPin ?: error("No server certificate presented")
    }

    private fun systemDefaultTrustManager(): X509TrustManager {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    private fun buildCustomCaTrustManager(
        pem: String?,
        fallbackSystemTm: X509TrustManager
    ): X509TrustManager {
        if (pem.isNullOrBlank()) return fallbackSystemTm
        return try {
            val cf = CertificateFactory.getInstance("X.509")
            val certs = cf.generateCertificates(ByteArrayInputStream(pem.toByteArray(Charsets.UTF_8)))
            val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
            certs.forEachIndexed { idx, cert -> ks.setCertificateEntry("ca_$idx", cert) }
            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                init(ks)
            }
            val customTm = tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
            object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                    fallbackSystemTm.checkClientTrusted(chain, authType)
                }

                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                    try {
                        customTm.checkServerTrusted(chain, authType)
                    } catch (_: CertificateException) {
                        fallbackSystemTm.checkServerTrusted(chain, authType)
                    }
                }

                override fun getAcceptedIssuers(): Array<X509Certificate> =
                    customTm.acceptedIssuers + fallbackSystemTm.acceptedIssuers
            }
        } catch (_: Exception) {
            fallbackSystemTm
        }
    }

    private class EphemeralSessionTrustManager(
        private val systemTm: X509TrustManager,
        private val allowedPin: String?
    ) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            systemTm.checkClientTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            val leaf = chain?.firstOrNull() ?: throw CertificateException("Empty server chain")
            val pin = sha256Pin(leaf)
            if (allowedPin != null && pin == allowedPin) {
                return
            }
            systemTm.checkServerTrusted(chain, authType)
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = systemTm.acceptedIssuers
    }
}
