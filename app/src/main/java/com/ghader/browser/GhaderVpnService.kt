package com.ghader.browser

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.pm.PackageManager
import android.net.IpPrefix
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import hev.htproxy.TProxyService
import java.io.File
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Per-app VPN tunnel backed by the pinned Hev SOCKS5 engine.
 *
 * Only this Ghader Browser package is admitted to the TUN. Other installed
 * applications retain their normal Android network route. The numeric SOCKS5
 * endpoint is excluded from the TUN to prevent upstream recursion. This is
 * browser-app isolation, not a device-wide VPN.
 */
class GhaderVpnService : VpnService() {
    companion object {
        const val ACTION_START = "com.ghader.browser.vpn.START"
        const val ACTION_STOP = "com.ghader.browser.vpn.STOP"
        private const val CHANNEL_ID = "ghader_vpn"
        private const val NOTIFICATION_ID = 7401
        @Volatile var isActive: Boolean = false
            private set
        @Volatile var isStarting: Boolean = false
            private set
    }

    private var tunInterface: ParcelFileDescriptor? = null
    private var configFile: File? = null
    private var nativeStarted = false
    // Serialize TUN/native-engine ownership across startup, revocation and teardown.
    private val tunnelLock = Any()
    private val healthHandler = Handler(Looper.getMainLooper())
    private val healthCheck: Runnable = object : Runnable {
        override fun run() = synchronized(tunnelLock) {
            if (tunInterface == null || stopRequested) return@synchronized
            val engineAlive = nativeStarted && runCatching { TProxyService.TProxyIsRunning() }.getOrDefault(false)
            isActive = engineAlive
            val preferences = getSharedPreferences("ghader_browser_settings", MODE_PRIVATE)
            if (engineAlive) {
                preferences.edit().putBoolean("vpn_tunnel_active", true).remove("vpn_tunnel_error").apply()
                updateNotification("نفق SOCKS5 للمتصفح فقط — IPv4 وIPv6")
            } else {
                preferences.edit().putBoolean("vpn_tunnel_active", false)
                    .putString("vpn_tunnel_error", "توقف محرك النفق؛ أبقينا واجهة VPN قائمة لحجب المرور بدلاً من التحويل المباشر")
                    .apply()
                updateNotification("توقف المحرك — مرور المتصفح محجوب داخل النفق")
            }
            healthHandler.postDelayed(this, 1_000)
        }
    }
    @Volatile private var startInProgress = false
    @Volatile private var stopRequested = false

    override fun onCreate() {
        super.onCreate()
        clearStaleConfigFiles()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRequested = true
            if (!startInProgress) {
                stopTunnel()
                stopSelf()
            }
            return START_NOT_STICKY
        }
        if (tunInterface != null || startInProgress) return START_STICKY

        stopRequested = false
        startInProgress = true
        isStarting = true
        try {
            // Foreground promotion can throw (for example, if Android rejects the
            // foreground-service type). Keep it inside the guarded startup path so
            // the global startup flags can never remain stuck true.
            startForegroundCompat("جارٍ تجهيز نفق SOCKS5")
            Thread({
                try {
                    startTunnel()
                } finally {
                    startInProgress = false
                    isStarting = false
                    if (stopRequested) {
                        stopTunnel()
                        stopSelf()
                    }
                }
            }, "ghader-vpn-start").apply { isDaemon = true; start() }
        } catch (error: Throwable) {
            startInProgress = false
            isStarting = false
            val message = error.message ?: error.javaClass.simpleName
            getSharedPreferences("ghader_browser_settings", MODE_PRIVATE).edit()
                .putBoolean("vpn_tunnel_active", false)
                .putBoolean("vpn_tunnel_present", false)
                .putString("vpn_tunnel_error", message)
                .apply()
            stopTunnel()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startTunnel() = synchronized(tunnelLock) {
        try {
            val profile = ProxyProfiles.active(this)
                ?: throw IllegalStateException("لا يوجد ملف بروكسي نشط")
            require(profile.type == "SOCKS5") { "خدمة VPN تتطلب ملف SOCKS5" }
            require(profile.host.isNotBlank() && profile.port in 1..65535) { "عنوان SOCKS5 أو المنفذ غير صالح" }
            val endpointPrefix = VpnRoutePlanner.endpointPrefix(profile.host)
            val upstreamBypassRoutes = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                VpnRoutePlanner.routesExcluding(profile.host)
            } else emptyList()
            require(profile.username.isBlank() == profile.password.isBlank()) { "بيانات مصادقة SOCKS5 غير مكتملة" }

            // Verify TCP reachability, SOCKS5 auth and remote-domain CONNECT before
            // installing the system route. The probe socket is explicitly protected.
            verifySocks5(profile)
            if (stopRequested) return@synchronized

            val builder = Builder()
                .setSession("Ghader Browser — SOCKS5")
                .setMtu(1500)
                .addAddress("198.18.0.1", 30)
                .addDnsServer("198.18.0.2")
                .addAddress("fc00::1", 126)

            // Strict per-app scope: only Ghader Browser traffic enters this TUN.
            // Android routes every other installed app outside this VPN.
            builder.addAllowedApplication(packageName)

            // Exclude only the numeric SOCKS server IP so the upstream socket can
            // reach its endpoint without recursively entering this tunnel.
            // Android 13+ supports a native exclusion prefix; Android 10-12 use
            // the equivalent disjoint CIDR cover.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                builder.addRoute("0.0.0.0", 0)
                    .addRoute("::", 0)
                builder.excludeRoute(IpPrefix(endpointPrefix.address, endpointPrefix.prefixLength))
            } else {
                upstreamBypassRoutes.forEach { route ->
                    builder.addRoute(route.address, route.prefixLength)
                }
            }

            val established = builder.establish()
                ?: throw IllegalStateException("رفض Android إنشاء واجهة VPN؛ تحقق من إذن VPN")
            if (stopRequested) {
                established.close()
                return
            }
            tunInterface = established
            getSharedPreferences("ghader_browser_settings", MODE_PRIVATE).edit()
                .putBoolean("vpn_tunnel_present", true)
                .apply()

            // The native engine needs a YAML file containing proxy credentials.
            // Keep it in the app-private cache, restrict permissions to this UID,
            // and remove stale copies on service creation and every stop/failure.
            val config = File(cacheDir, "ghader-hev-socks5.yml")
            if (config.exists() && !config.delete()) {
                throw IllegalStateException("تعذّر تنظيف إعداد VPN قديم")
            }
            if (!config.createNewFile()) {
                throw IllegalStateException("تعذّر إنشاء إعداد VPN المؤقت")
            }
            configFile = config
            check(config.setReadable(false, false) && config.setWritable(false, false) &&
                config.setReadable(true, true) && config.setWritable(true, true)) {
                "تعذّر تقييد صلاحيات ملف إعداد VPN"
            }
            FileOutputStream(config).bufferedWriter(Charsets.UTF_8).use {
                it.write(buildConfig(profile))
            }

            if (stopRequested) throw IllegalStateException("تم طلب إيقاف VPN")
            val started = TProxyService.TProxyStartService(config.absolutePath, tunInterface!!.fd)
            if (!started) throw IllegalStateException("محرك Hev لم يبدأ نفق SOCKS5")
            nativeStarted = true
            // Revocation/stop may arrive while the native engine is starting.
            // stopRequested is volatile; the lock keeps teardown waiting until
            // this startup path observes the request and releases the TUN safely.
            if (stopRequested) throw IllegalStateException("تم طلب إيقاف VPN أثناء بدء المحرك")

            isActive = true
            getSharedPreferences("ghader_browser_settings", MODE_PRIVATE).edit()
                .putBoolean("vpn_tunnel_active", true)
                .remove("vpn_tunnel_error")
                .apply()
            updateNotification("نفق SOCKS5 للمتصفح فقط — IPv4 وIPv6")
            healthHandler.removeCallbacks(healthCheck)
            healthHandler.postDelayed(healthCheck, 1_000)
        } catch (error: Throwable) {
            val message = error.message ?: error.javaClass.simpleName
            val preferences = getSharedPreferences("ghader_browser_settings", MODE_PRIVATE)
            if (stopRequested) {
                preferences.edit()
                    .putBoolean("vpn_tunnel_active", false)
                    .putString("vpn_tunnel_error", message)
                    .apply()
                stopTunnel()
                stopSelf()
            } else if (tunInterface != null) {
                // Once Android has installed the TUN routes, never close the
                // interface just because the native engine failed to start.
                // Keeping the interface alive drops routed packets instead of
                // silently returning device traffic to the underlying network.
                isActive = false
                preferences.edit()
                    .putBoolean("vpn_tunnel_present", true)
                    .putBoolean("vpn_tunnel_active", false)
                    .putString("vpn_tunnel_error", message)
                    .apply()
                updateNotification("تعذّر تشغيل محرك SOCKS5 — مرور المتصفح محجوب داخل النفق")
                healthHandler.removeCallbacks(healthCheck)
                healthHandler.postDelayed(healthCheck, 1_000)
            } else {
                preferences.edit()
                    .putBoolean("vpn_tunnel_active", false)
                    .putBoolean("vpn_tunnel_present", false)
                    .putString("vpn_tunnel_error", message)
                    .apply()
                stopTunnel()
                stopSelf()
            }
        }
    }

    private fun clearStaleConfigFiles() {
        listOf(
            File(cacheDir, "ghader-hev-socks5.yml"),
            File(filesDir, "ghader-hev-socks5.yml")
        ).forEach { stale ->
            if (stale.exists()) runCatching { stale.delete() }
        }
    }

    private fun verifySocks5(profile: ProxyProfile) {
        val socket = Socket()
        try {
            if (!protect(socket)) {
                throw IllegalStateException("تعذّر استثناء اتصال SOCKS5 من نفق VPN")
            }
            socket.connect(InetSocketAddress(profile.host, profile.port), 8_000)
            socket.soTimeout = 8_000
            Socks5Protocol.connect(
                socket.getInputStream(), socket.getOutputStream(),
                "example.com", 443, profile.username, profile.password
            )
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun buildConfig(profile: ProxyProfile): String {
        fun yaml(value: String): String = "'" + value.replace("'", "''") + "'"
        return buildString {
            append("misc:\n  log-level: warn\n  connect-timeout: 10000\n")
            append("tunnel:\n  mtu: 1500\n  ipv4: 198.18.0.1\n  ipv6: 'fc00::1'\n  icmp: 'reply'\n")
            append("socks5:\n")
            append("  address: ${yaml(profile.host)}\n")
            append("  port: ${profile.port}\n")
            append("  udp: 'udp'\n")
            if (profile.username.isNotBlank()) {
                append("  username: ${yaml(profile.username)}\n")
                append("  password: ${yaml(profile.password)}\n")
            }
            append("mapdns:\n  address: 198.18.0.2\n  port: 53\n")
            append("  network: 100.64.0.0\n  netmask: 255.192.0.0\n  cache-size: 10000\n")
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Ghader VPN", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(message: String): Notification {
        val openApp = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this, 0, openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("Ghader Browser VPN")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
    }

    private fun startForegroundCompat(message: String) {
        val notification = buildNotification(message)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    private fun updateNotification(message: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun stopTunnel() {
        // Publish the stop request before waiting for startup to leave the lock.
        stopRequested = true
        synchronized(tunnelLock) {
        healthHandler.removeCallbacks(healthCheck)
        if (nativeStarted || runCatching { TProxyService.TProxyIsRunning() }.getOrDefault(false)) {
            runCatching { TProxyService.TProxyStopService() }
        }
        nativeStarted = false
        runCatching { tunInterface?.close() }
        tunInterface = null
        // Remove the temporary plaintext config (which contains SOCKS credentials)
        // after the native engine has been stopped and its TUN descriptor closed.
        runCatching { configFile?.delete() }
        runCatching { File(filesDir, "ghader-hev-socks5.yml").delete() }
        configFile = null
        isActive = false
        getSharedPreferences("ghader_browser_settings", MODE_PRIVATE).edit()
            .putBoolean("vpn_tunnel_active", false)
            .putBoolean("vpn_tunnel_present", false)
            .apply()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        }
    }

    override fun onRevoke() {
        stopTunnel()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopTunnel()
        super.onDestroy()
    }
}
