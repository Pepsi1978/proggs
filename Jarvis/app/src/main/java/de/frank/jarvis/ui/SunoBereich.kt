package de.frank.jarvis.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.frank.jarvis.faehigkeit.SunoFaehigkeit
import de.frank.jarvis.suno.SunoKonto
import de.frank.jarvis.suno.SunoMcp
import de.frank.jarvis.ui.theme.LocalFarben

/**
 * Suno in den Einstellungen (Reiter Konten): Frank verbindet hier sein eigenes Suno-Konto über die offizielle
 * Suno-Anmeldung im Browser. Benutzt werden die Suno-Funktionen danach im normalen Chat, nicht hier.
 */
@Composable
fun SunoBereich() {
    val f = LocalFarben.current
    val c = LocalContext.current
    val stand by SunoKonto.stand.collectAsState()
    val laeuft by SunoKonto.anmeldungLaeuft.collectAsState()
    val meldung by SunoKonto.meldung.collectAsState()
    @Suppress("UNUSED_EXPRESSION") stand
    val verbunden = SunoKonto.verbunden(c)
    val liste = SunoMcp.liste(c)
    Bereich("Suno") {
        Zeile("Suno-Konto", when { laeuft -> "Anmeldung läuft …"; verbunden -> "Verbunden"; else -> "Nicht verbunden" }, if (verbunden) f.erfolg else f.textLeise)
        Text(
            "Verbindet dein eigenes Suno-Konto über die offizielle Suno-Schnittstelle (MCP). Danach sagst du Jarvis im normalen Chat, was er mit Suno tun soll: " +
                "Songs und Playlists finden, Songs analysieren, herunterladen, neue Musik erzeugen, Credits abfragen. Was Credits oder Downloads kostet oder etwas löscht, " +
                "fragt Jarvis vorher. Die Anmeldung bleibt verschlüsselt nur auf diesem Handy.",
            color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
        )
        if (verbunden) {
            val seit = SunoKonto.verbundenSeit(c)
            if (seit > 0) Text("Verbunden seit ${java.text.SimpleDateFormat("dd.MM.yyyy, HH:mm", java.util.Locale.GERMANY).format(java.util.Date(seit))} Uhr.", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            Text("Berechtigungen: ${SunoKonto.gewaehrteScopes(c).ifBlank { "–" }}", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            if (liste != null && liste.werkzeuge.isNotEmpty()) {
                Text("${liste.werkzeuge.size} Suno-Werkzeuge" + (if (liste.server.isNotBlank()) " · ${liste.server}" else ""), color = f.text, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                liste.werkzeuge.forEach { t ->
                    Text("• ${t.optString("name")} (${SunoFaehigkeit.klasse(t).wort})", color = f.textLeise, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                }
            } else Text("Das Werkzeugangebot ist noch nicht gelesen.", color = f.textLeise, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
        }
        meldung?.let { Text(it, color = f.text, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)) }
        if (!verbunden) {
            Knopf(if (laeuft) "Anmeldung läuft im Browser …" else "Mit Suno verbinden", Modifier.padding(top = 12.dp).fillMaxWidth()) { if (!laeuft) SunoKonto.anmeldungStarten(c) }
        } else {
            Row(Modifier.padding(top = 12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Knopf("Werkzeuge neu lesen", Modifier.weight(1f), haupt = false) { SunoKonto.aktualisierenStarten(c) }
                Knopf("Trennen", Modifier.weight(1f), haupt = false, farbe = f.gefahr) { SunoKonto.trennenStarten(c) }
            }
        }
    }
}
