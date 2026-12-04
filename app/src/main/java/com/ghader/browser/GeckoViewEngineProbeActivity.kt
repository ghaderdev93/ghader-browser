package com.ghader.browser

import android.app.Activity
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
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.AllowOrDeny

/**
 * Isolated GeckoView probe using the app-scoped Android VPN as its only
 * SOCKS5 transport. No WebExtension proxy is installed: the VPN owns routing.
 * MainActivity remains the launcher until the complete engine migration passes.
 */
class GeckoViewEngineProbeActivity : Activity() {
    companion object {
        private const val HOME = "https://www.google.com"
        private const val VPN_REQUEST_CODE = 7421
        private const val PREFS = "ghader_browser_settings"
    }

    private val handler = Handler(Looper.getMainLooper())
    private var runtime: GeckoRuntime? = null
    private var session: GeckoSession? = null
    private lateinit var address: EditText
    private lateinit var status: TextView
    private var pendingMode: String? = null
    private var connectionReady = false
    private var waitStartedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 12)
        }
        root.addView(TextView(this).apply {
            text = "GHADER • GECKOVIEW VPN PROBE"
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
        })
        address = EditText(this).apply {
            hint = "عنوان الموقع"
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_GO
            setText(HOME)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO ||
                    actionId == EditorInfo.IME_ACTION_DONE) {
                    loadAddress()
                    true
                } else false
            }
        }
        root.addView(address)
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(Button(this).apply {
            text = "اتصال SOCKS5"
            setOnClickListener { requestProxyMode() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(Button(this).apply {
            text = "اتصال مباشر"
            setOnClickListener { requestDirectMode() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(Button(this).apply {
            text = "اذهب"
            setOnClickListener { loadAddress() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(actions)
        status = TextView(this).apply {
            text = "تهيئة GeckoView — لا يوجد اتصال قبل اختيار الوضع"
            textSize = 12f
            setPadding(0, 12, 0, 12)
        }
        root.addView(status)
        val view = GeckoView(this)
        root.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        try {
            val engine = GeckoRuntime.create(this)
            runtime = engine
            val browserSession = GeckoSession()
            browserSession.navigationDelegate = object : GeckoSession.NavigationDelegate {
                override fun onLoadRequest(
                    session: GeckoSession,
                    request: GeckoSession.NavigationDelegate.LoadRequest
                ): GeckoResult<AllowOrDeny>? {
                    return if (GeckoNavigationPolicy.isAllowed(request.uri)) null else GeckoResult.deny()
                }

                override fun onSubframeLoadRequest(
                    session: GeckoSession,
                    request: GeckoSession.NavigationDelegate.LoadRequest
                ): GeckoResult<AllowOrDeny>? {
                    return if (GeckoNavigationPolicy.isAllowed(request.uri)) null else GeckoResult.deny()
                }

                override fun onNewSession(
                    session: GeckoSession,
                    uri: String
                ): GeckoResult<GeckoSession>? = GeckoResult.fromValue(null)
            }
            browserSession.open(engine)
            view.setSession(browserSession)
            session = browserSession
            status.text = "GeckoView جاهز؛ اختر SOCKS5 أو الاتصال المباشر"
        } catch (error: Exception) {
            status.text = "فشل تشغيل GeckoView: ${error.javaClass.simpleName}"
        }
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
        status.text = "جارٍ تجهيز ملف SOCKS5 وإزالة أي وسيط WebView..."
        ProxyProfiles.activateForVpn(this, profile) { error ->
            if (error != null) {
                status.text = "تعذّر تجهيز SOCKS5 — التصفح محجوب: $error"
                return@activateForVpn
            }
            val consent = VpnService.prepare(this)
            if (consent != null) {
                pendingMode = "proxy"
                startActivityForResult(consent, VPN_REQUEST_CODE)
            } else {
                startProxyService()
            }
        }
    }

    @Deprecated("Deprecated by Android; retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != VPN_REQUEST_CODE) return
        if (resultCode == RESULT_OK && pendingMode == "proxy") {
            startProxyService()
        } else {
            pendingMode = null
            connectionReady = false
            status.text = "لم يُمنح إذن VPN — بقي التصفح محجوباً"
        }
    }

    private fun startProxyService() {
        pendingMode = "proxy"
        status.text = "جارٍ تشغيل نفق SOCKS5 الخاص بتطبيق Ghader..."
        val intent = Intent(this, GhaderVpnService::class.java)
            .setAction(GhaderVpnService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
        else startService(intent)
        waitForTunnel("proxy")
    }

    private fun requestDirectMode() {
        connectionReady = false
        pendingMode = "direct"
        status.text = "جارٍ إيقاف نفق VPN قبل السماح بالاتصال المباشر..."
        startService(Intent(this, GhaderVpnService::class.java)
            .setAction(GhaderVpnService.ACTION_STOP))
        waitForTunnel("direct")
    }

    private fun waitForTunnel(mode: String) {
        waitStartedAt = android.os.SystemClock.elapsedRealtime()
        handler.removeCallbacksAndMessages(null)
        val check = object : Runnable {
            override fun run() {
                val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
                val present = prefs.getBoolean("vpn_tunnel_present", false)
                val active = GhaderVpnService.isActive &&
                    prefs.getBoolean("vpn_tunnel_active", false)
                val ready = if (mode == "proxy") present && active else !present && !active
                if (ready) {
                    pendingMode = null
                    connectionReady = true
                    status.text = if (mode == "proxy")
                        "نفق SOCKS5 حي ومؤكد — DNS ومسار المتصفح عبر VPN"
                    else "النفق متوقف — الاتصال المباشر متاح"
                    return
                }
                if (android.os.SystemClock.elapsedRealtime() - waitStartedAt > 20_000L) {
                    pendingMode = null
                    connectionReady = false
                    status.text = if (mode == "proxy")
                        "فشل تأكيد نفق SOCKS5 — التصفح محجوب"
                    else "لم يتأكد توقف VPN — الاتصال المباشر محجوب"
                    return
                }
                handler.postDelayed(this, 250)
            }
        }
        handler.post(check)
    }

    private fun loadAddress() {
        if (!connectionReady) {
            status.text = "التصفح محجوب حتى تأكيد وضع الاتصال المختار"
            return
        }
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
            status.text = "عنوان غير مسموح أو غير صالح — لم يتم فتح الموقع"
            return
        }
        session?.loadUri(target)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        session?.close()
        session = null
        runtime = null
        super.onDestroy()
    }
}
