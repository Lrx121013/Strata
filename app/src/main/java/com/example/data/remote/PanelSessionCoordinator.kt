package com.example.data.remote

import com.example.data.local.SecurePanelStore
import com.example.data.model.DiagnosticError
import com.example.data.model.PanelProfile
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

data class IsolatedPanelClient(
    val profile: PanelProfile,
    val okHttpClient: OkHttpClient,
    val apiService: McsmRawApiService
)

private class PanelIsolatedCookieJar(
    private val panelId: String,
    private val secureStore: SecurePanelStore
) : CookieJar {
    private val memoryCookies = ConcurrentHashMap<String, List<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        memoryCookies[url.host] = cookies
        val raw = cookies.joinToString("; ") { "${it.name}=${it.value}" }
        secureStore.updateSessionCookie(panelId, raw)
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val mem = memoryCookies[url.host]
        if (!mem.isNullOrEmpty()) return mem
        val stored = secureStore.getSecrets(panelId).sessionCookie
        if (stored.isBlank()) return emptyList()
        return stored.split(";").mapNotNull { token ->
            val eq = token.indexOf('=')
            if (eq <= 0) null else Cookie.Builder()
                .name(token.substring(0, eq).trim())
                .value(token.substring(eq + 1).trim())
                .domain(url.host)
                .build()
        }
    }

    fun clear() {
        memoryCookies.clear()
    }
}

/**
 * Coordinates strictly isolated per-panel OkHttpClient + CookieJar + Retrofit instances
 * and active DaemonSocketManagers. Switching panels cancels 100% of prior panel HTTP calls
 * and tears down all previous Socket.IO connections.
 */
class PanelSessionCoordinator(
    private val secureStore: SecurePanelStore
) {
    private val clients = ConcurrentHashMap<String, IsolatedPanelClient>()
    private val cookieJars = ConcurrentHashMap<String, PanelIsolatedCookieJar>()
    private val activeSockets = ConcurrentHashMap<String, DaemonSocketManager>()

    @Volatile
    var currentActivePanelId: String? = null
        private set

    fun getOrCreateClient(profile: PanelProfile): IsolatedPanelClient {
        val existing = clients[profile.id]
        if (existing != null && existing.profile == profile) {
            return existing
        }
        // Rebuild client cleanly if URL/TLS/auth mode changed
        existing?.okHttpClient?.dispatcher?.cancelAll()
        val created = buildClient(profile)
        clients[profile.id] = created
        return created
    }

    fun switchActivePanel(newPanelId: String?) {
        val previous = currentActivePanelId
        if (previous != null && previous != newPanelId) {
            cancelPanelWork(previous)
        }
        currentActivePanelId = newPanelId
    }

    fun cancelPanelWork(panelId: String) {
        clients[panelId]?.okHttpClient?.dispatcher?.cancelAll()
        activeSockets.entries.filter { it.key.startsWith("$panelId:") }.forEach { entry ->
            entry.value.close()
            activeSockets.remove(entry.key)
        }
    }

    fun evictPanel(panelId: String) {
        cancelPanelWork(panelId)
        cookieJars.remove(panelId)?.clear()
        clients.remove(panelId)
        SessionTrustRegistry.revoke(panelId)
    }

    fun registerSocket(key: String, manager: DaemonSocketManager) {
        activeSockets.put(key, manager)?.close()
    }

    fun unregisterSocket(key: String) {
        activeSockets.remove(key)?.close()
    }

    fun buildDaemonSocketOkHttp(profile: PanelProfile): OkHttpClient {
        val tls = TlsFactoryProvider.buildTlsConfig(profile)
        return OkHttpClient.Builder()
            .sslSocketFactory(tls.sslSocketFactory, tls.trustManager)
            .hostnameVerifier(tls.hostnameVerifier)
            .apply { tls.certificatePinner?.let { certificatePinner(it) } }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private fun buildClient(profile: PanelProfile): IsolatedPanelClient {
        val normalizedUrl = SecretRedactor.normalizeBaseUrl(profile.baseUrl)
            ?: "http://localhost/"
        val tls = TlsFactoryProvider.buildTlsConfig(profile)
        val cookieJar = cookieJars.getOrPut(profile.id) {
            PanelIsolatedCookieJar(profile.id, secureStore)
        }

        val authInterceptor = Interceptor { chain ->
            val original = chain.request()
            val secrets = secureStore.getSecrets(profile.id)
            val apiKey = secrets.apiKey.trim()

            val urlBuilder = original.url.newBuilder()
            if (profile.legacyQueryAuthMode && apiKey.isNotEmpty() &&
                original.url.queryParameter("apikey") == null
            ) {
                urlBuilder.addQueryParameter("apikey", apiKey)
            }

            val reqBuilder = original.newBuilder()
                .url(urlBuilder.build())
                .tag(String::class.java, profile.id)
                .header("X-Requested-With", "XMLHttpRequest")

            if (original.body?.contentType()?.type != "multipart") {
                reqBuilder.header("Content-Type", "application/json; charset=utf-8")
            }

            if (apiKey.isNotEmpty()) {
                reqBuilder.header("Authorization", "Bearer $apiKey")
            }

            chain.proceed(reqBuilder.build())
        }

        val redactingLogger = HttpLoggingInterceptor { message ->
            android.util.Log.d("StrataHttp", SecretRedactor.redactMessage(message))
        }.apply {
            level = HttpLoggingInterceptor.Level.BASIC
            redactHeader("Authorization")
            redactHeader("Cookie")
            redactHeader("Set-Cookie")
        }

        val okHttp = OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .sslSocketFactory(tls.sslSocketFactory, tls.trustManager)
            .hostnameVerifier(tls.hostnameVerifier)
            .apply { tls.certificatePinner?.let { certificatePinner(it) } }
            .addInterceptor(authInterceptor)
            .addInterceptor(redactingLogger)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()

        val retrofit = Retrofit.Builder()
            .baseUrl(normalizedUrl)
            .client(okHttp)
            .build()

        return IsolatedPanelClient(
            profile = profile.copy(baseUrl = normalizedUrl),
            okHttpClient = okHttp,
            apiService = retrofit.create(McsmRawApiService::class.java)
        )
    }

    companion object {
        fun classifyThrowable(t: Throwable): DiagnosticError {
            val redacted = SecretRedactor.redactMessage(t.localizedMessage ?: t.message)
            return when (t) {
                is SSLPeerUnverifiedException -> {
                    if (redacted.contains("Certificate pinning failure", ignoreCase = true)) {
                        DiagnosticError.PinMismatchError()
                    } else {
                        DiagnosticError.TlsCertError(redacted)
                    }
                }
                is SSLHandshakeException, is CertificateException -> {
                    DiagnosticError.TlsCertError(redacted)
                }
                is UnknownHostException -> DiagnosticError.DnsFailure(redacted)
                is SocketTimeoutException -> DiagnosticError.Timeout(redacted)
                is ConnectException -> DiagnosticError.Timeout(redacted)
                else -> DiagnosticError.ApiFailure(-1, redacted)
            }
        }

        fun classifyHttpCode(code: Int, rawBody: String?): DiagnosticError {
            val redacted = SecretRedactor.redactMessage(rawBody)
            return when (code) {
                401 -> DiagnosticError.Unauthorized401()
                403 -> DiagnosticError.Forbidden403(redacted)
                404 -> DiagnosticError.NotFound404(redacted)
                502, 503, 504 -> DiagnosticError.ProxyError(code)
                else -> DiagnosticError.ApiFailure(code, redacted)
            }
        }
    }
}
