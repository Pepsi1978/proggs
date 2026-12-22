package de.frank.jarvis.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.frank.jarvis.gedaechtnis.Cortex
import de.frank.jarvis.ui.theme.Chip
import de.frank.jarvis.ui.theme.LocalFarben
import de.frank.jarvis.ui.theme.antippen
import de.frank.jarvis.ui.theme.glas
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Öffnet per Sprache den Reiter „Einträge“; der Wert ist die Kategorie, leer = alle. */
object LangzeitAnsicht {
    var wunsch by mutableStateOf<String?>(null)
    fun zeigeEintraege(kategorie: String) { wunsch = kategorie }
}

private fun zeitText(iso: String): String = runCatching { zeitKurz(java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli()) }.getOrDefault(iso.take(10))

/** Reiter „Einträge“: alles, was Cortex gespeichert hat, die neuesten zuerst, nach Kategorie gefiltert und durchsuchbar. Antippen öffnet den Eintrag. */
@Composable
internal fun EintraegeAnsicht(
    liste: List<Cortex.Kurz>?, fehler: String, bestand: Cortex.Stand?, suche: String, sucheSetzen: (String) -> Unit,
    filter: String, filterTechnik: Boolean, filtern: (String, Boolean) -> Unit, nochmal: () -> Unit, oeffne: (String) -> Unit,
) {
    val f = LocalFarben.current
    // Per Sprache kommt die Kategorie ohne Angabe, ob sie zum Programmierwissen gehört.
    val technik = filterTechnik || (filter.isNotEmpty() && bestand != null && bestand.kategorien.none { it.name.equals(filter, true) } && bestand.technik.any { it.name.equals(filter, true) })
    val gezeigt = remember(liste, filter, technik) { if (filter.isEmpty()) liste else liste?.filter { it.unter(filter, technik) } }
    Column(Modifier.fillMaxSize()) {
        Eingabe(suche, sucheSetzen, "Einträge durchsuchen", Modifier.fillMaxWidth())
        LazyRow(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "alle") { Chip("Alle", aktiv = filter.isEmpty()) { filtern("", false) } }
            // Die gewählte Kategorie steht vorn, damit sie auch nach dem Sprung aus der Übersicht sichtbar ist.
            if (filter.isNotEmpty()) item(key = "gewaehlt") { Chip(filter, aktiv = true, icon = Icons.Rounded.Close) { filtern("", false) } }
            items(bestand?.kategorien.orEmpty().filter { technik || !it.name.equals(filter, true) }, key = { "k:" + it.name }) { k -> Chip("${k.name} ${zahl(k.anzahl)}", aktiv = false) { filtern(k.name, false) } }
            items(bestand?.technik.orEmpty().filter { !technik || !it.name.equals(filter, true) }, key = { "t:" + it.name }) { k -> Chip("${k.name} ${zahl(k.anzahl)}", aktiv = false, farbe = f.textSchwach) { filtern(k.name, true) } }
        }
        when {
            gezeigt == null && fehler.isNotEmpty() -> {
                Text("Cortex ist gerade nicht erreichbar: $fehler", color = f.textLeise, fontSize = 15.sp)
                Knopf("Erneut versuchen", Modifier.padding(top = 12.dp).fillMaxWidth(), haupt = false) { nochmal() }
            }
            gezeigt == null -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = LANGZEIT_GRUEN, strokeWidth = 3.dp) }
            gezeigt.isEmpty() -> Text("Nichts gefunden.", color = f.textLeise, fontSize = 15.sp)
            else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                item(key = "zahl") { Text(if (gezeigt.size == 1) "1 Eintrag" else "${zahl(gezeigt.size)} Einträge", color = f.textSchwach, fontSize = 13.sp) }
                items(gezeigt, key = { it.id }) { e ->
                    Column(Modifier.fillMaxWidth().glas(f, 18.dp, erhoeht = 0.4f).antippen(haptik = false) { oeffne(e.id) }.padding(horizontal = 16.dp, vertical = 13.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Text(Cortex.anzeigeTitel(e.titel), Modifier.weight(1f).padding(end = 10.dp), color = f.text, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(zeitText(e.stand), color = f.textSchwach, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
                        }
                        Text(e.kategorien.joinToString(" · "), color = f.erfolg, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 3.dp))
                        if (e.auszug.isNotBlank()) Text(e.auszug, color = f.textLeise, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}

/** Ein Eintrag ganz: Kategorien dazu und weg wirken sofort, Titel und Text nach „Bearbeiten“ und „Speichern“. */
@Composable
internal fun EintragAnsicht(vm: AppViewModel, id: String, modifier: Modifier, geaendert: () -> Unit, schliessen: () -> Unit) {
    val f = LocalFarben.current
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    // Ein neuer Titel gibt dem Eintrag eine neue Kennung.
    var kennung by rememberSaveable(id) { mutableStateOf(id) }
    var e by remember(id) { mutableStateOf<Cortex.Eintrag?>(null) }
    var fehler by remember(id) { mutableStateOf("") }
    var laden by remember(id) { mutableIntStateOf(0) }
    var bearbeiten by rememberSaveable(id) { mutableStateOf(false) }
    var titel by rememberSaveable(id) { mutableStateOf("") }
    var text by rememberSaveable(id) { mutableStateOf("") }
    /** Die Fassung, auf der Franks Entwurf beruht: Lädt der Eintrag beim Bearbeiten neu, überschreibt er so keine fremde Änderung. */
    var grundlage by rememberSaveable(id) { mutableStateOf("") }
    var arbeitet by remember(id) { mutableStateOf(false) }
    var waehlen by remember(id) { mutableStateOf(false) }
    var verwerfen by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id, laden) {
        try { fehler = ""; e = Cortex.liesId(app, kennung) } catch (x: CancellationException) { throw x } catch (x: Exception) { fehler = if (x is Cortex.AusgangOffen) "Der Server antwortet nicht rechtzeitig" else x.message ?: "keine Verbindung" }
    }

    fun los(tun: suspend () -> Unit) {
        if (arbeitet) return
        arbeitet = true
        scope.launch {
            try { tun(); geaendert() } catch (x: CancellationException) { throw x }
            catch (x: Cortex.AusgangOffen) { vm.meldung = "Der Server hat nicht rechtzeitig geantwortet. Ich lade den Stand neu."; laden++; geaendert() }
            catch (x: Exception) { vm.meldung = "Nicht übernommen: ${x.message ?: "keine Verbindung"}"; if (x is Cortex.Abgelehnt) laden++ }
            finally { arbeitet = false }
        }
    }
    fun ordne(hinzu: List<String> = emptyList(), weg: List<String> = emptyList()) = los {
        val r = Cortex.ordneEin(app, id = kennung, hinzu = hinzu, weg = weg, aehnlich = false)
        // Die eigene Zuordnung ändert die Fassung, nicht den Text: Ein offener Entwurf darf danach gespeichert werden, eine fremde Textänderung nicht überschreiben.
        if (grundlage == e?.geaendert && r.eintrag.text == e?.text) grundlage = r.eintrag.geaendert
        e = r.eintrag
        if (r.hinweise.isNotEmpty()) vm.meldung = r.hinweise.joinToString(" ")
    }
    fun zurueck() {
        val x = e
        if (bearbeiten && x != null && (text != x.text || titel != x.titel)) verwerfen = true
        else if (bearbeiten) bearbeiten = false
        else schliessen()
    }
    BackHandler { zurueck() }

    val x = e
    if (x == null) {
        Column(modifier) {
            if (fehler.isEmpty()) Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = LANGZEIT_GRUEN, strokeWidth = 3.dp) }
            else {
                Text("Der Eintrag lässt sich gerade nicht öffnen: $fehler", color = f.textLeise, fontSize = 15.sp, lineHeight = 21.sp)
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Knopf("Zur Liste", Modifier.weight(1f), haupt = false) { schliessen() }
                    Knopf("Erneut versuchen", Modifier.weight(1f)) { laden++ }
                }
            }
        }
        return
    }
    val titelFest = x.ausApp || x.fest.isNotEmpty()
    Column(modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 28.dp)) {
        if (bearbeiten && !titelFest) Feld(titel, { titel = it.replace("\n", " ") }, 20, 56, FontWeight.SemiBold)
        else SelectionContainer { Text(Cortex.anzeigeTitel(x.titel), color = f.text, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold) }
        Text("Stand ${zeitText(x.geaendert.ifEmpty { x.stand })}", color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            x.kategorien.forEach { k ->
                val weg = x.kategorien.size > 1 && k !in x.fest
                Row(Modifier.heightIn(min = 40.dp).glas(f, 999.dp, erhoeht = 0.4f, toenung = LANGZEIT_GRUEN).padding(start = 14.dp, end = if (weg) 4.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(k, color = f.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    if (weg) Box(Modifier.size(38.dp).antippen(unterdruecken = { arbeitet }) { ordne(weg = listOf(k)) }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Close, "Kategorie $k wegnehmen", tint = f.textLeise, modifier = Modifier.size(16.dp)) }
                }
            }
            Chip("Kategorie", aktiv = false, icon = Icons.Rounded.Add) { if (!arbeitet) waehlen = true }
        }
        if (x.fest.isNotEmpty() || x.ausApp) Text("Diesen Eintrag gleicht Entropie Reductor ab. Titel und ${x.fest.joinToString(", ") { "„$it“" }.ifEmpty { "Herkunft" }} bleiben deshalb. Änderst du ihn später dort, ersetzt das den Text hier.",
            color = f.textSchwach, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp))
        Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!bearbeiten) Knopf("Bearbeiten", Modifier.weight(1f), haupt = false, unterdruecken = { arbeitet }) { titel = x.titel; text = x.text; grundlage = x.geaendert; bearbeiten = true }
            else {
                Knopf("Abbrechen", Modifier.weight(1f), haupt = false, unterdruecken = { arbeitet }) { zurueck() }
                Knopf(if (arbeitet) "Wird gespeichert …" else "Speichern", Modifier.weight(1f), unterdruecken = { arbeitet || text.isBlank() || (!titelFest && titel.isBlank()) }) {
                    los {
                        val n = Cortex.bearbeite(app, x.copy(id = kennung, geaendert = grundlage), if (titelFest) x.titel else titel, text)
                        kennung = n.id; e = n; bearbeiten = false
                        vm.meldung = "Gespeichert. Der alte Stand liegt unter „Zuletzt geändert“."
                    }
                }
            }
        }
        if (bearbeiten) Feld(text, { text = it }, 16, 220)
        else SelectionContainer { Text(x.text, Modifier.fillMaxWidth().glas(f, 18.dp, erhoeht = 0.3f).padding(16.dp), color = f.text, fontSize = 16.sp, lineHeight = 24.sp) }
    }

    if (waehlen) KategorieWahl(x.kategorien, { waehlen = false }) { k -> waehlen = false; ordne(hinzu = listOf(k)) }
    if (verwerfen) AlertDialog(
        onDismissRequest = { verwerfen = false },
        containerColor = f.hgOben,
        title = { Text("Änderungen verwerfen?", color = f.text) },
        text = { Text("Was du an diesem Eintrag geschrieben hast, ist noch nicht gespeichert.", color = f.textLeise) },
        confirmButton = { TextButton({ verwerfen = false; bearbeiten = false }) { Text("Verwerfen", color = f.gefahr) } },
        dismissButton = { TextButton({ verwerfen = false }) { Text("Weiter bearbeiten", color = f.text) } },
    )
}

/** Mehrzeiliges Feld ohne Höhengrenze: Die ganze Seite scrollt, nicht ein kleines Fenster darin. */
@Composable
private fun Feld(wert: String, setze: (String) -> Unit, groesse: Int, hoehe: Int, dicke: FontWeight = FontWeight.Normal) {
    val f = LocalFarben.current
    BasicTextField(wert, setze, Modifier.fillMaxWidth().heightIn(min = hoehe.dp).glas(f, 18.dp, erhoeht = 0.3f, fuellung = f.flaecheStark).padding(16.dp),
        textStyle = TextStyle(color = f.text, fontSize = groesse.sp, lineHeight = (groesse * 1.5f).sp, fontWeight = dicke), cursorBrush = SolidColor(f.primaer))
}

/** Vorhandene Kategorie wählen oder eine neue anlegen. Beim Tippen zeigt die Liste Ähnliches, damit keine zweite Schreibweise entsteht. */
@Composable
private fun KategorieWahl(schon: List<String>, zu: () -> Unit, nimm: (String) -> Unit) {
    val f = LocalFarben.current
    val app = LocalContext.current.applicationContext
    var alle by remember { mutableStateOf<List<Cortex.Wahl>?>(null) }
    var fehler by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { try { alle = Cortex.kategorien(app) } catch (x: CancellationException) { throw x } catch (_: Exception) { fehler = true } }
    val neu = name.trim()
    val passend = alle.orEmpty().filter { w -> w.waehlbar && schon.none { it.equals(w.name, true) } && w.name.contains(neu, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = zu,
        containerColor = f.hgOben,
        title = { Text("Kategorie hinzufügen", color = f.text) },
        text = {
            Column {
                Eingabe(name, { name = it.take(120) }, "Suchen oder neu anlegen", Modifier.fillMaxWidth())
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp).padding(top = 10.dp)) {
                    if (alle == null) item(key = "stand") { Text(if (fehler) "Die Kategorien sind gerade nicht erreichbar." else "Wird geladen …", Modifier.padding(vertical = 12.dp), color = f.textLeise, fontSize = 15.sp) }
                    else if (neu.isNotEmpty() && alle.orEmpty().none { it.name.equals(neu, true) }) item(key = "neu") {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).antippen { nimm(neu) }, verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Add, null, tint = LANGZEIT_GRUEN, modifier = Modifier.size(20.dp))
                            Text("„$neu“ neu anlegen", Modifier.padding(start = 10.dp), color = f.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    items(passend, key = { "k:" + it.name }) { w ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).antippen { nimm(w.name) }, verticalAlignment = Alignment.CenterVertically) {
                            Text(w.name, Modifier.weight(1f), color = f.text, fontSize = 16.sp)
                            Text(zahl(w.anzahl), color = f.textSchwach, fontSize = 14.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(zu) { Text("Schließen", color = f.text) } },
    )
}
