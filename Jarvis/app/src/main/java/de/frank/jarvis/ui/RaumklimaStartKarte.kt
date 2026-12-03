package de.frank.jarvis.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.widget.Toast
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.frank.jarvis.faehigkeit.Ergebnis
import de.frank.jarvis.faehigkeit.Register
import de.frank.jarvis.faehigkeit.SwitchbotFaehigkeit
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.antippen
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import android.os.SystemClock
import de.frank.jarvis.MainActivity
import de.frank.jarvis.speech.GespraechsFokus
import kotlinx.coroutines.launch

/** Stand der Karte außerhalb der Komposition (wie bei der Solarbatterie), nur für diesen App-Lauf; nichts wird gespeichert. */
private object RaumklimaStartStand {
    var ergebnis by mutableStateOf<Ergebnis?>(null)
    var laeuft by mutableStateOf(false)
    /** Läuft gerade ein Lesen mit Sofort-Scan des Macs (nur dann sagt die Karte, dass der Mac liest)? */
    var macLiest by mutableStateOf(false)
    /** Ende des letzten Abrufs (ms): Messzeit für Werte ohne eigene Messzeit (Cloud ohne Beleg). */
    private var abgerufenMs = 0L
    /** Ein automatisches Lesen wartet schon (Startaufschub oder laufendes Gespräch): kein zweites planen. */
    private var autoGeplant = false
    /** Beginn des letzten automatischen Lesens (elapsedRealtime, unabhängig von Uhrsprüngen); 0 = noch keins. */
    private var letzterAutoVersuch = 0L
    /** Läuft das automatische Lesen? Ein Knopfdruck währenddessen wird danach mit Sofort-Scan nachgeholt. */
    private var autoLaeuft = false
    private var knopfNachholen = false
    val bereich = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /**
     * Mac-Werte gehen immer vor, die Cloud ist Rückfall (Frank, 16.11.2026). [macJetzt] (Aktualisieren-Knopf): Der Mac liest die Sensoren
     * dafür sofort, bis zu 40 s; das automatische Lesen beim Öffnen ([automatisch]) nimmt seinen letzten Stand und bleibt schnell.
     * Scheitert ein automatisches Lesen, bleiben die zuletzt angezeigten Werte stehen (nur ohne Werte erscheint der Fehler).
     */
    fun lesen(faehigkeit: SwitchbotFaehigkeit, macJetzt: Boolean = false, automatisch: Boolean = false) {
        if (laeuft) {
            // Knopf während des automatischen Lesens: nicht verwerfen, danach mit Sofort-Scan nachholen.
            if (macJetzt && autoLaeuft) knopfNachholen = true
            return
        }
        laeuft = true
        autoLaeuft = automatisch
        macLiest = macJetzt && faehigkeit.mitServer()
        bereich.launch {
            try {
                val neu = runCatching { faehigkeit.abrufen(macJetzt = macJetzt) }.getOrElse { Ergebnis("Die Sensoren ließen sich nicht lesen.", fehler = true) }
                if (!automatisch || neu.struktur != null || ergebnis?.struktur == null) { ergebnis = neu; abgerufenMs = System.currentTimeMillis() }
            } finally {
                laeuft = false; macLiest = false; autoLaeuft = false
                if (knopfNachholen) { knopfNachholen = false; lesen(faehigkeit, macJetzt = true) }
            }
        }
    }

    /**
     * Jüngste Messzeit (ms) der Wohnungssensoren, auch „letzter_wert“ nicht erreichbarer; null = kein Messwert da. Das Auto (unterwegs per
     * Handy gelesen) und Werte ohne Messzeit belegen keine Frische, solange ein Wohnungssensor eine Messzeit hat; Zeiten in der Zukunft
     * (vorgehende Uhr am Mac) zählen als jetzt.
     */
    private fun letzteMessungMs(): Long? {
        val sensoren = ergebnis?.struktur?.optJSONArray("sensoren") ?: return null
        val jetzt = System.currentTimeMillis()
        var mitZeit: Long? = null
        var ohneZeit = false
        for (i in 0 until sensoren.length()) {
            val z = sensoren.optJSONObject(i) ?: continue
            val w = z.optJSONObject("letzter_wert") ?: z
            if (!w.has("temperatur_c") && !w.has("co2_ppm")) continue
            val ms = w.optLong("gemessen") * 1000
            if (ms > 0 && !z.optString("name").equals("Auto", ignoreCase = true)) mitZeit = maxOf(mitZeit ?: 0L, ms.coerceAtMost(jetzt))
            else ohneZeit = true
        }
        return mitZeit ?: if (ohneZeit) abgerufenMs.takeIf { it > 0 } else null
    }

    /**
     * Beim Öffnen von Jarvis (Frank, 03.12.2026): nur lesen, wenn der jüngste Messwert älter als eine Stunde ist oder keiner da ist.
     * Nicht während ein Lesen läuft oder schon geplant ist, nicht öfter als alle [AUTO_PAUSE_MS] (liefert ein Abruf nichts Neueres,
     * liest nicht jedes Öffnen erneut), erst [START_AUFSCHUB_MS] nach dem Öffnen und nicht, solange ein Sprachgespräch läuft (wartet
     * dessen Ende höchstens [GESPRAECH_WARTEN_MS] ab). Ist Jarvis bis dahin wieder zu, entfällt das Lesen bis zum nächsten Öffnen.
     */
    fun automatischPruefen(faehigkeit: SwitchbotFaehigkeit) {
        if (autoGeplant || laeuft || !veraltet()) return
        if (letzterAutoVersuch > 0 && SystemClock.elapsedRealtime() - letzterAutoVersuch < AUTO_PAUSE_MS) return
        autoGeplant = true
        bereich.launch {
            try {
                delay(START_AUFSCHUB_MS)
                withTimeoutOrNull(GESPRAECH_WARTEN_MS) { while (gespraechLaeuft()) delay(5_000) } ?: return@launch
                if (MainActivity.sichtbar && !laeuft && veraltet()) { letzterAutoVersuch = SystemClock.elapsedRealtime(); lesen(faehigkeit, automatisch = true) }
            } finally { autoGeplant = false }
        }
    }

    private fun veraltet(): Boolean = letzteMessungMs()?.let { System.currentTimeMillis() - it > MAX_ALTER_MS } ?: true

    private fun gespraechLaeuft() = GespraechsFokus.sprachmodus || GespraechsFokus.aufnahme || GespraechsFokus.stilleHinweise

    private const val GESPRAECH_WARTEN_MS = 30 * 60_000L
    private const val MAX_ALTER_MS = 60 * 60_000L
    private const val AUTO_PAUSE_MS = 10 * 60_000L
    private const val START_AUFSCHUB_MS = 2_000L
}

/**
 * Bei jedem Öffnen der App (MainActivity.onStart), egal welcher Bildschirm vorn ist: Raumklima im Hintergrund lesen, wenn der jüngste
 * Messwert älter als eine Stunde ist oder noch keiner da ist (Frank, 03.12.2026); frischer jederzeit über den Aktualisieren-Knopf.
 */
fun raumklimaVorladen(context: android.content.Context) {
    RaumklimaStartStand.automatischPruefen(Register.alle(context.applicationContext).filterIsInstance<SwitchbotFaehigkeit>().first())
}

/**
 * Startbereich „Raumklima“: Temperatur, Luftfeuchtigkeit und beim CO2-Monitor CO2 der SwitchBot-Sensoren, frisch zuerst vom Mac zu Hause (er liest sie
 * sofort per Bluetooth), sonst aus der SwitchBot-Cloud bzw. beim Auto direkt per Bluetooth, mit Aktualisieren-Knopf. Nicht erreichbare Sensoren stehen mit Grund statt mit Werten da.
 */
@Composable
fun RaumklimaStartKarte(griff: Modifier = Modifier) {
    val f = LocalFarben.current
    val context = LocalContext.current.applicationContext
    val faehigkeit = remember(context) { Register.alle(context).filterIsInstance<SwitchbotFaehigkeit>().first() }
    val s = RaumklimaStartStand
    val e = s.ergebnis
    val struktur = e?.struktur
    val sensoren = struktur?.optJSONArray("sensoren")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
    // Antippen irgendwo in der Karte öffnet die SwitchBot-App (Frank, 15.11.2026); ein Tipp im Schutzkreis um den Knopf liest nur neu.
    val schutz = remember { KnopfSchutz() }
    Karte(modifier = griff.antippenMitSchutz(schutz, imSchutz = { s.lesen(faehigkeit, macJetzt = true) }) {
        if (!Schnellstart.starten(context, SWITCHBOT_PAKET)) Toast.makeText(context, "SwitchBot-App nicht gefunden", Toast.LENGTH_SHORT).show()
    }) {
        Row(verticalAlignment = Alignment.Top) {
            KartenSymbol(KartenArt.RAUMKLIMA, Modifier.padding(end = 10.dp))
            Column(Modifier.weight(1f)) {
                Text("Raumklima", color = f.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    when {
                        s.laeuft -> if (s.macLiest) "Der Mac liest die Sensoren …" else "Liest die Sensoren …"
                        struktur != null -> "Stand ${struktur.optString("abgerufen")} Uhr"
                        else -> "Noch kein Stand"
                    },
                    color = if (s.laeuft) f.primaer else f.textLeise, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp),
                )
            }
            AktualisierenKnopf(s.laeuft, "Raumklima aktualisieren", "Raumklima wird gelesen", schutz) { s.lesen(faehigkeit, macJetzt = true) }
        }
        if (e != null && struktur == null && !s.laeuft) Text(e.text, color = f.gefahr, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
        sensoren.forEach { z ->
            // Kein frischer Wert (z. B. das Auto außer Reichweite): der letzte Wert wie jeder andere, nur mit seiner echten Messzeit (Frank, 21.11.2026).
            val w = z.optJSONObject("letzter_wert") ?: z
            val problem = if (w === z) z.optString("problem") else ""
            // CO2-Monitor: nur der CO2-Wert mit Skala; Temperatur und Feuchte liefern die anderen Sensoren (Frank, 15.11.2026).
            val co2 = if (problem.isEmpty() && w.has("co2_ppm")) w.optInt("co2_ppm") else null
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Top) {
                Text(z.optString("name"), color = f.textLeise, fontSize = 15.sp, modifier = Modifier.weight(1f))
                // Offline (z. B. das Auto außer Reichweite des Hubs) ist normal: leise statt rot.
                if (problem.isNotEmpty()) Text(problem.replaceFirstChar { it.uppercase() }, color = if (z.optBoolean("offline")) f.textLeise else f.gefahr, fontSize = 14.sp, modifier = Modifier.weight(2f))
                else Text(
                    // Vorn die echte Messzeit, nie die Abrufzeit (Frank, 21.11.2026), dann die Herkunft kurz, damit „34 %“ in einer Zeile bleibt (Frank, 22.11.2026): „M“ = Mac zu Hause, „C“ = SwitchBot-Cloud, „BL“ = Handy direkt.
                    messzeit(w.optLong("gemessen")) + herkunft(w.optString("quelle")) +
                    if (co2 != null) "$co2 ppm · ${co2Stufe(co2)}"
                    else String.format(Locale.GERMANY, "%.1f °C · %.0f %%", w.optDouble("temperatur_c"), w.optDouble("luftfeuchtigkeit_prozent")),
                    color = f.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(2f), textAlign = TextAlign.End,
                )
            }
            if (co2 != null) Co2Skala(co2)
        }
    }
}

/** Paket der SwitchBot-App; sichtbar über die LAUNCHER-Abfrage im Manifest. */
private const val SWITCHBOT_PAKET = "com.theswitchbot.switchbot"

/** Einordnung wie im Sprachhinweis von SwitchbotFaehigkeit: unter 800 gut, bis 1000 in Ordnung, bis 1400 lüften, darüber dringend lüften. */
private fun co2Stufe(ppm: Int): String = when {
    ppm < 800 -> "gut"
    ppm <= 1000 -> "in Ordnung"
    ppm <= 1400 -> "lüften"
    else -> "dringend lüften"
}

/** CO2-Skala 400–2000 ppm: links grün (gute Luft), über gelb nach rot (schlechte Luft), darauf der aktuelle Wert als Strich; Werte außerhalb am Rand. */
@Composable
private fun Co2Skala(ppm: Int) {
    val f = LocalFarben.current
    val messer = androidx.compose.ui.text.rememberTextMeasurer()
    val stil = androidx.compose.ui.text.TextStyle(color = f.textLeise, fontSize = 11.sp)
    val rot = androidx.compose.ui.graphics.Color(0xFFE5484D)
    val gelb = androidx.compose.ui.graphics.Color(0xFFF5C451)
    val gruen = androidx.compose.ui.graphics.Color(0xFF3DBE7A)
    val von = 400f
    val bis = 2000f
    fun lage(w: Float) = ((w - von) / (bis - von)).coerceIn(0f, 1f)
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().padding(top = 4.dp).height(34.dp)) {
        val dicke = 6.dp.toPx()
        val y = 10.dp.toPx()
        val rand = 7.dp.toPx()
        val breite = size.width - 2 * rand
        fun x(w: Float) = rand + breite * lage(w)
        drawLine(
            androidx.compose.ui.graphics.Brush.horizontalGradient(
                0f to gruen, lage(800f) to gruen, lage(1000f) to gelb, lage(1200f) to gelb, lage(1400f) to rot, 1f to rot,
                startX = rand, endX = rand + breite,
            ),
            androidx.compose.ui.geometry.Offset(rand, y), androidx.compose.ui.geometry.Offset(rand + breite, y),
            strokeWidth = dicke, cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
        val ax = x(ppm.toFloat())
        drawLine(f.hgOben, androidx.compose.ui.geometry.Offset(ax, y - 8.dp.toPx()), androidx.compose.ui.geometry.Offset(ax, y + 8.dp.toPx()), strokeWidth = 5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(f.text, androidx.compose.ui.geometry.Offset(ax, y - 7.dp.toPx()), androidx.compose.ui.geometry.Offset(ax, y + 7.dp.toPx()), strokeWidth = 2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
        // Marken unter der Linie: Anfang, Grenze „lüften“ und Ende.
        for ((w, text) in listOf(400f to "400", 1000f to "1000", 2000f to "2000+")) {
            val t = messer.measure(text, stil)
            val tx = (x(w) - t.size.width / 2f).coerceIn(0f, size.width - t.size.width)
            drawText(t, topLeft = androidx.compose.ui.geometry.Offset(tx, y + dicke / 2 + 6.dp.toPx()))
        }
    }
}

private fun herkunft(quelle: String): String = when {
    quelle.startsWith("über den Mac") -> "M · "
    quelle.startsWith("direkt per Bluetooth") -> "BL · "
    else -> "C · "
}

/** Messzeit als „00:27 Uhr · “, von einem anderen Tag mit Datum „20.11. 00:27 Uhr · “; ohne Zeit nichts. */
private fun messzeit(sekunden: Long): String {
    if (sekunden <= 0) return ""
    val zeit = java.time.Instant.ofEpochSecond(sekunden).atZone(java.time.ZoneId.systemDefault())
    val heute = zeit.toLocalDate() == java.time.LocalDate.now()
    return zeit.format(java.time.format.DateTimeFormatter.ofPattern(if (heute) "HH:mm" else "dd.MM. HH:mm", Locale.GERMANY)) + " Uhr · "
}
