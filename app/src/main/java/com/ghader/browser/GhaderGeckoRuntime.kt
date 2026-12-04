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
}
