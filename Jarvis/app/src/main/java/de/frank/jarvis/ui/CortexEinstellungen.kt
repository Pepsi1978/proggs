package de.frank.jarvis.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.frank.jarvis.data.Einstellungen
import de.frank.jarvis.gedaechtnis.Cortex
import de.frank.jarvis.ui.theme.Chip
import de.frank.jarvis.ui.theme.LocalFarben
import kotlinx.coroutines.CancellationException

/** Einstellungen → Jarvis → Langzeitgedächtnis (Cortex): Stand der Verbindung und wie Jarvis dort bei jeder Frage sucht. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CortexEinstellungen(e: Einstellungen) {
    val f = LocalFarben.current
    val app = LocalContext.current.applicationContext
    var pruefung by remember { mutableIntStateOf(0) }
    var prueft by remember { mutableStateOf(true) }
    var stand by remember { mutableStateOf<Cortex.Stand?>(null) }
    var fehler by remember { mutableStateOf("") }
    val letzte by Cortex.letzte.collectAsState()
    LaunchedEffect(pruefung) {
        prueft = true
        try { stand = Cortex.stand(app); fehler = "" } catch (ex: CancellationException) { throw ex } catch (ex: Exception) { stand = null; fehler = ex.message ?: "keine Verbindung" }
        prueft = false
    }
    var zaehler by remember { mutableIntStateOf(0) }
    fun setze(aenderung: () -> Unit) { aenderung(); zaehler++ }

    Text("Bei jeder Frage sieht Jarvis nebenher in deiner Vektordatenbank Cortex nach, ob du früher etwas Passendes erzählt hast, und bezieht es ein. Findet sich nichts, bleibt alles wie sonst.", color = f.textSchwach, fontSize = 13.sp)
    val s = stand
    Zeile("Verbindung", when { prueft && s == null -> "Wird geprüft …"; s != null -> "Verbunden, ${s.ms} ms"; else -> "Nicht erreichbar" }, when { s != null -> f.erfolg; prueft -> f.textLeise; else -> f.gefahr })
    if (s != null) {
        Zeile("Einträge", "${s.persoenlich} persönliche, ${s.eintraege - s.persoenlich} technische", f.text)
        if (s.neuester.isNotBlank()) Text("Neuester Eintrag: „${s.neuester}“ vom ${datum(s.neuesterStand)}", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
    } else if (fehler.isNotEmpty() && !prueft) Text(fehler, color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
    letzte?.let { l -> Zeile("Letzte Suche", l.fehler?.let { "Ohne Ergebnis" } ?: "${if (l.treffer.isEmpty()) "Nichts Passendes" else if (l.treffer.size == 1) "1 Treffer" else "${l.treffer.size} Treffer"} in ${l.ms} ms", if (l.fehler == null) f.text else f.textLeise)
        l.fehler?.let { Text(it, color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
    }
    Knopf(if (prueft) "Prüfe …" else "Verbindung prüfen", Modifier.padding(top = 10.dp).fillMaxWidth(), haupt = false) { pruefung++ }

    key(zaehler) {
        SchalterReihe("Aus Gesprächen merken", "Was du mit Jarvis besprichst und dauerhaft über dich gilt, merkt sich Cortex von selbst und ersetzt dabei Überholtes. Prüfen und zurücknehmen: Tools → Langzeitgedächtnis.", e.cortexLernen) { setze { e.cortexLernen = it } }
        SchalterReihe("Bei jeder Frage mitsuchen", "Im Chat, im Sprachgespräch und auf dem Tablet. Aus: Jarvis sucht nur, wenn du es verlangst.", e.cortexAn) { setze { e.cortexAn = it } }
        if (e.cortexAn) {
            SchalterReihe("Auch für Agenten", "Recherche- und andere Hintergrund-Agenten bekommen Passendes zu ihrem Auftrag. Speichern können sie nicht.", e.cortexAgenten) { setze { e.cortexAgenten = it } }
            SchalterReihe("Programmierwissen einbeziehen", "Auch Almanache und Best Practices. Im Alltag stören sie nur.", e.cortexTechnik) { setze { e.cortexTechnik = it } }
            Unterzeile("Wie genau muss es passen?")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Einstellungen.CORTEX_STRENGE.forEach { (id, name) -> Chip(name, aktiv = e.cortexStrenge == id) { setze { e.cortexStrenge = id } } }
            }
            Text("Streng: nur klare Treffer. Großzügig: auch entfernt Verwandtes.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            Unterzeile("Höchstens so viele Einträge je Frage")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf(3, 5, 8, 12, 15, 20, 30) + e.cortexAnzahl).distinct().sorted().forEach { n -> Chip("$n", aktiv = e.cortexAnzahl == n) { setze { e.cortexAnzahl = n } } }
            }
            Unterzeile("Höchstens so lange warten")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf(500, 1_000, 1_500, 2_000, 2_500, 3_000) + e.cortexWarten).distinct().sorted().forEach { ms -> Chip("${(ms / 1000.0).toString().replace('.', ',').removeSuffix(",0")} s", aktiv = e.cortexWarten == ms) { setze { e.cortexWarten = ms } } }
            }
            Text("Die Suche läuft neben den übrigen Vorbereitungen und dauert meist unter einer halben Sekunde. Ist die Zeit um, antwortet Jarvis ohne sie.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

private fun datum(iso: String): String = iso.split('-').takeIf { it.size == 3 }?.let { "${it[2]}.${it[1]}.${it[0]}" } ?: iso
