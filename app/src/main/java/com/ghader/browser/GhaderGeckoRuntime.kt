package com.ghader.browser

import android.content.Context
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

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
                configureWebNotifications(context.applicationContext, it)
                runtime = it
            }
        }
    }


    private const val NOTIFICATION_CHANNEL = "ghader_web_notifications"
    private val notificationIds = ConcurrentHashMap<String, Int>()
    private val nextNotificationId = AtomicInteger(20_000)

    private fun configureWebNotifications(context: Context, runtime: GeckoRuntime) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    NOTIFICATION_CHANNEL,
                    "إشعارات المواقع",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = "إشعارات المواقع التي سمح بها المستخدم" }
            )
        }
        runtime.setWebNotificationDelegate(object : WebNotificationDelegate {
            override fun onShowNotification(notification: WebNotification) {
                val prefs = context.getSharedPreferences("ghader_browser_settings", Context.MODE_PRIVATE)
                val host = runCatching { Uri.parse(notification.origin).host?.lowercase(java.util.Locale.ROOT) }
                    .getOrNull()?.takeIf { it.isNotBlank() }
                val profileId = ProfileContexts.activeId(context)
                val siteKey = host?.let { "site_permission_${profileId}_notifications_${it}" }
                val globalAllowed = prefs.getBoolean("permission_notifications_enabled", false)
                val siteAllowed = siteKey?.let { prefs.getBoolean(it, false) } == true
                val androidAllowed = Build.VERSION.SDK_INT < 33 ||
                    context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                if (notification.privateBrowsing || !globalAllowed || !siteAllowed || !androidAllowed) {
                    notification.dismiss()
                    return
                }
                val notificationSource = notification.source.orEmpty()
                val notificationKey = notification.tag.ifBlank {
                    notificationSource.ifBlank { "web-notification-${nextNotificationId.getAndIncrement()}" }
                }
                val id = notificationIds.computeIfAbsent(notificationKey) {
                    nextNotificationId.incrementAndGet()
                }
                try {
                    val openIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        data = Uri.parse(notificationSource)
                    }
                    val pending = PendingIntent.getActivity(
                        context, id, openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        Notification.Builder(context, NOTIFICATION_CHANNEL)
                    } else {
                        @Suppress("DEPRECATION")
                        Notification.Builder(context)
                    }
                    val built = builder
                        .setSmallIcon(android.R.drawable.ic_dialog_info)
                        .setContentTitle(notification.title)
                        .setContentText(notification.text)
                        .setContentIntent(pending)
                        .setAutoCancel(true)
                        .setOnlyAlertOnce(true)
                        .setOngoing(notification.requireInteraction)
                        .build()
                    manager.notify(id, built)
                    notification.show()
                } catch (_: SecurityException) {
                    notification.dismiss()
                } catch (_: Exception) {
                    notification.dismiss()
                }
            }

            override fun onCloseNotification(notification: WebNotification) {
                val key = notification.tag.ifBlank { notification.source }
                notificationIds.remove(key)?.let(manager::cancel)
                notification.dismiss()
            }
        })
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
            setAllowInsecureConnections(org.mozilla.geckoview.GeckoRuntimeSettings.HTTPS_ONLY)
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
