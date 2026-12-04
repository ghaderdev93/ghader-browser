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
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

/**
 * Isolated GeckoView integration probe.
 *
 * This screen proves that Ghader can embed Mozilla's real Gecko engine as an
 * Android library. It is deliberately not the launcher yet: proxy routing,
 * fail-closed behavior, profile isolation, downloads and the production UI
 * must be ported and tested before the engine replaces the current browser.
 */
class GeckoViewEngineProbeActivity : Activity() {
    private var runtime: GeckoRuntime? = null
    private var session: GeckoSession? = null
    private lateinit var address: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 12)
        }
        val heading = TextView(this).apply {
            text = "GHADER • GECKOVIEW ENGINE TEST"
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
        }
        root.addView(heading)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        address = EditText(this).apply {
            hint = "Enter website address"
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_GO
            setText("https://www.google.com")
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO ||
                    actionId == EditorInfo.IME_ACTION_DONE
                ) {
                    loadAddress()
                    true
                } else {
                    false
                }
            }
        }
        controls.addView(address, LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(Button(this).apply {
            text = "Go"
            setOnClickListener { loadAddress() }
        })
        root.addView(controls)

        val geckoView = GeckoView(this)
        root.addView(geckoView, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        try {
            val engine = GeckoRuntime.create(this)
            val browserSession = GeckoSession()
            browserSession.open(engine)
            geckoView.setSession(browserSession)
            runtime = engine
            session = browserSession
            browserSession.loadUri("https://www.google.com")
        } catch (error: Exception) {
            Toast.makeText(this, "GeckoView startup failed: ${error.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    private fun loadAddress() {
        val raw = address.text.toString().trim()
        if (raw.isEmpty()) return
        val target = when {
            raw.startsWith("https://", true) || raw.startsWith("http://", true) -> raw
            raw.contains(' ') || !raw.contains('.') -> "https://www.google.com/search?q=" +
                android.net.Uri.encode(raw)
            else -> "https://$raw"
        }
        session?.loadUri(target)
    }

    override fun onDestroy() {
        session?.close()
        session = null
        runtime = null
        super.onDestroy()
    }
}
