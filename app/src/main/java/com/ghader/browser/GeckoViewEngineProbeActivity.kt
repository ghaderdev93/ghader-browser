package com.ghader.browser

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension

/**
 * Isolated GeckoView and built-in WebExtension proxy integration probe.
 * The launcher remains unchanged until proxy and isolation tests pass.
 */
class GeckoViewEngineProbeActivity : Activity() {
    companion object {
        private const val EXTENSION_URI = "resource://android/assets/ghader_proxy/"
        private const val EXTENSION_ID = "ghader-proxy@ghader.local"
        private const val NATIVE_APP = "ghader"
        private const val HOME = "https://www.google.com"
    }

    private var runtime: GeckoRuntime? = null
    private var session: GeckoSession? = null
    private var extension: WebExtension? = null
    private var nativePort: WebExtension.Port? = null
    private lateinit var address: EditText
    private lateinit var status: TextView
    private lateinit var geckoView: GeckoView
    private var pendingLoad = false
    private var requestedMode = "required"

    private val messageDelegate = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            if (port.name != NATIVE_APP ||
                port.sender.webExtension.id != EXTENSION_ID ||
                port.sender.environmentType != WebExtension.MessageSender.ENV_TYPE_EXTENSION
            ) {
                port.disconnect()
                return
            }

            nativePort = port
            port.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, port: WebExtension.Port) {
                    if (message !is JSONObject) return
                    when (message.optString("type")) {
                        "ready" -> configureFromSavedProfile(port)
                        "configured" -> {
                            val accepted = message.optBoolean("accepted", false)
                            val mode = message.optString("mode", "required")
                            runOnUiThread {
                                status.text = when {
                                    !accepted && mode == "required" ->
                                        "الحماية مغلقة: لا يوجد ملف SOCKS5 صالح"
                                    mode == "proxy" -> "وضع SOCKS5 مفعل — DNS عبر البروكسي"
                                    mode == "direct" -> "وضع التصفح العادي — بدون بروكسي"
                                    else -> "اتصال محجوب حتى إعداد بروكسي صالح"
                                }
                                if (pendingLoad) {
                                    pendingLoad = false
                                    if (accepted) {
                                        loadAddress()
                                    } else {
                                        // Never navigate after a rejected proxy configuration.
                                        // Keep the session idle while the extension remains fail-closed.
                                        session?.stop()
                                        status.text = "تم رفض إعداد الاتصال — التصفح محجوب"
                                    }
                                }
                            }
                        }
                    }
                }

                override fun onDisconnect(port: WebExtension.Port) {
                    if (nativePort === port) nativePort = null
                    runOnUiThread {
                        status.text = "انقطع جسر الحماية — تم الرجوع إلى الحجب"
                    }
                }
            })
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 12)
        }
        root.addView(TextView(this).apply {
            text = "GHADER • GECKOVIEW PROXY TEST"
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
                    actionId == EditorInfo.IME_ACTION_DONE
                ) {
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
            text = "اختبار SOCKS5"
            setOnClickListener { requestProxyMode() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(Button(this).apply {
            text = "عادي"
            setOnClickListener { requestDirectMode() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(Button(this).apply {
            text = "اذهب"
            setOnClickListener { loadAddress() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(actions)

        status = TextView(this).apply {
            text = "تهيئة محرك GeckoView وجسر البروكسي..."
            textSize = 12f
            setPadding(0, 12, 0, 12)
        }
        root.addView(status)

        geckoView = GeckoView(this)
        root.addView(geckoView, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        try {
            val engine = GeckoRuntime.create(this)
            runtime = engine
            engine.webExtensionController
                .ensureBuiltIn(EXTENSION_URI, EXTENSION_ID)
                .accept(
                    { installed ->
                        if (installed == null) {
                            runOnUiThread {
                                status.text = "فشل تحميل إضافة البروكسي: لم يتم إرجاع إضافة"
                            }
                            return@accept
                        }
                        extension = installed
                        installed.setMessageDelegate(messageDelegate, NATIVE_APP)
                        val browserSession = GeckoSession()
                        browserSession.open(engine)
                        geckoView.setSession(browserSession)
                        session = browserSession
                        runOnUiThread {
                            status.text = "الإضافة المدمجة جاهزة — التصفح محجوب لحين اختيار وضع"
                        }
                    },
                    { error ->
                        runOnUiThread {
                            status.text = "فشل تحميل إضافة البروكسي: ${error?.javaClass?.simpleName ?: "Unknown"}"
                            Toast.makeText(
                                this,
                                "تعذر تشغيل حماية البروكسي",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                )
        } catch (error: Exception) {
            status.text = "GeckoView startup failed: ${error.javaClass.simpleName}"
        }
    }

    private fun configureFromSavedProfile(port: WebExtension.Port) {
        val saved = ProxyProfiles.active(this)
        val message = JSONObject().put("type", "configure")
        if (saved != null && saved.type == "SOCKS5" &&
            saved.host.isNotBlank() && saved.port in 1..65535 &&
            saved.username.isBlank() == saved.password.isBlank()
        ) {
            requestedMode = "proxy"
            val profile = JSONObject()
                .put("host", saved.host)
                .put("port", saved.port)
                .put("username", saved.username)
                .put("password", saved.password)
            message.put("mode", "proxy").put("profile", profile)
        } else {
            requestedMode = "required"
            message.put("mode", "required")
        }
        port.postMessage(message)
    }

    private fun requestProxyMode() {
        val saved = ProxyProfiles.active(this)
        if (saved == null || saved.type != "SOCKS5") {
            status.text = "لا يوجد ملف SOCKS5 نشط — بقي الاتصال محجوباً"
            return
        }
        val port = nativePort
        if (port == null) {
            status.text = "جسر البروكسي غير جاهز — بقي الاتصال محجوباً"
            return
        }
        requestedMode = "proxy"
        pendingLoad = true
        configureFromSavedProfile(port)
        status.text = "جارٍ تفعيل SOCKS5 مع DNS عن بُعد..."
    }

    private fun requestDirectMode() {
        val port = nativePort
        if (port == null) {
            status.text = "جسر البروكسي غير جاهز"
            return
        }
        requestedMode = "direct"
        pendingLoad = true
        port.postMessage(JSONObject().put("type", "configure").put("mode", "direct"))
        status.text = "جارٍ تفعيل التصفح العادي..."
    }

    private fun loadAddress() {
        val raw = address.text.toString().trim()
        if (raw.isEmpty()) return
        val target = when {
            raw.startsWith("https://", true) -> raw
            raw.startsWith("http://", true) -> {
                pendingLoad = false
                status.text = "تم حظر HTTP غير المشفر — استخدم HTTPS"
                return
            }
            raw.contains(' ') || !raw.contains('.') ->
                "https://www.google.com/search?q=" + android.net.Uri.encode(raw)
            else -> "https://$raw"
        }
        val parsed = runCatching { android.net.Uri.parse(target) }.getOrNull()
        if (parsed?.scheme != "https" || parsed.host.isNullOrBlank()) {
            pendingLoad = false
            status.text = "عنوان HTTPS غير صالح — لم يتم فتح الموقع"
            return
        }
        if (nativePort == null) {
            pendingLoad = true
            status.text = "بانتظار تهيئة جسر البروكسي؛ لا يوجد اتصال مباشر تلقائي"
            return
        }
        session?.loadUri(parsed)
    }

    override fun onDestroy() {
        nativePort?.disconnect()
        nativePort = null
        session?.close()
        session = null
        extension?.setMessageDelegate(null, NATIVE_APP)
        extension = null
        runtime = null
        super.onDestroy()
    }
}
