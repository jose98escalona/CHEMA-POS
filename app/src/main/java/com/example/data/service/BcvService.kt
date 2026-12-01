package com.example.data.service

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.http.SslError
import android.util.Log
import android.view.View
import android.webkit.SslErrorHandler
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.data.local.PreferencesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.resume

data class BcvSyncResult(
    val rate: Double,
    val updatedAtText: String,
    val changed: Boolean,
    val isOfflineFallback: Boolean,
    val message: String
)

class BcvService(
    private val context: Context,
    private val prefsStore: PreferencesStore
) {
    private val _isOnline = MutableStateFlow(checkCurrentlyOnline())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val dateFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    private val bcvPermissiveClient: OkHttpClient by lazy {
        try {
            val trustAllCerts = arrayOf<TrustManager>(object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
            })
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, trustAllCerts, SecureRandom())
            OkHttpClient.Builder()
                .sslSocketFactory(sslContext.socketFactory, trustAllCerts[0] as X509TrustManager)
                .hostnameVerifier { _, _ -> true }
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .build()
        } catch (_: Exception) {
            httpClient
        }
    }

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    fun startAutoSync(scope: CoroutineScope, onAutoRateUpdated: (Double) -> Unit) {
        registerNetworkObserver(scope, onAutoRateUpdated)
        scope.launch {
            syncBcvRate(force = false)?.let { res ->
                if (!res.isOfflineFallback && res.changed) {
                    onAutoRateUpdated(res.rate)
                }
            }
            while (isActive) {
                delay(15L * 60L * 1000L) // Every 15 minutes while online
                if (checkCurrentlyOnline()) {
                    syncBcvRate(force = false)?.let { res ->
                        if (!res.isOfflineFallback && res.changed) {
                            onAutoRateUpdated(res.rate)
                        }
                    }
                }
            }
        }
    }

    fun stop() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        networkCallback?.let { runCatching { cm?.unregisterNetworkCallback(it) } }
        networkCallback = null
    }

    private fun registerNetworkObserver(scope: CoroutineScope, onAutoRateUpdated: (Double) -> Unit) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val wasOffline = !_isOnline.value
                _isOnline.value = true
                if (wasOffline) {
                    scope.launch {
                        syncBcvRate(force = false)?.let { res ->
                            if (!res.isOfflineFallback && res.changed) {
                                onAutoRateUpdated(res.rate)
                            }
                        }
                    }
                }
            }

            override fun onLost(network: Network) {
                _isOnline.value = checkCurrentlyOnline()
            }
        }
        networkCallback = callback
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(request, callback) }
    }

    fun checkCurrentlyOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun setManualRate(newRate: Double): Boolean {
        if (newRate <= 0.0) return false
        val stamp = dateFormat.format(Date())
        prefsStore.setBcvRate(newRate, stamp, manual = true)
        return true
    }

    suspend fun syncBcvRate(force: Boolean = true): BcvSyncResult? {
        if (_isSyncing.value && !force) return null
        val currentState = prefsStore.prefsFlow.first()
        _isOnline.value = checkCurrentlyOnline()

        if (!_isOnline.value) {
            return BcvSyncResult(
                rate = currentState.bcvRate,
                updatedAtText = currentState.bcvUpdatedAtText,
                changed = false,
                isOfflineFallback = true,
                message = "Offline • Última tasa BCV: ${formatRate(currentState.bcvRate)} Bs/$"
            )
        }

        _isSyncing.value = true
        return try {
            val fetchedRate = fetchFromBcvWebView()
                ?: withContext(Dispatchers.IO) {
                    fetchFromBcvDirect()
                        ?: fetchViaAllOriginsProxy()
                        ?: fetchFromDolarApiFallback()
                }

            if (fetchedRate != null && fetchedRate > 0.0) {
                val stamp = dateFormat.format(Date())
                val changed = kotlin.math.abs(fetchedRate - currentState.bcvRate) >= 0.0001 || currentState.bcvManual
                prefsStore.setBcvRate(fetchedRate, stamp, manual = false)
                BcvSyncResult(
                    rate = fetchedRate,
                    updatedAtText = stamp,
                    changed = changed,
                    isOfflineFallback = false,
                    message = "Tasa BCV actualizada automáticamente: ${formatRate(fetchedRate)} Bs/$"
                )
            } else {
                BcvSyncResult(
                    rate = currentState.bcvRate,
                    updatedAtText = currentState.bcvUpdatedAtText,
                    changed = false,
                    isOfflineFallback = true,
                    message = "No se pudo consultar BCV • Se mantiene ${formatRate(currentState.bcvRate)} Bs/$"
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "BCV sync failed, preserving last valid rate", e)
            BcvSyncResult(
                rate = currentState.bcvRate,
                updatedAtText = currentState.bcvUpdatedAtText,
                changed = false,
                isOfflineFallback = true,
                message = "Error de red • Última tasa BCV: ${formatRate(currentState.bcvRate)} Bs/$"
            )
        } finally {
            _isSyncing.value = false
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "WebViewClientOnReceivedSslError")
    private suspend fun fetchFromBcvWebView(): Double? = withContext(Dispatchers.Main) {
        var webView: WebView? = null
        try {
            withTimeoutOrNull(12_000L) {
                var pageLoaded = false
                val wv = WebView(context.applicationContext).apply {
                    visibility = View.GONE
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = false
                    settings.userAgentString =
                        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                    webViewClient = object : WebViewClient() {
                        override fun onReceivedSslError(
                            view: WebView?,
                            handler: SslErrorHandler?,
                            error: SslError?
                        ) {
                            val failingUrl = error?.url.orEmpty()
                            val currentUrl = view?.url.orEmpty()
                            if (failingUrl.contains("bcv.org.ve", ignoreCase = true) ||
                                currentUrl.contains("bcv.org.ve", ignoreCase = true)
                            ) {
                                handler?.proceed()
                            } else {
                                handler?.cancel()
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            pageLoaded = true
                        }
                    }
                    loadUrl(BCV_URL)
                }
                webView = wv

                val deadline = System.currentTimeMillis() + 10_000L
                val startTime = System.currentTimeMillis()
                while (isActive && System.currentTimeMillis() < deadline) {
                    delay(450L)
                    if (!pageLoaded && System.currentTimeMillis() - startTime < 1_500L) {
                        continue
                    }
                    val rawJs = suspendCancellableCoroutine<String?> { cont ->
                        wv.evaluateJavascript(
                            "(function(){ var el = document.querySelector('#dolar strong'); return el ? el.innerText : ''; })()"
                        ) { value ->
                            if (cont.isActive) cont.resume(value)
                        }
                    }
                    val parsed = parseBcvJsResult(rawJs)
                    if (parsed != null && parsed > 0.0) {
                        return@withTimeoutOrNull parsed
                    }
                }
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "BCV WebView fetch failed", e)
            null
        } finally {
            withContext(NonCancellable) {
                runCatching {
                    webView?.apply {
                        stopLoading()
                        webViewClient = WebViewClient()
                        removeAllViews()
                        destroy()
                    }
                }
            }
        }
    }

    private fun parseBcvJsResult(rawJs: String?): Double? {
        if (rawJs.isNullOrBlank() || rawJs == "null" || rawJs == "\"\"") return null
        val unquoted = runCatching {
            JSONObject("{\"v\":$rawJs}").optString("v", "")
        }.getOrDefault(rawJs.trim('"'))
        return parseBcvNumericString(unquoted)
    }

    private fun parseBcvNumericString(raw: String): Double? {
        val numericOnly = raw.trim().replace(Regex("[^0-9.,]"), "")
        if (numericOnly.isBlank()) return null
        val normalized = if (numericOnly.contains(",")) {
            numericOnly.replace(".", "").replace(",", ".")
        } else {
            numericOnly
        }
        val parsed = normalized.toDoubleOrNull() ?: return null
        return if (parsed > 0.0) parsed else null
    }

    private fun fetchFromBcvDirect(): Double? = runCatching {
        val req = Request.Builder()
            .url(BCV_URL)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            .build()
        bcvPermissiveClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val html = resp.body?.string() ?: return null
            parseBcvHtmlDollar(html)
        }
    }.getOrNull()

    private fun fetchViaAllOriginsProxy(): Double? = runCatching {
        val target = URLEncoder.encode(BCV_URL, "UTF-8")
        val req = Request.Builder()
            .url("https://api.allorigins.win/get?url=$target")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            val json = JSONObject(body)
            val html = json.optString("contents", "")
            if (html.isBlank()) null else parseBcvHtmlDollar(html)
        }
    }.getOrNull()

    private fun fetchFromDolarApiFallback(): Double? = runCatching {
        val req = Request.Builder()
            .url("https://ve.dolarapi.com/v1/dolares/oficial")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            val json = JSONObject(body)
            val promedio = json.optDouble("promedio", 0.0)
            if (promedio > 0.0) promedio else null
        }
    }.getOrNull()

    fun parseBcvHtmlDollar(html: String): Double? {
        val dolarBlockRegex = Regex(
            pattern = """id\s*=\s*["']dolar["'][\s\S]{0,1200}?<strong>\s*([0-9.,\s]+)\s*</strong>""",
            options = setOf(RegexOption.IGNORE_CASE)
        )
        val match = dolarBlockRegex.find(html)
        val raw = match?.groupValues?.getOrNull(1)
            ?: Regex("""USD[\s\S]{0,300}?<strong>\s*([0-9]+,[0-9]+)\s*</strong>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)
            ?: return null
        return parseBcvNumericString(raw)
    }

    companion object {
        private const val TAG = "BcvService"
        private const val BCV_URL = "https://www.bcv.org.ve/"

        fun formatRate(rate: Double): String =
            String.format(Locale.US, "%.2f", rate)
    }
}
