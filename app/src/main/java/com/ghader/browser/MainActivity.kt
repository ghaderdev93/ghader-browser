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
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import org.mozilla.geckoview.GeckoView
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
    private lateinit var geckoView: GeckoView
    private var geckoController: GeckoTabController? = null
    private val tabs: List<GeckoTabController.Tab> get() = geckoController?.allTabs ?: emptyList()
    private val active: Int get() = tabs.indexOfFirst { it.id == geckoController?.activeTab?.id }.coerceAtLeast(0)
    @Volatile private var proxyRequiredButUnavailable = false
    private var privateBrowsingEnabled = false
    // Set only for a user-initiated proxy activation; startup recovery stays quiet.
    private var showProxyReportAfterConnect = false
    private var privateContextId: String? = null
    private lateinit var pageHost: FrameLayout
    private lateinit var address: EditText
    private lateinit var progress: ProgressBar
    private lateinit var tabCount: TextView
    private var heroBanner: FrameLayout? = null
    private var pendingGeckoPermissionCallback: org.mozilla.geckoview.GeckoSession.PermissionDelegate.Callback? = null
    // Re-check the Android VPN health while the browser is foregrounded. If a
    // required tunnel disappears (including Android revocation), suspend every
    // GeckoSession so active pages stop background work instead of relying only
    // on checks for the next top-level navigation.
    private val vpnGuardHandler = Handler(Looper.getMainLooper())
    private var activityResumed = false
    private var vpnGuardLastBlocked: Boolean? = null
    private val vpnGuardRunnable = Runnable { syncProxySessionGate() }

    companion object {
        private const val HISTORY = "history"
        private const val BOOKMARKS = "bookmarks"
        private const val PREFS = "ghader_browser_settings"
        private const val VPN_REQUEST_CODE = 7412
        private const val NOTIFICATION_PERMISSION_REQUEST_CODE = 7413
        private const val GECKO_PERMISSION_REQUEST_CODE = 7414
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
            addTab(savedInstanceState?.getString("ghader_restore_url")?.takeIf { it.isNotBlank() } ?: homeUrl())
        }
    }

    private fun currentBrowserLanguage(): String {
        val saved = getSharedPreferences(PREFS, MODE_PRIVATE).getString("browser_language", "system") ?: "system"
        return if (saved == "system") java.util.Locale.getDefault().language else saved
    }

    private fun homeUrl(): String {
        val language = currentBrowserLanguage().ifBlank { "en" }
        return "https://www.google.com/?hl=" + Uri.encode(language)
    }

    private fun uiText(value: String): String {
        if (currentBrowserLanguage() != "en") return value
        val translations = mapOf(
            "اذهب" to "Go", "رجوع" to "Back", "تقدم" to "Forward", "تحديث" to "Reload", "التبويبات" to "Tabs", "جديد" to "New",
            "ابحث في Google أو اكتب عنوان الموقع" to "Search or enter website address",
            "＋  تبويب جديد" to "＋  New tab", "✨  جلسة نظيفة جديدة" to "✨  New clean session",
            "🕶  إيقاف التصفح الخاص" to "🕶  Turn off private browsing", "🕶  تشغيل التصفح الخاص" to "🕶  Turn on private browsing",
            "▣  التبويبات وإغلاق التبويب الحالي" to "▣  Tabs and close current tab", "👤  ملفات التصفح" to "👤  Browser profiles",
            "☆  المفضلة" to "☆  Bookmarks", "◷  سجل التصفح" to "◷  History", "⇩  التنزيلات" to "⇩  Downloads",
            "🌐  مدير البروكسي" to "🌐  Proxy manager", "⌫  حذف بيانات التصفح" to "⌫  Clear browsing data",
            "▱  إظهار/إخفاء لافتة تصفّح بثقة" to "▱  Show/hide privacy banner", "🛡  الحماية والخصوصية" to "🛡  Security & privacy",
            "⚙  إعدادات المتصفح" to "⚙  Browser settings", "🚫  حظر/إلغاء حظر الموقع الحالي" to "🚫  Block/unblock current site",
            "إغلاق المتصفح" to "Exit browser", "إغلاق القائمة" to "Close menu",
            "محرك البحث" to "Search engine", "هوية الجهاز (User-Agent)" to "Device identity (User-Agent)",
            "حجم النص داخل المواقع" to "Website text size", "لغة المتصفح" to "Browser language",
            "مدير البروكسي وإعداداته" to "Proxy manager and settings", "ملفات الأجهزة" to "Device profiles",
            "حالة Ghader VPN" to "Ghader VPN status", "إعدادات Ghader Browser" to "Ghader Browser settings",
            "العربية" to "Arabic", "اتباع لغة النظام تلقائياً" to "Follow system language",
            "تصفّح بثقة" to "Browse with confidence", "خصوصيتك أولاً" to "Your privacy first",
            "حالة اتصال المتصفح" to "Browser connection status",
            "اتصال مباشر محدد — لا يوجد بروكسي نشط" to "Direct connection selected — no active proxy",
            "البروكسي مطلوب لكن لا يوجد ملف نشط؛ التصفح محجوب" to "Proxy required but no active profile; browsing is blocked",
            "نفق SOCKS5 نشط ومؤكد للمتصفح" to "SOCKS5 tunnel is active and verified for the browser",
            "ملف SOCKS5 محفوظ لكن نشاط النفق غير مؤكد" to "SOCKS5 profile saved, but tunnel activity is unverified",
            "حماية بصمة المتصفح" to "Browser fingerprinting protection",
            "مفعّلة عبر حماية GeckoView المدمجة. تقلل بعض إشارات البصمة ولا تجعل الجهاز مجهولاً." to "Enabled through GeckoView built-in protection. It reduces some fingerprinting signals but does not make the device anonymous.",
            "متوقفة حالياً." to "Currently off.",
            "متوقفة في التبويبات العادية؛ تبقى مفعلة في التصفح الخاص." to "Off in regular tabs; remains enabled in private browsing.",
            "إشارة Global Privacy Control" to "Global Privacy Control signal",
            "مفعّلة؛ ترسل للمواقع تفضيل عدم بيع أو مشاركة بيانات التتبع حيث تدعم المواقع هذه الإشارة." to "Enabled; sends a do-not-sell/share tracking preference to sites that support this signal.",
            "حدود الفحص" to "Testing limitations",
            "فحص DNS وWebRTC لا يُعد ناجحاً إلا بعد تشغيل الاختبار وظهور نتيجة فعلية. لا يوجد ضمان لإخفاء الهوية أو منع كل وسائل التعرف." to "DNS and WebRTC checks count only when actually run and a result is shown. No anonymity or complete anti-identification guarantee is provided.",
            "إيقاف حماية البصمة" to "Turn off fingerprinting protection",
            "تشغيل حماية البصمة" to "Turn on fingerprinting protection",
            "إيقاف Global Privacy Control" to "Turn off Global Privacy Control",
            "تشغيل Global Privacy Control" to "Turn on Global Privacy Control",
            "فحص البروكسي وDNS وWebRTC" to "Test proxy, DNS and WebRTC",
            "إدارة البروكسي" to "Manage proxy",
            "حظر / إلغاء حظر الموقع الحالي" to "Block / unblock current site",
            "إعدادات VPN في Android" to "Android VPN settings",
            "حذف بيانات التصفح" to "Clear browsing data",
            "ملفات الأجهزة" to "Device profiles",
            "تنبيه واضح: محاكاة Samsung Galaxy S25 أو iPhone 16/17 بكامل خصائصها غير منفّذة في هذه النسخة. يمكن تغيير وضع Android Mobile أو Desktop من خيار هوية المتصفح، أما انتحال iPhone على محرك GeckoView Android فلن يكون محاكاة حقيقية ومتناسقة." to "Important: full Samsung Galaxy S25 or iPhone 16/17 emulation is not implemented in this build. Android Mobile and Desktop modes are available under Browser identity. Spoofing iPhone on GeckoView for Android would not be a genuine or consistent simulation.",
            "إعداد User-Agent" to "Configure User-Agent",
            "هوية المتصفح وعرض المواقع" to "Browser identity and website layout",
            "هذا الخيار يغيّر وضع User-Agent وViewport الفعليين في GeckoView للتبويبات الجديدة. لا يحوّل الهاتف إلى جهاز آخر ولا يغيّر خصائص العتاد." to "This changes GeckoView's actual User-Agent mode and viewport for new tabs. It does not turn the phone into another device or change its hardware.",
            "سيُطبّق وضع الهوية والعرض على التبويبات الجديدة؛ أعد فتح التبويب الحالي لتطبيقه." to "Identity and viewport mode applies to new tabs; reopen the current tab to apply it."
        )
        return translations[value] ?: value
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = uiText(text)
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
            layoutDirection = if (currentBrowserLanguage() == "en") View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setBackgroundColor(BG)
        }
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                view.setPadding(dp(10) + bars.left, dp(4) + bars.top, dp(10) + bars.right, dp(4) + bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(
                    dp(10) + insets.systemWindowInsetLeft,
                    dp(4) + insets.systemWindowInsetTop,
                    dp(10) + insets.systemWindowInsetRight,
                    dp(4) + insets.systemWindowInsetBottom
                )
            }
            insets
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

        val heroBanner = FrameLayout(this).apply {
            background = rounded(PANEL, 14)
            clipToOutline = true
            elevation = dp(1).toFloat()
        }
        this.heroBanner = heroBanner
        val heroArtwork = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ghader_hero)
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            contentDescription = "Ghader Browser privacy artwork"
        }
        heroBanner.addView(heroArtwork, FrameLayout.LayoutParams(-1, -1))
        val heroCopy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(10))
        }
        heroCopy.addView(label("تصفّح بثقة", 14f, WHITE, true))
        heroCopy.addView(label("خصوصيتك أولاً", 10f, 0xFFD6E5F4.toInt()))
        val heroParams = FrameLayout.LayoutParams(-2, -1, Gravity.START or Gravity.CENTER_VERTICAL)
        heroBanner.addView(heroCopy, heroParams)
        val hideBanner = label("×", 20f, WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { heroBanner.visibility = View.GONE }
        }
        heroBanner.addView(hideBanner, FrameLayout.LayoutParams(dp(44), -1, Gravity.END))
        val bannerParams = LinearLayout.LayoutParams(-1, dp(48))
        bannerParams.bottomMargin = dp(5)
        root.addView(heroBanner, bannerParams)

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
        geckoView = GeckoView(this)
        pageHost.addView(geckoView, FrameLayout.LayoutParams(-1, -1))
        initializeGeckoController()
        val pageParams = LinearLayout.LayoutParams(-1, 0, 1f)
        pageParams.topMargin = dp(3)
        pageParams.bottomMargin = dp(3)
        root.addView(pageHost, pageParams)

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(8), dp(4), dp(8))
            background = rounded(NAVY, 18)
        }
        bottom.addView(bottomItem("‹", "رجوع") { withAvailableProxy { geckoController?.goBack() } }, LinearLayout.LayoutParams(0, dp(54), 1f))
        bottom.addView(bottomItem("›", "تقدم") { withAvailableProxy { geckoController?.goForward() } }, LinearLayout.LayoutParams(0, dp(54), 1f))
        bottom.addView(bottomItem("↻", "تحديث") { withAvailableProxy { geckoController?.reload() } }, LinearLayout.LayoutParams(0, dp(54), 1f))
        bottom.addView(bottomItem("▢", "التبويبات") { showTabs() }, LinearLayout.LayoutParams(0, dp(54), 1f))
        tabCount = label("1", 10f, ACCENT, true).apply { gravity = Gravity.CENTER }
        bottom.addView(tabCount, LinearLayout.LayoutParams(dp(18), dp(20)))
        bottom.addView(bottomItem("＋", "جديد") { addTab(homeUrl()) }, LinearLayout.LayoutParams(0, dp(54), 1f))
        root.addView(bottom)
        setContentView(root)
    }

    private fun bottomItem(symbol: String, caption: String, click: () -> Unit): View {
        val item = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setOnClickListener { click() } }
        item.addView(label(symbol, 23f, ACCENT, true).apply { gravity = Gravity.CENTER })
        item.addView(label(caption, 10f, WHITE).apply { gravity = Gravity.CENTER })
        return item
    }

    private fun current(): GeckoTabController.Tab? = geckoController?.activeTab

    private fun initializeGeckoController() {
        geckoController?.destroy()
        val runtime = GhaderGeckoRuntime.get(this)
        GhaderGeckoRuntime.applyBrowserPreferences(this)
        geckoController = GeckoTabController(
            runtime, geckoView,
            privateContextId ?: ProfileContexts.activeContextId(this),
            privateBrowsingEnabled,
            networkAllowed = { !proxyTrafficBlocked() },
            userAgentModeProvider = {
                getSharedPreferences(PREFS, MODE_PRIVATE).getString("user_agent_mode", "mobile") ?: "mobile"
            },
            siteNavigationAllowed = { url -> !isSiteHostBlocked(url) },
            sitePermissionAllowed = { url, kind -> !privateBrowsingEnabled && isSitePermissionAllowed(url, kind) },
            androidPermissionRequest = { permissions, callback -> requestGeckoAndroidPermissions(permissions, callback) },
            trackingProtectionProvider = {
                getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("tracking_protection_enabled", true)
            },
            javaScriptAllowedProvider = {
                getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("javascript_enabled", true)
            }
        ).also { controller ->
            controller.onActiveTabChanged = { tab ->
                address.setText(tab?.url ?: "")
                if (::tabCount.isInitialized) tabCount.text = controller.allTabs.size.toString()
            }
            controller.onTabMetadataChanged = { tab ->
                if (controller.activeTab?.id == tab.id) address.setText(tab.url)
                if (::tabCount.isInitialized) tabCount.text = controller.allTabs.size.toString()
            }
            controller.onTabLoadProgress = { tab, value ->
                if (controller.activeTab?.id == tab.id) {
                    progress.progress = value
                    progress.visibility = if (value >= 100) View.GONE else View.VISIBLE
                }
            }
            controller.onTabLoadFinished = { tab, success ->
                if (success && !privateBrowsingEnabled) saveHistory(tab.url, tab.title)
                if (controller.activeTab?.id == tab.id) progress.visibility = View.GONE
            }
            controller.onDownloadBlocked = {
                toast("تم حظر التنزيل مؤقتاً لحماية اتصال البروكسي. لن نستخدم مدير تنزيلات Android خارج النفق.")
            }
        }
        geckoController?.setHostActive(true)
    }

    private fun syncProxySessionGate() {
        if (!activityResumed) return
        val required = ProxyProfiles.isRequired(this)
        val preferences = getSharedPreferences(PREFS, MODE_PRIVATE)
        val vpnReady = GhaderVpnService.isActive &&
            preferences.getBoolean("vpn_tunnel_active", false) &&
            preferences.getBoolean("vpn_tunnel_present", false)
        val blocked = required && !vpnReady
        proxyRequiredButUnavailable = blocked
        if (vpnGuardLastBlocked != blocked) {
            vpnGuardLastBlocked = blocked
            // setHostActive(false) suspends all tabs, not just the visible
            // navigation. Re-activate only after the VPN health signal returns.
            geckoController?.setHostActive(!blocked)
        }
        vpnGuardHandler.postDelayed(vpnGuardRunnable, 500)
    }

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
        if (!GeckoNavigationPolicy.isAllowed(url)) { toast("تم حظر عنوان غير آمن أو غير صالح"); return }
        if (proxyTrafficBlocked()) { toast("التصفح متوقف لأن البروكسي المحفوظ غير متاح. أصلح البروكسي أو افصله يدوياً."); return }
        try {
            if (geckoController == null) initializeGeckoController()
            geckoController?.createTab(url, select = true)
            showActive()
        } catch (error: Exception) {
            toast("تعذّر فتح تبويب GeckoView: " + (error.message ?: "خطأ غير معروف"))
        }
    }

    private fun showActive() {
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
        if (current() != null) geckoController?.navigate(target) else addTab(target)
    }

    private fun siteHost(url: String): String? = runCatching {
        Uri.parse(url).host?.lowercase()?.trimEnd('.')?.removePrefix("www.")
    }.getOrNull()

    private fun isSiteHostBlocked(url: String): Boolean {
        val host = siteHost(url) ?: return false
        val blocked = getSharedPreferences(PREFS, MODE_PRIVATE)
            .getStringSet("blocked_site_hosts", emptySet()) ?: emptySet()
        // A blocked domain also blocks all of its subdomains.
        return blocked.any { entry ->
            val domain = entry.lowercase().trimEnd('.').removePrefix("www.")
            host == domain || host.endsWith(".$domain")
        }
    }

    private fun toggleCurrentSiteBlock() {
        val host = siteHost(current()?.url ?: address.text.toString())
        if (host.isNullOrBlank()) { toast("لا يوجد موقع صالح في التبويب الحالي"); return }
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val blocked = (prefs.getStringSet("blocked_site_hosts", emptySet()) ?: emptySet()).toMutableSet()
        if (blocked.remove(host)) {
            prefs.edit().putStringSet("blocked_site_hosts", blocked).apply()
            toast("تم إلغاء حظر التنقل إلى $host")
        } else {
            blocked.add(host)
            prefs.edit().putStringSet("blocked_site_hosts", blocked).apply()
            // Stop the current document immediately and replace it with a blank page.
            // NavigationDelegate then rejects future visits to this host and its subdomains.
            geckoController?.stop()
            geckoController?.navigate("about:blank")
            toast("تم حظر $host ونطاقاته الفرعية داخل المتصفح")
        }
    }

    private fun searchUrl(query: String): String {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val provider = prefs.getString("search_provider", "DuckDuckGo") ?: "DuckDuckGo"
        val base = when (provider) {
            "Bing" -> "https://www.bing.com/search?q="
            "Google" -> "https://www.google.com/search?hl=${Uri.encode(currentBrowserLanguage())}&q="
            else -> "https://duckduckgo.com/?q="
        }
        return base + Uri.encode(query)
    }

    private fun showMainMenu() {
        lateinit var menuDialog: AlertDialog
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(12))
            setBackgroundColor(BG)
        }
        fun section(title: String) {
            val heading = label(title, 12f, MUTED, true).apply {
                setPadding(dp(4), dp(12), dp(4), dp(7))
            }
            content.addView(heading)
        }
        fun item(title: String, subtitle: String, click: () -> Unit) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(15), dp(11), dp(15), dp(11))
                background = rounded(WHITE, 14)
                elevation = dp(1).toFloat()
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    menuDialog.dismiss()
                    click()
                }
            }
            card.addView(label(title, 14f, NAVY, true))
            card.addView(label(subtitle, 11f, MUTED).apply {
                setPadding(0, dp(3), 0, 0)
            })
            val params = LinearLayout.LayoutParams(-1, -2)
            params.bottomMargin = dp(7)
            content.addView(card, params)
        }

        content.addView(label("GHADER BROWSER", 18f, NAVY, true).apply {
            setPadding(dp(4), dp(4), dp(4), dp(2))
        })
        content.addView(label("القائمة الرئيسية", 12f, MUTED).apply {
            setPadding(dp(4), 0, dp(4), dp(8))
        })

        section("التصفح")
        item("＋  تبويب جديد", "فتح صفحة جديدة",) { addTab(homeUrl()) }
        item("✨  جلسة نظيفة جديدة", "بدء جلسة منفصلة",) { startCleanSession() }
        item(
            if (privateBrowsingEnabled) "🕶  إيقاف التصفح الخاص" else "🕶  تشغيل التصفح الخاص",
            "التحكم بوضع التصفح الخاص"
        ) { togglePrivateBrowsing() }
        item("▣  التبويبات", "عرض التبويبات المفتوحة وإدارتها") { showTabs() }

        section("بيانات التصفح")
        item("👤  ملفات التصفح", "إدارة الملفات ومساحات التصفح المنفصلة") { showProfileManager() }
        item("☆  المفضلة", "الصفحات المحفوظة") { showBookmarks() }
        item("◷  سجل التصفح", "عرض سجل المواقع") { showHistory() }
        item("⇩  التنزيلات", "حالة التنزيلات المتاحة") { showDownloadsInfo() }
        item("⌫  حذف بيانات التصفح", "مسح بيانات المواقع والسجل والمفضلة") { showClearDataDialog() }

        section("الحماية والاتصال")
        item("🌐  مدير البروكسي", "تشغيل أو إيقاف البروكسي وإدارة ملفاته") { showProxyManager() }
        item("🛡  الحماية والخصوصية", "إعدادات الخصوصية وفحوص الاتصال") { showProtection() }
        item("🚫  حظر الموقع الحالي", "تبديل حظر الموقع المفتوح") { toggleCurrentSiteBlock() }

        section("إعدادات المتصفح")
        item("⚙  إعدادات المتصفح", "اللغة ومحرك البحث وهوية العرض") { showSettings() }
        item("▱  لافتة الصفحة الرئيسية", "إظهار أو إخفاء لافتة التصفح") {
            heroBanner?.let { banner ->
                banner.visibility = if (banner.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }
        item("إغلاق المتصفح", "الخروج من Ghader Browser") { finish() }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        menuDialog = AlertDialog.Builder(this)
            .setView(scroll)
            .setNegativeButton("إغلاق القائمة", null)
            .create()
        menuDialog.show()
        menuDialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            dp(620).coerceAtMost((resources.displayMetrics.heightPixels * 0.82f).toInt())
        )
    }

    private fun showProfileManager() {
        val profiles = ProfileContexts.load(this)
        val activeId = ProfileContexts.activeId(this)
        val rows = profiles.map { profile ->
            (if (profile.id == activeId) "✓ " else "") + profile.name
        }.toMutableList()
        rows.add("＋ إنشاء ملف تصفح جديد")
        AlertDialog.Builder(this).setTitle("ملفات التصفح")
            .setMessage("لكل ملف مساحة كوكيز وتخزين مواقع مستقلة داخل GeckoView. التبديل يغلق جميع التبويبات الحالية.")
            .setItems(rows.toTypedArray()) { _, index ->
                if (index == profiles.size) {
                    val field = EditText(this).apply { hint = "اسم الملف الجديد"; setSingleLine(true) }
                    AlertDialog.Builder(this).setTitle("إنشاء ملف تصفح")
                        .setView(field)
                        .setNegativeButton("إلغاء", null)
                        .setPositiveButton("إنشاء") { _, _ ->
                            val name = field.text.toString().trim()
                            if (name.isBlank()) {
                                toast("اكتب اسماً للملف")
                            } else {
                                runCatching { ProfileContexts.create(this, name) }
                                    .onSuccess { switchProfile(it.id) }
                                    .onFailure { error ->
                                        toast(error.message ?: "تعذّر إنشاء ملف التصفح")
                                    }
                            }
                        }.show()
                } else {
                    val selected = profiles[index]
                    if (selected.id != activeId) switchProfile(selected.id)
                }
            }.setNegativeButton("إغلاق", null).show()
    }

    private fun switchProfile(profileId: String) {
        if (profileId == ProfileContexts.activeId(this)) return
        // Block browser requests before changing the profile or its proxy route.
        proxyRequiredButUnavailable = true
        geckoController?.stop()
        val preferences = getSharedPreferences(PREFS, MODE_PRIVATE)
        val tunnelPresent = preferences.getBoolean("vpn_tunnel_present", false) || GhaderVpnService.isActive || GhaderVpnService.isStarting

        fun finishSwitch() {
            if (!ProfileContexts.select(this, profileId)) {
                proxyRequiredButUnavailable = true
                toast("تعذّر اختيار ملف التصفح؛ بقي الاتصال محجوباً")
                return
            }
            privateBrowsingEnabled = false
            privateContextId = null
            geckoController?.destroy()
            geckoController = null
            initializeGeckoController()

            val profileProxy = ProxyProfiles.active(this)
            when {
                profileProxy != null -> {
                    proxyRequiredButUnavailable = true
                    activateVpnProfile(profileProxy)
                }
                ProxyProfiles.isRequired(this) -> {
                    proxyRequiredButUnavailable = true
                    toast("هذا الملف يتطلب بروكسياً محفوظاً لكنه غير متاح؛ بقي التصفح محجوباً")
                }
                else -> {
                    proxyRequiredButUnavailable = false
                    addTab(homeUrl())
                    toast("تم تبديل ملف التصفح؛ البروكسي والبيانات محفوظان بشكل مستقل")
                }
            }
        }

        if (!tunnelPresent) {
            finishSwitch()
            return
        }

        stopGhaderVpn()
        val handler = Handler(Looper.getMainLooper())
        val deadline = android.os.SystemClock.uptimeMillis() + 8_000
        val poll = object : Runnable {
            override fun run() {
                val stillPresent = preferences.getBoolean("vpn_tunnel_present", false) || GhaderVpnService.isActive || GhaderVpnService.isStarting
                if (!stillPresent) {
                    finishSwitch()
                } else if (android.os.SystemClock.uptimeMillis() < deadline) {
                    handler.postDelayed(this, 150)
                } else {
                    proxyRequiredButUnavailable = true
                    toast("لم يتأكد إيقاف VPN؛ لم نبدّل الملف وأبقينا التصفح محجوباً")
                }
            }
        }
        handler.post(poll)
    }

    private fun togglePrivateBrowsing() {
        privateBrowsingEnabled = !privateBrowsingEnabled
        privateContextId = if (privateBrowsingEnabled) {
            "ghader-private-" + java.util.UUID.randomUUID().toString()
        } else {
            null
        }
        // A fresh, ephemeral Gecko context prevents cookies/site storage from
        // crossing the normal/private boundary. Private sessions are never
        // written to the browser history or bookmarks metadata.
        geckoController?.destroy()
        geckoController = null
        initializeGeckoController()
        if (!proxyTrafficBlocked()) addTab(homeUrl())
        toast(
            if (privateBrowsingEnabled)
                "بدأ التصفح الخاص؛ لا يُحفظ السجل أو المفضلة، وتُغلق بيانات الجلسة عند الخروج"
            else
                "تم إيقاف التصفح الخاص والعودة إلى ملفك المعتاد"
        )
    }

    private fun startCleanSession() {
        AlertDialog.Builder(this)
            .setTitle("بدء جلسة نظيفة")
            .setMessage("سيتم إغلاق جميع تبويبات GeckoView وفتح تبويب جديد. هذه جلسة جديدة للتبويبات فقط ولا تمسح ملفات تعريف الارتباط أو بيانات المواقع. للمسح الكامل استخدم خيار «حذف بيانات التصفح».")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("بدء جلسة جديدة") { _, _ ->
                geckoController?.destroy()
                initializeGeckoController()
                addTab(homeUrl())
                toast("أُغلقت التبويبات وبدأت جلسة جديدة؛ بيانات المواقع لم تُمسح")
            }.show()
    }

    private fun showProxyManager() {
        val profiles = ProxyProfiles.load(this)
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val tunnelActive = GhaderVpnService.isActive && prefs.getBoolean("vpn_tunnel_active", false)
        val proxyRequired = ProxyProfiles.isRequired(this)
        val activeProfile = ProxyProfiles.active(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(BG)
        }

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(WHITE, 16)
            elevation = dp(1).toFloat()
        }
        statusCard.addView(label(
            when {
                tunnelActive -> "● متصل عبر البروكسي"
                proxyRequired -> "⚠ البروكسي مطلوب لكن النفق غير جاهز — التصفح محجوب"
                else -> "○ الاتصال المباشر — البروكسي متوقف"
            }, 14f, NAVY, true
        ))
        statusCard.addView(label(
            activeProfile?.let { "الملف المحدد: ${it.name}  •  ${it.host}:${it.port}" }
                ?: "لا يوجد بروكسي محدد حالياً",
            11f, MUTED
        ).apply { setPadding(0, dp(5), 0, 0) })
        val toggle = android.widget.Switch(this).apply {
            text = "تشغيل البروكسي"
            textSize = 15f
            isChecked = proxyRequired
            // The checked state represents the required fail-closed mode.
        }
        statusCard.addView(toggle, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8)
        })
        toggle.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                val selected = ProxyProfiles.active(this)
                if (selected != null) activateVpnProfileSafely(selected)
                else if (profiles.isNotEmpty()) showProxyProfilePicker(profiles) {
                    toggle.isChecked = ProxyProfiles.isRequired(this)
                }
                else {
                    toggle.isChecked = false
                    showProxyEditor(null)
                }
            } else stopVpnAndDisconnect()
        }
        panel.addView(statusCard, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(12)
        })

        panel.addView(label("إدارة ملفات البروكسي", 14f, NAVY, true).apply {
            setPadding(dp(2), dp(4), dp(2), dp(8))
        })
        if (profiles.isEmpty()) {
            val empty = LinearLayout(this).apply {
                setPadding(dp(14), dp(14), dp(14), dp(14))
                background = rounded(WHITE, 14)
                addView(label("لا توجد ملفات بروكسي محفوظة. أضف ملفاً للبدء.", 12f, MUTED))
            }
            panel.addView(empty, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(10)
            })
        } else {
            profiles.forEach { profile ->
                val isSelected = activeProfile?.name == profile.name
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), dp(11), dp(14), dp(11))
                    background = rounded(WHITE, 14)
                    elevation = dp(1).toFloat()
                }
                card.addView(label(
                    (if (isSelected) "✓  " else "") + profile.name,
                    14f, NAVY, true
                ))
                card.addView(label(
                    "${profile.host}:${profile.port}  •  ${profile.type}",
                    11f, MUTED
                ).apply { setPadding(0, dp(3), 0, dp(8)) })
                val manage = action(
                    if (isSelected && tunnelActive) "إدارة البروكسي المتصل" else "اختيار وتشغيل / تعديل / حذف",
                    { showProxyProfileActions(profile) },
                    primary = isSelected
                )
                card.addView(manage, LinearLayout.LayoutParams(-1, -2))
                panel.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(8)
                })
            }
        }

        val addButton = action("＋ إضافة بروكسي جديد", { showProxyEditor(null) }, primary = true)
        panel.addView(addButton, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(2)
            bottomMargin = dp(8)
        })
        val diagnosticsButton = action("⌁ جلب بيانات البروكسي وفحص الاتصال", {
            val active = ProxyProfiles.active(this)
            val ready = GhaderVpnService.isActive &&
                getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("vpn_tunnel_active", false)
            if (active == null || !ready) {
                toast("شغّل البروكسي المطلوب أولاً ثم ابدأ الفحص")
            } else {
                confirmProxyDiagnostics(active)
            }
        })
        panel.addView(diagnosticsButton, LinearLayout.LayoutParams(-1, -2))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(panel)
        }
        AlertDialog.Builder(this)
            .setTitle("إدارة البروكسي")
            .setView(scroll)
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun showProxyProfilePicker(profiles: List<ProxyProfile>, onCancel: () -> Unit = {}) {
        val dialog = AlertDialog.Builder(this).setTitle("اختر البروكسي للتشغيل")
            .setItems(profiles.map { "${it.name} — ${it.host}:${it.port}" }.toTypedArray()) { _, index ->
                activateVpnProfileSafely(profiles[index])
            }.setNegativeButton("إلغاء") { _, _ -> onCancel() }
            .create()
        dialog.setOnCancelListener { onCancel() }
        dialog.show()
    }

    private fun showProxyProfileActions(profile: ProxyProfile) {
        AlertDialog.Builder(this).setTitle(profile.name)
            .setItems(arrayOf("تشغيل هذا البروكسي", "تعديل البيانات", "حذف البروكسي", "جلب البيانات وفحص الاتصال")) { _, action ->
                when (action) {
                    0 -> activateVpnProfileSafely(profile)
                    1 -> showProxyEditor(profile)
                    2 -> AlertDialog.Builder(this).setTitle("حذف البروكسي")
                        .setMessage("هل تريد حذف ${profile.name} نهائياً من الملفات المحفوظة؟")
                        .setPositiveButton("حذف") { _, _ ->
                            ProxyProfiles.delete(this, profile.name) { error ->
                                if (error == null) toast("تم حذف ملف البروكسي")
                                else toast(error)
                            }
                        }.setNegativeButton("إلغاء", null).show()
                    3 -> {
                        if (ProxyProfiles.active(this)?.name == profile.name &&
                            GhaderVpnService.isActive &&
                            getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("vpn_tunnel_active", false)) {
                            confirmProxyDiagnostics(profile)
                        } else toast("شغّل هذا البروكسي أولاً ثم أعد الفحص")
                    }
                }
            }.setNegativeButton("إغلاق", null).show()
    }


    private fun activateVpnProfile(profile: ProxyProfile) {
        proxyRequiredButUnavailable = true
        geckoController?.stop()
        ProxyProfiles.activateForVpn(this, profile) { error ->
            if (error != null) {
                toast("تم حجب التصفح؛ تعذّر تجهيز VPN: " + error)
            } else {
                requestVpnPermissionAndStart()
            }
        }
    }

    private fun activateVpnProfileSafely(profile: ProxyProfile) {
        proxyRequiredButUnavailable = true
        geckoController?.stop()
        val preferences = getSharedPreferences(PREFS, MODE_PRIVATE)
        val tunnelPresent = preferences.getBoolean("vpn_tunnel_present", false) || GhaderVpnService.isActive || GhaderVpnService.isStarting
        if (!tunnelPresent) {
            activateVpnProfile(profile)
            return
        }
        if (ProxyProfiles.active(this)?.name == profile.name) {
            val tunnelReady = GhaderVpnService.isActive && preferences.getBoolean("vpn_tunnel_active", false)
            toast(if (tunnelReady) "هذا البروكسي متصل بالفعل" else "نفق هذا البروكسي ما زال قائماً أو متوقف المحرك؛ أطفئه أولاً ثم أعد تشغيله")
            return
        }
        stopGhaderVpn()
        val handler = Handler(Looper.getMainLooper())
        val deadline = android.os.SystemClock.uptimeMillis() + 8_000
        val poll = object : Runnable {
            override fun run() {
                val stillPresent = preferences.getBoolean("vpn_tunnel_present", false) || GhaderVpnService.isActive || GhaderVpnService.isStarting
                if (!stillPresent) {
                    activateVpnProfile(profile)
                } else if (android.os.SystemClock.uptimeMillis() < deadline) {
                    handler.postDelayed(this, 150)
                } else {
                    proxyRequiredButUnavailable = true
                    toast("لم يتأكد إيقاف VPN؛ لم نغيّر البروكسي وبقي التصفح محجوباً")
                }
            }
        }
        handler.post(poll)
    }

    private fun stopVpnAndDisconnect() {
        stopGhaderVpn()
        val handler = Handler(Looper.getMainLooper())
        val deadline = android.os.SystemClock.uptimeMillis() + 8_000
        val poll = object : Runnable {
            override fun run() {
                val present = getSharedPreferences(PREFS, MODE_PRIVATE)
                    .getBoolean("vpn_tunnel_present", false) || GhaderVpnService.isActive || GhaderVpnService.isStarting
                if (!present) {
                    ProxyProfiles.disconnect(this@MainActivity) { error ->
                        if (error == null) {
                            proxyRequiredButUnavailable = false
                            if (tabs.isEmpty()) addTab(homeUrl()) else geckoController?.reload()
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
        } else if (requestCode == GECKO_PERMISSION_REQUEST_CODE) {
            val callback = pendingGeckoPermissionCallback
            pendingGeckoPermissionCallback = null
            if (callback != null) {
                if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) callback.grant()
                else callback.reject()
            }
        } else if (requestCode == 7415) {
            if (grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean("permission_notifications_enabled", false).apply()
                toast("لم يُمنح إذن إشعارات Android؛ بقيت إشعارات المواقع متوقفة")
            }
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
                    if (tabs.isEmpty()) addTab(homeUrl()) else geckoController?.reload()
                    if (showProxyReportAfterConnect) {
                        showProxyReportAfterConnect = false
                        showProxyConnectedActions()
                    } else if (tabs.isNotEmpty()) {
                        toast("نفق SOCKS5 جاهز — التصفح يمر عبر VPN الخاص بغدير")
                    }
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

    private fun showProxyConnectedActions() {
        val active = ProxyProfiles.active(this)
        if (active == null || !GhaderVpnService.isActive ||
            !getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("vpn_tunnel_active", false)) return
        AlertDialog.Builder(this)
            .setTitle("تم الاتصال بالبروكسي")
            .setMessage("تم تأكيد تشغيل نفق SOCKS5. يمكنك الآن جلب بيانات عنوان IP الظاهر وموقعه ومزوّد الشبكة والتوقيت ومؤشرات المخاطر.")
            .setPositiveButton("جلب بيانات البروكسي") { _, _ -> confirmProxyDiagnostics(active) }
            .setNegativeButton("لاحقاً", null)
            .show()
    }

    private fun confirmProxyDiagnostics(profile: ProxyProfile) {
        AlertDialog.Builder(this)
            .setTitle("تنبيه الخصوصية قبل الفحص")
            .setMessage("لفحص DNS وWebRTC سيُرسل التطبيق استعلامات اختبار إلى dnsleak.dev، وحزم STUN إلى خادمي Cloudflare وGoogle. تستطيع هذه الجهات رؤية عنوان الاتصال العام أثناء الاختبار. لن نرسل كلمات مرور البروكسي. هل تريد المتابعة؟")
            .setPositiveButton("موافق — ابدأ الفحص") { _, _ -> testProxy(profile) }
            .setNegativeButton("إلغاء", null)
            .show()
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

    private fun showProxyEditor(existing: ProxyProfile?) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        fun field(hintText: String, type: Int = android.text.InputType.TYPE_CLASS_TEXT, value: String = ""): EditText {
            return EditText(this).apply {
                hint = hintText
                inputType = type
                setSingleLine(true)
                textSize = 15f
                setText(value)
            }.also { panel.addView(it) }
        }
        val name = field("اسم ملف البروكسي", value = existing?.name ?: "")
        val host = field("عنوان IP لخادم SOCKS5", value = existing?.host ?: "")
        val port = field("Port", android.text.InputType.TYPE_CLASS_NUMBER, existing?.port?.toString() ?: "")
        val username = field("اسم المستخدم", value = existing?.username ?: "")
        val password = field("كلمة المرور", android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD, existing?.password ?: "")
        val dialog = AlertDialog.Builder(this).setTitle(if (existing == null) "إضافة بروكسي SOCKS5" else "تعديل البروكسي")
            .setView(panel)
            .setMessage("أدخل بيانات مزوّد البروكسي. تُحفظ بيانات الدخول مشفّرة على الجهاز. أوقف الاتصال قبل تعديل الملف النشط.")
            .setNegativeButton("إلغاء", null).setPositiveButton("حفظ", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = name.text.toString().trim()
                val h = host.text.toString().trim()
                val p = port.text.toString().toIntOrNull()
                if (n.isBlank() || h.isBlank() || h.any { it.isWhitespace() || it == '/' || it == '@' } || p == null || p !in 1..65535) {
                    toast("تحقق من الاسم وعنوان IP والمنفذ")
                    return@setOnClickListener
                }
                if (runCatching { VpnRoutePlanner.endpointPrefix(h) }.isFailure) {
                    toast("حالياً نفق SOCKS5 يحتاج عنوان IP رقمي صحيحاً، وليس اسم نطاق")
                    return@setOnClickListener
                }
                if (username.text.isBlank() != password.text.isBlank()) {
                    toast("أدخل اسم المستخدم وكلمة المرور معاً أو اتركهما فارغين")
                    return@setOnClickListener
                }
                val profile = ProxyProfile(n, h, p, "SOCKS5", username.text.toString(), password.text.toString())
                try {
                    ProxyProfiles.save(this, profile, existing?.name)
                    toast("تم حفظ ملف البروكسي. شغّله من مفتاح التشغيل عند الحاجة.")
                    dialog.dismiss()
                } catch (error: IllegalArgumentException) {
                    toast(error.message ?: "أوقف VPN قبل تعديل ملف البروكسي النشط")
                }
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
        probe.settings.domStorageEnabled = true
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
            val timeout = Runnable { finishTest("لم يكتمل فحص IP وDNS وWebRTC خلال 45 ثانية. لم نعتبر الاختبارات غير المكتملة ناجحة.") }
            Handler(Looper.getMainLooper()).postAtTime(timeout, probe, android.os.SystemClock.uptimeMillis() + 45000)
            var ipLookupDone = false
            probe.webViewClient = object : WebViewClient() {
                override fun onReceivedHttpAuthRequest(view: WebView, handler: android.webkit.HttpAuthHandler, host: String, realm: String) {
                    if (host.equals(profile.host, true) && profile.username.isNotBlank()) handler.proceed(profile.username, profile.password) else handler.cancel()
                }
                override fun onPageFinished(view: WebView, url: String?) {
                    if (ipLookupDone) return
                    ipLookupDone = true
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
                            val proxyOffset = java.util.TimeZone.getTimeZone(tz).getOffset(System.currentTimeMillis())
                            val deviceOffset = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis())
                            fun offsetLabel(value: Int): String {
                                val totalMinutes = value / 60000
                                val sign = if (totalMinutes < 0) "−" else "+"
                                val absolute = kotlin.math.abs(totalMinutes)
                                return "UTC$sign%02d:%02d".format(absolute / 60, absolute % 60)
                            }
                            val result = "حالة الاتصال: متصل عبر SOCKS5\nIP الظاهر: $ip\nالدولة: $country\nالولاية/المنطقة: $region\nالمدينة: $city\nZIP Code: $postal\nمزود الشبكة ISP: $isp\nالجهة Organization: $organization\nASN: $asn\n\nتوقيت البروكسي: $tz (${offsetLabel(proxyOffset)})\nتوقيت الجهاز: $deviceTz (${offsetLabel(deviceOffset)})\nتطابق المنطقة الزمنية: " + (if (zoneIdMatch) "نعم" else "لا") + "\nتطابق فرق التوقيت الحالي: " + (if (offsetMatch) "نعم" else "لا") + "\n\nتقييم الفحص الأولي: $locationStatus\nمؤشرات نوع الشبكة:\n$warning\nسمعة IP / Abuse score: غير متاحة من مصدر الفحص الحالي؛ لم يُجرَ فحص مستقل لسمعة العنوان.\n\nDNS: لم يُجرَ اختبار تسرب مستقل.\nWebRTC/UDP: لم يُجرَ اختبار مستقل؛ لا نعتبرها محمية بناءً على هذا الفحص.\n\nملاحظة: تحديد الموقع تقريبي، وتصنيف Proxy/VPN/Hosting ليس تقييماً كاملاً لسجل إساءة استخدام IP."
                            runProxyLeakChecks(probe, ip) { leakReport ->
                                finishTest(result + leakReport)
                            }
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
    /**
     * Runs independent DNS resolver and WebRTC ICE checks in a short-lived
     * diagnostic WebView. Its traffic remains inside this app's Android VPN.
     */
    private fun runProxyLeakChecks(probe: WebView, expectedHttpIp: String, onComplete: (String) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        var completed = false
        var pollingStarted = false
        fun complete(message: String) {
            if (completed) return
            completed = true
            onComplete(message)
        }
        probe.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                if (pollingStarted) return
                pollingStarted = true
                val deadline = android.os.SystemClock.uptimeMillis() + 20_000
                val poll = object : Runnable {
                    override fun run() {
                        if (completed) return
                        try {
                            view.evaluateJavascript("window.__ghaderLeakReport || null") { raw ->
                                if (completed) return@evaluateJavascript
                                val json = runCatching {
                                    org.json.JSONTokener(raw).nextValue() as? String
                                }.getOrNull()
                                if (!json.isNullOrBlank()) {
                                    val report = runCatching { JSONObject(json) }.getOrNull()
                                    if (report == null) {
                                        complete("\n\nاختبار DNS/WebRTC: وصلت نتيجة غير مفهومة؛ لم نعتبر الفحص ناجحاً.")
                                    } else {
                                        complete(formatProxyLeakReport(report))
                                    }
                                } else if (android.os.SystemClock.uptimeMillis() >= deadline) {
                                    complete("\n\nDNS: لم يصل رد حاسم من خدمة اختبار DNS.\nWebRTC: انتهت مهلة جمع ICE candidates؛ النتيجة غير حاسمة.")
                                } else {
                                    handler.postAtTime(this, probe, android.os.SystemClock.uptimeMillis() + 400)
                                }
                            }
                        } catch (error: Exception) {
                            complete("\n\nتعذّر تنفيذ اختبارات DNS/WebRTC: ${error.message ?: "خطأ غير معروف"}")
                        }
                    }
                }
                handler.postAtTime(poll, probe, android.os.SystemClock.uptimeMillis() + 400)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError
            ) {
                if (request.isForMainFrame) {
                    complete("\n\nتعذّر تحميل صفحة فحص DNS/WebRTC: ${error.description}. النتيجة غير حاسمة.")
                }
            }
        }
        probe.loadDataWithBaseURL(
            "https://dnsleak.dev/",
            ProxyLeakTestPage.html(expectedHttpIp),
            "text/html",
            "UTF-8",
            null
        )
    }

    private fun formatProxyLeakReport(report: JSONObject): String {
        val dns = report.optJSONObject("dns") ?: JSONObject()
        val dnsStatus = dns.optString("status", "inconclusive")
        val dnsHeadline = when (dnsStatus) {
            "no_leak" -> "لم يرصد الاختبار انقساماً بين مجموعات خوادم DNS."
            "split" -> "تحذير: رُصد انقسام في استعلامات DNS بين مجموعات خوادم مختلفة."
            "inconclusive" -> "غير حاسم: لا تعتبر نتيجة DNS نجاحاً."
            else -> "تعذّر تأكيد نتيجة DNS؛ لا تعتبر الاختبار ناجحاً."
        }
        val dnsCounts = if (dns.optInt("expectedLookups", 0) > 0) {
            "الاستعلامات التي رُصدت: ${dns.optInt("lookups", 0)} من ${dns.optInt("expectedLookups", 0)}"
        } else "عدد الاستعلامات غير متاح"
        val resolverArray = dns.optJSONArray("resolvers")
        val resolverLines = mutableListOf<String>()
        if (resolverArray != null) {
            for (i in 0 until resolverArray.length()) {
                val item = resolverArray.optJSONObject(i) ?: continue
                val location = listOf(item.optString("city"), item.optString("country"))
                    .filter { it.isNotBlank() }.joinToString("، ")
                resolverLines.add(
                    "• ${item.optString("label", "Resolver غير معروف")}" +
                        (if (location.isNotBlank()) " — $location" else "") +
                        (if (item.optString("status").isNotBlank()) " — ${item.optString("status")}" else "")
                )
            }
        }
        val resolverText = if (resolverLines.isEmpty()) "لم تُحدّد خوادم DNS في هذه الجولة."
            else resolverLines.joinToString("\n")
        val dnsDetail = dns.optString("detail").takeIf { it.isNotBlank() } ?: "لا توجد تفاصيل إضافية."

        val rtc = report.optJSONObject("webrtc") ?: JSONObject()
        val rtcStatus = rtc.optString("status", "inconclusive")
        val rtcHeadline = when (rtcStatus) {
            "no_leak" -> "لم يظهر اختلاف في العناوين العامة التي أعادها STUN ضمن عائلة IP نفسها."
            "leak" -> "تحذير مهم: ظهر عنوان عام مختلف عبر WebRTC عن عنوان HTTPS."
            "possible" -> "تحذير: ظهر عنوان عام من عائلة IP مختلفة ويحتاج تحققاً إضافياً."
            "local_exposure" -> "تحذير: ظهرت عناوين IP محلية مباشرة ضمن WebRTC."
            "unavailable" -> "WebRTC غير متاح في بيئة الفحص؛ لم يُجرَ اختبار صالح."
            else -> "غير حاسم: لم تتوفر أدلة كافية لإعلان أن WebRTC آمن."
        }
        val candidates = rtc.optJSONArray("candidates")
        val candidateLines = mutableListOf<String>()
        if (candidates != null) {
            for (i in 0 until candidates.length()) {
                val item = candidates.optJSONObject(i) ?: continue
                candidateLines.add("• ${item.optString("type")}: ${item.optString("address")} (${item.optString("protocol")})")
            }
        }
        val candidateText = if (candidateLines.isEmpty()) "لم تُجمع ICE candidates."
            else candidateLines.joinToString("\n")
        val rtcDetail = rtc.optString("detail").takeIf { it.isNotBlank() } ?: "لا توجد تفاصيل إضافية."

        return "\n\nاختبار DNS المستقل\nالحالة: $dnsHeadline\n$dnsCounts\nالخوادم التي رُصدت:\n$resolverText\nتفاصيل: $dnsDetail" +
            "\n\nاختبار WebRTC / STUN المستقل\nالحالة: $rtcHeadline\nالعناوين المرصودة:\n$candidateText\nتفاصيل: $rtcDetail" +
            "\n\nملاحظة الخصوصية: استُخدمت خدمة dnsleak.dev لاكتشاف محللات DNS، وخادما STUN من Cloudflare وGoogle لاختبار WebRTC؛ يمكن لهذه الجهات رؤية عنوان الاتصال العام أثناء الاختبار. فحص WebRTC هنا يجري في WebView تشخيصي مضمّن، وقد تختلف سياسة WebRTC عن محرك GeckoView الأساسي."
    }

    private fun showTabs() {
        if (tabs.isEmpty()) return
        val rows = tabs.mapIndexed { i, tab -> "${i + 1}. ${tab.title.take(38)}" }.toMutableList()
        rows.add("＋ فتح تبويب جديد")
        AlertDialog.Builder(this).setTitle("التبويبات (${tabs.size})").setItems(rows.toTypedArray()) { _, index ->
            if (index == tabs.size) addTab(homeUrl()) else geckoController?.selectTab(tabs[index].id)
        }.setNeutralButton("إغلاق التبويب الحالي") { _, _ -> closeCurrentTab() }
            .setNegativeButton("تم", null).show()
    }

    private fun closeCurrentTab() {
        if (tabs.size <= 1) {
            withAvailableProxy { current()?.let { geckoController?.navigate(homeUrl(), it.id) } }
            return
        }
        current()?.let { geckoController?.closeTab(it.id) }
        showActive()
    }

    private fun showBookmarks() {
        if (privateBrowsingEnabled) {
            toast("المفضلة معطّلة أثناء التصفح الخاص")
            return
        }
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
        if (privateBrowsingEnabled) {
            toast("سجل التصفح غير متاح أثناء التصفح الخاص")
            return
        }
        val items = readList(HISTORY).asReversed()
        if (items.isEmpty()) { toast("السجل فارغ"); return }
        val rows = items.map { it.substringAfter("|") + "\n" + it.substringBefore("|") }.toTypedArray()
        AlertDialog.Builder(this).setTitle("سجل التصفح").setItems(rows) { _, index -> navigate(items[index].substringBefore("|")) }
            .setNeutralButton("مسح السجل") { _, _ -> SecureStorage.remove(this, profileStorageKey(HISTORY)); toast("تم مسح سجل هذا الملف") }
            .setNegativeButton("إغلاق", null).show()
    }

    private fun showDownloadsInfo() {
        AlertDialog.Builder(this).setTitle("التنزيلات")
            .setMessage("تنزيل الملفات محجوب حالياً بشكل آمن. لن نمرر التنزيل إلى مدير تنزيلات Android لأنه قد يتجاوز نفق البروكسي. سيُفعّل التنزيل بعد ربط حفظ الملفات مباشرة بمسار GeckoView المحمي.")
            .setPositiveButton("حسناً", null).show()
    }

    private fun permissionHost(url: String): String? =
        runCatching { Uri.parse(url).host?.lowercase(java.util.Locale.ROOT)?.trimEnd('.') }
            .getOrNull()?.takeIf { it.isNotBlank() }

    private fun sitePermissionKey(host: String, kind: String): String =
        "site_permission_${ProfileContexts.activeId(this)}_${kind}_${host}"

    private fun isSitePermissionAllowed(url: String, kind: String): Boolean {
        if (privateBrowsingEnabled) return false
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val globalKey = when (kind) {
            "location" -> "permission_location_enabled"
            "camera" -> "permission_camera_enabled"
            "microphone" -> "permission_microphone_enabled"
            "notifications" -> "permission_notifications_enabled"
            else -> return false
        }
        if (!prefs.getBoolean(globalKey, false)) return false
        val host = permissionHost(url) ?: return false
        return prefs.getBoolean(sitePermissionKey(host, kind), false)
    }

    private fun requestGeckoAndroidPermissions(
        permissions: Array<String>,
        callback: org.mozilla.geckoview.GeckoSession.PermissionDelegate.Callback
    ) {
        if (pendingGeckoPermissionCallback != null) {
            callback.reject()
            return
        }
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val allowed = permissions.all { permission ->
            when (permission) {
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION -> isSitePermissionAllowed(current()?.url.orEmpty(), "location")
                Manifest.permission.CAMERA -> isSitePermissionAllowed(current()?.url.orEmpty(), "camera")
                Manifest.permission.RECORD_AUDIO -> isSitePermissionAllowed(current()?.url.orEmpty(), "microphone")
                Manifest.permission.POST_NOTIFICATIONS -> isSitePermissionAllowed(current()?.url.orEmpty(), "notifications")
                else -> false
            }
        }
        if (!allowed) {
            callback.reject()
            return
        }
        val missing = permissions.filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()
        if (missing.isEmpty()) {
            callback.grant()
            return
        }
        pendingGeckoPermissionCallback = callback
        try {
            requestPermissions(missing, GECKO_PERMISSION_REQUEST_CODE)
        } catch (_: Exception) {
            pendingGeckoPermissionCallback = null
            callback.reject()
        }
    }

    private fun addPermissionSwitch(
        parent: LinearLayout,
        title: String,
        kind: String,
        globalKey: String,
        host: String?
    ) {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val global = android.widget.Switch(this).apply {
            text = title
            textSize = 14f
            isChecked = prefs.getBoolean(globalKey, false)
        }
        parent.addView(global, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(4)
        })
        var siteSwitch: android.widget.Switch? = null
        if (host != null) {
            siteSwitch = android.widget.Switch(this).apply {
                text = "السماح لهذا الموقع ($host)"
                textSize = 12f
                isChecked = !privateBrowsingEnabled && prefs.getBoolean(sitePermissionKey(host, kind), false)
                isEnabled = global.isChecked && !privateBrowsingEnabled
            }
            parent.addView(siteSwitch, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(8)
            })
            siteSwitch?.setOnCheckedChangeListener { _, enabled ->
                prefs.edit().putBoolean(sitePermissionKey(host, kind), enabled).apply()
                geckoController?.reload()
            }
        }
        global.setOnCheckedChangeListener { _, enabled ->
            prefs.edit().putBoolean(globalKey, enabled).apply()
            siteSwitch?.isEnabled = enabled && !privateBrowsingEnabled
            if (!enabled && host != null) {
                siteSwitch?.isChecked = false
                prefs.edit().putBoolean(sitePermissionKey(host, kind), false).apply()
            }
            if (enabled && kind == "notifications" && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7415)
            }
            geckoController?.reload()
        }
    }

    private fun showProtection() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val proxy = ProxyProfiles.active(this)
        val vpnReady = GhaderVpnService.isActive && prefs.getBoolean("vpn_tunnel_active", false)
        val proxyStatus = when {
            proxy == null && !ProxyProfiles.isRequired(this) -> "اتصال مباشر محدد — لا يوجد بروكسي نشط"
            proxy == null -> "البروكسي مطلوب لكن لا يوجد ملف نشط؛ التصفح محجوب"
            vpnReady -> "نفق SOCKS5 نشط ومؤكد للمتصفح"
            else -> "ملف SOCKS5 محفوظ لكن نشاط النفق غير مؤكد"
        }
        val fingerprintOn = prefs.getBoolean("fingerprinting_protection", true)
        val trackingOn = prefs.getBoolean("tracking_protection_enabled", true)
        val javaScriptOn = prefs.getBoolean("javascript_enabled", true)
        val thirdPartyCookiesBlocked = prefs.getBoolean("third_party_cookies_blocked", true)
        val gpcOn = prefs.getBoolean("gpc_enabled", true)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(12))
        }
        lateinit var protectionDialog: AlertDialog
        fun info(title: String, detail: String) {
            content.addView(label(title, 14f, NAVY, true))
            content.addView(label(detail, 12f, MUTED).apply {
                setPadding(0, dp(3), 0, dp(12))
            })
        }
        fun control(title: String, primary: Boolean = false, click: () -> Unit) {
            val view = action(title, click, primary)
            val params = LinearLayout.LayoutParams(-1, -2)
            params.bottomMargin = dp(8)
            content.addView(view, params)
        }

        info("أذونات المواقع", "كل الأذونات متوقفة افتراضياً. شغّل الإذن العام ثم اسمح للموقع الحالي بشكل مستقل. يمكن إيقاف الإذن العام فوراً.")
        val currentHost = current()?.url?.let(::permissionHost)
        addPermissionSwitch(content, "السماح بالموقع الجغرافي", "location", "permission_location_enabled", currentHost)
        addPermissionSwitch(content, "السماح بالكاميرا", "camera", "permission_camera_enabled", currentHost)
        addPermissionSwitch(content, "السماح بالميكروفون", "microphone", "permission_microphone_enabled", currentHost)
        addPermissionSwitch(content, "السماح بإشعارات المواقع", "notifications", "permission_notifications_enabled", currentHost)
        if (currentHost == null) info("أذونات الموقع الحالي", "افتح موقعاً أولاً لإدارة أذوناته الفردية.")
        info("منع التتبع", if (trackingOn)
            "حماية التتبع المدمجة في GeckoView مفعّلة على التبويبات. تحظر فئات من المتعقبات المعروفة؛ ليست مانع إعلانات شاملاً."
            else "حماية التتبع متوقفة.")
        val trackingSwitch = android.widget.Switch(this).apply {
            text = "تشغيل حماية التتبع"
            textSize = 14f
            isChecked = trackingOn
        }
        content.addView(trackingSwitch, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(8)
        })
        trackingSwitch.setOnCheckedChangeListener { _, enabled ->
            prefs.edit().putBoolean("tracking_protection_enabled", enabled).apply()
            geckoController?.allTabs?.forEach { tab ->
                tab.session.settings.setUseTrackingProtection(enabled)
            }
            toast(if (enabled) "تم تشغيل حماية التتبع في GeckoView" else "تم إيقاف حماية التتبع")
        }
        info("JavaScript", if (javaScriptOn)
            "مسموح للمواقع بتشغيل JavaScript. إيقافه قد يعطّل وظائف كثيرة في المواقع."
            else "JavaScript محظور على التبويبات.")
        val javaScriptSwitch = android.widget.Switch(this).apply {
            text = "السماح بتشغيل JavaScript"
            textSize = 14f
            isChecked = javaScriptOn
        }
        content.addView(javaScriptSwitch, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(8)
        })
        javaScriptSwitch.setOnCheckedChangeListener { _, enabled ->
            prefs.edit().putBoolean("javascript_enabled", enabled).apply()
            geckoController?.allTabs?.forEach { tab ->
                tab.session.settings.setAllowJavascript(enabled)
            }
            toast(if (enabled) "تم السماح بـ JavaScript" else "تم حظر JavaScript")
        }
        info("ملفات تعريف الارتباط الخارجية", if (thirdPartyCookiesBlocked)
            "عزل ملفات تعريف الارتباط الخارجية مفعّل عبر إعداد GeckoView؛ قد تتأثر بعض خدمات تسجيل الدخول والتضمين."
            else "السماح بملفات تعريف الارتباط الخارجية مفعّل.")
        val thirdPartyCookieSwitch = android.widget.Switch(this).apply {
            text = "حظر / عزل ملفات الارتباط الخارجية"
            textSize = 14f
            isChecked = thirdPartyCookiesBlocked
        }
        content.addView(thirdPartyCookieSwitch, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(8)
        })
        thirdPartyCookieSwitch.setOnCheckedChangeListener { _, enabled ->
            prefs.edit().putBoolean("third_party_cookies_blocked", enabled).apply()
            GhaderGeckoRuntime.applyBrowserPreferences(this)
            geckoController?.reload()
            toast(if (enabled) "تم تفعيل عزل ملفات الارتباط الخارجية" else "تم السماح بملفات الارتباط الخارجية")
        }
        info("حالة اتصال المتصفح", proxyStatus)
        info("حماية بصمة المتصفح", if (fingerprintOn)
            "مفعّلة عبر حماية GeckoView المدمجة. تقلل بعض إشارات البصمة ولا تجعل الجهاز مجهولاً."
            else "متوقفة في التبويبات العادية؛ تبقى مفعلة في التصفح الخاص.")
        info("إشارة Global Privacy Control", if (gpcOn)
            "مفعّلة؛ ترسل للمواقع تفضيل عدم بيع أو مشاركة بيانات التتبع حيث تدعم المواقع هذه الإشارة."
            else "متوقفة حالياً.")
        info("حدود الفحص", "فحص DNS وWebRTC لا يُعد ناجحاً إلا بعد تشغيل الاختبار وظهور نتيجة فعلية. لا يوجد ضمان لإخفاء الهوية أو منع كل وسائل التعرف.")

        control(if (fingerprintOn) "إيقاف حماية البصمة" else "تشغيل حماية البصمة") {
            prefs.edit().putBoolean("fingerprinting_protection", !fingerprintOn).apply()
            GhaderGeckoRuntime.applyBrowserPreferences(this)
            geckoController?.reload()
            toast(if (fingerprintOn) "تم إيقاف حماية البصمة" else "تم تشغيل حماية البصمة")
            protectionDialog.dismiss()
            showProtection()
        }
        control(if (gpcOn) "إيقاف Global Privacy Control" else "تشغيل Global Privacy Control") {
            prefs.edit().putBoolean("gpc_enabled", !gpcOn).apply()
            GhaderGeckoRuntime.applyBrowserPreferences(this)
            geckoController?.reload()
            toast(if (gpcOn) "تم إيقاف إشارة الخصوصية" else "تم تشغيل إشارة الخصوصية")
            protectionDialog.dismiss()
            showProtection()
        }
        control("فحص البروكسي وDNS وWebRTC", primary = true) {
            protectionDialog.dismiss()
            if (proxy != null && vpnReady) confirmProxyDiagnostics(proxy) else showProxyManager()
        }
        control("إدارة البروكسي") { protectionDialog.dismiss(); showProxyManager() }
        control("حظر / إلغاء حظر الموقع الحالي") { protectionDialog.dismiss(); toggleCurrentSiteBlock() }
        control("إعدادات VPN في Android") {
            protectionDialog.dismiss()
            runCatching { startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                .onFailure { toast("تعذّر فتح إعدادات VPN في Android") }
        }
        control("حذف بيانات التصفح") { protectionDialog.dismiss(); showClearDataDialog() }

        val scroll = ScrollView(this).apply { addView(content) }
        protectionDialog = AlertDialog.Builder(this)
            .setTitle("🛡 الحماية والخصوصية")
            .setView(scroll)
            .setPositiveButton("إغلاق", null)
            .create()
        protectionDialog.show()
    }

    private fun showSettings() {
        lateinit var settingsDialog: AlertDialog
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(12))
            setBackgroundColor(BG)
        }
        fun section(title: String) {
            content.addView(label(title, 12f, MUTED, true).apply {
                setPadding(dp(4), dp(12), dp(4), dp(7))
            })
        }
        fun item(title: String, description: String, click: () -> Unit) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(15), dp(11), dp(15), dp(11))
                background = rounded(WHITE, 14)
                elevation = dp(1).toFloat()
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    settingsDialog.dismiss()
                    click()
                }
            }
            card.addView(label(title, 14f, NAVY, true))
            card.addView(label(description, 11f, MUTED).apply {
                setPadding(0, dp(3), 0, 0)
            })
            content.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(7)
            })
        }

        content.addView(label("إعدادات Ghader Browser", 18f, NAVY, true).apply {
            setPadding(dp(4), dp(4), dp(4), dp(2))
        })
        content.addView(label("تحكم بإعدادات المتصفح والاتصال", 12f, MUTED).apply {
            setPadding(dp(4), 0, dp(4), dp(8))
        })

        section("التصفح والمظهر")
        item("محرك البحث", "اختيار DuckDuckGo أو Bing أو Google") { chooseSearchProvider() }
        item("لغة المتصفح", "العربية أو English أو لغة النظام") { chooseLanguage() }
        item("حجم النص داخل المواقع", "تغيير حجم النص المعروض") { chooseTextZoom() }
        item("وضع الهاتف أو سطح المكتب", "تطبيق User-Agent وViewport على التبويبات الجديدة") { chooseUserAgent() }

        section("الخصوصية والأمان")
        item("الحماية والخصوصية", "حماية البصمة وإشارة الخصوصية وفحوص الشبكة") { showProtection() }
        item("مدير البروكسي", "إضافة وتعديل وحذف وتشغيل ملفات SOCKS5") { showProxyManager() }
        item("حالة Ghader VPN", "عرض حالة النفق وآخر خطأ معروف") { showVpnStatus() }
        item("ملفات الأجهزة", "عرض ما هو مدعوم فعلياً وحدود محاكاة الأجهزة") { chooseDeviceProfile() }

        section("البيانات")
        item("حذف بيانات التصفح", "مسح بيانات المواقع والسجل وملفات الارتباط") { showClearDataDialog() }

        val scroll = ScrollView(this).apply { isFillViewport = true; addView(content) }
        settingsDialog = AlertDialog.Builder(this)
            .setView(scroll)
            .setNegativeButton("إغلاق", null)
            .create()
        settingsDialog.show()
        settingsDialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            dp(620).coerceAtMost((resources.displayMetrics.heightPixels * 0.82f).toInt())
        )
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
        val choices = arrayOf("Android Mobile — الجهاز الحالي", "Desktop — سطح المكتب")
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val selected = if (prefs.getString("user_agent_mode", "mobile") == "desktop") 1 else 0
        AlertDialog.Builder(this).setTitle("هوية المتصفح وعرض المواقع")
            .setMessage("هذا الخيار يغيّر وضع User-Agent وViewport الفعليين في GeckoView للتبويبات الجديدة. لا يحوّل الهاتف إلى جهاز آخر ولا يغيّر خصائص العتاد.")
            .setSingleChoiceItems(choices, selected) { dialog, which ->
                prefs.edit().putString("user_agent_mode", if (which == 1) "desktop" else "mobile").apply()
                dialog.dismiss()
                toast("سيُطبّق وضع الهوية والعرض على التبويبات الجديدة؛ أعد فتح التبويب الحالي لتطبيقه.")
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun chooseTextZoom() {
        val values = arrayOf("صغير جداً — 80%", "صغير — 90%", "عادي — 100%", "كبير — 115%", "كبير جداً — 130%", "ضخم — 150%")
        val zooms = intArrayOf(80, 90, 100, 115, 130, 150)
        val saved = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("text_zoom", 100)
        val selected = zooms.indexOf(saved).coerceAtLeast(2)
        AlertDialog.Builder(this).setTitle("حجم النص").setSingleChoiceItems(values, selected) { dialog, which ->
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("text_zoom", zooms[which]).apply()
            toast("سيُطبّق تكبير النص عبر إعدادات GeckoView في تحديث لاحق")
            dialog.dismiss()
        }.setNegativeButton("إلغاء", null).show()
    }

    private fun chooseLanguage() {
        val choices = arrayOf("العربية", "English", "اتباع لغة النظام تلقائياً")
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val selected = when (prefs.getString("browser_language", "system")) { "ar" -> 0; "en" -> 1; else -> 2 }
        AlertDialog.Builder(this).setTitle(uiText("لغة المتصفح"))
            .setSingleChoiceItems(choices.map { uiText(it) }.toTypedArray(), selected) { dialog, which ->
                val value = when (which) { 0 -> "ar"; 1 -> "en"; else -> "system" }
                prefs.edit().putString("browser_language", value).apply()
                GhaderGeckoRuntime.applyBrowserPreferences(this)
                dialog.dismiss()
                recreate()
            }.setNegativeButton(uiText("إغلاق"), null).show()
    }

    private fun chooseDeviceProfile() {
        AlertDialog.Builder(this).setTitle("ملفات الأجهزة")
            .setMessage("تنبيه واضح: محاكاة Samsung Galaxy S25 أو iPhone 16/17 بكامل خصائصها غير منفّذة في هذه النسخة. يمكن تغيير وضع Android Mobile أو Desktop من خيار هوية المتصفح، أما انتحال iPhone على محرك GeckoView Android فلن يكون محاكاة حقيقية ومتناسقة.")
            .setPositiveButton("إعداد User-Agent") { _, _ -> chooseUserAgent() }
            .setNegativeButton("إغلاق", null).show()
    }

    private fun showClearDataDialog() {
        AlertDialog.Builder(this).setTitle("حذف بيانات التصفح")
            .setMessage("سيتم إغلاق جميع التبويبات ثم حذف سجل التصفح والمفضلة وبيانات المواقع وملفات الارتباط لكل ملفات التصفح. محرك GeckoView الحالي يستخدم مخزناً مشتركاً للمسح، لذلك يشمل الحذف جميع الملفات.")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حذف الآن") { _, _ -> clearBrowsingData() }.show()
    }

    private fun clearBrowsingData() {
        // GeckoView warns that open sessions can recreate site data after a clear.
        // Close every session before clearing the runtime-wide storage.
        geckoController?.destroy()
        geckoController = null

        val runtime = GhaderGeckoRuntime.get(this)
        runCatching {
            runtime.storageController.clearData(
                org.mozilla.geckoview.StorageController.ClearFlags.ALL
            ).accept(
                {
                    // GeckoView uses one process-wide Runtime here, so ClearFlags.ALL
                    // clears site storage for every profile; clear matching metadata too.
                    ProfileContexts.load(this).forEach { profile ->
                        val suffix = if (profile.id == "ghader-profile-default") "" else "_${profile.id}"
                        SecureStorage.remove(this, "${HISTORY}${suffix}")
                        SecureStorage.remove(this, "${BOOKMARKS}${suffix}")
                    }
                    if (!isFinishing && !isDestroyed) {
                        if (proxyTrafficBlocked()) {
                            toast("حُذفت بيانات المواقع والسجل والمفضلة. التصفح متوقف حتى عودة البروكسي.")
                        } else {
                            initializeGeckoController()
                            addTab(homeUrl())
                            toast("اكتمل حذف بيانات التصفح وملفات المواقع")
                        }
                    }
                },
                { error ->
                    if (!isFinishing && !isDestroyed) {
                        toast("تعذّر تأكيد حذف بيانات GeckoView: ${error?.message ?: "خطأ غير معروف"}")
                    }
                }
            )
        }.onFailure { error ->
            if (!isFinishing && !isDestroyed) {
                toast("تعذّر بدء حذف بيانات GeckoView: ${error.message ?: "خطأ غير معروف"}")
            }
        }
    }

    private fun profileStorageKey(base: String): String {
        val profileId = ProfileContexts.activeId(this)
        // Preserve legacy metadata under the default profile.
        return if (profileId == "ghader-profile-default") base else "${base}_${profileId}"
    }

    private fun saveHistory(url: String, title: String) {
        if (privateBrowsingEnabled || url.isBlank() || url == "about:blank") return
        saveUnique(HISTORY, "$url|$title", 100)
    }

    private fun saveUnique(key: String, value: String, limit: Int = 100) {
        val values = readList(key).filterNot { it.substringBefore("|") == value.substringBefore("|") }.toMutableList()
        values.add(value)
        while (values.size > limit) values.removeAt(0)
        SecureStorage.putString(this, profileStorageKey(key), JSONArray(values).toString())
    }

    private fun readList(key: String): List<String> = try {
        val array = JSONArray(SecureStorage.getString(this, profileStorageKey(key), "[]"))
        List(array.length()) { array.getString(it) }
    } catch (_: Exception) { emptyList() }

    private fun toast(message: String) = Toast.makeText(this, uiText(message), Toast.LENGTH_SHORT).show()

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("ghader_restore_url", current()?.url ?: address.text.toString())
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {
        if (proxyTrafficBlocked()) {
            // Never navigate WebView history without the required proxy. Keep
            // local recovery actions available so the user can close tabs or exit.
            if (tabs.size > 1) closeCurrentTab() else super.onBackPressed()
            return
        }
        if (geckoController?.goBack() == true) {
            return
        } else if (tabs.size > 1) {
            closeCurrentTab()
        } else {
            super.onBackPressed()
        }
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        // Gate all existing Gecko sessions on the live VPN signal before they
        // are allowed to resume after returning to the foreground.
        syncProxySessionGate()
    }

    override fun onPause() {
        activityResumed = false
        vpnGuardLastBlocked = null
        vpnGuardHandler.removeCallbacks(vpnGuardRunnable)
        geckoController?.setHostActive(false)
        super.onPause()
    }

    override fun onDestroy() {
        activityResumed = false
        vpnGuardHandler.removeCallbacks(vpnGuardRunnable)
        pendingGeckoPermissionCallback?.reject()
        pendingGeckoPermissionCallback = null
        geckoController?.setHostActive(false)
        geckoController?.destroy()
        super.onDestroy()
    }
}
