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

    fun active(context: Context): ProxyProfile? {
        val name = context.getSharedPreferences("ghader_browser_settings", Context.MODE_PRIVATE)
            .getString(ACTIVE_KEY, null) ?: return null
        return load(context).firstOrNull { it.name == name }
    }

    fun save(context: Context, profile: ProxyProfile) {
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
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            callback("ميزة Proxy Override غير مدعومة في إصدار WebView المثبت")
            return
        }
        if (profile.username.isNotBlank() || profile.password.isNotBlank()) {
            callback("المصادقة باسم المستخدم وكلمة المرور غير مدعومة بعد في WebView ProxyController")
            return
        }
        val url = when (profile.type) {
            "SOCKS5" -> "socks://${profile.host}:${profile.port}"
            "HTTPS" -> "https://${profile.host}:${profile.port}"
            else -> "${profile.host}:${profile.port}"
        }
        try {
            val config = ProxyConfig.Builder().removeImplicitRules().addProxyRule(url).build()
            ProxyController.getInstance().setProxyOverride(config, proxyMainExecutor, Runnable {
                context.getSharedPreferences("ghader_browser_settings", Context.MODE_PRIVATE)
                    .edit().putString(ACTIVE_KEY, profile.name).apply()
                callback(null)
            })
        } catch (error: Exception) {
            callback("تعذّر تفعيل البروكسي: ${error.message ?: "خطأ غير معروف"}")
        }
    }

    fun disconnect(context: Context, callback: (String?) -> Unit) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            callback("ميزة Proxy Override غير مدعومة")
            return
        }
        try {
            ProxyController.getInstance().clearProxyOverride(proxyMainExecutor, Runnable {
                context.getSharedPreferences("ghader_browser_settings", Context.MODE_PRIVATE)
                    .edit().remove(ACTIVE_KEY).apply()
                callback(null)
            })
        } catch (error: Exception) {
            callback("تعذّر فصل البروكسي: ${error.message ?: "خطأ غير معروف"}")
        }
    }
}
