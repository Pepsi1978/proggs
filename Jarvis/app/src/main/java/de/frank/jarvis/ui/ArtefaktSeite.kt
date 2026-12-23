package de.frank.jarvis.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Das Artefakt eines Druckteils in Jarvis: genau die Maß-Seite des CAD Skills, wie sie am Rechner aufgeht (Modell, Maße, Schnitt,
 * „An PrusaSlicer senden“). Sie liegt auf Franks Server; diese Ansicht zeigt nur Seiten von dort, alles andere öffnet der Browser.
 */
class ArtefaktSeite : ComponentActivity() {
    private var web: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val adresse = intent?.dataString?.takeIf { it.startsWith("https://") } ?: run { finish(); return }
        val host = Uri.parse(adresse).host
        val dunkel = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val grund = if (dunkel) Color.rgb(20, 19, 15) else Color.rgb(250, 249, 246)
        val w = WebView(this).apply {
            setBackgroundColor(grund)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (request.url.scheme == "https" && request.url.host == host) return false
                    if (request.url.scheme in listOf("http", "https")) runCatching { startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                    return true
                }
                // Ein sehr großes Modell kann den Zeichenprozess beenden: Ohne dieses true beendete Android ganz Jarvis samt Aufnahme und Gespräch.
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    abbauen()
                    android.widget.Toast.makeText(applicationContext, "Das Modell ist für die Ansicht am Handy zu groß. Öffne das Artefakt am Rechner.", android.widget.Toast.LENGTH_LONG).show()
                    finish()
                    return true
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) view.loadDataWithBaseURL(null, "<meta name=viewport content='width=device-width'><body style='font:17px sans-serif;padding:24px;color:${if (dunkel) "#eee" else "#222"}'>" +
                        "Das Artefakt lässt sich gerade nicht laden. Bitte die Internetverbindung prüfen und noch einmal öffnen.</body>", "text/html", "utf-8", null)
                }
            }
        }
        web = w
        val rahmen = FrameLayout(this).apply { setBackgroundColor(grund); addView(w, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) }
        ViewCompat.setOnApplyWindowInsetsListener(rahmen) { v, i ->
            val r = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(r.left, r.top, r.right, r.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(rahmen)
        onBackPressedDispatcher.addCallback(this) { if (w.canGoBack()) w.goBack() else finish() }
        w.loadUrl(adresse)
    }

    private fun abbauen() {
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
    }

    // Im Hintergrund ruht die Seite (app.js fragt bei document.hidden nicht mehr nach).
    override fun onPause() { web?.onPause(); super.onPause() }
    override fun onResume() { super.onResume(); web?.onResume() }
    override fun onDestroy() { abbauen(); super.onDestroy() }

    companion object {
        fun oeffnen(c: Context, adresse: String): Boolean = runCatching {
            c.startActivity(Intent(c, ArtefaktSeite::class.java).setData(Uri.parse(adresse)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
    }
}
