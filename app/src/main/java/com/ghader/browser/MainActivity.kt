package com.ghader.browser

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.os.Handler
import android.os.Looper
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import java.io.ByteArrayInputStream
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.URLUtil
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import androidx.webkit.WebViewFeature

class MainActivity : Activity() {
    private data class BrowserTab(val web: WebView, var title: String = "تبويب جديد", var url: String = HOME)
    private val tabs = mutableListOf<BrowserTab>()
    private var active = 0
    @Volatile private var proxyRequiredButUnavailable = false
    private lateinit var pageHost: FrameLayout
    private lateinit var address: EditText
    private lateinit var progress: ProgressBar
    private lateinit var tabCount: TextView

    companion object {
        private const val HOME = "https://www.google.com"
        private const val HISTORY = "history"
        private const val BOOKMARKS = "bookmarks"
        private const val PREFS = "ghader_browser_settings"
        private const val VPN_REQUEST_CODE = 7412
        private const val NOTIFICATION_PERMISSION_REQUEST_CODE = 7413
        private const val NAVY = 0xFF101C32.toInt()
        private const val PANEL = 0xFF182943.toInt()
        private const val ACCENT = 0xFF62D6C8.toInt()
        private const val GOLD = 0xFFE3B85C.toInt()
        private const val MUTED = 0xFF8FA1B8.toInt()
        private const val BG = 0xFFF3F6FA.toInt()
        private const val WHITE = Color.WHITE
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WebView.setWebContentsDebuggingEnabled(false)
        CookieManager.getInstance().setAcceptCookie(true)
        // Service-worker fetches bypass WebViewClient.shouldInterceptRequest.
        // Apply the same HTTPS and fail-closed checks to their requests.
        ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
            override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                if (!GeckoNavigationPolicy.isAllowed(request.url.toString())) {
                    return WebResourceResponse(
                        "text/plain", "UTF-8", 403, "Blocked by Ghader security policy",
                        mapOf("Cache-Control" to "no-store"),
                        ByteArrayInputStream(ByteArray(0))
                    )
                }
                return if (proxyTrafficBlocked()) blockedProxyResponse() else null
            }
        })
        buildInterface()
        val savedProxy = ProxyProfiles.active(this)
        if (savedProxy != null) {
            proxyRequiredButUnavailable = true
            ProxyProfiles.activateForVpn(this, savedProxy) { error ->
                if (error == null) requestVpnPermissionAndStart()
                else toast("تعذّر تجهيز ملف SOCKS5؛ بقي التصفح محجوباً: " + error)
            }
        } else if (ProxyProfiles.isRequired(this)) {
            proxyRequiredButUnavailable = true
            toast("البروكسي مطلوب لكن ملفه غير متاح. افتح مدير البروكسي لإصلاحه أو فصله.")
        } else {
            addTab(HOME)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun action(text: String, onClick: () -> Unit, primary: Boolean = false): TextView =
        label(text, 14f, if (primary) NAVY else WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = rounded(if (primary) ACCENT else PANEL, 14)
            setOnClickListener { onClick() }
        }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setBackgroundColor(BG)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(12))
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(label("GHADER", 19f, NAVY, true))
        brand.addView(label("BROWSER", 10f, 0xFF60738D.toInt(), true))
        top.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(action("☰", { showMainMenu() }))
        root.addView(top)

        val searchCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(6), dp(6))
            background = rounded(WHITE, 18)
            elevation = dp(2).toFloat()
        }
        val searchBrand = label("G", 18f, NAVY, true).apply {
            gravity = Gravity.CENTER
            background = rounded(ACCENT, 12)
        }
        searchCard.addView(searchBrand, LinearLayout.LayoutParams(dp(38), dp(38)))
        address = EditText(this).apply {
            hint = "ابحث في Google أو اكتب عنوان الموقع"
            textSize = 14f
            setSingleLine(true)
            setTextColor(NAVY)
            setHintTextColor(MUTED)
            setPadding(dp(10), 0, dp(8), 0)
            setBackgroundColor(Color.TRANSPARENT)
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setOnEditorActionListener { _, id, _ ->
                if (id == EditorInfo.IME_ACTION_GO || id == EditorInfo.IME_ACTION_DONE) {
                    navigate(text.toString()); true
                } else false
            }
        }
        searchCard.addView(address, LinearLayout.LayoutParams(0, dp(48), 1f))
        searchCard.addView(action("اذهب", { navigate(address.text.toString()) }, true))
        root.addView(searchCard)

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(0xFF20A99B.toInt())
            visibility = View.GONE
        }
        root.addView(progress, LinearLayout.LayoutParams(-1, dp(3)))

        pageHost = FrameLayout(this).apply {
            setBackgroundColor(WHITE)
            background = rounded(WHITE, 18)
            clipToOutline = true
            elevation = dp(1).toFloat()
        }
        val pageParams = LinearLayout.LayoutParams(-1, 0, 1f)
        pageParams.topMargin = dp(12)
        pageParams.bottomMargin = dp(10)
        root.addView(pageHost, pageParams)

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(8), dp(4), dp(8))
            background = rounded(NAVY, 18)
        }
        bottom.addView(bottomItem("‹", "رجوع") { withAvailableProxy { current()?.web?.let { if (it.canGoBack()) it.goBack() } } }, LinearLayout.LayoutParams(0, dp(54), 1f))
        bottom.addView(bottomItem("›", "تقدم") { withAvailableProxy { current()?.web?.let { if (it.canGoForward()) it.goForward() } } }, LinearLayout.LayoutParams(0, dp(54), 1f))
        bottom.addView(bottomItem("↻", "تحديث") { withAvailableProxy { current()?.web?.reload() } }, LinearLayout.LayoutParams(0, dp(54), 1f))
        bottom.addView(bottomItem("▢", "التبويبات") { showTabs() }, LinearLayout.LayoutParams(0, dp(54), 1f))
        tabCount = label("1", 10f, ACCENT, true).apply { gravity = Gravity.CENTER }
        bottom.addView(tabCount, LinearLayout.LayoutParams(dp(18), dp(20)))
        bottom.addView(bottomItem("＋", "جديد") { addTab(HOME) }, LinearLayout.LayoutParams(0, dp(54), 1f))
        root.addView(bottom)
        setContentView(root)
    }

    private fun bottomItem(symbol: String, caption: String, click: () -> Unit): View {
        val item = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setOnClickListener { click() } }
        item.addView(label(symbol, 23f, ACCENT, true).apply { gravity = Gravity.CENTER })
        item.addView(label(caption, 10f, WHITE).apply { gravity = Gravity.CENTER })
        return item
    }

    private fun current(): BrowserTab? = tabs.getOrNull(active)

    private fun proxyTrafficBlocked(): Boolean {
        // A persisted preference alone is not proof that the native tunnel is alive.
        // SOCKS5 is always routed by the per-app VPN; a stale/legacy WebView relay
        // must never be accepted as a substitute if the VPN engine has stopped.
        val preferences = getSharedPreferences(PREFS, MODE_PRIVATE)
        val vpnReady = GhaderVpnService.isActive &&
            preferences.getBoolean("vpn_tunnel_active", false)
        return ProxyTrafficPolicy.isBlocked(
            proxyRequired = ProxyProfiles.isRequired(this),
            profileType = ProxyProfiles.active(this)?.type,
            relayReady = ProxyProfiles.isRelayReady(),
            vpnReady = vpnReady,
            unavailable = proxyRequiredButUnavailable
        )
    }

    private fun blockedProxyResponse(): WebResourceResponse = WebResourceResponse(
        "text/plain", "UTF-8", 503, "Proxy unavailable",
        mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(ByteArray(0))
    )

    private fun withAvailableProxy(action: () -> Unit) {
        if (proxyTrafficBlocked()) {
            toast("تم منع الاتصال: البروكسي غير متاح. أصلحه أو افصله يدوياً.")
            return
        }
        action()
    }

    private fun addTab(url: String) {
        if (!GeckoNavigationPolicy.isAllowed(url)) {
            toast("تم حظر عنوان غير آمن أو غير صالح")
            return
        }
        if (proxyTrafficBlocked()) {
            toast("التصفح متوقف لأن البروكسي المحفوظ غير متاح. أصلح البروكسي أو افصله يدوياً.")
            return
        }
        val web = WebView(this)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) safeBrowsingEnabled = true
            textZoom = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("text_zoom", 100)
            userAgentString = selectedUserAgent(userAgentString)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                // Enforce the secure-scheme policy before a main-frame or subresource
                // request is sent; shouldOverrideUrlLoading alone does not cover every
                // resource request initiated by page content.
                if (!GeckoNavigationPolicy.isAllowed(request.url.toString())) {
                    return WebResourceResponse(
                        "text/plain", "UTF-8",  403,
                        "Blocked by Ghader security policy",
                        mapOf("Cache-Control" to "no-store"),
                        ByteArrayInputStream(ByteArray(0))
                    )
                }
                // Block main-frame and subresource requests while the required relay is unavailable.
                return if (proxyTrafficBlocked()) blockedProxyResponse() else null
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.isForMainFrame && proxyTrafficBlocked()) {
                    view.stopLoading()
                    return true
                }
                val target = request.url
                if (!request.isForMainFrame) return false
                if (!GeckoNavigationPolicy.isAllowed(target.toString())) {
                    toast("تم حظر عنوان غير آمن أو غير صالح")
                    return true
                }
                return false
            }
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                if (url != null && !GeckoNavigationPolicy.isAllowed(url)) {
                    view.stopLoading()
                    toast("تم إيقاف إعادة توجيه إلى عنوان غير آمن")
                    return
                }
                progress.visibility = View.VISIBLE
                progress.progress = 8
                if (tabs.indexOfFirst { it.web === view } == active) address.setText(url ?: "")
            }
            override fun onPageFinished(view: WebView, url: String?) {
                progress.visibility = View.GONE
                val tab = tabs.firstOrNull { it.web === view }
                if (tab != null) {
                    tab.url = url ?: tab.url
                    tab.title = view.title?.takeIf { it.isNotBlank() } ?: tab.url
                    if (tabs.indexOf(tab) == active) address.setText(tab.url)
                    saveHistory(tab.url, tab.title)
                }
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, value: Int) {
                progress.progress = value
                progress.visibility = if (value >= 100) View.GONE else View.VISIBLE
            }
            override fun onReceivedTitle(view: WebView, title: String?) {
                tabs.firstOrNull { it.web === view }?.title = title ?: "تبويب جديد"
            }
        }
        web.setDownloadListener(DownloadListener { downloadUrl, userAgent, disposition, mime, _ ->
            // Android DownloadManager does not inherit WebView's ProxyController route.
            // Block downloads in proxy-required mode rather than silently sending them direct.
            if (proxyTrafficBlocked() || ProxyProfiles.isRequired(this)) {
                toast("التنزيل متوقف في وضع البروكسي حالياً لتجنب اتصال مباشر خارج البروكسي")
                return@DownloadListener
            }
            val uri = runCatching { Uri.parse(downloadUrl) }.getOrNull()
            if (uri?.scheme != "https" || uri.host.isNullOrBlank()) {
                toast("تم حظر تنزيل غير آمن")
                return@DownloadListener
            }
            val name = URLUtil.guessFileName(downloadUrl, disposition, mime).take(120)
            AlertDialog.Builder(this)
                .setTitle("تأكيد التنزيل")
                .setMessage("الملف: $name\nالمصدر: ${uri.host}\n\nلا تفتح الملفات من مصادر غير موثوقة.")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("تنزيل") { _, _ ->
                    runCatching {
                        val request = DownloadManager.Request(uri).setTitle(name)
                            .setDescription("Ghader Browser")
                            .addRequestHeader("User-Agent", userAgent)
                            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                        (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                        toast("بدأ التنزيل")
                    }.onFailure { toast("تعذّر بدء التنزيل") }
                }.show()
        })
        tabs.add(BrowserTab(web))
        active = tabs.lastIndex
        pageHost.addView(web, FrameLayout.LayoutParams(-1, -1))
        showActive()
        web.loadUrl(url)
    }

    private fun showActive() {
        tabs.forEachIndexed { index, tab -> tab.web.visibility = if (index == active) View.VISIBLE else View.GONE }
        current()?.let { address.setText(it.url) }
        if (::tabCount.isInitialized) tabCount.text = tabs.size.toString()
    }

    private fun navigate(input: String) {
        if (proxyTrafficBlocked()) {
            toast("تم منع الاتصال المباشر: البروكسي المحفوظ غير متاح")
            return
        }
        val value = input.trim()
        if (value.isEmpty()) return
        val target = when {
            value.startsWith("https://", true) -> value
            value.startsWith("http://", true) -> { toast("الاتصالات المسموح بها حالياً HTTPS فقط"); return }
            value.contains(" ") || !value.contains(".") -> searchUrl(value)
            else -> "https://$value"
        }
        val uri = runCatching { Uri.parse(target) }.getOrNull()
        if (!GeckoNavigationPolicy.isAllowed(target)) { toast("عنوان HTTPS غير صالح أو يحتوي بيانات اعتماد"); return }
        current()?.web?.loadUrl(target) ?: addTab(target)
    }

    private fun searchUrl(query: String): String {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val provider = prefs.getString("search_provider", "DuckDuckGo") ?: "DuckDuckGo"
        val base = when (provider) {
            "Bing" -> "https://www.bing.com/search?q="
            "Google" -> "https://www.google.com/search?q="
            else -> "https://duckduckgo.com/?q="
        }
        return base + Uri.encode(query)
    }

    private fun showMainMenu() {
        val entries = arrayOf(
            "＋  تبويب جديد",
            "✨  جلسة نظيفة جديدة",
            "▣  التبويبات وإغلاق التبويب الحالي",
            "☆  المفضلة",
            "◷  سجل التصفح",
            "⇩  التنزيلات",
            "🌐  مدير البروكسي",
            "⌫  حذف بيانات التصفح",
            "🛡  الحماية والخصوصية",
            "⚙  إعدادات المتصفح",
            "إغلاق المتصفح"
        )
        AlertDialog.Builder(this).setTitle("GHADER BROWSER").setItems(entries) { _, which ->
            when (which) {
                0 -> addTab(HOME)
                1 -> startCleanSession()
                2 -> showTabs()
                3 -> showBookmarks()
                4 -> showHistory()
                5 -> showDownloadsInfo()
                6 -> showProxyManager()
                7 -> showClearDataDialog()
                8 -> showProtection()
                9 -> showSettings()
                10 -> finish()
            }
        }.setNegativeButton("إغلاق القائمة", null).show()
    }

    private fun startCleanSession() {
        AlertDialog.Builder(this)
            .setTitle("بدء جلسة نظيفة")
            .setMessage("سيتم إغلاق جميع التبويبات ومسح ملفات تعريف الارتباط وبيانات المواقع والذاكرة المؤقتة لهذا المتصفح، ثم فتح صفحة جديدة. ستخرج من حساباتك المفتوحة. لن يتم تغيير عنوان IP أو ضمان أن تعتبرك المواقع جهازاً جديداً.")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("بدء جلسة جديدة") { _, _ ->
                tabs.forEach { it.web.stopLoading(); it.web.destroy() }
                tabs.clear()
                pageHost.removeAllViews()
                android.webkit.WebStorage.getInstance().deleteAllData()
                CookieManager.getInstance().removeAllCookies {
                    CookieManager.getInstance().flush()
                    runOnUiThread {
                        addTab(HOME)
                        toast("بدأت جلسة تصفح نظيفة")
                    }
                }
            }.show()
    }

    private fun showProxyManager() {
        val profiles = ProxyProfiles.load(this)
        val rows = profiles.map { p ->
            val auth = if (p.username.isBlank()) "بدون مصادقة" else "بمصادقة"
            "${p.name}  •  ${p.type}  •  ${p.host}:${p.port}  •  $auth"
        }.toMutableList()
        rows.add("＋ إضافة بروكسي SOCKS5")

        AlertDialog.Builder(this).setTitle("🌐 Ghader Proxy Manager")
            .setItems(rows.toTypedArray()) { _, index ->
                when {
                    index == profiles.size -> showAddProxyDialog()
                    else -> {
                        proxyRequiredButUnavailable = true
                        tabs.forEach { it.web.stopLoading() }
                        activateVpnProfile(profiles[index])
                    }
                }
            }
            .setNeutralButton("فحص الاتصال والموقع") { _, _ ->
                val active = ProxyProfiles.active(this)
                if (active == null) toast("أضف بروكسي وفعّله أولاً") else testProxy(active)
            }
            .setPositiveButton("تصفح عادي بدون بروكسي") { _, _ ->
                stopVpnAndDisconnect()
            }
            .setNegativeButton("إغلاق", null).show()
    }


    private fun activateVpnProfile(profile: ProxyProfile) {
        proxyRequiredButUnavailable = true
        tabs.forEach { it.web.stopLoading() }
        ProxyProfiles.activateForVpn(this, profile) { error ->
            if (error != null) {
                toast("تم حجب التصفح؛ تعذّر تجهيز VPN: " + error)
            } else {
                requestVpnPermissionAndStart()
            }
        }
    }

    private fun stopVpnAndDisconnect() {
        stopGhaderVpn()
        val handler = Handler(Looper.getMainLooper())
        val deadline = android.os.SystemClock.uptimeMillis() + 8_000
        val poll = object : Runnable {
            override fun run() {
                val present = getSharedPreferences(PREFS, MODE_PRIVATE)
                    .getBoolean("vpn_tunnel_present", false)
                if (!present) {
                    ProxyProfiles.disconnect(this@MainActivity) { error ->
                        if (error == null) {
                            proxyRequiredButUnavailable = false
                            if (tabs.isEmpty()) addTab(HOME)
                            toast("تم فصل VPN والبروكسي؛ التصفح العادي متاح")
                        } else toast(error)
                    }
                } else if (android.os.SystemClock.uptimeMillis() < deadline) {
                    handler.postDelayed(this, 150)
                } else {
                    toast("لم يتأكد إيقاف VPN؛ أبقينا الاتصال محجوباً")
                }
            }
        }
        handler.post(poll)
    }

    private fun requestVpnPermissionAndStart() {
        val profile = ProxyProfiles.active(this)
        if (profile == null) {
            toast("فعّل ملف SOCKS5 أولاً من مدير البروكسي")
            return
        }
        if (profile.type != "SOCKS5") {
            toast("نفق VPN الحالي يدعم SOCKS5 فقط. اختر ملف SOCKS5.")
            return
        }
        if (runCatching { VpnRoutePlanner.endpointPrefix(profile.host) }.isFailure) {
            toast("نفق VPN يتطلب عنوان IP رقمي لخادم SOCKS5، وليس اسم نطاق. يمكنك استخدام اسم النطاق في وضع البروكسي العادي.")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_PERMISSION_REQUEST_CODE)
            return
        }
        continueVpnPermissionAndStart()
    }

    private fun continueVpnPermissionAndStart() {
        val permissionIntent = VpnService.prepare(this)
        if (permissionIntent != null) {
            startActivityForResult(permissionIntent, VPN_REQUEST_CODE)
        } else {
            startGhaderVpnService()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == NOTIFICATION_PERMISSION_REQUEST_CODE) {
            if (grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
                toast("قد لا يظهر إشعار VPN في درج الإشعارات، لكن يمكن متابعة تشغيل النفق")
            }
            continueVpnPermissionAndStart()
        }
    }

    private fun startGhaderVpnService() {
        val intent = Intent(this, GhaderVpnService::class.java).setAction(GhaderVpnService.ACTION_START)
        try {
            // Never trust a persisted "active" bit across process death or a stale service.
            // The browser remains blocked until this start request receives a fresh service health signal.
            val preferences = getSharedPreferences(PREFS, MODE_PRIVATE)
            preferences.edit()
                .putBoolean("vpn_tunnel_active", false)
                .remove("vpn_tunnel_error")
                .apply()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
            toast("جارٍ تشغيل نفق SOCKS5 VPN…")
            awaitVpnReady()
        } catch (error: Exception) {
            toast("تعذّر بدء خدمة VPN: ${error.message ?: "خطأ غير معروف"}")
        }
    }


    private fun awaitVpnReady() {
        val handler = Handler(Looper.getMainLooper())
        val deadline = android.os.SystemClock.uptimeMillis() + 30_000
        val poll = object : Runnable {
            override fun run() {
                val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
                if (GhaderVpnService.isActive && prefs.getBoolean("vpn_tunnel_active", false)) {
                    proxyRequiredButUnavailable = false
                    if (tabs.isEmpty()) addTab(HOME)
                    else toast("نفق SOCKS5 جاهز — التصفح يمر عبر VPN الخاص بغدير")
                } else {
                    val error = prefs.getString("vpn_tunnel_error", null)
                    if (!error.isNullOrBlank() || android.os.SystemClock.uptimeMillis() >= deadline) {
                        proxyRequiredButUnavailable = true
                        toast("لم يثبت تشغيل نفق SOCKS5؛ بقي التصفح محجوباً. " + (error ?: "انتهت مهلة الانتظار"))
                    } else handler.postDelayed(this, 250)
                }
            }
        }
        handler.post(poll)
    }

    private fun stopGhaderVpn() {
        val intent = Intent(this, GhaderVpnService::class.java).setAction(GhaderVpnService.ACTION_STOP)
        try {
            startService(intent)
            toast("تم طلب إيقاف نفق VPN")
        } catch (error: Exception) {
            toast("تعذّر إيقاف VPN: ${error.message ?: "خطأ غير معروف"}")
        }
    }

    @Deprecated("Deprecated in Android")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VPN_REQUEST_CODE) {
            if (resultCode == Activity.RESULT_OK) startGhaderVpnService()
            else toast("لم يتم منح إذن VPN؛ لم يبدأ النفق")
        }
    }

    private fun showVpnStatus() {
        val preferences = getSharedPreferences(PREFS, MODE_PRIVATE)
        val engineActive = GhaderVpnService.isActive && preferences.getBoolean("vpn_tunnel_active", false)
        val error = preferences.getString("vpn_tunnel_error", null)
        val message = when {
            engineActive -> "الحالة: محرك SOCKS5 يعمل للمتصفح فقط.\nالمسارات: IPv4 وIPv6 لتطبيق Ghader Browser وحده.\nبقية تطبيقات الجهاز تستخدم اتصال Android العادي.\nالاستثناء الوحيد داخل مسارات المتصفح هو IP خادم SOCKS5 لتفادي دوران الاتصال."
            !error.isNullOrBlank() -> "الحالة: النفق غير جاهز أو توقف.\nآخر سبب: $error\nإذا بقيت واجهة VPN قائمة، فإن المرور يظل محجوباً داخل النفق ولا يتحول تلقائياً إلى اتصال مباشر."
            else -> "لا يوجد تأكيد حالي على تشغيل نفق VPN. فعّل ملف SOCKS5 أولاً ثم ابدأ النفق."
        }
        AlertDialog.Builder(this).setTitle("حالة Ghader VPN").setMessage(message)
            .setPositiveButton("حسناً", null).show()
    }

    private fun showSystemVpnGuidance() {
        AlertDialog.Builder(this)
            .setTitle("Always-on VPN و Block connections")
            .setMessage(
                "خدمة Ghader VPN تمرر حركة تطبيق Ghader Browser وحده عبر TUN إلى SOCKS5، مع استثناء IP خادم البروكسي فقط لتفادي دوران الاتصال. بقية تطبيقات الجهاز لا تدخل النفق. " +
                "قد يمنع Android Lockdown الاتصال بعنوان خادم SOCKS5 المستثنى من TUN. لا تفعّل Block connections without VPN قبل اختبار فعلي على جهازك؛ التوافق غير مثبت ميدانياً."
            )
            .setNegativeButton("إغلاق", null)
            .setPositiveButton("فتح إعدادات VPN") { _, _ ->
                try {
                    startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                } catch (_: Exception) {
                    try {
                        startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                    } catch (_: Exception) {
                        toast("تعذّر فتح إعدادات VPN على هذا الجهاز")
                    }
                }
            }
            .show()
    }

    private fun showAddProxyDialog() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        fun field(hintText: String, type: Int = android.text.InputType.TYPE_CLASS_TEXT): EditText {
            return EditText(this).apply {
                hint = hintText
                inputType = type
                setSingleLine(true)
                textSize = 15f
            }.also { panel.addView(it) }
        }
        val host = field("IP أو عنوان خادم SOCKS5")
        val port = field("Port", android.text.InputType.TYPE_CLASS_NUMBER)
        val username = field("اسم المستخدم")
        val password = field("كلمة المرور", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val dialog = AlertDialog.Builder(this).setTitle("إعداد اتصال SOCKS5").setView(panel)
            .setMessage("أدخل بيانات البروكسي التي زوّدك بها مزوّد الخدمة. تُحفظ بيانات الدخول مشفّرة على الجهاز.")
            .setNegativeButton("إلغاء", null).setPositiveButton("حفظ وتفعيل", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val h = host.text.toString().trim()
                val p = port.text.toString().toIntOrNull()
                if (h.isBlank() || h.any { it.isWhitespace() || it == '/' || it == '@' } || p == null || p !in 1..65535) {
                    toast("تحقق من عنوان الخادم والمنفذ")
                    return@setOnClickListener
                }
                val scheme = "SOCKS5"
                if (username.text.isBlank() != password.text.isBlank()) {
                    toast("أدخل اسم المستخدم وكلمة المرور معاً")
                    return@setOnClickListener
                }
                val profile = ProxyProfile("$scheme $h:$p",
                    h, p, scheme, username.text.toString(), password.text.toString())
                try {
                    ProxyProfiles.save(this, profile)
                } catch (error: IllegalArgumentException) {
                    toast(error.message ?: "أوقف VPN قبل تعديل ملف البروكسي النشط")
                    return@setOnClickListener
                }
                proxyRequiredButUnavailable = true
                activateVpnProfile(profile)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun testProxy(profile: ProxyProfile) {
        if (profile.type != "SOCKS5") {
            toast("فحص النفق الحالي يتطلب ملف SOCKS5")
            return
        }
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val activeProfile = ProxyProfiles.active(this)
        val vpnReady = GhaderVpnService.isActive && prefs.getBoolean("vpn_tunnel_active", false)
        if (activeProfile?.name != profile.name || !vpnReady) {
            toast("فعّل ملف SOCKS5 وانتظر تأكيد نشاط VPN قبل إجراء الفحص")
            return
        }
        // Do not install the legacy WebView proxy relay here: this probe must
        // use the same Android per-app VPN route as ordinary browser traffic.
        proxyRequiredButUnavailable = false
        val probe = WebView(this)
        // The probe reads the JSON response body with evaluateJavascript; this is a short-lived hidden WebView, not a browsing tab.
        probe.settings.javaScriptEnabled = true
        probe.visibility = View.INVISIBLE
        pageHost.addView(probe, FrameLayout.LayoutParams(dp(2), dp(2)))
            var finished = false
            fun finishTest(message: String) {
                if (finished) return
                finished = true
                Handler(Looper.getMainLooper()).removeCallbacksAndMessages(probe)
                pageHost.removeView(probe)
                probe.stopLoading()
                probe.destroy()
                AlertDialog.Builder(this).setTitle("نتيجة فحص البروكسي").setMessage(message)
                    .setPositiveButton("حسناً", null).show()
            }
            val timeout = Runnable { finishTest("تعذّر إكمال الفحص خلال 25 ثانية. قد يكون البروكسي غير متاح أو لا يدعم الاتصال المطلوب.") }
            Handler(Looper.getMainLooper()).postAtTime(timeout, probe, android.os.SystemClock.uptimeMillis() + 25000)
            probe.webViewClient = object : WebViewClient() {
                override fun onReceivedHttpAuthRequest(view: WebView, handler: android.webkit.HttpAuthHandler, host: String, realm: String) {
                    if (host.equals(profile.host, true) && profile.username.isNotBlank()) handler.proceed(profile.username, profile.password) else handler.cancel()
                }
                override fun onPageFinished(view: WebView, url: String?) {
                    view.evaluateJavascript("(function(){return document.body ? document.body.innerText : '';})()") { raw ->
                        try {
                            val body = org.json.JSONTokener(raw).nextValue() as String
                            val data = JSONObject(body)
                            if (!data.optBoolean("success", false)) {
                                finishTest("وصل الرد، لكن خدمة تحديد الموقع لم تؤكد عنوان IP. لم نعتبر الاختبار ناجحاً.")
                                return@evaluateJavascript
                            }
                            val ip = data.optString("ip", "غير متاح")
                            val country = data.optString("country", "غير متاح")
                            val region = data.optString("region", "غير متاح").ifBlank { "غير متاح" }
                            val city = data.optString("city", "غير متاح")
                            val postal = data.optString("postal", "غير متاح").ifBlank { "غير متاح" }
                            val tz = data.optJSONObject("timezone")?.optString("id", "غير متاح") ?: "غير متاح"
                            val deviceTz = java.util.TimeZone.getDefault().id
                            val zoneIdMatch = tz.equals(deviceTz, ignoreCase = true)
                            val offsetMatch = runCatching {
                                java.util.TimeZone.getTimeZone(tz).getOffset(System.currentTimeMillis()) ==
                                    java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis())
                            }.getOrDefault(false)
                            val connection = data.optJSONObject("connection")
                            val isp = connection?.optString("isp", "غير متاح") ?: "غير متاح"
                            val organization = connection?.optString("org", "غير متاح") ?: "غير متاح"
                            val asn = connection?.optString("asn", "غير متاح") ?: "غير متاح"
                            val security = data.optJSONObject("security")
                            val flags = mutableListOf<String>()
                            if (security?.optBoolean("proxy", false) == true) flags.add("عنوان مصنّف كبروكسي")
                            if (security?.optBoolean("vpn", false) == true) flags.add("مؤشر VPN")
                            if (security?.optBoolean("tor", false) == true) flags.add("مؤشر Tor")
                            if (security?.optBoolean("hosting", false) == true) flags.add("عنوان استضافة/مركز بيانات")
                            val warning = if (flags.isEmpty()) "لم تُرجع خدمة الفحص مؤشرات Proxy/VPN/Tor/Hosting" else "تحذير: " + flags.joinToString("، ")
                            val locationStatus = if (flags.isEmpty() && zoneIdMatch) "مؤشرات أولية جيدة — لم تظهر أعلام Proxy/VPN/Tor/Hosting والمنطقة الزمنية متطابقة" else "تنبيه: راجع مؤشرات الشبكة وتطابق المنطقة الزمنية قبل الاعتماد على الاتصال"
                            val result = "حالة الاتصال: متصل عبر SOCKS5\nIP الظاهر: $ip\nالدولة: $country\nالولاية/المنطقة: $region\nالمدينة: $city\nZIP Code: $postal\nمزود الشبكة: $isp\nالجهة: $organization\nASN: $asn\n\nتوقيت البروكسي: $tz\nتوقيت الجهاز: $deviceTz\nتطابق المنطقة الزمنية: " + (if (zoneIdMatch) "نعم" else "لا") + "\nتطابق فرق التوقيت الحالي: " + (if (offsetMatch) "نعم" else "لا") + "\n\nتقييم الفحص الأولي: $locationStatus\nمؤشرات نوع الشبكة:\n$warning\n\nDNS: لم يُجرَ اختبار تسرب مستقل.\nWebRTC/UDP: لا يمر عبر وسيط HTTP هذا، ولا نعتبره محمياً.\n\nملاحظة: تحديد الموقع تقريبي، وتصنيف Proxy/VPN/Hosting ليس تقييماً كاملاً لسجل إساءة استخدام IP."
                            finishTest(result)
                        } catch (_: Exception) {
                            finishTest("وصلت استجابة غير مفهومة من خدمة الفحص. لم يتم تأكيد نجاح البروكسي.")
                        }
                    }
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                    if (request.isForMainFrame) finishTest("فشل الاتصال بخدمة الفحص عبر البروكسي: " + error.description)
                }
            }
            probe.loadUrl("https://ipwho.is/")
    }
    private fun showTabs() {
        if (tabs.isEmpty()) return
        val rows = tabs.mapIndexed { i, tab -> "${i + 1}. ${tab.title.take(38)}" }.toMutableList()
        rows.add("＋ فتح تبويب جديد")
        AlertDialog.Builder(this).setTitle("التبويبات (${tabs.size})").setItems(rows.toTypedArray()) { _, index ->
            if (index == tabs.size) addTab(HOME) else { active = index; showActive() }
        }.setNeutralButton("إغلاق التبويب الحالي") { _, _ -> closeCurrentTab() }
            .setNegativeButton("تم", null).show()
    }

    private fun closeCurrentTab() {
        if (tabs.size <= 1) {
            withAvailableProxy { current()?.web?.loadUrl(HOME) }
            return
        }
        val removed = tabs.removeAt(active)
        pageHost.removeView(removed.web)
        removed.web.stopLoading()
        removed.web.destroy()
        active = (active - 1).coerceAtLeast(0)
        showActive()
    }

    private fun showBookmarks() {
        val items = readList(BOOKMARKS)
        val rows = items.map { it.substringAfter("|") }.toMutableList()
        rows.add("＋ حفظ الصفحة الحالية")
        AlertDialog.Builder(this).setTitle("المفضلة").setItems(rows.toTypedArray()) { _, index ->
            if (index == items.size) current()?.let {
                saveUnique(BOOKMARKS, it.url + "|" + it.title); toast("أضيفت للمفضلة")
            } else navigate(items[index].substringBefore("|"))
        }.setNegativeButton("إغلاق", null).show()
    }

    private fun showHistory() {
        val items = readList(HISTORY).asReversed()
        if (items.isEmpty()) { toast("السجل فارغ"); return }
        val rows = items.map { it.substringAfter("|") + "\n" + it.substringBefore("|") }.toTypedArray()
        AlertDialog.Builder(this).setTitle("سجل التصفح").setItems(rows) { _, index -> navigate(items[index].substringBefore("|")) }
            .setNeutralButton("مسح السجل") { _, _ -> SecureStorage.remove(this, HISTORY); toast("تم مسح السجل") }
            .setNegativeButton("إغلاق", null).show()
    }

    private fun showDownloadsInfo() {
        AlertDialog.Builder(this).setTitle("التنزيلات")
            .setMessage("يحفظ Android الملفات التي تنزّلها في مجلد Downloads. يمكنك فتحها من تطبيق الملفات في جهازك.")
            .setPositiveButton("حسناً", null).show()
    }

    private fun showProtection() {
        val safe = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        val proxy = ProxyProfiles.active(this)
        val proxyStatus = when {
            proxy == null && !ProxyProfiles.isRequired(this) -> "وضع الاتصال المباشر محدد"
            proxy == null -> "البروكسي مطلوب لكن لا يوجد ملف نشط؛ التصفح محجوب"
            proxy.type != "SOCKS5" -> "الملف ${proxy.name} ليس SOCKS5؛ نفق VPN الحالي لا يدعمه"
            GhaderVpnService.isActive &&
                getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("vpn_tunnel_active", false) ->
                "ملف SOCKS5 ${proxy.name} محفوظ؛ محرك VPN يعمل حالياً وتم تأكيد نشاط النفق"
            else -> "ملف SOCKS5 ${proxy.name} محفوظ؛ لا يوجد تأكيد على نشاط النفق حالياً"
        }
        val message = """
            حالة الحماية في Ghader Browser

            ✓ فرض HTTPS على التنقل الرئيسي
            ✓ منع Mixed Content
            ✓ تعطيل الوصول إلى ملفات الجهاز من صفحات الويب
            ✓ حظر ملفات تعريف الارتباط الخارجية في WebView
            ${if (safe) "✓ Safe Browsing متاح ومفعّل بطلب WebView" else "غير مدعوم: Safe Browsing على هذا الإصدار"}
            ✓ تشفير السجل والمفضلة وملفات البروكسي محلياً عبر Android Keystore
            ✓ تعطيل نسخ بيانات التطبيق الاحتياطي

            حالة البروكسي:
            $proxyStatus
            • وضع SOCKS5 المعتمد يستخدم خدمة Android VpnService مع محرك Hev.
            • مسار VPN مقيّد بحزمة Ghader Browser وحدها؛ بقية تطبيقات الهاتف لا تدخل هذا النفق.
            • يلزم عنوان IP رقمي لخادم SOCKS5 في مسار VPN الحالي.
            • لا يُسمح ببدء التصفح في وضع البروكسي قبل تأكيد نشاط النفق.
            • التصفح العادي لا يُفعّل إلا بعد اختيار المستخدم فصل البروكسي وإيقاف VPN.

            حدود واختبارات لم تكتمل:
            • واجهة التشغيل الرئيسية ما زالت WebView؛ نقلها إلى GeckoView غير مكتمل.
            • تنزيل الملفات محجوب حالياً عند طلب البروكسي حتى يُربط التنزيل بمسار VPN نفسه.
            • لم يكتمل بعد اختبار ميداني لتسرب DNS وIPv6 وUDP وWebRTC.
            • لم يُختبر سلوك انقطاع الخدمة أو قتل عملية التطبيق وإعادة تشغيل الهاتف على جهاز فعلي.
            • لم يكتمل عزل ملفات تعريف الارتباط والتخزين لكل ملف شخصي أو وضع التصفح الخاص.
            • لا يوجد ضمان لإخفاء الهوية أو تجاوز أنظمة كشف المواقع.

            لا تعتبر حالة البناء الناجح بديلاً عن اختبارات الشبكة الفعلية على الهاتف.
        """.trimIndent().trimIndent()
        AlertDialog.Builder(this).setTitle("🛡 الحماية والخصوصية").setMessage(message)
            .setPositiveButton("حسناً", null).show()
    }

    private fun showSettings() {
        val options = arrayOf(
            "محرك البحث",
            "هوية الجهاز (User-Agent)",
            "حجم النص داخل المواقع",
            "لغة الواجهة",
            "حذف بيانات التصفح",
            "الحماية والخصوصية",
            "اختبار محرك GeckoView (تجريبي)"
        )
        AlertDialog.Builder(this).setTitle("إعدادات Ghader Browser").setItems(options) { _, index ->
            when (index) {
                0 -> chooseSearchProvider()
                1 -> chooseUserAgent()
                2 -> chooseTextZoom()
                3 -> chooseLanguage()
                4 -> showClearDataDialog()
                5 -> showProtection()
                6 -> startActivity(Intent(this, GeckoViewEngineProbeActivity::class.java))
            }
        }.setNegativeButton("إغلاق", null).show()
    }

    private fun chooseSearchProvider() {
        val choices = arrayOf("Ghader Search (DuckDuckGo)", "Bing", "Google")
        val current = getSharedPreferences(PREFS, MODE_PRIVATE).getString("search_provider", "DuckDuckGo")
        val selected = when (current) { "Bing" -> 1; "Google" -> 2; else -> 0 }
        AlertDialog.Builder(this).setTitle("محرك البحث").setSingleChoiceItems(choices, selected) { dialog, which ->
            val provider = when (which) { 1 -> "Bing"; 2 -> "Google"; else -> "DuckDuckGo" }
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("search_provider", provider).apply()
            dialog.dismiss()
            toast("تم تحديث محرك البحث")
        }.setNegativeButton("إلغاء", null).show()
    }

    private fun chooseUserAgent() {
        val choices = arrayOf("Android Phone — افتراضي", "Android Tablet", "Desktop — سطح مكتب")
        val current = getSharedPreferences(PREFS, MODE_PRIVATE).getString("user_agent_mode", "mobile")
        val selected = when (current) { "tablet" -> 1; "desktop" -> 2; else -> 0 }
        AlertDialog.Builder(this).setTitle("هوية الجهاز").setMessage("تغيير User-Agent لا يغيّر بصمة الجهاز أو دقة الشاشة الحقيقية، وقد لا تتوافق بعض المواقع مع المحاكاة.")
            .setSingleChoiceItems(choices, selected) { dialog, which ->
                val mode = when (which) { 1 -> "tablet"; 2 -> "desktop"; else -> "mobile" }
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("user_agent_mode", mode).apply()
                dialog.dismiss()
                toast("سيُطبّق الإعداد على التبويبات الجديدة")
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun selectedUserAgent(defaultAgent: String): String {
        return when (getSharedPreferences(PREFS, MODE_PRIVATE).getString("user_agent_mode", "mobile")) {
            "desktop" -> defaultAgent.replace(Regex("Android[^;)]*;?\\s*"), "").replace("Mobile ", "")
            "tablet" -> defaultAgent.replace(" Mobile", "")
            else -> defaultAgent
        }
    }

    private fun chooseTextZoom() {
        val values = arrayOf("صغير جداً — 80%", "صغير — 90%", "عادي — 100%", "كبير — 115%", "كبير جداً — 130%", "ضخم — 150%")
        val zooms = intArrayOf(80, 90, 100, 115, 130, 150)
        val saved = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("text_zoom", 100)
        val selected = zooms.indexOf(saved).coerceAtLeast(2)
        AlertDialog.Builder(this).setTitle("حجم النص").setSingleChoiceItems(values, selected) { dialog, which ->
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("text_zoom", zooms[which]).apply()
            tabs.forEach { it.web.settings.textZoom = zooms[which] }
            dialog.dismiss()
        }.setNegativeButton("إلغاء", null).show()
    }

    private fun chooseLanguage() {
        AlertDialog.Builder(this).setTitle("لغة الواجهة")
            .setMessage("الواجهة الحالية عربية. تم تجهيز اسم التطبيق ليبقى Ghader Browser بالإنكليزية. ستتم إضافة ملفات ترجمة مستقلة للغات الأخرى في مرحلة التوطين التالية.")
            .setPositiveButton("حسناً", null).show()
    }

    private fun showClearDataDialog() {
        AlertDialog.Builder(this).setTitle("حذف بيانات التصفح")
            .setMessage("سيتم حذف السجل والمفضلة وملفات تعريف الارتباط وبيانات المواقع والذاكرة المؤقتة. قد يتم تسجيل خروجك من المواقع.")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حذف الآن") { _, _ -> clearBrowsingData() }.show()
    }

    private fun clearBrowsingData() {
        tabs.forEach { it.web.stopLoading(); it.web.clearHistory(); it.web.clearCache(true); it.web.clearFormData() }
        android.webkit.WebStorage.getInstance().deleteAllData()
        SecureStorage.remove(this, HISTORY)
        SecureStorage.remove(this, BOOKMARKS)
        CookieManager.getInstance().removeAllCookies {
            CookieManager.getInstance().flush()
            runOnUiThread {
                withAvailableProxy { current()?.let { it.url = HOME; it.title = "الصفحة الرئيسية"; it.web.loadUrl(HOME) } }
                toast("اكتمل حذف بيانات التصفح")
            }
        }
    }

    private fun saveHistory(url: String, title: String) {
        if (url.isBlank() || url == "about:blank") return
        saveUnique(HISTORY, "$url|$title", 100)
    }

    private fun saveUnique(key: String, value: String, limit: Int = 100) {
        val values = readList(key).filterNot { it.substringBefore("|") == value.substringBefore("|") }.toMutableList()
        values.add(value)
        while (values.size > limit) values.removeAt(0)
        SecureStorage.putString(this, key, JSONArray(values).toString())
    }

    private fun readList(key: String): List<String> = try {
        val array = JSONArray(SecureStorage.getString(this, key, "[]"))
        List(array.length()) { array.getString(it) }
    } catch (_: Exception) { emptyList() }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {
        if (proxyTrafficBlocked()) {
            // Never navigate WebView history without the required proxy. Keep
            // local recovery actions available so the user can close tabs or exit.
            if (tabs.size > 1) closeCurrentTab() else super.onBackPressed()
            return
        }
        val web = current()?.web
        if (web?.canGoBack() == true) {
            web.goBack()
        } else if (tabs.size > 1) {
            closeCurrentTab()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        tabs.forEach { it.web.stopLoading(); it.web.destroy() }
        tabs.clear()
        super.onDestroy()
    }
}
