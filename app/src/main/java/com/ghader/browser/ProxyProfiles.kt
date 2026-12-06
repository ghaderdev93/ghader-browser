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
    private const val REQUIRED_KEY = "proxy_required"

    private fun profileKey(context: Context, base: String): String =
        "${base}_${ProfileContexts.activeId(context)}"

    private fun storedValue(context: Context, base: String, fallback: String): String {
        val scoped = profileKey(context, base)
        val current = SecureStorage.getString(context, scoped, "")
        if (current.isNotEmpty()) return current
        if (ProfileContexts.activeId(context) == "ghader-profile-default") {
            val legacy = SecureStorage.getString(context, base, "")
            if (legacy.isNotEmpty()) {
                SecureStorage.putString(context, scoped, legacy)
                return legacy
            }
        }
        return fallback
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences("ghader_browser_settings", Context.MODE_PRIVATE)

    private fun activeName(context: Context): String? {
        val key = profileKey(context, ACTIVE_KEY)
        return preferences(context).getString(key, null)
            ?: if (ProfileContexts.activeId(context) == "ghader-profile-default")
                preferences(context).getString(ACTIVE_KEY, null) else null
    }

    fun load(context: Context): List<ProxyProfile> = runCatching {
        val array = JSONArray(storedValue(context, STORE_KEY, "[]"))
        List(array.length()) { index ->
            val item = array.getJSONObject(index)
            ProxyProfile(item.optString("name"), item.optString("host"), item.optInt("port"),
                item.optString("type"), item.optString("username"), item.optString("password"))
        }
    }.getOrDefault(emptyList())

    fun active(context: Context): ProxyProfile? {
        val name = activeName(context) ?: return null
        return load(context).firstOrNull { it.name == name }
    }

    fun isRequired(context: Context): Boolean {
        val key = profileKey(context, REQUIRED_KEY)
        if (preferences(context).contains(key)) return preferences(context).getBoolean(key, false)
        return ProfileContexts.activeId(context) == "ghader-profile-default" &&
            preferences(context).getBoolean(REQUIRED_KEY, false)
    }

    fun isRelayReady(): Boolean = activeRelay != null

    fun save(context: Context, profile: ProxyProfile, previousName: String? = null) {
        val settings = preferences(context)
        val currentActiveName = activeName(context)
        val tunnelBusy = settings.getBoolean("vpn_tunnel_present", false) ||
            GhaderVpnService.isActive || GhaderVpnService.isStarting
        require(!(tunnelBusy && (currentActiveName == profile.name || currentActiveName == previousName))) {
            "أوقف نفق VPN قبل تعديل ملف البروكسي النشط"
        }
        val current = load(context)
        require(current.none { it.name == profile.name && it.name != previousName }) {
            "يوجد ملف بروكسي آخر بهذا الاسم؛ اختر اسماً مختلفاً"
        }
        val wasSelected = previousName != null && currentActiveName == previousName
        val profiles = current.filterNot { it.name == profile.name || it.name == previousName }.toMutableList()
        profiles.add(profile)
        val array = JSONArray()
        profiles.forEach { p ->
            array.put(JSONObject().put("name", p.name).put("host", p.host).put("port", p.port)
                .put("type", p.type).put("username", p.username).put("password", p.password))
        }
        SecureStorage.putString(context, profileKey(context, STORE_KEY), array.toString())
        if (wasSelected) {
            settings.edit().putString(profileKey(context, ACTIVE_KEY), profile.name).apply()
        }
    }

    fun delete(context: Context, profileName: String, callback: (String?) -> Unit) {
        val settings = preferences(context)
        val selectedName = activeName(context)
        if (settings.getBoolean("vpn_tunnel_present", false) || GhaderVpnService.isActive || GhaderVpnService.isStarting) {
            callback("أوقف اتصال البروكسي أولاً قبل حذف ملفاته")
            return
        }
        // A selected profile remains required while VPN permission/startup is pending
        // or after a failed start. Do not remove it underneath the fail-closed state:
        // the user must explicitly switch the proxy off before deleting that profile.
        if (selectedName == profileName && isRequired(context)) {
            callback("أطفئ البروكسي من مفتاح التشغيل أولاً، ثم احذف الملف")
            return
        }
        val current = load(context)
        val remaining = current.filterNot { it.name == profileName }
        if (remaining.size == current.size) {
            callback("ملف البروكسي غير موجود")
            return
        }
        val array = JSONArray()
        remaining.forEach { p ->
            array.put(JSONObject().put("name", p.name).put("host", p.host).put("port", p.port)
                .put("type", p.type).put("username", p.username).put("password", p.password))
        }
        SecureStorage.putString(context, profileKey(context, STORE_KEY), array.toString())
        if (activeName(context) == profileName) {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                ProxyController.getInstance().clearProxyOverride(proxyMainExecutor, Runnable {
                    activeRelay?.close()
                    activeRelay = null
                    settings.edit().remove(profileKey(context, ACTIVE_KEY))
                        .putBoolean(profileKey(context, REQUIRED_KEY), false).apply()
                    callback(null)
                })
            } else {
                activeRelay?.close()
                activeRelay = null
                settings.edit().remove(profileKey(context, ACTIVE_KEY))
                    .putBoolean(profileKey(context, REQUIRED_KEY), false).apply()
                callback(null)
            }
        } else callback(null)
    }

    fun activate(context: Context, profile: ProxyProfile, callback: (String?) -> Unit) {
        val settings = preferences(context)
        val tunnelPresent = settings.getBoolean("vpn_tunnel_present", false) ||
            GhaderVpnService.isActive || GhaderVpnService.isStarting
        val selectedActiveName = activeName(context)
        if (tunnelPresent && selectedActiveName != profile.name) {
            callback("أوقف نفق VPN قبل تغيير ملف البروكسي النشط")
            return
        }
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
                // Persist the selected/required state only after the relay is ready
                // and the WebView override installation callback has completed.
                settings.edit().putString(profileKey(context, ACTIVE_KEY), profile.name)
                    .putBoolean(profileKey(context, REQUIRED_KEY), true).apply()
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
        if (GhaderVpnService.isStarting) {
            callback("نفق VPN ما زال قيد التشغيل؛ انتظر اكتمال العملية قبل تغيير الملف")
            return
        }
        val tunnelPresent = settings.getBoolean("vpn_tunnel_present", false) || GhaderVpnService.isActive
        val selectedActiveName = activeName(context)
        if (tunnelPresent && selectedActiveName != profile.name) {
            callback("أوقف نفق VPN قبل تغيير ملف البروكسي النشط")
            return
        }
        fun commitSelection() {
            activeRelay?.close()
            activeRelay = null
            settings.edit().putString(profileKey(context, ACTIVE_KEY), profile.name)
                .putBoolean(profileKey(context, REQUIRED_KEY), true).apply()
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
        if (preferences(context).getBoolean("vpn_tunnel_present", false) ||
            GhaderVpnService.isActive || GhaderVpnService.isStarting) {
            callback("أوقف نفق VPN أولاً قبل فصل البروكسي؛ يجب إبقاء إعداد SOCKS5 متاحاً حتى يتوقف النفق بأمان")
            return
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            // No WebView override can be active on this device; still let the user
            // explicitly clear the saved fail-closed requirement and recover browsing.
            activeRelay?.close()
            activeRelay = null
            preferences(context).edit().remove(profileKey(context, ACTIVE_KEY)).putBoolean(profileKey(context, REQUIRED_KEY), false).apply()
            callback(null)
            return
        }
        try {
            ProxyController.getInstance().clearProxyOverride(proxyMainExecutor, Runnable {
                activeRelay?.close()
                activeRelay = null
                preferences(context).edit().remove(profileKey(context, ACTIVE_KEY)).putBoolean(profileKey(context, REQUIRED_KEY), false).apply()
                callback(null)
            })
        } catch (error: Exception) {
            callback("تعذّر فصل البروكسي: ${error.message ?: "خطأ غير معروف"}")
        }
    }
}
