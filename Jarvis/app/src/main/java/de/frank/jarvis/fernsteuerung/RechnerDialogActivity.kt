package de.frank.jarvis.fernsteuerung

import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.ui.theme.JarvisTheme
import de.frank.jarvis.ui.theme.LocalFarben
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Vollbild der Rechnerdialoge (auch über dem Sperrbildschirm): je Rechner mit offenen Dialogen eine Karte mit Programm, Grund,
 * Hinweisen zu geschützten Abfragen und den Knöpfen Ja und Nein. Ja verlangt bei gesperrtem Handy erst das Entsperren
 * (Android fragt selbst, Jarvis hebt die Sperre nie auf) und öffnet dann die bestehende Fernwartung zu genau diesem Rechner,
 * wenn er gerade antwortet; sonst sagt es das. Nein schließt nur die Rückfrage und nimmt auch ein Ja zurück, das noch prüft. Sind keine
 * Dialoge mehr offen, schließt das Fenster sich. Falten und Drehen bauen es nicht neu auf (Manifest), sonst ginge ein laufendes Ja verloren.
 */
class RechnerDialogActivity : ComponentActivity() {
    private var verbindet by mutableStateOf<Fernziel?>(null)
    private var start: Job? = null
    /** Nach einem Neustart von Jarvis ist der Stand leer: erst vom Relay holen, dann entscheiden, ob noch etwas offen ist. */
    private var geladen by mutableStateOf(RechnerDialoge.lage.value.isNotEmpty())
    /** „Ja, Fernwartung“ aus der Benachrichtigung: erst in onResume ausführen, vorher scheitert das Entsperren (Fenster noch unsichtbar). */
    private var ausstehendJa: Fernziel? = null
    /** Rechner des gerade laufenden Ja: Solange kommen weitere Dialoge dort still ([RechnerDialoge.jaUnterwegs]). */
    private var jaZiel: Fernziel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        val einst = Einstellungen.get(this)
        setContent {
            JarvisTheme(einst.modus, einst.design) {
                val lage by RechnerDialoge.lage.collectAsState()
                val offen = lage.values.filter { it.offen.isNotEmpty() }.sortedBy { it.ziel.ordinal }
                LaunchedEffect(offen.isEmpty(), verbindet, geladen) { if (offen.isEmpty() && verbindet == null && geladen) finish() }
                Inhalt(offen)
            }
        }
        if (!geladen) lifecycleScope.launch { RechnerDialoge.laden(this@RechnerDialogActivity); geladen = true }
        wahlAusAbsicht(intent)
    }

    override fun onResume() {
        super.onResume()
        ausstehendJa?.let { ausstehendJa = null; ja(it) }
    }

    /** Fenster verlassen oder von der Fernwartung abgelöst (sie merkt sich ab da selbst, dass sie vorn ist). */
    override fun onStop() {
        super.onStop()
        jaVorbei()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        wahlAusAbsicht(intent)
    }

    /** „Ja, Fernwartung“ aus der Benachrichtigung: gleich weiter, ohne ein zweites Tippen. */
    private fun wahlAusAbsicht(intent: android.content.Intent) {
        if (intent.getStringExtra(EXTRA_WAHL) != "ja") return
        intent.removeExtra(EXTRA_WAHL)
        ausstehendJa = Fernziel.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_ZIEL) }
    }

    private fun ja(ziel: Fernziel) {
        // Schon beim Tippen still, hier und am anderen Gerät, nicht erst nach dem Entsperren und der Prüfung, ob der Rechner antwortet. Nur „Ja,
        // Fernwartung“ in der Benachrichtigung kommt bei gesperrtem Gerät später hier an: Android verlangt dort das Entsperren vor dem Öffnen.
        RechnerDialoge.verstummen(ziel)
        RechnerDialoge.andereVerstummen(this, ziel)
        verbindet?.let { laufend ->
            if (laufend != ziel) hinweis("Jarvis verbindet gerade mit ${laufend.dativ}. Die Rückfrage zum ${RechnerDialoge.rechnerWort(ziel)} bleibt offen.")
            return
        }
        jaBeginnt(ziel)
        val gefragt = RechnerDialoge.offeneIds(ziel)
        val km = getSystemService(KeyguardManager::class.java)
        if (km.isKeyguardLocked) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { oeffnen(ziel, gefragt) }
                override fun onDismissCancelled() { gesperrt() }
                override fun onDismissError() { gesperrt() }
                private fun gesperrt() { jaVorbei(); hinweis("Zum Öffnen der Fernwartung bitte das Handy entsperren.") }
            })
        } else oeffnen(ziel, gefragt)
    }

    private fun jaBeginnt(ziel: Fernziel) { jaZiel = ziel; RechnerDialoge.jaUnterwegs = ziel }

    private fun jaVorbei() {
        if (RechnerDialoge.jaUnterwegs == jaZiel) RechnerDialoge.jaUnterwegs = null
        jaZiel = null
    }

    /** Nein gilt auch, während ein Ja noch prüft, ob der Rechner antwortet: Sonst öffnete sich die Fernwartung trotzdem. */
    private fun nein(l: RechnerLage) {
        if (verbindet == l.ziel) { start?.cancel(); verbindet = null; jaVorbei() }
        RechnerDialoge.antworten(this, l.ziel, "nein", l.offen.map { it.id }.toSet())
    }

    /**
     * Wie der seitliche Fernwartungsknopf: nur zu einem Rechner, der gerade wirklich antwortet, nie blind. [gefragt]: die Dialoge, zu
     * denen Frank Ja gesagt hat; antwortet er bis zum Verbinden woanders doch mit Nein, bleibt die Fernwartung zu.
     */
    private fun oeffnen(ziel: Fernziel, gefragt: Set<String>) {
        verbindet = ziel
        jaBeginnt(ziel)
        start?.cancel()
        start = lifecycleScope.launch {
            if (!geladen) { RechnerDialoge.laden(this@RechnerDialogActivity); geladen = true }
            val ids = gefragt.ifEmpty { RechnerDialoge.offeneIds(ziel) }
            val da = RechnerStatus.schnell()
            verbindet = null
            if (RechnerDialoge.verneint(ziel, ids)) { jaVorbei(); return@launch }
            if (ziel in da) {
                RechnerDialoge.antworten(this@RechnerDialogActivity, ziel, "ja")
                // In die normale Jarvis-Aufgabe: Dieses Fenster hat eine eigene, die nicht in den letzten Apps steht.
                Fernwartung.oeffnen(this@RechnerDialogActivity, ziel, neueAufgabe = true)
                finish()
            } else {
                jaVorbei()
                hinweis("${ziel.nominativ} ist für die Fernwartung gerade nicht erreichbar. Die Rückfrage bleibt offen.")
            }
        }
    }

    private fun hinweis(text: String) = runOnUiThread { Toast.makeText(this, text, Toast.LENGTH_LONG).show() }

    @Composable
    private fun Inhalt(offen: List<RechnerLage>) {
        val f = LocalFarben.current
        Box(Modifier.fillMaxSize().background(f.hgUnten).safeDrawingPadding(), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                for (l in offen) Karte(l)
            }
        }
    }

    @Composable
    private fun Karte(l: RechnerLage) {
        val f = LocalFarben.current
        val wort = RechnerDialoge.rechnerWort(l.ziel)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(f.flaecheStark).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Bestätigung am $wort", color = f.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            RechnerDialoge.unklarSatz(l)?.let { Text(it, color = f.gefahr, fontSize = 15.sp) }
            for (d in l.offen) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(f.flaeche).padding(12.dp)) {
                    Text(d.beschreibung.replaceFirstChar { it.uppercase() }.ifBlank { "Ein Dialog" }, color = f.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    if (d.titel.isNotBlank() && !d.beschreibung.contains(d.titel)) Text("„${d.titel}“", color = f.text, fontSize = 15.sp)
                    if (d.hinweis.isNotBlank()) Text(d.hinweis, color = f.textLeise, fontSize = 14.sp)
                    Text("Programm: ${d.programm}", color = f.textLeise, fontSize = 13.sp)
                }
            }
            val schutz = RechnerDialoge.schutzSatz(l).trim()
            if (schutz.isNotEmpty()) Text(schutz, color = f.gefahr, fontSize = 15.sp)
            Text("Ja öffnet nur die Fernwartung zum $wort; den Dialog bestätigst du dort selbst. Nein schließt diese Rückfrage, am Rechner ändert sich nichts.",
                color = f.textLeise, fontSize = 13.sp)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton({ nein(l) }, Modifier.weight(1f).height(56.dp)) {
                    Text("Nein", fontSize = 18.sp, color = f.text)
                }
                Button({ ja(l.ziel) }, Modifier.weight(1f).height(56.dp), enabled = verbindet == null,
                    colors = ButtonDefaults.buttonColors(containerColor = f.primaer, contentColor = f.aufPrimaer)) {
                    if (verbindet == l.ziel) CircularProgressIndicator(Modifier.height(22.dp), color = f.aufPrimaer, strokeWidth = 2.dp)
                    else Text("Ja, Fernwartung", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    companion object {
        const val EXTRA_ZIEL = "rechner_ziel"
        const val EXTRA_WAHL = "rechner_wahl"
        /** Kennungen der Dialoge, die die Benachrichtigung zeigt: „Nein“ gilt genau für sie. */
        const val EXTRA_IDS = "rechner_dialoge"
    }
}
