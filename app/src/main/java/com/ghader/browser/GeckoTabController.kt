package com.ghader.browser

import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoView

/**
 * Owns GeckoSession instances for browser tabs.
 *
 * This controller owns the GeckoView sessions used by MainActivity.
 * It contains no proxy implementation: network traffic remains owned by
 * GhaderVpnService. Features not yet migrated are disclosed in the browser's
 * protection screen and must not be represented as completed.
 */
internal class GeckoTabController(
    private val runtime: GeckoRuntime,
    private val view: GeckoView,
    /** Stable Gecko storage namespace; sessions with the same ID share site data. */
    private val contextId: String = "ghader-default",
    private val privateMode: Boolean = false,
    /** Re-check proxy/VPN readiness for every Gecko navigation, including subframes. */
    private val networkAllowed: () -> Boolean = { true },
    /** Applies the selected GeckoView UA/viewport mode to newly created sessions. */
    private val userAgentModeProvider: () -> String = { "mobile" },
    /** Blocks explicit top-level and subframe navigation to a saved site host. */
    private val siteNavigationAllowed: (String) -> Boolean = { true },
    /** Global and per-site permission policy supplied by the Android host. */
    private val sitePermissionAllowed: (String, String) -> Boolean = { _, _ -> false },
    /** Android runtime permission requests are mediated by the host Activity. */
    private val androidPermissionRequest: (Array<String>, GeckoSession.PermissionDelegate.Callback) -> Unit = { _, callback -> callback.reject() },
    private val trackingProtectionProvider: () -> Boolean = { true },
    private val javaScriptAllowedProvider: () -> Boolean = { true },
) {
    init {
        require(contextId.isNotBlank()) { "Gecko profile context ID must not be blank" }
    }
    internal data class Tab(
        val id: Long,
        val session: GeckoSession,
        var url: String = "about:blank",
        var title: String = "تبويب جديد",
    )

    /** UI owner can observe metadata changes without owning GeckoSession objects. */
    var onTabMetadataChanged: ((Tab) -> Unit)? = null
    var onActiveTabChanged: ((Tab?) -> Unit)? = null
    var onTabLoadProgress: ((Tab, Int) -> Unit)? = null
    var onTabLoadFinished: ((Tab, Boolean) -> Unit)? = null
    var onDownloadBlocked: (() -> Unit)? = null

    private val tabs = linkedMapOf<Long, Tab>()
    private var nextId = 1L
    private var activeId: Long? = null
    private var destroyed = false
    private var hostActive = false

    val allTabs: List<Tab>
        get() = tabs.values.toList()

    val activeTab: Tab?
        get() = activeId?.let(tabs::get)

    fun createTab(initialUrl: String? = null, select: Boolean = true): Tab {
        check(!destroyed) { "GeckoTabController has been destroyed" }
        check(networkAllowed()) { "Browser network is blocked until the required proxy is ready" }
        // Reject invalid initial destinations before allocating/opening a session.
        // This avoids leaving an unmanaged blank tab after a failed first navigation.
        val firstUrl = initialUrl?.trim()
        require(firstUrl.isNullOrEmpty() || GeckoNavigationPolicy.isAllowed(firstUrl)) {
            "Initial tab URL is blocked by Ghader navigation policy"
        }

        // GeckoView's session context partitions cookies and DOM storage while
        // retaining one process-wide runtime. Keep the context stable per profile.
        val settingsBuilder = org.mozilla.geckoview.GeckoSessionSettings.Builder()
            .contextId(contextId)
            .usePrivateMode(privateMode)
        if (userAgentModeProvider() == "desktop") {
            settingsBuilder
                .userAgentMode(org.mozilla.geckoview.GeckoSessionSettings.USER_AGENT_MODE_DESKTOP)
                .viewportMode(org.mozilla.geckoview.GeckoSessionSettings.VIEWPORT_MODE_DESKTOP)
        } else {
            settingsBuilder
                .userAgentMode(org.mozilla.geckoview.GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
                .viewportMode(org.mozilla.geckoview.GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
        }
        settingsBuilder
            .useTrackingProtection(trackingProtectionProvider())
            .allowJavascript(javaScriptAllowedProvider())
        val sessionSettings = settingsBuilder.build()
        val session = GeckoSession(sessionSettings)
        val tab = Tab(id = nextId++, session = session)
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                val owner = tabs.values.firstOrNull { it.session === session } ?: return
                owner.title = title?.takeIf { it.isNotBlank() } ?: "صفحة بدون عنوان"
                onTabMetadataChanged?.invoke(owner)
            }

            override fun onExternalResponse(
                session: GeckoSession,
                response: org.mozilla.geckoview.WebResponse
            ) {
                // Fail closed until a managed download writer is implemented.
                // Never hand this response to Android DownloadManager: that
                // would move the transfer outside Ghader's per-app VPN boundary.
                runCatching { response.body?.close() }
                onDownloadBlocked?.invoke()
            }
        }
        // Expose page-load state without leaking GeckoSession ownership to the UI.
        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                val owner = tabs.values.firstOrNull { it.session === session } ?: return
                owner.url = url
                onTabMetadataChanged?.invoke(owner)
                onTabLoadProgress?.invoke(owner, 0)
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                val owner = tabs.values.firstOrNull { it.session === session } ?: return
                onTabLoadProgress?.invoke(owner, progress.coerceIn(0, 100))
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                val owner = tabs.values.firstOrNull { it.session === session } ?: return
                onTabLoadProgress?.invoke(owner, 100)
                onTabLoadFinished?.invoke(owner, success)
            }
        }
        // Enforce the URL policy before GeckoView commits top-level or
        // subframe navigations, including redirects and page-initiated links.
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny>? {
                return if (networkAllowed() && GeckoNavigationPolicy.isAllowed(request.uri) && siteNavigationAllowed(request.uri)) {
                    null
                } else {
                    GeckoResult.deny()
                }
            }

            override fun onSubframeLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny>? {
                return if (networkAllowed() && GeckoNavigationPolicy.isAllowed(request.uri) && siteNavigationAllowed(request.uri)) {
                    null
                } else {
                    GeckoResult.deny()
                }
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                // Pop-ups must not create unmanaged sessions outside the tab controller.
                return GeckoResult.fromValue(null)
            }
        }
        // Enforce both the app-wide switch and explicit per-site grants.
        // Android runtime permissions are separately mediated by MainActivity.
        session.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onAndroidPermissionsRequest(
                session: GeckoSession,
                permissions: Array<String>?,
                callback: GeckoSession.PermissionDelegate.Callback
            ) {
                if (permissions.isNullOrEmpty()) {
                    callback.reject()
                } else {
                    androidPermissionRequest(permissions, callback)
                }
            }

            override fun onContentPermissionRequest(
                session: GeckoSession,
                permission: GeckoSession.PermissionDelegate.ContentPermission
            ): GeckoResult<Int> {
                val kind = when (permission.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> "location"
                    GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> "notifications"
                    else -> return GeckoResult.fromValue(
                        GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                    )
                }
                val allowed = sitePermissionAllowed(permission.uri, kind)
                return GeckoResult.fromValue(
                    if (allowed) GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                    else GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                )
            }

            override fun onMediaPermissionRequest(
                session: GeckoSession,
                uri: String,
                video: Array<GeckoSession.PermissionDelegate.MediaSource>?,
                audio: Array<GeckoSession.PermissionDelegate.MediaSource>?,
                callback: GeckoSession.PermissionDelegate.MediaCallback
            ) {
                val needsCamera = video != null
                val needsMicrophone = audio != null
                val cameraAllowed = !needsCamera || sitePermissionAllowed(uri, "camera")
                val microphoneAllowed = !needsMicrophone || sitePermissionAllowed(uri, "microphone")
                if (!cameraAllowed || !microphoneAllowed) {
                    callback.reject()
                    return
                }
                val camera = video?.firstOrNull {
                    it.source == GeckoSession.PermissionDelegate.MediaSource.SOURCE_CAMERA
                }
                val microphone = audio?.firstOrNull {
                    it.source == GeckoSession.PermissionDelegate.MediaSource.SOURCE_MICROPHONE
                }
                if ((needsCamera && camera == null) || (needsMicrophone && microphone == null)) {
                    callback.reject()
                } else {
                    callback.grant(camera, microphone)
                }
            }
        }
        session.open(runtime)
        tabs[tab.id] = tab

        if (select || activeId == null) {
            attach(tab)
        }

        if (!firstUrl.isNullOrEmpty()) {
            check(navigate(firstUrl, tab.id)) {
                "Validated initial tab URL could not be loaded"
            }
        }
        onTabMetadataChanged?.invoke(tab)
        return tab
    }

    fun selectTab(id: Long): Boolean {
        check(!destroyed) { "GeckoTabController has been destroyed" }
        if (!networkAllowed()) return false
        val tab = tabs[id] ?: return false
        attach(tab)
        return true
    }

    fun navigate(url: String, tabId: Long? = activeId): Boolean {
        check(!destroyed) { "GeckoTabController has been destroyed" }
        val tab = tabId?.let(tabs::get) ?: return false
        val target = url.trim()
        if (!networkAllowed() || !GeckoNavigationPolicy.isAllowed(target)) return false

        tab.url = target
        onTabMetadataChanged?.invoke(tab)
        tab.session.loadUri(target)
        return true
    }

    fun goBack(): Boolean {
        if (!networkAllowed()) return false
        val tab = activeTab ?: return false
        tab.session.goBack()
        return true
    }

    fun goForward(): Boolean {
        if (!networkAllowed()) return false
        val tab = activeTab ?: return false
        tab.session.goForward()
        return true
    }

    fun reload(): Boolean {
        if (!networkAllowed()) return false
        val tab = activeTab ?: return false
        tab.session.reload()
        return true
    }

    fun stop(): Boolean {
        val tab = activeTab ?: return false
        tab.session.stop()
        return true
    }

    fun closeTab(id: Long): Boolean {
        check(!destroyed) { "GeckoTabController has been destroyed" }
        val tab = tabs.remove(id) ?: return false
        val wasActive = activeId == id

        if (wasActive) {
            view.releaseSession()
            activeId = null
        }
        tab.session.close()

        if (wasActive && tabs.isNotEmpty()) {
            attach(tabs.values.last())
        } else if (wasActive) {
            onActiveTabChanged?.invoke(null)
        }
        return true
    }

    /**
     * Propagate host visibility to every session. Inactive sessions are suspended
     * instead of continuing background work while the browser is not foregrounded.
     */
    fun setHostActive(active: Boolean) {
        if (destroyed) return
        hostActive = active
        tabs.values.forEach { tab ->
            runCatching { tab.session.setActive(hostActive && networkAllowed() && tab.id == activeId) }
        }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true

        tabs.values.forEach { tab -> runCatching { tab.session.setActive(false) } }
        view.releaseSession()
        activeId = null
        tabs.values.forEach { it.session.close() }
        tabs.clear()
        onActiveTabChanged?.invoke(null)
        // Drop Activity/UI closures so a destroyed controller cannot retain its host.
        onTabMetadataChanged = null
        onActiveTabChanged = null
        onTabLoadProgress = null
        onTabLoadFinished = null
        onDownloadBlocked = null
    }

    private fun attach(tab: Tab) {
        if (activeId == tab.id) return
        val previous = activeId?.let(tabs::get)
        if (previous != null && previous.id != tab.id) {
            runCatching { previous.session.setActive(false) }
        }
        view.releaseSession()
        view.setSession(tab.session)
        activeId = tab.id
        runCatching { tab.session.setActive(hostActive && networkAllowed()) }
        onActiveTabChanged?.invoke(tab)
    }
}
