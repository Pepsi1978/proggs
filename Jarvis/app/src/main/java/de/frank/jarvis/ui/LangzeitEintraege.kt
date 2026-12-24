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

/** Öffnet per Sprache einen Reiter (0 Fragen, 1 Zuletzt geändert, 2 Einträge). Was unter „Einträge“ zu sehen ist, steht in [LangzeitStand]. */
object LangzeitAnsicht {
    var wunsch by mutableStateOf<Int?>(null)
    fun zeigeEintraege(kategorie: String) { LangzeitStand.zuruecksetzen(); LangzeitStand.waehle(kategorie); wunsch = 2 }

    /** Angefangene Änderungen je Eintrag, solange Jarvis läuft: Ein Sprung per Sprache oder ein anderer Reiter verwirft nichts. Nicht im gespeicherten
     *  Zustand der Ansicht, dort sprengte ein sehr langer Text die Grenze von Android. */
    internal val entwuerfe = androidx.compose.runtime.mutableStateMapOf<String, EintragEntwurf>()
}

/** [grundlage] = Fassung, auf der der Entwurf beruht, [vorlage] = ihr Text. */
internal data class EintragEntwurf(val titel: String, val text: String, val grundlage: String, val vorlage: String)

private fun zeitText(iso: String): String = runCatching { zeitKurz(java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli()) }.getOrDefault(iso.take(10))

/** Ein Eintrag ganz: Kategorien dazu und weg wirken sofort, Titel und Text nach „Bearbeiten“ und „Speichern“. */
@Composable
internal fun EintragAnsicht(vm: AppViewModel, id: String, modifier: Modifier, zurueckGetippt: Int, geaendert: () -> Unit, schliessen: () -> Unit) {
    val f = LocalFarben.current
    val app = LocalContext.current.applicationContext
    // Läuft weiter, wenn Frank die Ansicht verlässt: Der Server ändert trotzdem, und Liste und Zahlen müssen es danach zeigen.
    val scope = ToolsAnsicht.hintergrund
    // Ein neuer Titel gibt dem Eintrag eine neue Kennung.
    var kennung by rememberSaveable(id) { mutableStateOf(id) }
    var e by remember(id) { mutableStateOf<Cortex.Eintrag?>(null) }
    var fehler by remember(id) { mutableStateOf("") }
    var laden by remember(id) { mutableIntStateOf(0) }
    val entwurf = LangzeitAnsicht.entwuerfe[kennung]
    val bearbeiten = entwurf != null
    var arbeitet by remember(id) { mutableStateOf(false) }
    var waehlen by remember(id) { mutableStateOf(false) }
    var verwerfen by remember(id) { mutableStateOf(false) }
    var loeschen by remember(id) { mutableStateOf(false) }
    var abgleichFrage by remember(id) { mutableStateOf<String?>(null) }
    /** Neuer Stand vom Server. Ist der Text derselbe wie die Vorlage des Entwurfs (nur Kategorien geändert), bleibt der Entwurf ohne Nachfrage speicherbar. */
    fun stand(n: Cortex.Eintrag) {
        e = n
        LangzeitAnsicht.entwuerfe[kennung]?.let { if (it.vorlage == n.text) LangzeitAnsicht.entwuerfe[kennung] = it.copy(grundlage = n.geaendert) }
    }
    LaunchedEffect(id, laden) {
        try { fehler = ""; stand(Cortex.liesId(app, kennung)) } catch (x: CancellationException) { throw x } catch (x: Exception) { fehler = if (x is Cortex.AusgangOffen) "Der Server antwortet nicht rechtzeitig" else x.message ?: "keine Verbindung" }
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
        stand(r.eintrag)
        if (r.hinweise.isNotEmpty()) vm.meldung = r.hinweise.joinToString(" ")
    }
    fun zurueck() {
        val x = e
        val w = LangzeitAnsicht.entwuerfe[kennung]
        if (arbeitet && w != null) return                      // wird gerade gespeichert
        if (w != null && x != null && (w.text != w.vorlage || w.titel != x.titel)) verwerfen = true
        else if (w != null) LangzeitAnsicht.entwuerfe.remove(kennung)
        else schliessen()
    }
    BackHandler { zurueck() }
    val zurueckAnfang = remember(id) { zurueckGetippt }
    LaunchedEffect(zurueckGetippt) { if (zurueckGetippt != zurueckAnfang) zurueck() }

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
        if (entwurf != null && !titelFest) Feld(entwurf.titel, { LangzeitAnsicht.entwuerfe[kennung] = entwurf.copy(titel = it.replace("\n", " ")) }, 20, 56, arbeitet, FontWeight.SemiBold)
        else SelectionContainer { Text(Cortex.anzeigeTitel(x.titel), color = f.text, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold) }
        Text("Angelegt ${zeitText(x.angelegt)}" + (if (x.inhaltAm.take(19) > x.angelegt.take(19)) ", geändert ${zeitText(x.inhaltAm)}" else ""), color = f.textSchwach, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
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
        // Beim Bearbeiten kam eine andere Fassung dazu: Frank sieht sie und entscheidet, sein Entwurf bleibt.
        val fremd = entwurf != null && entwurf.grundlage != x.geaendert
        if (fremd) Column(Modifier.fillMaxWidth().padding(top = 14.dp).glas(f, 18.dp, erhoeht = 0.3f, toenung = f.gefahr).padding(16.dp)) {
            Text("Der Eintrag wurde inzwischen woanders geändert. Jetzt gespeichert ist:", color = f.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            SelectionContainer { Text(x.text, Modifier.padding(top = 6.dp), color = f.textLeise, fontSize = 14.sp, lineHeight = 20.sp) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (entwurf == null) Knopf("Bearbeiten", Modifier.weight(1f), haupt = false, unterdruecken = { arbeitet }) { LangzeitAnsicht.entwuerfe[kennung] = EintragEntwurf(x.titel, x.text, x.geaendert, x.text) }
            else {
                Knopf("Abbrechen", Modifier.weight(1f), haupt = false, unterdruecken = { arbeitet }) { zurueck() }
                Knopf(if (arbeitet) "Wird gespeichert …" else if (fremd) "Meine Fassung speichern" else "Speichern", Modifier.weight(1f), unterdruecken = { arbeitet || entwurf.text.isBlank() || (!titelFest && entwurf.titel.isBlank()) }) {
                    los {
                        val (n, hinweise) = Cortex.bearbeite(app, x.copy(id = kennung, geaendert = if (fremd) x.geaendert else entwurf.grundlage), if (titelFest) x.titel else entwurf.titel, entwurf.text)
                        LangzeitAnsicht.entwuerfe.remove(kennung)
                        kennung = n.id; e = n
                        vm.meldung = hinweise.joinToString(" ").ifEmpty { "Gespeichert. Der alte Stand liegt unter „Zuletzt geändert“." }
                    }
                }
            }
        }
        if (entwurf != null) Feld(entwurf.text, { LangzeitAnsicht.entwuerfe[kennung] = entwurf.copy(text = it) }, 16, 220, arbeitet)
        else {
            SelectionContainer { Text(x.text, Modifier.fillMaxWidth().glas(f, 18.dp, erhoeht = 0.3f).padding(16.dp), color = f.text, fontSize = 16.sp, lineHeight = 24.sp) }
            ZeitstrahlBlock(kennung, x.geaendert)
            if (!x.ausApp) Knopf(if (arbeitet) "Einen Moment …" else "Eintrag löschen", Modifier.padding(top = 18.dp).fillMaxWidth(), haupt = false, farbe = f.gefahr, unterdruecken = { arbeitet }) { loeschen = true }
        }
    }
    if (loeschen) AlertDialog(
        onDismissRequest = { loeschen = false },
        containerColor = f.hgOben,
        title = { Text("Eintrag löschen?", color = f.text) },
        text = { Text("„${Cortex.anzeigeTitel(x.titel)}“ verschwindet aus dem Langzeitgedächtnis" + (if (x.fest.isEmpty()) "" else " und aus Entropie Reductor") + ". Zurückholen kannst du ihn unter „Zuletzt geändert“.", color = f.textLeise) },
        confirmButton = { TextButton({ loeschen = false; los {
            val l = Cortex.loesche(app, emptyList(), emptyList(), emptyList(), false, ids = listOf(kennung))
            vm.meldung = if (l.eintraege.isNotEmpty()) "Gelöscht. Zurückholen geht unter „Zuletzt geändert“." else (l.offen + l.nicht).joinToString(" ").ifEmpty { "Der Eintrag ließ sich nicht löschen." }
            if (l.eintraege.isNotEmpty()) schliessen()
        } }) { Text("Löschen", color = f.gefahr) } },
        dismissButton = { TextButton({ loeschen = false }) { Text("Abbrechen", color = f.text) } },
    )

    if (waehlen) KategorieWahl(x.kategorien, { waehlen = false }) { k, abgleich -> waehlen = false; if (abgleich) abgleichFrage = k else ordne(hinzu = listOf(k)) }
    abgleichFrage?.let { k ->
        AlertDialog(
            onDismissRequest = { abgleichFrage = null },
            containerColor = f.hgOben,
            title = { Text("Auch in Entropie Reductor?", color = f.text) },
            text = { Text("„$k“ gleicht Entropie Reductor ab: Der Eintrag erscheint dann auch dort, und Titel und diese Kategorie bleiben hier fest. Rückgängig geht das nur unter „Zuletzt geändert“.", color = f.textLeise) },
            confirmButton = { TextButton({ abgleichFrage = null; ordne(hinzu = listOf(k)) }) { Text("Hinzufügen", color = f.text) } },
            dismissButton = { TextButton({ abgleichFrage = null }) { Text("Abbrechen", color = f.text) } },
        )
    }
    if (verwerfen) AlertDialog(
        onDismissRequest = { verwerfen = false },
        containerColor = f.hgOben,
        title = { Text("Änderungen verwerfen?", color = f.text) },
        text = { Text("Was du an diesem Eintrag geschrieben hast, ist noch nicht gespeichert.", color = f.textLeise) },
        confirmButton = { TextButton({ verwerfen = false; LangzeitAnsicht.entwuerfe.remove(kennung) }) { Text("Verwerfen", color = f.gefahr) } },
        dismissButton = { TextButton({ verwerfen = false }) { Text("Weiter bearbeiten", color = f.text) } },
    )
}

/** Wie sich der Eintrag entwickelt hat: angelegt, jede Änderung mit Zeit und App, was wegfiel und was dazukam. Die neueste oben. */
@Composable
private fun ZeitstrahlBlock(id: String, fassung: String) {
    val f = LocalFarben.current
    val app = LocalContext.current.applicationContext
    var z by remember(id) { mutableStateOf<Cortex.Zeitstrahl?>(null) }
    LaunchedEffect(id, fassung) { try { z = Cortex.zeitstrahl(app, id) } catch (x: CancellationException) { throw x } catch (_: Exception) { } }
    val s = z ?: return
    Text("Zeitstrahl", Modifier.padding(top = 20.dp, bottom = 8.dp), color = f.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    Column(Modifier.fillMaxWidth().glas(f, 18.dp, erhoeht = 0.3f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        s.ereignisse.asReversed().forEach { e ->
            Column {
                Text("${e.wort.replaceFirstChar { it.titlecase() }} · ${e.wann}", color = if (e.art == "geloescht") f.gefahr else f.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                val von = listOf(e.herkunft.ifBlank { e.quelle }, if (e.anlass == e.quelle) "" else e.anlass).filter { it.isNotBlank() }.joinToString(" · ")
                if (von.isNotEmpty()) Text(von, color = f.textSchwach, fontSize = 12.sp, lineHeight = 17.sp)
                if (e.hinweis.isNotBlank()) Text(e.hinweis.replaceFirstChar { it.titlecase() }, color = f.textSchwach, fontSize = 13.sp, lineHeight = 18.sp)
                if (e.art == "umbenannt") Text("Vorher „${Cortex.anzeigeTitel(e.titelVorher)}“", color = f.textLeise, fontSize = 13.sp, lineHeight = 18.sp)
                if (e.art == "kategorien") Text((e.kategorien - e.kategorienVorher.toSet()).joinToString("") { "+ $it  " } + (e.kategorienVorher - e.kategorien.toSet()).joinToString("") { "− $it  " }, color = f.textLeise, fontSize = 13.sp, lineHeight = 18.sp)
                if (e.weg.isNotBlank()) Text("− ${e.weg}", Modifier.padding(top = 3.dp), color = f.textSchwach, fontSize = 13.sp, lineHeight = 18.sp)
                if (e.dazu.isNotBlank()) Text("+ ${e.dazu}", Modifier.padding(top = 3.dp), color = f.erfolg, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
        s.fruehere.forEach { (an, weg) -> Text("Davor gab es unter diesem Titel einen anderen Eintrag (${zeitText(an)} bis ${zeitText(weg)}).", color = f.textSchwach, fontSize = 13.sp, lineHeight = 18.sp) }
    }
}

/** Mehrzeiliges Feld ohne Höhengrenze: Die ganze Seite scrollt, nicht ein kleines Fenster darin. */
@Composable
private fun Feld(wert: String, setze: (String) -> Unit, groesse: Int, hoehe: Int, gesperrt: Boolean, dicke: FontWeight = FontWeight.Normal) {
    val f = LocalFarben.current
    BasicTextField(wert, setze, Modifier.fillMaxWidth().heightIn(min = hoehe.dp).glas(f, 18.dp, erhoeht = 0.3f, fuellung = f.flaecheStark).padding(16.dp), readOnly = gesperrt,
        textStyle = TextStyle(color = if (gesperrt) f.textSchwach else f.text, fontSize = groesse.sp, lineHeight = (groesse * 1.5f).sp, fontWeight = dicke), cursorBrush = SolidColor(f.primaer))
}

/** Vorhandene Kategorie wählen oder eine neue anlegen. Beim Tippen zeigt die Liste Ähnliches, damit keine zweite Schreibweise entsteht. */
@Composable
private fun KategorieWahl(schon: List<String>, zu: () -> Unit, nimm: (String, Boolean) -> Unit) {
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
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).antippen { nimm(neu, false) }, verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Add, null, tint = LANGZEIT_GRUEN, modifier = Modifier.size(20.dp))
                            Text("„$neu“ neu anlegen", Modifier.padding(start = 10.dp), color = f.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    items(passend, key = { "k:" + it.name }) { w ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).antippen { nimm(w.name, w.abgleich) }, verticalAlignment = Alignment.CenterVertically) {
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
