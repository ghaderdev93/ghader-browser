package com.ghader.browser

import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

/**
 * Owns GeckoSession instances for browser tabs.
 *
 * The controller deliberately contains no proxy implementation: all network
 * traffic must continue to use GhaderVpnService when proxy-only mode is active.
 * MainActivity must not switch to this controller until its UI and browser
 * features have been migrated and the complete flow has been tested.
 */
internal class GeckoTabController(
    private val runtime: GeckoRuntime,
    private val view: GeckoView,
) {
    internal data class Tab(
        val id: Long,
        val session: GeckoSession,
        var url: String = "about:blank",
        var title: String = "تبويب جديد",
    )

    private val tabs = linkedMapOf<Long, Tab>()
    private var nextId = 1L
    private var activeId: Long? = null
    private var destroyed = false

    val allTabs: List<Tab>
        get() = tabs.values.toList()

    val activeTab: Tab?
        get() = activeId?.let(tabs::get)

    fun createTab(initialUrl: String? = null, select: Boolean = true): Tab {
        check(!destroyed) { "GeckoTabController has been destroyed" }

        val session = GeckoSession()
        session.open(runtime)

        val tab = Tab(id = nextId++, session = session)
        tabs[tab.id] = tab

        if (select || activeId == null) {
            attach(tab)
        }

        if (!initialUrl.isNullOrBlank()) {
            navigate(initialUrl, tab.id)
        }
        return tab
    }

    fun selectTab(id: Long): Boolean {
        check(!destroyed) { "GeckoTabController has been destroyed" }
        val tab = tabs[id] ?: return false
        attach(tab)
        return true
    }

    fun navigate(url: String, tabId: Long? = activeId): Boolean {
        check(!destroyed) { "GeckoTabController has been destroyed" }
        val tab = tabId?.let(tabs::get) ?: return false
        val target = url.trim()
        if (target.isEmpty()) return false

        tab.url = target
        tab.session.loadUri(target)
        return true
    }

    fun goBack(): Boolean {
        val tab = activeTab ?: return false
        tab.session.goBack()
        return true
    }

    fun goForward(): Boolean {
        val tab = activeTab ?: return false
        tab.session.goForward()
        return true
    }

    fun reload(): Boolean {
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
        }
        return true
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true

        view.releaseSession()
        activeId = null
        tabs.values.forEach { it.session.close() }
        tabs.clear()
    }

    private fun attach(tab: Tab) {
        if (activeId == tab.id) return
        view.releaseSession()
        view.setSession(tab.session)
        activeId = tab.id
    }
}
