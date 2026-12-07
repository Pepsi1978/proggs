package de.frank.dmzkarte

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * DMZ-Karte für Android: dieselbe Karten-Oberfläche wie die Windows-App (Assets aus DmzKarte/web),
 * eingebettet in eine WebView. Die Brücke „AndroidHost“ übernimmt Vollbild, Sicherung der Originalkarte,
 * Datei-Auswahl, Export und externe Links.
 */
class MainActivity : ComponentActivity() {

    private lateinit var web: WebView
    private var dateiRueckruf: ValueCallback<Array<Uri>>? = null
    private var exportText: String? = null
    private var startUrl = ""

    companion object {
        // Ein Speicher-Thread für den ganzen Prozess: Sicherungen strikt nacheinander, auch über Aktivitäts-Neustarts
        private val io = Executors.newSingleThreadExecutor()
    }

    private val dateiWahl = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        dateiRueckruf?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        dateiRueckruf = null
    }

    private val exportZiel = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val text = exportText; exportText = null
        if (uri == null) return@registerForActivityResult
        if (text == null) { Toast.makeText(this, "Export abgebrochen – bitte erneut exportieren.", Toast.LENGTH_LONG).show(); return@registerForActivityResult }
        io.execute {
            val ok = runCatching {
                val out = contentResolver.openOutputStream(uri) ?: error("kein Ausgabestrom")
                out.use { it.write(text.toByteArray()) }
            }.isSuccess
            runOnUiThread { Toast.makeText(this, if (ok) "Exportiert." else "Export fehlgeschlagen.", Toast.LENGTH_SHORT).show() }
        }
    }

    private val kartenDatei get() = File(filesDir, "originalkarte.json")

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web = WebView(this)
        web.setBackgroundColor(0xFF0B0F12.toInt())
        // WebView ignoriert eigenes Padding – darum ein Rahmen, der die Ränder freihält
        val rahmen = FrameLayout(this).apply { setBackgroundColor(0xFF0B0F12.toInt()); addView(web, FrameLayout.LayoutParams(-1, -1)) }
        setContentView(rahmen)

        // Ränder für Statusleiste, Navigationsleiste, Kamera-Aussparung und Tastatur (Android 15 zeichnet randlos)
        ViewCompat.setOnApplyWindowInsetsListener(rahmen) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, maxOf(b.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }

        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            textZoom = 100
            setSupportMultipleWindows(false)
        }

        web.webViewClient = object : WebViewClientCompat() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(request.url)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (u.host == "appassets.androidplatform.net") return false
                oeffneExtern(u)
                return true
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                dateiRueckruf?.onReceiveValue(null)
                dateiRueckruf = callback
                // „.json“ ist kein MIME-Typ: für Import eine eigene Auswahl, die auch application/octet-stream zeigt
                val istJson = params.acceptTypes.any { it.startsWith(".") || it.contains("json") }
                val intent = if (istJson) Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream"))
                } else params.createIntent()
                return try {
                    dateiWahl.launch(intent)
                    true
                } catch (e: ActivityNotFoundException) {
                    dateiRueckruf = null
                    false
                }
            }
        }

        web.addJavascriptInterface(Bruecke(), "AndroidHost")

        // Zurück-Taste: zuerst Auswahl, Modus, Schublade oder Vollbild in der Karte schließen
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("(window.__dmzBack ? window.__dmzBack() : false)") { res ->
                    if (res != "true") {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        })

        val v = URLEncoder.encode(BuildConfig.VERSION_NAME, "UTF-8")
        val b = URLEncoder.encode(BuildConfig.VERSION_BUMPED_AT.removeSuffix(" Uhr"), "UTF-8")
        startUrl = "https://appassets.androidplatform.net/assets/index.html?v=$v&b=$b"
        exportText = savedInstanceState?.getString("exportText")
        if (savedInstanceState == null || web.restoreState(savedInstanceState) == null) web.loadUrl(startUrl)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
        exportText?.let { if (it.length < 400_000) outState.putString("exportText", it) }
    }

    override fun onDestroy() {
        web.removeJavascriptInterface("AndroidHost")
        (web.parent as? FrameLayout)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    private fun oeffneExtern(u: Uri) {
        if (u.scheme != "http" && u.scheme != "https") return
        try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: ActivityNotFoundException) { }
    }

    /** Antwort an die Seite: entspricht window.chrome.webview „message“ in der Windows-App. */
    private fun antworte(obj: JSONObject) {
        runOnUiThread { if (!isDestroyed) web.evaluateJavascript("window.__dmzHost && window.__dmzHost(${obj})", null) }
    }

    private fun vollbild(an: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (an) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun sichern(json: String) {
        io.execute {
            runCatching {
                val ziel = kartenDatei
                if (json.isBlank() || json == "null") { ziel.delete(); return@runCatching }
                val tmp = File(filesDir, "originalkarte.json.${System.nanoTime()}.tmp")
                tmp.writeText(json)
                if (!tmp.renameTo(ziel)) { ziel.delete(); tmp.renameTo(ziel) }
            }
        }
    }

    private fun laden() {
        io.execute {
            val text = runCatching { kartenDatei.takeIf { it.exists() }?.readText() }.getOrNull()
            antworte(JSONObject().put("type", "savedImg").put("data", text ?: JSONObject.NULL))
        }
    }

    inner class Bruecke {
        @JavascriptInterface
        fun post(msg: String) {
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                when {
                    msg == "fullscreen:1" -> vollbild(true)
                    msg == "fullscreen:0" -> vollbild(false)
                    msg.startsWith("saveImg:") -> sichern(msg.substring(8))
                    msg == "loadImg" -> laden()
                    msg.startsWith("saveText:") -> {
                        val nl = msg.indexOf('\n')
                        if (nl > 9) { exportText = msg.substring(nl + 1); exportZiel.launch(msg.substring(9, nl)) }
                    }
                    msg.startsWith("openUrl:") -> oeffneExtern(Uri.parse(msg.substring(8)))
                    msg.startsWith("capture:") -> antworte(JSONObject().put("type", "capture")
                        .put("err", "Auf dem Handy nicht verfügbar – bitte „Bild auswählen“ nutzen."))
                }
            }
        }
    }
}
