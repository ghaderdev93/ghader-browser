package com.ghader.browser

import android.content.Context
import org.mozilla.geckoview.GeckoRuntime

/**
 * Process-wide GeckoRuntime owner.
 *
 * GeckoView sessions are created per tab, but GeckoRuntime is shared by the
 * browser process. Keeping creation here prevents Activity recreation or
 * opening the engine probe from creating competing runtimes.
 */
internal object GhaderGeckoRuntime {
    @Volatile
    private var runtime: GeckoRuntime? = null

    fun get(context: Context): GeckoRuntime {
        runtime?.let { return it }
        return synchronized(this) {
            runtime ?: GeckoRuntime.create(context.applicationContext).also {
                runtime = it
            }
        }
    }

    /** Apply browser language and GeckoView's native privacy controls to the live runtime. */
    fun applyBrowserPreferences(context: Context) {
        val activeRuntime = runtime ?: return
        val prefs = context.getSharedPreferences("ghader_browser_settings", Context.MODE_PRIVATE)
        val savedLanguage = prefs.getString("browser_language", "system") ?: "system"
        val locale = when (savedLanguage) {
            "ar" -> "ar"
            "en" -> "en-US"
            else -> java.util.Locale.getDefault().toLanguageTag()
        }
        val fingerprintProtection = prefs.getBoolean("fingerprinting_protection", true)
        val globalPrivacyControl = prefs.getBoolean("gpc_enabled", true)
        val isolateThirdPartyCookies = prefs.getBoolean("third_party_cookies_blocked", true)
        activeRuntime.settings.apply {
            setLocales(arrayOf(locale))
            setFingerprintingProtection(fingerprintProtection)
            setFingerprintingProtectionPrivateBrowsing(true)
            setGlobalPrivacyControl(globalPrivacyControl)
            contentBlocking.setCookieBehavior(
                if (isolateThirdPartyCookies)
                    org.mozilla.geckoview.ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS
                else
                    org.mozilla.geckoview.ContentBlocking.CookieBehavior.ACCEPT_ALL
            )
            contentBlocking.setCookieBehaviorPrivateMode(
                org.mozilla.geckoview.ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS
            )
        }
    }
}
