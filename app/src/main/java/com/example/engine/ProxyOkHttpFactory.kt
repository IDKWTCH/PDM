package com.example.engine

import com.example.data.model.AppSettings
import com.example.data.model.DownloadTaskEntity
import com.example.data.model.ProxyConfig
import com.example.data.model.ProxyMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Authenticator
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ProxyTestResult(
    val success: Boolean,
    val latencyMs: Long = 0L,
    val httpCode: Int = 0,
    val message: String
)

/**
 * Lightweight per-client in-memory cookie jar so redirects that set session/CDN cookies
 * preserve those cookies automatically on follow-up requests.
 */
class InMemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val host = url.host
        val list = store.getOrPut(host) { mutableListOf() }
        synchronized(list) {
            val now = System.currentTimeMillis()
            list.removeAll { it.expiresAt < now }
            cookies.forEach { newCookie ->
                list.removeAll { it.name == newCookie.name && it.path == newCookie.path }
                if (newCookie.expiresAt >= now) {
                    list.add(newCookie)
                }
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val matched = mutableListOf<Cookie>()
        store.values.forEach { list ->
            synchronized(list) {
                list.removeAll { it.expiresAt < now }
                list.forEach { cookie ->
                    if (cookie.matches(url)) matched.add(cookie)
                }
            }
        }
        return matched
    }

    fun exportHeaderFor(url: HttpUrl): String {
        return loadForRequest(url).joinToString("; ") { "${it.name}=${it.value}" }
    }
}

object ProxyOkHttpFactory {

    fun resolveProxyConfig(settings: AppSettings, task: DownloadTaskEntity? = null): ProxyConfig {
        if (task != null && task.proxyOverrideMode != "INHERIT") {
            val mode = runCatching { ProxyMode.valueOf(task.proxyOverrideMode) }.getOrDefault(ProxyMode.DIRECT)
            val host = task.proxyOverrideHost.ifBlank { settings.proxyHost }
            val port = if (task.proxyOverridePort in 1..65535) task.proxyOverridePort else settings.proxyPort
            return ProxyConfig(mode, host, port, settings.proxyUsername, settings.proxyPassword)
        }
        return ProxyConfig(
            mode = settings.proxyMode,
            host = settings.proxyHost.ifBlank { "127.0.0.1" },
            port = settings.proxyPort.coerceIn(1, 65535),
            username = settings.proxyUsername,
            password = settings.proxyPassword
        )
    }

    private val sharedConnectionPool = okhttp3.ConnectionPool(20, 2, TimeUnit.MINUTES)
    private val sharedDispatcher = okhttp3.Dispatcher().apply {
        maxRequests = 64
        maxRequestsPerHost = 24
    }

    fun getSharedClient(proxyConfig: ProxyConfig): OkHttpClient {
        return createClient(
            proxyConfig = proxyConfig,
            connectTimeoutSec = 15L,
            readTimeoutSec = 25L
        )
    }

    fun createClient(
        proxyConfig: ProxyConfig,
        connectTimeoutSec: Long = 15L,
        readTimeoutSec: Long = 25L,
        cookieJar: CookieJar = InMemoryCookieJar()
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(connectTimeoutSec, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .writeTimeout(25L, TimeUnit.SECONDS)
            .connectionPool(sharedConnectionPool)
            .dispatcher(sharedDispatcher)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .cookieJar(cookieJar)

        when (proxyConfig.mode) {
            ProxyMode.DIRECT -> {
                builder.proxy(Proxy.NO_PROXY)
            }
            ProxyMode.SYSTEM -> {
                // Uses JVM/Android default system proxy selector
            }
            ProxyMode.HTTP -> {
                val host = proxyConfig.host.trim().ifBlank { "127.0.0.1" }
                val port = proxyConfig.port.coerceIn(1, 65535)
                builder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(host, port)))
                if (proxyConfig.username.isNotBlank()) {
                    val credential = Credentials.basic(proxyConfig.username, proxyConfig.password)
                    builder.proxyAuthenticator { _, response ->
                        if (response.request.header("Proxy-Authorization") != null) {
                            null
                        } else {
                            response.request.newBuilder()
                                .header("Proxy-Authorization", credential)
                                .build()
                        }
                    }
                }
            }
            ProxyMode.SOCKS5 -> {
                val host = proxyConfig.host.trim().ifBlank { "127.0.0.1" }
                val port = proxyConfig.port.coerceIn(1, 65535)
                builder.proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved(host, port)))
                if (proxyConfig.username.isNotBlank()) {
                    val user = proxyConfig.username
                    val pass = proxyConfig.password.toCharArray()
                    Authenticator.setDefault(object : Authenticator() {
                        override fun getPasswordAuthentication(): PasswordAuthentication? {
                            val reqHost = requestingHost ?: ""
                            return if (requestingPort == port && (reqHost.equals(host, ignoreCase = true) || reqHost.isBlank())) {
                                PasswordAuthentication(user, pass)
                            } else {
                                null
                            }
                        }
                    })
                }
            }
        }

        return builder.build()
    }

    suspend fun testProxyConnection(
        proxyConfig: ProxyConfig,
        testUrl: String = "https://www.google.com/generate_204"
    ): ProxyTestResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            val client = createClient(proxyConfig, connectTimeoutSec = 10L, readTimeoutSec = 10L)
            val request = Request.Builder()
                .url(testUrl)
                .header("User-Agent", AppSettings.DEFAULT_MOBILE_UA)
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                ProxyTestResult(
                    success = response.isSuccessful || response.code in 200..399,
                    latencyMs = elapsed,
                    httpCode = response.code,
                    message = "HTTP ${response.code} (${elapsed} ms)"
                )
            }
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - start
            ProxyTestResult(
                success = false,
                latencyMs = elapsed,
                message = e.localizedMessage ?: e.javaClass.simpleName
            )
        }
    }
}
