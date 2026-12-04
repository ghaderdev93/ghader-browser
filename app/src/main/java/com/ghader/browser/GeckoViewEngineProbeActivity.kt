package com.ghader.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.mozilla.geckoview.GeckoView

/**
 * GeckoView multi-tab integration stage.
 * The production launcher remains unchanged until browser features and VPN
 * lifecycle have been migrated and accepted on a physical device.
 */
class GeckoViewEngineProbeActivity : Activity() {
    companion object {
        private const val HOME = "https://www.google.com"
        private const val VPN_REQUEST_CODE = 7421
        private const val PREFS = "ghader_browser_settings"
    }

    private val handler = Handler(Looper.getMainLooper())
    private var controller: GeckoTabController? = null
    private lateinit var address: EditText
    private lateinit var status: TextView
    private lateinit var tabsLabel: TextView
    private var pendingMode: String? = null
    private var connectionReady = false
    private var waitStartedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 12, 16, 10)
        }
        root.addView(TextView(this).apply {
            text = "GHADER • GECKOVIEW MULTI-TAB TEST"
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
        })
        address = EditText(this).apply {
            hint = "عنوان الموقع"
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_GO
            setText(HOME)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    loadAddress()
                    true
                } else false
            }
        }
        root.addView(address)
        val network = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        network.addView(Button(this).apply {
            text = "SOCKS5"
            setOnClickListener { requestProxyMode() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        network.addView(Button(this).apply {
            text = "مباشر"
            setOnClickListener { requestDirectMode() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        network.addView(Button(this).apply {
            text = "اذهب"
            setOnClickListener { loadAddress() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(network)

        val navigation = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        navigation.addView(Button(this).apply {
            text = "رجوع"
            setOnClickListener { if (!connectionReady) showBlocked() else controller?.goBack() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        navigation.addView(Button(this).apply {
            text = "تقدم"
            setOnClickListener { if (!connectionReady) showBlocked() else controller?.goForward() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        navigation.addView(Button(this).apply {
            text = "تحديث"
            setOnClickListener { if (!connectionReady) showBlocked() else controller?.reload() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(navigation)

        val tabActions = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        tabActions.addView(Button(this).apply {
            text = "＋ تبويب"
            setOnClickListener { createTab() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        tabActions.addView(Button(this).apply {
            text = "التبويبات"
            setOnClickListener { showTabs() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        tabActions.addView(Button(this).apply {
            text = "إغلاق"
            setOnClickListener { closeCurrentTab() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(tabActions)

        tabsLabel = TextView(this).apply { text = "التبويبات: 0" }
        root.addView(tabsLabel)
        status = TextView(this).apply {
            text = "تهيئة GeckoView — لا يوجد اتصال قبل اختيار الوضع"
            textSize = 12f
            setPadding(0, 8, 0, 8)
        }
        root.addView(status)
        val view = GeckoView(this)
        root.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        try {
            val tabs = GeckoTabController(GhaderGeckoRuntime.get(this), view)
            controller = tabs
            tabs.onActiveTabChanged = { tab ->
                address.setText(tab?.url?.takeIf { it != "about:blank" } ?: HOME)
                updateTabCount()
            }
            tabs.onTabMetadataChanged = { tab ->
                if (tabs.activeTab?.id == tab.id && tab.url != "about:blank") {
                    address.setText(tab.url)
                }
                updateTabCount()
            }
            tabs.onTabLoadProgress = { _, progress ->
                status.text = "GeckoView • تحميل $progress%"
            }
            tabs.onTabLoadFinished = { _, success ->
                status.text = if (success) "تم تحميل الصفحة" else "انتهى التحميل مع خطأ"
            }
            tabs.createTab()
            updateTabCount()
            status.text = "GeckoView متعدد التبويبات جاهز؛ اختر وضع الاتصال"
        } catch (error: Exception) {
            status.text = "فشل تشغيل GeckoView: ${error.javaClass.simpleName}"
        }
    }

    override fun onResume() {
        super.onResume()
        controller?.setHostActive(true)
    }

    override fun onPause() {
        controller?.setHostActive(false)
        super.onPause()
    }

    private fun updateTabCount() {
        val tabs = controller?.allTabs.orEmpty()
        tabsLabel.text = "التبويبات: ${tabs.size}"
    }

    private fun showBlocked() {
        status.text = "التصفح محجوب حتى تأكيد وضع الاتصال المختار"
    }

    private fun createTab() {
        val tabs = controller ?: return
        val tab = tabs.createTab()
        updateTabCount()
        if (connectionReady) tabs.navigate(HOME, tab.id)
        else status.text = "تم إنشاء تبويب فارغ؛ اختر وضع الاتصال قبل التصفح"
    }

    private fun showTabs() {
        val tabs = controller?.allTabs.orEmpty()
        if (tabs.isEmpty()) return
        val labels = tabs.mapIndexed { index, tab ->
            "${index + 1}. ${tab.title.take(36)} — ${tab.url.take(54)}"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("تبويبات غدير")
            .setItems(labels) { _, index ->
                controller?.selectTab(tabs[index].id)
                updateTabCount()
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun closeCurrentTab() {
        val tabs = controller ?: return
        val current = tabs.activeTab ?: return
        tabs.closeTab(current.id)
        if (tabs.allTabs.isEmpty()) tabs.createTab()
        updateTabCount()
        status.text = "تم إغلاق التبويب الحالي"
    }

    private fun requestProxyMode() {
        val profile = ProxyProfiles.active(this)
        if (profile == null || profile.type != "SOCKS5" ||
            profile.host.isBlank() || profile.port !in 1..65535 ||
            profile.username.isBlank() != profile.password.isBlank()) {
            connectionReady = false
            status.text = "لا يوجد ملف SOCKS5 صالح — التصفح محجوب"
            return
        }
        connectionReady = false
        status.text = "جارٍ تجهيز ملف SOCKS5..."
        ProxyProfiles.activateForVpn(this, profile) { error ->
            if (error != null) {
                status.text = "تعذّر تجهيز SOCKS5 — التصفح محجوب: $error"
                return@activateForVpn
            }
            val consent = VpnService.prepare(this)
            if (consent != null) {
                pendingMode = "proxy"
                startActivityForResult(consent, VPN_REQUEST_CODE)
            } else startProxyService()
        }
    }

    @Deprecated("Deprecated by Android; retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != VPN_REQUEST_CODE) return
        if (resultCode == RESULT_OK && pendingMode == "proxy") startProxyService()
        else {
            pendingMode = null
            connectionReady = false
            status.text = "لم يُمنح إذن VPN — بقي التصفح محجوباً"
        }
    }

    private fun startProxyService() {
        pendingMode = "proxy"
        status.text = "جارٍ تشغيل نفق SOCKS5..."
        val intent = Intent(this, GhaderVpnService::class.java).setAction(GhaderVpnService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        waitForTunnel("proxy")
    }

    private fun requestDirectMode() {
        connectionReady = false
        pendingMode = "direct"
        status.text = "جارٍ إيقاف VPN قبل الاتصال المباشر..."
        startService(Intent(this, GhaderVpnService::class.java).setAction(GhaderVpnService.ACTION_STOP))
        waitForTunnel("direct")
    }

    private fun waitForTunnel(mode: String) {
        waitStartedAt = android.os.SystemClock.elapsedRealtime()
        handler.removeCallbacksAndMessages(null)
        val check = object : Runnable {
            override fun run() {
                val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
                val present = prefs.getBoolean("vpn_tunnel_present", false)
                val active = GhaderVpnService.isActive && prefs.getBoolean("vpn_tunnel_active", false)
                val ready = if (mode == "proxy") present && active else !present && !active
                if (ready) {
                    pendingMode = null
                    connectionReady = true
                    status.text = if (mode == "proxy") "نفق SOCKS5 حي ومؤكد — التصفح عبر VPN" else "VPN متوقف — الاتصال المباشر متاح"
                    return
                }
                if (android.os.SystemClock.elapsedRealtime() - waitStartedAt > 20_000L) {
                    pendingMode = null
                    connectionReady = false
                    status.text = if (mode == "proxy") "فشل تأكيد نفق SOCKS5 — التصفح محجوب" else "لم يتأكد توقف VPN — الاتصال المباشر محجوب"
                    return
                }
                handler.postDelayed(this, 250)
            }
        }
        handler.post(check)
    }

    private fun loadAddress() {
        if (!connectionReady) return showBlocked()
        val raw = address.text.toString().trim()
        if (raw.isEmpty()) return
        val target = when {
            raw.startsWith("https://", true) -> raw
            raw.startsWith("http://", true) -> {
                status.text = "تم حظر HTTP غير المشفر — استخدم HTTPS"
                return
            }
            raw.contains(' ') || !raw.contains('.') ->
                "https://www.google.com/search?q=" + android.net.Uri.encode(raw)
            else -> "https://$raw"
        }
        if (!GeckoNavigationPolicy.isAllowed(target)) {
            status.text = "عنوان غير مسموح أو غير صالح"
            return
        }
        val tabs = controller ?: return
        if (tabs.activeTab == null) tabs.createTab()
        if (!tabs.navigate(target)) status.text = "تعذّر فتح العنوان"
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        controller?.destroy()
        controller = null
        super.onDestroy()
    }
}
