package com.ghader.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executor

private val proxyMainHandler = Handler(Looper.getMainLooper())
private val proxyMainExecutor = Executor { command -> proxyMainHandler.post(command) }

internal data class ProxyProfile(
    val name: String,
    val host: String,
    val port: Int,
    val type: String,
    val username: String,
    val password: String
)

internal object ProxyProfiles {
    @Volatile private var activeRelay: LocalProxyRelay? = null
    private const val STORE_KEY = "proxy_profiles_v1"
    private const val ACTIVE_KEY = "active_proxy_name"

    fun load(context: Context): List<ProxyProfile> = runCatching {
        val array = JSONArray(SecureStorage.getString(context, STORE_KEY, "[]"))
        List(array.length()) { index ->
            val item = array.getJSONObject(index)
            ProxyProfile(item.optString("name"), item.optString("host"), item.optInt("port"),
                item.optString("type"), item.optString("username"), item.optString("password"))
        }
    }.getOrDefault(emptyList())

    private fun preferences(context: Context) =
        context.getSharedPreferences("ghader_browser_settings", Context.MODE_PRIVATE)

    fun active(context: Context): ProxyProfile? {
        val name = preferences(context).getString(ACTIVE_KEY, null) ?: return null
        return load(context).firstOrNull { it.name == name }
    }

    fun isRequired(context: Context): Boolean = preferences(context).getBoolean("proxy_required", false)

    fun isRelayReady(): Boolean = activeRelay != null

    fun save(context: Context, profile: ProxyProfile) {
        val settings = preferences(context)
        require(!(settings.getBoolean("vpn_tunnel_present", false) &&
            settings.getString(ACTIVE_KEY, null) == profile.name)) {
            "أوقف نفق VPN قبل تعديل ملف البروكسي النشط"
        }
        val profiles = load(context).filterNot { it.name == profile.name }.toMutableList()
        profiles.add(profile)
        val array = JSONArray()
        profiles.forEach { p ->
            array.put(JSONObject().put("name", p.name).put("host", p.host).put("port", p.port)
                .put("type", p.type).put("username", p.username).put("password", p.password))
        }
        SecureStorage.putString(context, STORE_KEY, array.toString())
    }

    fun activate(context: Context, profile: ProxyProfile, callback: (String?) -> Unit) {
        val settings = preferences(context)
        val tunnelPresent = settings.getBoolean("vpn_tunnel_present", false)
        val activeName = settings.getString(ACTIVE_KEY, null)
        if (tunnelPresent && activeName != profile.name) {
            callback("أوقف نفق VPN قبل تغيير ملف البروكسي النشط")
            return
        }
        settings.edit().putString(ACTIVE_KEY, profile.name).putBoolean("proxy_required", true).apply()
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            callback("ميزة Proxy Override غير مدعومة في إصدار WebView المثبت")
            return
        }
        var newRelay: LocalProxyRelay? = null
        try {
            require(profile.type in listOf("HTTP", "HTTPS", "SOCKS5")) { "Unsupported proxy type" }
            val relay = LocalProxyRelay(profile)
            newRelay = relay
            relay.start()
            val config = ProxyConfig.Builder().removeImplicitRules()
                .addProxyRule("127.0.0.1:${relay.port}").build()
            val relayToInstall = relay
            ProxyController.getInstance().setProxyOverride(config, proxyMainExecutor, Runnable {
                val oldRelay = activeRelay
                activeRelay = relayToInstall
                oldRelay?.close()
                callback(null)
            })
        } catch (error: Exception) {
            newRelay?.close()
            callback("تعذّر تفعيل البروكسي: ${error.message ?: "خطأ غير معروف"}")
        }
    }


    /**
     * Selects a SOCKS5 profile for the per-app VPN data path.
     * Unlike activate(), this deliberately does not install the WebView loopback relay.
     */
    fun activateForVpn(context: Context, profile: ProxyProfile, callback: (String?) -> Unit) {
        if (profile.type != "SOCKS5") {
            callback("نفق VPN يدعم SOCKS5 فقط")
            return
        }
        val settings = preferences(context)
        val tunnelPresent = settings.getBoolean("vpn_tunnel_present", false)
        val activeName = settings.getString(ACTIVE_KEY, null)
        if (tunnelPresent && activeName != profile.name) {
            callback("أوقف نفق VPN قبل تغيير ملف البروكسي النشط")
            return
        }
        fun commitSelection() {
            activeRelay?.close()
            activeRelay = null
            settings.edit().putString(ACTIVE_KEY, profile.name)
                .putBoolean("proxy_required", true).apply()
            callback(null)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            runCatching {
                ProxyController.getInstance().clearProxyOverride(proxyMainExecutor, Runnable {
                    commitSelection()
                })
            }.onFailure { callback("تعذّر إزالة وسيط WebView قبل تشغيل VPN: ${it.message ?: "خطأ غير معروف"}") }
        } else {
            commitSelection()
        }
    }

    fun disconnect(context: Context, callback: (String?) -> Unit) {
        if (preferences(context).getBoolean("vpn_tunnel_present", false)) {
            callback("أوقف نفق VPN أولاً قبل فصل البروكسي؛ يجب إبقاء إعداد SOCKS5 متاحاً حتى يتوقف النفق بأمان")
            return
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            // No WebView override can be active on this device; still let the user
            // explicitly clear the saved fail-closed requirement and recover browsing.
            activeRelay?.close()
            activeRelay = null
            preferences(context).edit().remove(ACTIVE_KEY).putBoolean("proxy_required", false).apply()
            callback(null)
            return
        }
        try {
            ProxyController.getInstance().clearProxyOverride(proxyMainExecutor, Runnable {
                activeRelay?.close()
                activeRelay = null
                preferences(context).edit().remove(ACTIVE_KEY).putBoolean("proxy_required", false).apply()
                callback(null)
            })
        } catch (error: Exception) {
            callback("تعذّر فصل البروكسي: ${error.message ?: "خطأ غير معروف"}")
        }
    }
}
