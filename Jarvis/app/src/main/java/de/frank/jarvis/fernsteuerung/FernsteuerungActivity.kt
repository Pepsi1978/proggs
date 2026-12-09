package de.frank.jarvis.fernsteuerung

import android.os.Bundle
import android.view.Surface
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject
import java.io.File

/**
 * Mac- oder Windows-Bildschirm live auf dem Handy bedienen (Gegenstück: Jarvis/werkzeuge/mac-fernsteuerung bzw.
 * windows-fernsteuerung). Ziel kommt als Extra [EXTRA_ZIEL], ohne Extra der Mac. Verbindet über den Tunnel zur Adresse
 * des Rechners; der Token (für beide derselbe) liegt in files/fernsteuerung-token.txt (kommt per adb aus ~/SK).
 */
class FernsteuerungActivity : ComponentActivity() {
    private var verbindung: FernVerbindung? = null
    private var dekoder: VideoDekoder? = null
    private var surface: Surface? = null
    private var macW = 0
    private var macH = 0
    private lateinit var ansicht: FernAnsicht
    private val ziel by lazy { Fernziel.aus(intent.getStringExtra(EXTRA_ZIEL)) }

    private var status by mutableStateOf("")
    private var gesperrt by mutableStateOf(false)
    private var tastaturAn by mutableStateOf(false)
    private var feldAmRechner = false
    private var leisteAn by mutableStateOf(false)
    private var getrennt by mutableStateOf(false)
    private var meldung by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Vollbild: Statusleiste aus (per Wischen von oben kurz holbar), Bild auch neben der Kamera-Aussparung.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars())
        }
        setTitle(ziel.titel)
        ansicht = FernAnsicht(this) { verbindung?.eingabe(it) }
        ansicht.surfaceBereit = { s ->
            // Erst den Dekoder lösen, dann die alte Surface freigeben.
            dekoder?.stop(); dekoder = null
            surface?.takeIf { it != s }?.release()
            surface = s
            if (s != null) dekoderNeu()
        }
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Oberflaeche() } }
    }

    override fun onStart() { super.onStart(); verbinden() }
    // Solange Frank diesen Rechner vor sich hat, sagt Jarvis dessen Bestätigungsdialoge nicht an (RechnerDialoge).
    override fun onResume() { super.onResume(); RechnerDialoge.fernwartungVorn = ziel }
    override fun onPause() { if (RechnerDialoge.fernwartungVorn == ziel) RechnerDialoge.fernwartungVorn = null; super.onPause() }
    // Wer das Fenster verlässt, findet es beim Zurückkehren ohne Tastatur wieder.
    override fun onStop() { super.onStop(); tastaturZu(); trennen() }

    private fun token(): String = runCatching { File(filesDir, "fernsteuerung-token.txt").readText().trim() }.getOrDefault("")

    private fun verbinden() {
        trennen()
        val t = token()
        if (t.isEmpty()) { status = "Kein Zugang eingerichtet (fernsteuerung-token.txt fehlt)."; getrennt = true; return }
        getrennt = false
        status = "Verbinde mit ${ziel.dativ} …"
        verbindung = FernVerbindung(
            ziel.adresse, PORT, t,
            beiInfo = { w, h, ok ->
                runOnUiThread {
                    RechnerStatus.aktiv(ziel)
                    status = if (ok) "" else "${ziel.nominativ} liefert gerade kein Bild (Bildschirmaufnahme gescheitert). Er versucht es erneut …"
                    if (ok && (w != macW || h != macH || dekoder == null)) { macW = w; macH = h; ansicht.macGroesse(w, h); dekoderNeu() }
                    else if (ok) verbindung?.eingabe(JSONObject().put("t", "schluesselbild"))
                }
            },
            beiBild = { dekoder?.bild(it) },
            beiZustand = { j -> runOnUiThread { zustand(j) } },
            beiEnde = { grund, verbunden ->
                runOnUiThread {
                    RechnerStatus.verloren(ziel, sofort = !verbunden, grund = if (verbunden) "getrennt: $grund" else "kein Verbindungsaufbau: $grund")
                    // Kam gar keine Verbindung zustande, ist der Rechner im Tunnel nicht da; das sagen statt nur der Socket-Meldung.
                    status = if (!verbunden)
                        "${ziel.nominativ} ist für die Fernwartung nicht erreichbar (aus, im Ruhezustand oder Tunnel getrennt)."
                    else "Verbindung getrennt: $grund"
                    getrennt = true; gesperrt = false
                }
            },
            beiMeldung = { text -> runOnUiThread { meldung = if (meldung.isEmpty() || meldung.endsWith("…")) text else "$meldung\n$text" } },
        ).also { it.start() }
    }

    private fun trennen() {
        verbindung?.stop(); verbindung = null
        // Alte Fensterlage gilt nach dem Trennen nicht mehr; der Mac schickt sie mit dem ersten Zustand neu.
        if (::ansicht.isInitialized) { ansicht.fensterSetzen(null); ansicht.schwungAus() }
        dekoder?.stop(); dekoder = null
    }

    private fun dekoderNeu() {
        dekoder?.stop(); dekoder = null
        val s = surface ?: return
        if (macW == 0) return
        dekoder = VideoDekoder(s, macW, macH) { verbindung?.eingabe(JSONObject().put("t", "schluesselbild")) }.also { it.start() }
        verbindung?.eingabe(JSONObject().put("t", "schluesselbild"))
    }

    private fun zustand(j: JSONObject) {
        gesperrt = j.optBoolean("gesperrt")
        // Der Fokus auf dem Mac öffnet die Tastatur nicht mehr, er setzt nur die Eingabe zurück (Eingabeart, alter Entwurf).
        ansicht.geheim = j.optBoolean("geheim")
        // Fensterliste (nur der Mac schickt sie): erkennt Terminalfenster für Wisch-Scrollen und Markieren.
        if (j.has("fenster")) ansicht.fensterSetzen(j.optJSONArray("fenster"))
        val feld = j.optBoolean("tastatur")
        if (feld != feldAmRechner) { feldAmRechner = feld; ansicht.eingabeNeu() }
    }

    private fun tastaturZu() { tastaturAn = false; ansicht.tastaturZeigen(false) }

    private fun tastaturUmschalten() { tastaturAn = !tastaturAn; ansicht.tastaturZeigen(tastaturAn) }

    private fun taste(k: String, vararg m: String) =
        verbindung?.eingabe(JSONObject().put("t", "taste").put("k", k).put("m", org.json.JSONArray(m.toList())))

    @Composable
    private fun Oberflaeche() {
        // Knopfzustand folgt der echten Tastatur (auch wenn sie per Zurück-Geste geschlossen wurde).
        val imeSichtbar = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
        androidx.compose.runtime.LaunchedEffect(imeSichtbar) { tastaturAn = imeSichtbar }
        // Sperre beginnt oder endet (auch durch Trennung): Der Knopf bzw. das Passwortfeld verschwindet, die Tastatur geht mit.
        androidx.compose.runtime.LaunchedEffect(gesperrt) { tastaturZu() }
        // Außerhalb der Leiste, damit die Scroll-Position beim Aus- und Einblenden erhalten bleibt.
        val leisteScroll = rememberScrollState()
        // Oben kein Abstand: der Bereich der ausgeblendeten Statusleiste gehört dem Bild.
        val ohneOben = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
        Box(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(ohneOben).imePadding()) {
            Column(Modifier.fillMaxSize()) {
                AndroidView({ ansicht }, Modifier.weight(1f).fillMaxWidth())
                if (leisteAn) Leiste(leisteScroll)
            }
            if (status.isNotEmpty() && !gesperrt) {
                Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(status, color = Color.White, fontSize = 16.sp)
                    if (getrennt) Button(onClick = { verbinden() }, Modifier.padding(top = 12.dp)) { Text("Neu verbinden") }
                }
            }
            if (gesperrt) { if (ziel.istWindows) WindowsGesperrt(Modifier.align(Alignment.Center)) else Entsperren(Modifier.align(Alignment.Center)) }
            // Tastatur-Knopf unten rechts in Daumennähe, darunter der Leisten-Knopf, beide über der Leiste.
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = if (leisteAn) LEISTE_HOEHE + 12.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!gesperrt) RundKnopf(Icons.Rounded.Keyboard, tastaturAn, "Tastatur ein- oder ausblenden", 26.dp) { tastaturUmschalten() }
                // Bleibt immer sichtbar, damit die ausgeblendete Leiste (mit „Ende“) erreichbar bleibt.
                RundKnopf(
                    if (leisteAn) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                    leisteAn, "Untere Leiste ein- oder ausblenden", 30.dp,
                ) { leisteAn = !leisteAn }
            }
        }
    }

    @Composable
    private fun RundKnopf(icon: ImageVector, aktiv: Boolean, beschreibung: String, iconGroesse: androidx.compose.ui.unit.Dp, aktion: () -> Unit) {
        Box(
            Modifier.size(56.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(if (aktiv) Color(0xFF3B6FE0) else Color(0xCC2A2E37))
                .clickable(onClick = aktion)
                .semantics { contentDescription = beschreibung },
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(iconGroesse)) }
    }

    @Composable
    private fun Leiste(scroll: androidx.compose.foundation.ScrollState) {
        Row(
            Modifier.fillMaxWidth().height(LEISTE_HOEHE).background(Color(0xFF15171C)).horizontalScroll(scroll).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Knopf(icon = Icons.Rounded.Close, text = "Ende") { finish() }
            // Wie der seitliche Knopf nicht bei Sperre: Er zöge den Fokus aus dem Passwortfeld.
            if (!gesperrt) Knopf(icon = Icons.Rounded.Keyboard, text = "Tastatur", aktiv = tastaturAn) { tastaturUmschalten() }
            Knopf(text = "Esc") { taste("esc") }
            Knopf(text = "Tab") { taste("tab") }
            Knopf(text = "⌫") { taste("zurueck") }
            Knopf(text = "Enter") { taste("enter") }
            if (ziel.istWindows) {
                Knopf(text = "Start ⊞") { taste("win") }
                Knopf(text = "App-Wechsel") { taste("tab", "alt") }
                Knopf(text = "Tab zu Strg+W") { taste("w", "ctrl") }
                Knopf(text = "Fenster zu Alt+F4") { taste("f4", "alt") }
            } else {
                Knopf(text = "Suche ⌘␣") { taste("leer", "cmd") }
                Knopf(text = "App-Wechsel") { taste("tab", "cmd") }
                Knopf(text = "Fenster zu ⌘W") { taste("w", "cmd") }
                Knopf(text = "Beenden ⌘Q") { taste("q", "cmd") }
            }
            Knopf(text = "↑") { taste("hoch") }
            Knopf(text = "↓") { taste("runter") }
            Knopf(text = "←") { taste("links") }
            Knopf(text = "→") { taste("rechts") }
        }
    }

    @Composable
    private fun Knopf(text: String, icon: ImageVector? = null, aktiv: Boolean = false, aktion: () -> Unit) {
        Row(
            Modifier.clip(RoundedCornerShape(10.dp)).background(if (aktiv) Color(0xFF3B6FE0) else Color(0xFF2A2E37))
                .clickable(onClick = aktion).padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp).padding(end = 2.dp))
            Text(text, color = Color.White, fontSize = 14.sp)
        }
    }

    /** Gesperrter Mac liefert kein Bild: Passwort hier eingeben, der Mac tippt es auf dem Sperrbildschirm ein. */
    @Composable
    private fun Entsperren(modifier: Modifier) {
        var passwort by remember { mutableStateOf("") }
        var sperreAus by remember { mutableStateOf(true) }
        val los = {
            verbindung?.eingabe(JSONObject().put("t", "entsperren").put("s", passwort).put("sperreAus", sperreAus))
            passwort = ""
            meldung = "Wird am Mac eingetippt …"
        }
        Column(
            modifier.widthIn(max = 420.dp).padding(24.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF1E222A)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Der Mac ist gesperrt", color = Color.White, fontSize = 18.sp)
            Text("Im gesperrten Zustand zeigt macOS kein Bild. Jarvis tippt dein Passwort am Mac ein; bei zugeklapptem Deckel lässt macOS das aber oft nicht zu. Dann den Mac einmal am Gerät entsperren, danach hält Jarvis ihn wach.",
                color = Color(0xFFB8BEC9), fontSize = 14.sp)
            OutlinedTextField(
                passwort, { passwort = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Mac-Passwort") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { los() }),
            )
            Row(Modifier.fillMaxWidth().clickable { sperreAus = !sperreAus }, verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Checkbox(sperreAus, { sperreAus = it })
                Text("Mac danach nicht mehr von selbst sperren", color = Color.White, fontSize = 14.sp)
            }
            Button(onClick = los, Modifier.fillMaxWidth(), enabled = passwort.isNotEmpty()) { Text("Entsperren") }
            if (meldung.isNotEmpty()) Text(meldung, color = Color(0xFFFFD27A), fontSize = 14.sp)
        }
    }

    /** Windows lässt den Sperrbildschirm aus der Benutzersitzung heraus weder aufnehmen noch bedienen. */
    @Composable
    private fun WindowsGesperrt(modifier: Modifier) {
        Column(
            modifier.widthIn(max = 420.dp).padding(24.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF1E222A)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Windows ist gesperrt", color = Color.White, fontSize = 18.sp)
            Text("Sperrbildschirm und Administrator-Abfragen zeigt Windows aus der Ferne nicht und nimmt dort keine Eingaben an. Den PC einmal am Gerät entsperren; sobald er entsperrt ist, kommt das Bild von selbst zurück.",
                color = Color(0xFFB8BEC9), fontSize = 14.sp)
        }
    }

    companion object {
        const val PORT = 47800
        /** Fernziel.name ("MAC", "WINDOWS" oder "POWER_PC"); fehlt es, verbindet die Fernsteuerung wie bisher mit dem Mac. */
        const val EXTRA_ZIEL = "ziel"
        private val LEISTE_HOEHE = 52.dp
    }
}
