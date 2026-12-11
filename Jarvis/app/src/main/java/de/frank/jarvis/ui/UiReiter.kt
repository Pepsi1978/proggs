package de.frank.jarvis.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.frank.jarvis.darstellung.A2uiLayout
import de.frank.jarvis.ui.theme.Chip
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.antippen

/**
 * Reiter „UI“ der Einstellungen: Auswahl des Antwortdesigns (klassisch oder dynamisch nach Google A2UI) mit Beschreibung und
 * einer echt gerenderten Vorschau (Gesundheits-Dashboard aus Beispieldaten, über denselben Weg wie im Chat). Die Auswahl liest
 * und schreibt direkt [de.frank.jarvis.data.Einstellungen.antwortDesign]; per Sprache gesetzt, zeigt der Reiter sofort den neuen Stand.
 */
@Composable
internal fun UiReiter(vm: AppViewModel) {
    val f = LocalFarben.current
    val e = vm.einstellungen
    val dynamisch = e.dynamischesDesign
    Bereich("Antwortdesign", aufklappbar = false) {
        Text("So zeigt Jarvis seine Antworten im Chat. Die Sprachausgabe ist in beiden Designs gleich.", color = f.textLeise, fontSize = 14.sp)
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DesignWahl("Klassisch (Jarvis)", "Antworten als gut gegliederter Text mit Stichpunkten, Fettdruck und Symbolen, wie bisher.", !dynamisch) { e.antwortDesign = "klassisch" }
            DesignWahl("Dynamisch (Google A2UI)",
                "Nach jeder längeren Antwort, getippt oder gesprochen, baut Jarvis eine eigene Oberfläche: farbige Karten, große Kennzahlen, " +
                    "Fortschrittsringe, Kreis- und Verlaufsdiagramme, Tabellen, Bilder und Vergleiche. Der volle Text bleibt aufklappbar; " +
                    "kurze Antworten und Fehler bleiben klassisch.", dynamisch) { e.antwortDesign = "dynamisch" }
        }
        Text("Per Sprache: „Stell das Antwortdesign auf dynamisch“ oder „… auf klassisch“.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
    }
    Bereich("Vorschau", aufklappbar = false) {
        // Die Vorschau folgt der Einstellung, lässt sich aber zum Vergleich umschalten, ohne die Einstellung zu ändern.
        var ansicht by rememberSaveable(dynamisch) { mutableStateOf(if (dynamisch) "dynamisch" else "klassisch") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Klassisch", aktiv = ansicht == "klassisch") { ansicht = "klassisch" }
            Chip("Dynamisch", aktiv = ansicht == "dynamisch") { ansicht = "dynamisch" }
        }
        Text("Beispiel: „Wie steht es um meine Gesundheit?“ mit Beispieldaten.", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp, bottom = 12.dp))
        val vorschau = remember { A2uiLayout.pruefen(A2uiLayout.BEISPIEL_GESUNDHEIT).wurzel?.let { w -> A2uiLayout.kanonisch(w) to w } }
        if (ansicht == "dynamisch" && vorschau != null) de.frank.jarvis.darstellung.DynamischeAntwort(vorschau.first, vorschau.second, A2uiLayout.BEISPIEL_TEXT, Modifier.fillMaxWidth())
        else AntwortText(A2uiLayout.BEISPIEL_TEXT, Modifier.fillMaxWidth())
    }
}

/** Eine Auswahlkarte: Titel, Beschreibung und Haken; die gewählte ist farbig umrandet. */
@Composable
private fun DesignWahl(titel: String, text: String, gewaehlt: Boolean, waehlen: () -> Unit) {
    val f = LocalFarben.current
    val form = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(form)
            .background(if (gewaehlt) f.primaer.copy(alpha = 0.12f) else f.flaeche)
            .border(if (gewaehlt) 2.dp else 1.dp, if (gewaehlt) f.primaer else f.rand, form)
            .semantics { selected = gewaehlt }
            .antippen(rolle = Role.RadioButton, aktion = waehlen).padding(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(if (gewaehlt) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, tint = if (gewaehlt) f.primaer else f.textLeise, modifier = Modifier.size(24.dp))
        Column(Modifier.padding(start = 12.dp)) {
            Text(titel, color = f.text, fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold)
            Text(text, color = f.textLeise, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
