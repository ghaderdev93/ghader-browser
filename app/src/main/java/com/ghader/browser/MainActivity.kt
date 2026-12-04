package com.ghader.browser

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.SafeBrowsingResponse
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.URLUtil
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray

class MainActivity : Activity() {
    private data class BrowserTab(val web: WebView, var title: String = "علامة تبويب", var url: String = HOME)
    private val tabs = mutableListOf<BrowserTab>()
    private var active = 0
    private lateinit var pageHost: FrameLayout
    private lateinit var address: EditText
    private lateinit var progress: ProgressBar
    private lateinit var tabButton: Button

    companion object {
        private const val HOME = "https://www.google.com"
        private const val HISTORY = "history"
        private const val BOOKMARKS = "bookmarks"
        private const val NAVY = 0xFF142B52.toInt()
        private const val GOLD = 0xFFD5A84B.toInt()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WebView.setWebContentsDebuggingEnabled(false)
        CookieManager.getInstance().setAcceptCookie(true)
        // Remove legacy plaintext browsing metadata left by earlier prototype builds.
        getSharedPreferences("ghader_browser", MODE_PRIVATE).edit()
            .remove("history")
            .remove("bookmarks")
            .apply()
        buildInterface()
        addTab(HOME)
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(10, 10, 10, 6)
            setBackgroundColor(NAVY)
        }
        val brand = TextView(this).apply {
            text = "غــديــر"
            textSize = 19f
            setTextColor(GOLD)
            gravity = Gravity.CENTER
            setPadding(0, 2, 0, 8)
        }
        header.addView(brand, LinearLayout.LayoutParams(-1, -2))
        val addressRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        address = EditText(this).apply {
            hint = "ابحث أو اكتب عنوان الموقع"
            textSize = 14f
            setSingleLine(true)
            setTextColor(Color.BLACK)
            setHintTextColor(0xFF777777.toInt())
            setPadding(14, 0, 14, 0)
            setBackgroundColor(Color.WHITE)
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_GO || action == EditorInfo.IME_ACTION_DONE) {
                    navigate(text.toString()); true
                } else false
            }
        }
        addressRow.addView(address, LinearLayout.LayoutParams(0, 48, 1f))
        addressRow.addView(button("اذهب") { navigate(address.text.toString()) }, LinearLayout.LayoutParams(64, 48))
        header.addView(addressRow)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(GOLD)
            visibility = View.GONE
        }
        header.addView(progress, LinearLayout.LayoutParams(-1, 3))
        root.addView(header)

        pageHost = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        root.addView(pageHost, LinearLayout.LayoutParams(-1, 0, 1f))

        val actions = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(4, 6, 4, 6)
            setBackgroundColor(0xFFF4F6FA.toInt())
        }
        actions.addView(button("رجوع") { current()?.web?.let { if (it.canGoBack()) it.goBack() } })
        actions.addView(button("تقدّم") { current()?.web?.let { if (it.canGoForward()) it.goForward() } })
        actions.addView(button("تحديث") { current()?.web?.reload() })
        actions.addView(button("مفضلة") { showBookmarks() })
        actions.addView(button("السجل") { showHistory() })
        actions.addView(button("مسح") { showClearDataDialog() })
        tabButton = button("تبويبات 1") { showTabs() }
        actions.addView(tabButton)
        actions.addView(button("+") { addTab(HOME) })
        root.addView(actions)
        setContentView(root)
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        textSize = 11f
        isAllCaps = false
        setTextColor(NAVY)
        setPadding(3, 0, 3, 0)
        setOnClickListener { action() }
    }

    private fun current(): BrowserTab? = tabs.getOrNull(active)

    private fun addTab(url: String) {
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
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val target = request.url
                if (!request.isForMainFrame) return false
                if (target.scheme != "https") {
                    Toast.makeText(this@MainActivity, "تم حظر اتصال غير مشفر أو رابط خارجي", Toast.LENGTH_SHORT).show()
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                progress.visibility = View.VISIBLE
                progress.progress = 5
                address.setText(url ?: "")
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
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
            }
            override fun onReceivedTitle(view: WebView, title: String?) {
                tabs.firstOrNull { it.web === view }?.title = title ?: "علامة تبويب"
            }
        }
        web.setDownloadListener(DownloadListener { downloadUrl, userAgent, contentDisposition, mimeType, _ ->
            val downloadUri = runCatching { Uri.parse(downloadUrl) }.getOrNull()
            if (downloadUri?.scheme != "https" || downloadUri.host.isNullOrBlank()) {
                Toast.makeText(this, "تم حظر تنزيل غير مشفر أو غير صالح", Toast.LENGTH_SHORT).show()
                return@DownloadListener
            }
            val suggestedName = URLUtil.guessFileName(downloadUrl, contentDisposition, mimeType)
                .map { ch -> if (ch == '/' || ch.code == 92 || ch in listOf(':', '*', '?', '"', '<', '>', '|')) '_' else ch }.joinToString("")
                .take(120)
                .ifBlank { "download-${System.currentTimeMillis()}" }
            val typeLabel = mimeType?.takeIf { it.isNotBlank() } ?: "نوع الملف غير معروف"
            AlertDialog.Builder(this)
                .setTitle("تأكيد التنزيل")
                .setMessage("الملف: $suggestedName\nالنوع: $typeLabel\nالمصدر: ${downloadUri.host}\n\nلا تفتح الملفات التي لا تثق بمصدرها.")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("تنزيل") { _, _ ->
                    try {
                        val request = DownloadManager.Request(downloadUri)
                            .setTitle(suggestedName)
                            .setDescription("تنزيل بواسطة متصفح غدير")
                            .setMimeType(mimeType)
                            .addRequestHeader("User-Agent", userAgent)
                            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, suggestedName)
                        (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                        Toast.makeText(this, "بدأ التنزيل", Toast.LENGTH_SHORT).show()
                    } catch (_: Exception) {
                        Toast.makeText(this, "تعذّر بدء التنزيل", Toast.LENGTH_SHORT).show()
                    }
                }
                .show()
        })
        tabs.add(BrowserTab(web))
        active = tabs.lastIndex
        pageHost.addView(web, FrameLayout.LayoutParams(-1, -1))
        showActive()
        web.loadUrl(url)
    }

    private fun showActive() {
        tabs.forEachIndexed { index, tab -> tab.web.visibility = if (index == active) View.VISIBLE else View.GONE }
        current()?.let {
            address.setText(it.url)
            tabButton.text = "تبويبات ${tabs.size}"
        }
    }

    private fun navigate(input: String) {
        val value = input.trim()
        if (value.isEmpty()) return
        val target = when {
            value.startsWith("https://", ignoreCase = true) -> value
            value.startsWith("http://", ignoreCase = true) -> {
                Toast.makeText(this, "المتصفح يسمح حالياً باتصالات HTTPS فقط", Toast.LENGTH_LONG).show()
                return
            }
            value.contains(" ") || !value.contains(".") -> "https://www.google.com/search?q=" + Uri.encode(value)
            else -> "https://$value"
        }
        val uri = runCatching { Uri.parse(target) }.getOrNull()
        if (uri?.scheme != "https" || uri.host.isNullOrBlank()) {
            Toast.makeText(this, "عنوان الموقع غير صالح", Toast.LENGTH_SHORT).show()
            return
        }
        current()?.web?.loadUrl(target) ?: addTab(target)
    }

    private fun showTabs() {
        if (tabs.isEmpty()) return
        val names = tabs.mapIndexed { i, tab -> "${i + 1}. ${tab.title}" }.toMutableList()
        names.add("＋ فتح تبويب جديد")
        AlertDialog.Builder(this).setTitle("علامات التبويب")
            .setItems(names.toTypedArray()) { _, which ->
                if (which == tabs.size) addTab(HOME) else { active = which; showActive() }
            }
            .setNegativeButton("إغلاق التبويب الحالي") { _, _ -> closeCurrentTab() }
            .show()
    }

    private fun closeCurrentTab() {
        if (tabs.size <= 1) {
            current()?.web?.loadUrl(HOME)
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
        val labels = items.map { it.substringAfter("|") }.toMutableList()
        labels.add("＋ حفظ الصفحة الحالية")
        AlertDialog.Builder(this).setTitle("المفضلة").setItems(labels.toTypedArray()) { _, which ->
            if (which == items.size) {
                current()?.let { saveUnique(BOOKMARKS, it.url + "|" + it.title); Toast.makeText(this, "تمت الإضافة للمفضلة", Toast.LENGTH_SHORT).show() }
            } else navigate(items[which].substringBefore("|"))
        }.setNegativeButton("إغلاق", null).show()
    }

    private fun showHistory() {
        val items = readList(HISTORY).asReversed()
        if (items.isEmpty()) {
            Toast.makeText(this, "السجل فارغ", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = items.map { it.substringAfter("|") + "\n" + it.substringBefore("|") }.toTypedArray()
        AlertDialog.Builder(this).setTitle("سجل التصفح").setItems(labels) { _, which ->
            navigate(items[which].substringBefore("|"))
        }.setNeutralButton("مسح السجل") { _, _ -> SecureStorage.remove(this, HISTORY) }
            .setNegativeButton("إغلاق", null).show()
    }

    private fun showClearDataDialog() {
        AlertDialog.Builder(this)
            .setTitle("مسح بيانات التصفح")
            .setMessage("سيتم حذف سجل التصفح والمفضلة وملفات تعريف الارتباط وذاكرة المواقع وذاكرة الصفحات المؤقتة من هذا التطبيق. قد يؤدي ذلك إلى تسجيل خروجك من المواقع. لا يمكن التراجع عن العملية.")
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("مسح البيانات") { _, _ -> clearBrowsingData() }
            .show()
    }

    private fun clearBrowsingData() {
        tabs.forEach { tab ->
            tab.web.stopLoading()
            tab.web.clearHistory()
            tab.web.clearCache(true)
            tab.web.clearFormData()
        }
        android.webkit.WebStorage.getInstance().deleteAllData()
        SecureStorage.remove(this, HISTORY)
        SecureStorage.remove(this, BOOKMARKS)
        getSharedPreferences("ghader_browser", MODE_PRIVATE).edit()
            .remove(HISTORY)
            .remove(BOOKMARKS)
            .apply()

        // Wait for cookie removal before navigating, so the home request cannot reuse old cookies.
        CookieManager.getInstance().removeAllCookies {
            CookieManager.getInstance().flush()
            current()?.let {
                it.url = HOME
                it.title = "الصفحة الرئيسية"
                it.web.loadUrl(HOME)
            }
            Toast.makeText(this, "اكتمل طلب مسح بيانات التصفح", Toast.LENGTH_LONG).show()
        }
    }

    private fun saveHistory(url: String, title: String) {
        if (url.isBlank() || url == "about:blank") return
        saveUnique(HISTORY, "$url|$title", limit = 100)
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

    @Deprecated("Deprecated in Android")
    override fun onBackPressed() {
        val web = current()?.web
        if (web?.canGoBack() == true) web.goBack() else if (tabs.size > 1) closeCurrentTab() else super.onBackPressed()
    }

    override fun onDestroy() {
        tabs.forEach { it.web.stopLoading(); it.web.destroy() }
        tabs.clear()
        super.onDestroy()
    }
}
